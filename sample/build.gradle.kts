plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

/**
 * In-repo smoke module for KEFS / IDE resolution.
 *
 * Uses the compiler plugin via project classpath (same as `:test`) so a clean checkout
 * configures without `build/repo`. For the published-plugin consumer path, see
 * `examples/consumer` and [docs/guide.md](../docs/guide.md).
 */
dependencies {
    implementation(project(":static-annotation"))
    kotlinCompilerPluginClasspath(project(":static-compiler-plugin"))
}
