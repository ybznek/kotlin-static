package dev.kotlinstatic.compiler.fir

import org.jetbrains.kotlin.descriptors.ClassKind
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirDeclarationOrigin
import org.jetbrains.kotlin.fir.declarations.utils.isCompanion
import org.jetbrains.kotlin.fir.declarations.utils.isInner
import org.jetbrains.kotlin.fir.declarations.utils.isLocal
import org.jetbrains.kotlin.fir.extensions.predicateBasedProvider
import org.jetbrains.kotlin.fir.resolve.getContainingClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirClassSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirNamedFunctionSymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.symbols.impl.FirRegularClassSymbol
import org.jetbrains.kotlin.name.Name

internal fun FirSession.staticAnnotatedCallables(): List<FirCallableSymbol<*>> {
    return predicateBasedProvider
        .getSymbolsByPredicate(StaticPredicates.annotatedWithStatic)
        .filterIsInstance<FirCallableSymbol<*>>()
}

internal fun FirSession.staticMembersOf(owner: FirClassSymbol<*>): List<FirCallableSymbol<*>> {
    return staticAnnotatedCallables().filter { it.getContainingClassSymbol() == owner }
}

internal fun FirSession.hasStaticMembers(owner: FirClassSymbol<*>): Boolean =
    staticMembersOf(owner).isNotEmpty()

internal fun FirSession.staticFunctionNamesOf(owner: FirClassSymbol<*>): Set<Name> =
    staticMembersOf(owner).mapNotNullTo(mutableSetOf()) { symbol ->
        (symbol as? FirNamedFunctionSymbol)?.name
    }

internal fun FirSession.staticPropertyNamesOf(owner: FirClassSymbol<*>): Set<Name> =
    staticMembersOf(owner).mapNotNullTo(mutableSetOf()) { symbol ->
        (symbol as? FirPropertySymbol)?.name
    }

internal fun FirSession.staticCallableNamesOf(owner: FirClassSymbol<*>): Set<Name> =
    staticFunctionNamesOf(owner) + staticPropertyNamesOf(owner)

internal fun FirNamedFunctionSymbol.isPluginStaticInit(): Boolean {
    if (name != StaticPredicates.STATIC_INIT_NAME) return false
    val origin = origin as? FirDeclarationOrigin.Plugin ?: return false
    return origin.key == StaticPluginKey
}

internal fun FirClassSymbol<*>.isPluginGeneratedCompanion(): Boolean {
    val origin = origin as? FirDeclarationOrigin.Plugin ?: return false
    return isCompanion && origin.key == StaticPluginKey
}

internal fun FirClassSymbol<*>.canHostStaticMembers(): Boolean {
    if (this !is FirRegularClassSymbol) return false
    if (isLocal || isInner) return false
    return classKind == ClassKind.CLASS || classKind == ClassKind.INTERFACE || classKind == ClassKind.ENUM_CLASS
}
