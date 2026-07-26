# kotlin-static

K2 compiler plugin that turns annotated class members into **real statics** via the
enclosing class’s companion object — with clean Kotlin call sites and Java interop.

```kotlin
class Parser {
    @StaticField
    val tag: String = "tag"

    @Static
    fun isDigit(text: String): Boolean {
        val digit = cachedDigit()
        return digit.containsMatchIn(text)
    }

    @Static
    private fun cachedDigit(): Regex = static { "\\d+".toRegex() }
}

Parser.isDigit("42")   // Kotlin
Parser.tag             // Java-visible field (@JvmField)
```

| | Kotlin | Java |
|---|--------|------|
| `@Static` function | `Foo.bar()` | `Foo.bar()` (`@JvmStatic`) |
| `@Static` property | `Foo.answer` | `Foo.Companion.getAnswer()` |
| `@StaticField` property | `Foo.magic` | `Foo.magic` (`@JvmField`) |
| `static { }` | once in `<clinit>`, read thereafter | (implementation detail) |

Requires **Kotlin 2.4.0+** (K2). Artifact versions are `$kotlinVersion-$libVersion`
(e.g. `2.4.0-0.1.1`).

## Quick start (Gradle)

### Option A — GitHub Packages (published artifacts)

Artifacts are published to
[GitHub Packages](https://github.com/ybznek/kotlin-static/packages) (tag `v*` or
manual **Publish** workflow). GitHub requires auth even for public packages:

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven {
            url = uri("https://maven.pkg.github.com/ybznek/kotlin-static")
            credentials {
                username = providers.gradleProperty("gpr.user")
                    .orElse(providers.environmentVariable("GITHUB_ACTOR"))
                    .get()
                password = providers.gradleProperty("gpr.token")
                    .orElse(providers.environmentVariable("GITHUB_TOKEN"))
                    .get()
            }
        }
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven {
            url = uri("https://maven.pkg.github.com/ybznek/kotlin-static")
            credentials {
                username = providers.gradleProperty("gpr.user")
                    .orElse(providers.environmentVariable("GITHUB_ACTOR"))
                    .get()
                password = providers.gradleProperty("gpr.token")
                    .orElse(providers.environmentVariable("GITHUB_TOKEN"))
                    .get()
            }
        }
    }
}
```

```properties
# ~/.gradle/gradle.properties
gpr.user=YOUR_GITHUB_USERNAME
gpr.token=ghp_…   # classic PAT with read:packages
```

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.4.0"
    id("dev.kotlinstatic") version "2.4.0-0.1.1"
}
```

### Option B — build locally (no account)

```bash
git clone https://github.com/ybznek/kotlin-static.git
cd kotlin-static
./gradlew ciPublish
# or: ./gradlew publishToMavenLocal
```

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        mavenCentral()
        mavenLocal() // after publishToMavenLocal
        maven { url = uri("/path/to/kotlin-static/build/repo") }
    }
}
```

> **Maven Central / Plugin Portal:** not published yet (needs Sonatype + Gradle
> Plugin Portal credentials). GitHub Packages is the hosted registry today.

The Gradle plugin applies the compiler plugin and puts `dev.kotlinstatic:static-annotation`
on your classpath automatically.

## Learn more

- **[User guide](docs/guide.md)** — annotations, `static`, JVM interop, rules & examples
- **[IDE setup](docs/ide.md)** — IntelliJ / KEFS so `@Static` members are not red
- Sample: [`sample/.../Demo.kt`](sample/src/main/kotlin/dev/kotlinstatic/sample/Demo.kt)
- Consumer example (published plugin): [`examples/consumer`](examples/consumer)

## Modules

| Module | Role |
|--------|------|
| `static-annotation` | `@Static`, `@StaticField` |
| `static-compiler-plugin` | K2 FIR + IR plugin |
| `static-gradle-plugin` | `id("dev.kotlinstatic")` |
| `test` | Runtime + bytecode tests |
| `sample` | In-repo smoke / KEFS demo (project classpath) |
| `examples/consumer` | Standalone Gradle project using published `id("dev.kotlinstatic")` |

## Development

```bash
./gradlew ciPublish                              # write Maven artifacts to build/repo
./gradlew ciVerify                               # :test:test + :sample:compileKotlin
./gradlew -p examples/consumer compileKotlin     # real id("dev.kotlinstatic") consumer
./gradlew publishToMavenLocal                    # ~/.m2 for other projects
```

GitHub Actions runs `ciPublish` → `ciVerify` → consumer on every push/PR.
Tag `v*` (or run **Publish**) uploads jars to GitHub Packages.

## License

[Apache License 2.0](LICENSE)
