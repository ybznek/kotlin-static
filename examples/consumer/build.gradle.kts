plugins {
    kotlin("jvm") version "2.4.0"
    id("dev.kotlinstatic") version "2.4.0-0.1.0"
}

kotlin {
    jvmToolchain(21)
}

repositories {
    mavenCentral()
    maven { url = uri("../../build/repo") }
}
