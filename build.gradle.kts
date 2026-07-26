plugins {
    alias(libs.plugins.kotlin.jvm) apply false
}

import org.gradle.api.publish.PublishingExtension

val staticGroup = providers.gradleProperty("static.group").get()
val staticKotlinVersion = providers.gradleProperty("static.kotlinVersion").get()
val staticLibVersion = providers.gradleProperty("static.libVersion").get()
// Optional: -Pstatic.ideKotlinVersion=$(KEFS: Copy Kotlin IDE Version)
// publishes an extra Maven version that KEFS can match to the IDE compiler.
val staticIdeKotlinVersion = providers.gradleProperty("static.ideKotlinVersion")
val staticVersion = "$staticKotlinVersion-$staticLibVersion"

allprojects {
    group = staticGroup
    version = staticVersion
}

subprojects {
    repositories {
        mavenCentral()
        // Local publish target for sample (`id("dev.kotlinstatic")`) and KEFS.
        maven {
            url = uri(rootProject.layout.buildDirectory.dir("repo"))
        }
    }

    plugins.withId("maven-publish") {
        extensions.configure<PublishingExtension> {
            repositories {
                maven {
                    name = "GitHubPackages"
                    url = uri("https://maven.pkg.github.com/ybznek/kotlin-static")
                    credentials {
                        username = System.getenv("GITHUB_ACTOR")
                        password = System.getenv("GITHUB_TOKEN")
                    }
                }
            }
        }
    }
}

tasks.register("publishForIde") {
    group = "publishing"
    description =
        "Publish artifacts for Gradle ($staticVersion) and optionally an IDE-matched version " +
            "(-Pstatic.ideKotlinVersion=... from 'KEFS: Copy Kotlin IDE Version')."
    dependsOn(
        ":static-annotation:publishAllPublicationsToLocalBuildRepository",
        ":static-compiler-plugin:publishAllPublicationsToLocalBuildRepository",
    )
    doLast {
        val ideKotlin = staticIdeKotlinVersion.orNull
        if (ideKotlin.isNullOrBlank()) {
            logger.lifecycle(
                "Published $staticVersion to build/repo. " +
                    "For KEFS, re-run with -Pstatic.ideKotlinVersion=<IDE kotlin version>.",
            )
            return@doLast
        }
        val ideVersion = "$ideKotlin-$staticLibVersion"
        listOf("static-annotation", "static-compiler-plugin").forEach { moduleName ->
            val module = project(":$moduleName")
            val jar = module.layout.buildDirectory.file("libs/$moduleName-$staticVersion.jar").get().asFile
            require(jar.isFile) { "Missing $jar — build the project first." }
            val moduleRoot = rootProject.layout.buildDirectory
                .dir("repo/${staticGroup.replace('.', '/')}/$moduleName")
                .get()
                .asFile
            val targetDir = moduleRoot.resolve(ideVersion)
            targetDir.mkdirs()
            jar.copyTo(targetDir.resolve("$moduleName-$ideVersion.jar"), overwrite = true)
            val pom = """
                <?xml version="1.0" encoding="UTF-8"?>
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>$staticGroup</groupId>
                  <artifactId>$moduleName</artifactId>
                  <version>$ideVersion</version>
                  <packaging>jar</packaging>
                </project>
            """.trimIndent()
            targetDir.resolve("$moduleName-$ideVersion.pom").writeText(pom)
            // KEFS discovers versions via maven-metadata.xml (directory alone is not enough).
            writeMavenMetadata(moduleRoot, moduleName, staticGroup)
            logger.lifecycle("Published IDE artifact $moduleName:$ideVersion")
        }
    }
}

tasks.register("ciPublish") {
    group = "verification"
    description =
        "Publish annotation, compiler plugin, and Gradle plugin into build/repo " +
            "(required by examples/consumer)."
    dependsOn(
        ":static-annotation:publishAllPublicationsToLocalBuildRepository",
        ":static-compiler-plugin:publishAllPublicationsToLocalBuildRepository",
        ":static-gradle-plugin:publishAllPublicationsToLocalBuildRepository",
    )
}

tasks.register("ciVerify") {
    group = "verification"
    description = "Run plugin tests and compile the in-repo sample module."
    dependsOn(
        ":test:test",
        ":sample:compileKotlin",
    )
}

fun writeMavenMetadata(moduleRoot: java.io.File, artifactId: String, groupId: String) {
    val versions = moduleRoot.listFiles()
        ?.filter { it.isDirectory && it.resolve("$artifactId-${it.name}.jar").isFile }
        ?.map { it.name }
        ?.sorted()
        .orEmpty()
    require(versions.isNotEmpty()) { "No published jars under $moduleRoot" }
    val latest = versions.last()
    val timestamp = java.time.LocalDateTime.now()
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
    val versionsXml = versions.joinToString("\n") { "      <version>$it</version>" }
    moduleRoot.resolve("maven-metadata.xml").writeText(
        """
        |<?xml version="1.0" encoding="UTF-8"?>
        |<metadata>
        |  <groupId>$groupId</groupId>
        |  <artifactId>$artifactId</artifactId>
        |  <versioning>
        |    <latest>$latest</latest>
        |    <release>$latest</release>
        |    <versions>
        |$versionsXml
        |    </versions>
        |    <lastUpdated>$timestamp</lastUpdated>
        |  </versioning>
        |</metadata>
        """.trimMargin() + "\n",
    )
}
