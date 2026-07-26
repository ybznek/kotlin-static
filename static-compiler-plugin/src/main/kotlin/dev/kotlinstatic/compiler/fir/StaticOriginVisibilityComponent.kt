package dev.kotlinstatic.compiler.fir

import org.jetbrains.kotlin.descriptors.Visibilities
import org.jetbrains.kotlin.descriptors.Visibility
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.extensions.FirExtensionSessionComponent
import org.jetbrains.kotlin.fir.symbols.impl.FirCallableSymbol
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers the user-facing visibility of `@Static` / `@StaticField` members before they are
 * hidden as `private` trampolines, so companion copies can keep the intended API visibility.
 */
class StaticOriginVisibilityComponent(
    session: FirSession,
) : FirExtensionSessionComponent(session) {
    private val intendedVisibility = ConcurrentHashMap<FirCallableSymbol<*>, Visibility>()

    fun remember(symbol: FirCallableSymbol<*>, visibility: Visibility) {
        intendedVisibility.compute(symbol) { _, existing ->
            when {
                !visibility.isConcrete() -> existing ?: visibility
                existing == null || !existing.isConcrete() -> visibility
                else -> existing
            }
        }
    }

    fun intendedVisibilityOf(symbol: FirCallableSymbol<*>): Visibility? =
        intendedVisibility[symbol]?.takeIf { it.isConcrete() }
}

private fun Visibility.isConcrete(): Boolean =
    this != Visibilities.Unknown && this != Visibilities.Inherited

internal val FirSession.staticOriginVisibility: StaticOriginVisibilityComponent by FirSession.sessionComponentAccessor()
