package dev.kotlinstatic.compiler.fir

import org.jetbrains.kotlin.descriptors.Visibilities
import org.jetbrains.kotlin.fir.FirSession
import org.jetbrains.kotlin.fir.declarations.FirDeclaration
import org.jetbrains.kotlin.fir.declarations.FirDeclarationStatus
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.hasAnnotation
import org.jetbrains.kotlin.fir.extensions.FirStatusTransformerExtension
import org.jetbrains.kotlin.fir.extensions.transform
import org.jetbrains.kotlin.fir.symbols.impl.FirClassLikeSymbol

/**
 * Hides original `@Static` / `@StaticField` members as private trampolines so companion
 * copies can own the public API without clashes.
 */
class StaticFirStatusTransformerExtension(
    session: FirSession,
) : FirStatusTransformerExtension(session) {

    override fun needTransformStatus(declaration: FirDeclaration): Boolean {
        return when (declaration) {
            is FirNamedFunction ->
                declaration.hasAnnotation(StaticPredicates.STATIC_ANNOTATION_CLASS_ID, session)
            is FirProperty ->
                declaration.hasAnnotation(StaticPredicates.STATIC_ANNOTATION_CLASS_ID, session) ||
                    declaration.hasAnnotation(StaticPredicates.STATIC_FIELD_ANNOTATION_CLASS_ID, session)
            else -> false
        }
    }

    override fun transformStatus(
        status: FirDeclarationStatus,
        function: FirNamedFunction,
        containingClass: FirClassLikeSymbol<*>?,
        isLocal: Boolean,
    ): FirDeclarationStatus {
        session.staticOriginVisibility.remember(function.symbol, status.visibility)
        if (!function.hasAnnotation(JvmStaticAnnotations.JVM_NAME, session)) {
            function.replaceAnnotations(
                function.annotations + JvmStaticAnnotations.jvmName(
                    name = JvmStaticAnnotations.trampolineJvmName(function.name),
                    source = function.source,
                ),
            )
        }
        return status.transform(visibility = Visibilities.Private)
    }

    override fun transformStatus(
        status: FirDeclarationStatus,
        property: FirProperty,
        containingClass: FirClassLikeSymbol<*>?,
        isLocal: Boolean,
    ): FirDeclarationStatus {
        session.staticOriginVisibility.remember(property.symbol, status.visibility)
        return status.transform(visibility = Visibilities.Private)
    }
}
