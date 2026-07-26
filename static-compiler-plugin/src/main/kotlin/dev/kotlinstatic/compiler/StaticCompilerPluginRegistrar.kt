package dev.kotlinstatic.compiler

import dev.kotlinstatic.compiler.fir.StaticFirExtensionRegistrar
import dev.kotlinstatic.compiler.ir.StaticIrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.fir.extensions.FirExtensionRegistrarAdapter

@OptIn(ExperimentalCompilerApi::class)
class StaticCompilerPluginRegistrar : CompilerPluginRegistrar() {
    override val pluginId: String = StaticCommandLineProcessor.PLUGIN_ID
    override val supportsK2: Boolean = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        // FIR extensions are what IntelliJ's Analysis API / K2 mode loads for resolution.
        FirExtensionRegistrarAdapter.registerExtension(StaticFirExtensionRegistrar())
        IrGenerationExtension.registerExtension(StaticIrGenerationExtension())
    }
}
