# kotlin-static

K2 compiler plugin that turns annotated class members into **real statics** via the
enclosing class’s companion object — with clean Kotlin call sites and Java interop.

```kotlin
class Parser {
    @StaticField
    val tag: String = "tag"

    @Static
    fun isDigit(text: String): Boolean {
        val digit = staticInit { "\\d+".toRegex() }
        return digit.containsMatchIn(text)
    }
}

Parser.isDigit("42")   // Kotlin
Parser.tag             // Java-visible field (@JvmField)
```

| | Kotlin | Java |
|---|--------|------|
| `@Static` function | `Foo.bar()` | `Foo.bar()` (`@JvmStatic`) |
| `@Static` property | `Foo.answer` | `Foo.Companion.getAnswer()` |
| `@StaticField` property | `Foo.magic` | `Foo.magic` (`@JvmField`) |
| `staticInit { }` | once in `<clinit>`, read thereafter | (implementation detail) |

Requires **Kotlin 2.4.0+** (K2). Artifact versions are `$kotlinVersion-$libVersion`
(e.g. `2.4.0-0.1.0`).

## Quick start (Gradle)

```kotlin
// settings.gradle.kts — if using a local build of this project:
pluginManagement {
    repositories {
        mavenCentral()
        maven { url = uri("/path/to/kotlin-static/build/repo") }
    }
}

// build.gradle.kts
plugins {
    kotlin("jvm") version "2.4.0"
    id("dev.kotlinstatic") version "2.4.0-0.1.0"
}
```

The Gradle plugin applies the compiler plugin and puts `dev.kotlinstatic:static-annotation`
on your classpath automatically.

Build this repo once so `build/repo` exists:

```bash
./gradlew publishAllPublicationsToLocalBuildRepository
```

> Publishing to Maven Central / Gradle Plugin Portal is not wired yet. Until then, consume
> from `build/repo` (or your own Maven repository that mirrors those artifacts).

## Learn more

- **[User guide](docs/guide.md)** — annotations, `staticInit`, JVM interop, rules & examples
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
```

GitHub Actions runs the same sequence on every push and PR.

## License

[Apache License 2.0](LICENSE)
