package dev.kotlinstatic.compiler.checkers

import org.jetbrains.kotlin.diagnostics.KtDiagnosticsContainer
import org.jetbrains.kotlin.diagnostics.SourceElementPositioningStrategies
import org.jetbrains.kotlin.diagnostics.error0
import org.jetbrains.kotlin.diagnostics.rendering.BaseDiagnosticRendererFactory
import org.jetbrains.kotlin.psi.KtElement

/**
 * Uses [KtElement] (not shaded IntelliJ PsiElement) so diagnostics work both in
 * `kotlin-compiler-embeddable` builds and inside the IntelliJ Kotlin plugin classloader.
 */
object StaticErrors : KtDiagnosticsContainer() {
    val STATIC_NOT_IN_CLASS by error0<KtElement>(SourceElementPositioningStrategies.DECLARATION_SIGNATURE_OR_DEFAULT)
    val STATIC_IN_COMPANION by error0<KtElement>(SourceElementPositioningStrategies.DECLARATION_SIGNATURE_OR_DEFAULT)
    val STATIC_IN_OBJECT by error0<KtElement>(SourceElementPositioningStrategies.DECLARATION_SIGNATURE_OR_DEFAULT)
    val STATIC_NAME_CONFLICT by error0<KtElement>(SourceElementPositioningStrategies.DECLARATION_SIGNATURE_OR_DEFAULT)
    val STATIC_INIT_NOT_IN_CLASS_MEMBER by error0<KtElement>()
    val STATIC_INIT_CAPTURES_INSTANCE by error0<KtElement>()
    val STATIC_INIT_CAPTURES_LOCAL by error0<KtElement>()

    override fun getRendererFactory(): BaseDiagnosticRendererFactory = StaticErrorMessages
}
