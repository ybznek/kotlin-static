package dev.kotlinstatic.compiler.fir

import dev.kotlinstatic.compiler.checkers.StaticFirCheckersExtension
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrar

class StaticFirExtensionRegistrar : FirExtensionRegistrar() {
    override fun ExtensionRegistrarContext.configurePlugin() {
        +::StaticOriginVisibilityComponent
        +::StaticFirStatusTransformerExtension
        +::StaticFirDeclarationGenerationExtension
        +::StaticFirCheckersExtension
    }
}
