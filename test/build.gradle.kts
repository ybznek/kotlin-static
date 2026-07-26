plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    testImplementation(kotlin("test"))
    testImplementation(libs.asm)
    implementation(project(":static-annotation"))
    kotlinCompilerPluginClasspath(project(":static-compiler-plugin"))
}

tasks.test {
    useJUnitPlatform()
}
