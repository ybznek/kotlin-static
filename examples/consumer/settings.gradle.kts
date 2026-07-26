rootProject.name = "kotlin-static-consumer-example"

pluginManagement {
    repositories {
        mavenCentral()
        maven {
            // Published by the kotlin-static root build: `./gradlew ciPublish`
            url = uri("../../build/repo")
        }
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven {
            url = uri("../../build/repo")
        }
    }
}
