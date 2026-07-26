package dev.kotlinstatic.gradle

import org.gradle.api.Project
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilerPluginSupportPlugin
import org.jetbrains.kotlin.gradle.plugin.SubpluginArtifact
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption

/**
 * Wires the K2 `@Static` compiler plugin into Kotlin compilations so both Gradle
 * and IntelliJ (via the Kotlin facet / `-Xplugin`) see the same plugin classpath.
 *
 * Using Maven coordinates (not a project jar path) is important for KEFS: the IDE
 * must *request* `dev.kotlinstatic:static-compiler-plugin`, which KEFS then swaps
 * for an IDE-compatible jar from `build/repo`.
 */
class StaticGradlePlugin : KotlinCompilerPluginSupportPlugin {
    override fun apply(target: Project) {
        target.extensions.create("kotlinStatic", StaticExtension::class.java)
    }

    override fun applyToCompilation(
        kotlinCompilation: KotlinCompilation<*>,
    ): Provider<List<SubpluginOption>> {
        val project = kotlinCompilation.target.project
        // Annotation must be on the compilation classpath for `@Static` to resolve in IDE + compiler.
        kotlinCompilation.defaultSourceSet.dependencies {
            implementation("${StaticArtifact.GROUP_ID}:${StaticArtifact.ANNOTATION_ARTIFACT}:${StaticArtifact.VERSION}")
        }
        return project.provider { emptyList() }
    }

    override fun getCompilerPluginId(): String = StaticArtifact.PLUGIN_ID

    override fun getPluginArtifact(): SubpluginArtifact = SubpluginArtifact(
        groupId = StaticArtifact.GROUP_ID,
        artifactId = StaticArtifact.COMPILER_PLUGIN_ARTIFACT,
        version = StaticArtifact.VERSION,
    )

    override fun isApplicable(kotlinCompilation: KotlinCompilation<*>): Boolean = true
}

open class StaticExtension

internal object StaticArtifact {
    const val GROUP_ID: String = "dev.kotlinstatic"
    const val PLUGIN_ID: String = "dev.kotlinstatic"
    const val COMPILER_PLUGIN_ARTIFACT: String = "static-compiler-plugin"
    const val ANNOTATION_ARTIFACT: String = "static-annotation"

    /** Generated from gradle.properties — see `generateStaticArtifactVersion`. */
    val VERSION: String = StaticArtifactVersion.VERSION
}
