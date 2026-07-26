package dev.kotlinstatic.compiler.fir

import org.jetbrains.kotlin.descriptors.Visibilities
import org.jetbrains.kotlin.descriptors.Visibility
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.utils.isCompanion
import org.jetbrains.kotlin.fir.declarations.utils.isConst
import org.jetbrains.kotlin.fir.declarations.utils.isExpect
import org.jetbrains.kotlin.fir.declarations.utils.isInfix
import org.jetbrains.kotlin.fir.declarations.utils.isInline
import org.jetbrains.kotlin.fir.declarations.utils.isLateInit
import org.jetbrains.kotlin.fir.declarations.utils.isOperator
import org.jetbrains.kotlin.fir.declarations.utils.isSuspend
import org.jetbrains.kotlin.fir.declarations.utils.visibility
import org.jetbrains.kotlin.fir.extensions.FirDeclarationGenerationExtension
import org.jetbrains.kotlin.fir.extensions.FirDeclarationPredicateRegistrar
import org.jetbrains.kotlin.fir.extensions.MemberGenerationContext
import org.jetbrains.kotlin.fir.extensions.NestedClassGenerationContext
import org.jetbrains.kotlin.fir.plugin.createCompanionObject
import org.jetbrains.kotlin.fir.plugin.createConeType
import org.jetbrains.kotlin.fir.plugin.createDefaultPrivateConstructor
import org.jetbrains.kotlin.fir.plugin.createMemberFunction
import org.jetbrains.kotlin.fir.plugin.createMemberProperty
import org.jetbrains.kotlin.fir.resolve.defaultType
import org.jetbrains.kotlin.fir.resolve.getContainingClassSymbol
import org.jetbrains.kotlin.fir.symbols.SymbolInternals
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassLikeSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirConstructorSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.fir.types.ConeKotlinType
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.SpecialNames
import org.jetbrains.kotlin.name.StandardClassIds

/**
 * Ensures every class with `@Static` / `@StaticField` members has a companion object and
 * that those members are visible on the companion (merged into an existing companion when present).
 *
 * Also injects a private `staticInit { }` helper on that companion so multi-statement
 * property initializers stay in companion `<clinit>` without a public top-level API.
 */
class StaticFirDeclarationGenerationExtension(
    session: FirSession,
) : FirDeclarationGenerationExtension(session) {

    override fun FirDeclarationPredicateRegistrar.registerPredicates() {
        register(StaticPredicates.annotatedWithStatic)
    }

    override fun getNestedClassifiersNames(
        classSymbol: FirClassSymbol<*>,
        context: NestedClassGenerationContext,
    ): Set<Name> {
        if (!classSymbol.canHostStaticMembers()) return emptySet()
        if (!session.hasStaticMembers(classSymbol)) return emptySet()
        // Always advertise Companion; generateNestedClassLikeDeclaration no-ops when one already exists.
        return setOf(SpecialNames.DEFAULT_NAME_FOR_COMPANION_OBJECT)
    }

    @OptIn(SymbolInternals::class)
    override fun generateNestedClassLikeDeclaration(
        owner: FirClassSymbol<*>,
        name: Name,
        context: NestedClassGenerationContext,
    ): FirClassLikeSymbol<*>? {
        if (name != SpecialNames.DEFAULT_NAME_FOR_COMPANION_OBJECT) return null
        if (owner !is FirRegularClassSymbol) return null
        if (!owner.canHostStaticMembers()) return null
        if (!session.hasStaticMembers(owner)) return null
        // Merge: keep the user-declared companion; only synthesize when missing.
        if (owner.companionObjectSymbol != null) return null

        return createCompanionObject(owner, StaticPluginKey).symbol
    }

    override fun getCallableNamesForClass(
        classSymbol: FirClassSymbol<*>,
        context: MemberGenerationContext,
    ): Set<Name> {
        // Private `staticInit` lives on the outer class for FIR resolution (avoids a
        // re-entrant companion property-generation cycle). IR later moves it onto the companion.
        if (!classSymbol.isCompanion &&
            classSymbol.canHostStaticMembers() &&
            session.hasStaticMembers(classSymbol)
        ) {
            return setOf(StaticPredicates.STATIC_INIT_NAME)
        }

        if (!classSymbol.isCompanion) return emptySet()

        val outer = classSymbol.getContainingClassSymbol() as? FirClassSymbol<*> ?: return emptySet()
        if (!session.hasStaticMembers(outer)) return emptySet()

        val names = session.staticCallableNamesOf(outer).toMutableSet()
        // Do not advertise staticInit on the companion at FIR stage (see outer-class note above).
        if (classSymbol.isPluginGeneratedCompanion()) {
            names += SpecialNames.INIT
        }
        return names
    }

    override fun generateFunctions(
        callableId: CallableId,
        context: MemberGenerationContext?,
    ): List<FirNamedFunctionSymbol> {
        val owner = context?.owner ?: return emptyList()

        if (callableId.callableName == StaticPredicates.STATIC_INIT_NAME &&
            !owner.isCompanion &&
            owner.canHostStaticMembers() &&
            session.hasStaticMembers(owner)
        ) {
            if (session.staticMembersOf(owner).any {
                    it is FirNamedFunctionSymbol && it.name == StaticPredicates.STATIC_INIT_NAME
                }
            ) {
                // User declared `@Static fun staticInit` — that path uses companion copy instead.
                return emptyList()
            }
            return listOf(createStaticInitHelper(owner).symbol)
        }

        if (!owner.isCompanion) return emptyList()

        val outer = owner.getContainingClassSymbol() as? FirClassSymbol<*> ?: return emptyList()
        val originals = session.staticMembersOf(outer)
            .filterIsInstance<FirNamedFunctionSymbol>()
            .filter { it.name == callableId.callableName }

        return originals.map { it.copyAsCompanionMember(owner) }
    }

    override fun generateProperties(
        callableId: CallableId,
        context: MemberGenerationContext?,
    ): List<FirPropertySymbol> {
        val owner = context?.owner ?: return emptyList()
        if (!owner.isCompanion) return emptyList()

        val outer = owner.getContainingClassSymbol() as? FirClassSymbol<*> ?: return emptyList()
        val originals = session.staticMembersOf(outer)
            .filterIsInstance<FirPropertySymbol>()
            .filter { it.name == callableId.callableName }

        return originals.map { original ->
            createMemberProperty(
                owner = owner,
                key = StaticPluginKey,
                name = original.name,
                returnType = original.resolvedReturnType,
                isVal = original.isVal,
                hasBackingField = original.backingFieldSymbol != null || original.hasInitializer,
            ) {
                // Point IDE navigation / Find Usages at the original `@Static` / `@StaticField` member.
                source = original.source
                visibility = original.intendedVisibility()
                status {
                    isExpect = original.isExpect
                    isConst = original.isConst
                    isLateInit = original.isLateInit
                }
                // Show Kotlin Bytecode often runs FIR without IrGenerationExtension; stub
                // initializers keep codegen alive until IR moves the real ones.
                if (original.backingFieldSymbol != null || original.hasInitializer) {
                    withGeneratedDefaultInitializer()
                }
            }.withPropertyInterop(original).symbol
        }
    }

    override fun generateConstructors(context: MemberGenerationContext): List<FirConstructorSymbol> {
        val owner = context.owner
        if (!owner.isPluginGeneratedCompanion()) return emptyList()
        return listOf(createDefaultPrivateConstructor(owner, StaticPluginKey).symbol)
    }

    /**
     * `private fun <T> staticInit(block: () -> T): T` on the outer class.
     * FIR puts it here so property type inference does not re-enter companion member
     * generation; [dev.kotlinstatic.compiler.ir.StaticIrTransformer] lifts call sites
     * to static fields and removes the helper.
     *
     * Not `inline`: IntelliJ Show Kotlin Bytecode often runs FIR without our IR
     * extension, and inlining a body-less generated function crashes the tool window.
     * [withGeneratedDefaultBody] keeps that path compilable; IR replaces calls before
     * the stub body matters for Gradle / full pipeline builds.
     */
    private fun createStaticInitHelper(owner: FirClassSymbol<*>) =
        createMemberFunction(
            owner = owner,
            key = StaticPluginKey,
            name = StaticPredicates.STATIC_INIT_NAME,
            returnTypeProvider = { typeParams -> typeParams.first().symbol.defaultType },
        ) {
            typeParameter(Name.identifier("T"))
            valueParameter(
                name = Name.identifier("block"),
                typeProvider = { typeParams ->
                    function0Type(typeParams.first().symbol.defaultType)
                },
            )
            visibility = Visibilities.Private
            withGeneratedDefaultBody()
        }

    private fun function0Type(returnType: ConeKotlinType): ConeKotlinType =
        StandardClassIds.FunctionN(0).createConeType(session, arrayOf(returnType))

    private fun FirNamedFunctionSymbol.copyAsCompanionMember(owner: FirClassSymbol<*>): FirNamedFunctionSymbol {
        val original = this
        return createMemberFunction(
            owner = owner,
            key = StaticPluginKey,
            name = original.name,
            returnType = original.resolvedReturnType,
        ) {
            // Point IDE navigation / Find Usages at the original `@Static` member,
            // not the companion object (default fake source is based on the owner).
            source = original.source
            original.valueParameterSymbols.forEach { parameter ->
                valueParameter(
                    name = parameter.name,
                    type = parameter.resolvedReturnType,
                    isCrossinline = parameter.isCrossinline,
                    isNoinline = parameter.isNoinline,
                    isVararg = parameter.isVararg,
                    hasDefaultValue = parameter.hasDefaultValue,
                )
            }
            visibility = original.intendedVisibility()
            status {
                isExpect = original.isExpect
                isInfix = original.isInfix
                isInline = original.isInline
                isOperator = original.isOperator
                isSuspend = original.isSuspend
            }
            // FIR copies are body-less; IR fills them. Without IR (Show Kotlin Bytecode /
            // Analysis API), stubs prevent "Function has no body" / backend unresolved refs.
            withGeneratedDefaultBody()
        }.withJvmStaticInterop().symbol
    }

    private fun FirCallableSymbol<*>.intendedVisibility(): Visibility {
        session.staticOriginVisibility.intendedVisibilityOf(this)?.let { return it }
        // Generation may run after the original was hidden as a private trampoline.
        // Without a remembered user visibility, class members default to public.
        return when (val current = visibility) {
            Visibilities.Unknown, Visibilities.Inherited, Visibilities.Private -> Visibilities.Public
            else -> current
        }
    }
}
