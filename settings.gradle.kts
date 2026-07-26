rootProject.name = "kotlin-static"

pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven {
            // Local publish target used by KEFS / sample consumers.
            url = uri("build/repo")
        }
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven {
            url = uri("build/repo")
        }
    }
}

include(":static-annotation")
include(":static-compiler-plugin")
include(":static-gradle-plugin")
include(":test")
include(":sample")
