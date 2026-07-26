plugins {
    alias(libs.plugins.kotlin.jvm)
    `java-gradle-plugin`
    `maven-publish`
}

val staticVersion = providers.gradleProperty("static.kotlinVersion")
    .zip(providers.gradleProperty("static.libVersion")) { kotlin, lib -> "$kotlin-$lib" }
    .get()

val generateStaticArtifactVersion = tasks.register("generateStaticArtifactVersion") {
    val outputDir = layout.buildDirectory.dir("generated/kotlin")
    inputs.property("staticVersion", staticVersion)
    outputs.dir(outputDir)
    doLast {
        val file = outputDir.get().asFile.resolve("dev/kotlinstatic/gradle/StaticArtifactVersion.kt")
        file.parentFile.mkdirs()
        file.writeText(
            """
            package dev.kotlinstatic.gradle

            /** Generated — do not edit. Source: gradle.properties static.*Version. */
            internal object StaticArtifactVersion {
                const val VERSION: String = "$staticVersion"
            }
            """.trimIndent() + "\n",
        )
    }
}

kotlin {
    jvmToolchain(21)
    sourceSets.named("main") {
        kotlin.srcDir(generateStaticArtifactVersion.map { it.outputs.files.singleFile })
    }
}

tasks.named("compileKotlin") {
    dependsOn(generateStaticArtifactVersion)
}

dependencies {
    compileOnly(libs.kotlin.gradle.plugin.api)
    compileOnly(gradleApi())
}

gradlePlugin {
    plugins {
        create("staticCompilerPlugin") {
            id = "dev.kotlinstatic"
            implementationClass = "dev.kotlinstatic.gradle.StaticGradlePlugin"
            displayName = "Kotlin Static Members"
            description = "K2 compiler plugin that desugars @Static members into companion objects"
        }
    }
}

publishing {
    repositories {
        maven {
            name = "localBuild"
            url = uri(rootProject.layout.buildDirectory.dir("repo"))
        }
    }
}
