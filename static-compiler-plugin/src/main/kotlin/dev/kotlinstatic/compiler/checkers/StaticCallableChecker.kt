package dev.kotlinstatic.compiler.checkers

import dev.kotlinstatic.compiler.fir.StaticPredicates
import dev.kotlinstatic.compiler.fir.canHostStaticMembers
import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.diagnostics.DiagnosticReporter
import org.jetbrains.kotlin.diagnostics.reportOn
import org.jetbrains.kotlin.fir.analysis.checkers.MppCheckerKind
import org.jetbrains.kotlin.fir.analysis.checkers.context.CheckerContext
import org.jetbrains.kotlin.fir.analysis.checkers.declaration.FirCallableDeclarationChecker
import org.jetbrains.kotlin.fir.declarations.FirCallableDeclaration
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.processAllDeclarations
import org.jetbrains.kotlin.fir.declarations.utils.isCompanion
import org.jetbrains.kotlin.fir.extensions.predicateBasedProvider
import org.jetbrains.kotlin.fir.resolve.getContainingClassSymbol
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol

class StaticCallableChecker : FirCallableDeclarationChecker(MppCheckerKind.Common) {
    context(context: CheckerContext, reporter: DiagnosticReporter)
    override fun check(declaration: FirCallableDeclaration) {
        if (!context.session.predicateBasedProvider.matches(StaticPredicates.annotatedWithStatic, declaration)) {
            return
        }

        val containing = declaration.symbol.getContainingClassSymbol() as? FirClassSymbol<*>
        if (containing == null || !containing.canHostStaticMembers()) {
            when {
                containing == null -> {
                    reporter.reportOn(declaration.source, StaticErrors.STATIC_NOT_IN_CLASS)
                }
                containing.isCompanion -> {
                    reporter.reportOn(declaration.source, StaticErrors.STATIC_IN_COMPANION)
                }
                containing.classKind == ClassKind.OBJECT -> {
                    reporter.reportOn(declaration.source, StaticErrors.STATIC_IN_OBJECT)
                }
                else -> {
                    reporter.reportOn(declaration.source, StaticErrors.STATIC_NOT_IN_CLASS)
                }
            }
            return
        }

        val companion = containing.companionObjectSymbol() ?: return
        val name = declaration.symbol.name
        var conflict = false
        companion.processAllDeclarations(context.session) { existing ->
            if (existing.origin is FirDeclarationOrigin.Plugin) return@processAllDeclarations
            val matches = when (existing) {
                is FirNamedFunctionSymbol -> existing.name == name && declaration.symbol is FirNamedFunctionSymbol
                is FirPropertySymbol -> existing.name == name && declaration.symbol is FirPropertySymbol
                else -> false
            }
            if (matches) conflict = true
        }
        if (conflict) {
            reporter.reportOn(declaration.source, StaticErrors.STATIC_NAME_CONFLICT)
        }
    }

    @OptIn(SymbolInternals::class)
    private fun FirClassSymbol<*>.companionObjectSymbol(): FirRegularClassSymbol? {
        return (this as? FirRegularClassSymbol)?.companionObjectSymbol
    }
}
