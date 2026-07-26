package dev.kotlinstatic.compiler.checkers

import dev.kotlinstatic.compiler.fir.StaticPredicates
import dev.kotlinstatic.compiler.fir.canHostStaticMembers
import dev.kotlinstatic.compiler.fir.isPluginStaticInit
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.fir.FirElement
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.expression.FirFunctionCallChecker
import org.jetbrains.kotlin.fir.declarations.FirAnonymousFunction
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.utils.isCompanion
import org.jetbrains.kotlin.fir.expressions.FirAnonymousFunctionExpression
import org.jetbrains.kotlin.fir.expressions.FirFunctionCall
import org.jetbrains.kotlin.fir.expressions.FirPropertyAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirQualifiedAccessExpression
import org.jetbrains.kotlin.fir.expressions.FirThisReceiverExpression
import org.jetbrains.kotlin.fir.expressions.arguments
import org.jetbrains.kotlin.fir.expressions.toResolvedCallableSymbol
import org.jetbrains.kotlin.fir.extensions.predicateBasedProvider
import org.jetbrains.kotlin.fir.references.toResolvedNamedFunctionSymbol
import org.jetbrains.kotlin.fir.resolve.getContainingClassSymbol
import org.jetbrains.kotlin.fir.symbols.FirBasedSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirLocalPropertySymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirValueParameterSymbol
import org.jetbrains.kotlin.fir.visitors.FirDefaultVisitorVoid

/**
 * `staticInit { }` is a static-local: the block runs once in the class `<clinit>`,
 * and the call site only reads the cached value. Allowed in methods of classes that can
 * host `@Static` members; the block must not touch enclosing-class instance state or
 * capture locals / parameters of the enclosing function.
 */
class StaticInitCallChecker : FirFunctionCallChecker(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(expression: FirFunctionCall) {
        val callee = expression.calleeReference.toResolvedNamedFunctionSymbol() ?: return
        if (!callee.isPluginStaticInit()) return

        val outerClass = enclosingHostClass(context.containingDeclarations)
        if (outerClass == null) {
            reporter.reportOn(expression.source, StaticErrors.STATIC_INIT_NOT_IN_CLASS_MEMBER)
            return
        }

        val lambda = expression.arguments
            .filterIsInstance<FirAnonymousFunctionExpression>()
            .firstOrNull()
            ?: return

        val anonymousFunction = lambda.anonymousFunction
        anonymousFunction.body?.accept(
            StaticInitCaptureVisitor(
                outerClass = outerClass,
                lambda = anonymousFunction,
                localsDeclaredInLambda = localsDeclaredIn(anonymousFunction),
                context = context,
                reporter = reporter,
            ),
        )
    }

    private fun localsDeclaredIn(lambda: FirAnonymousFunction): Set<FirBasedSymbol<*>> {
        val locals = mutableSetOf<FirBasedSymbol<*>>()
        lambda.valueParameters.forEach { locals += it.symbol }
        lambda.body?.accept(
            object : FirDefaultVisitorVoid() {
                override fun visitElement(element: FirElement) {
                    element.acceptChildren(this)
                }

                override fun visitProperty(property: FirProperty) {
                    locals += property.symbol
                    visitElement(property)
                }
            },
        )
        return locals
    }

    private fun enclosingHostClass(declarations: List<FirBasedSymbol<*>>): FirClassSymbol<*>? {
        for (symbol in declarations.asReversed()) {
            val klass = symbol as? FirRegularClassSymbol ?: continue
            if (klass.isCompanion) continue
            if (klass.canHostStaticMembers()) return klass
        }
        // Inside a method: containingDeclarations may be [File, Class, Function]
        for (symbol in declarations.asReversed()) {
            if (symbol !is FirCallableSymbol<*>) continue
            val containing = symbol.getContainingClassSymbol() as? FirClassSymbol<*> ?: continue
            if (containing.isCompanion) {
                val outer = containing.getContainingClassSymbol() as? FirClassSymbol<*>
                if (outer != null && outer.canHostStaticMembers()) return outer
                continue
            }
            if (containing.canHostStaticMembers()) return containing
        }
        return null
    }

    private class StaticInitCaptureVisitor(
        private val outerClass: FirClassSymbol<*>,
        private val lambda: FirAnonymousFunction,
        private val localsDeclaredInLambda: Set<FirBasedSymbol<*>>,
        private val context: CheckerContext,
        private val reporter: DiagnosticReporter,
    ) : FirDefaultVisitorVoid() {
        override fun visitElement(element: FirElement) {
            element.acceptChildren(this)
        }

        override fun visitThisReceiverExpression(thisReceiverExpression: FirThisReceiverExpression) {
            // Implicit `this` is normal when reading `@Static` / `@StaticField` from an instance
            // method; those accesses are filtered in isForbiddenInstanceMember. Bare `this` as a
            // value is still unusual in staticInit — flag only explicit labeled this@Outer.
            if (thisReceiverExpression.calleeReference.labelName != null) {
                val bound = thisReceiverExpression.calleeReference.boundSymbol
                if (bound is FirClassSymbol<*> && bound == outerClass) {
                    reporter.reportOn(
                        thisReceiverExpression.source,
                        StaticErrors.STATIC_INIT_CAPTURES_INSTANCE,
                        context,
                    )
                }
            }
            visitElement(thisReceiverExpression)
        }

        override fun visitQualifiedAccessExpression(qualifiedAccessExpression: FirQualifiedAccessExpression) {
            reportCaptures(qualifiedAccessExpression)
            visitElement(qualifiedAccessExpression)
        }

        override fun visitPropertyAccessExpression(propertyAccessExpression: FirPropertyAccessExpression) {
            reportCaptures(propertyAccessExpression)
            visitElement(propertyAccessExpression)
        }

        override fun visitFunctionCall(functionCall: FirFunctionCall) {
            reportCaptures(functionCall)
            visitElement(functionCall)
        }

        private fun reportCaptures(access: FirQualifiedAccessExpression) {
            val callee = access.toResolvedCallableSymbol(context.session) ?: return
            when {
                isCapturedLocalOrParameter(callee) -> {
                    reporter.reportOn(access.source, StaticErrors.STATIC_INIT_CAPTURES_LOCAL, context)
                }
                isForbiddenInstanceMember(callee) -> {
                    reporter.reportOn(access.source, StaticErrors.STATIC_INIT_CAPTURES_INSTANCE, context)
                }
            }
        }

        private fun isCapturedLocalOrParameter(callee: FirCallableSymbol<*>): Boolean {
            when (callee) {
                is FirValueParameterSymbol -> {
                    return callee.containingDeclarationSymbol != lambda.symbol
                }
                is FirLocalPropertySymbol -> {
                    return callee !in localsDeclaredInLambda
                }
                else -> return false
            }
        }

        private fun isForbiddenInstanceMember(callee: FirCallableSymbol<*>): Boolean {
            if (callee is FirNamedFunctionSymbol && callee.isPluginStaticInit()) return false
            val containing = callee.getContainingClassSymbol() as? FirClassSymbol<*> ?: return false
            if (containing != outerClass) return false
            if (containing.isCompanion) return false
            if (callee.origin is FirDeclarationOrigin.Plugin) return false
            return !context.session.predicateBasedProvider.matches(
                StaticPredicates.annotatedWithStatic,
                callee,
            )
        }
    }
}
