# User guide

This guide shows how to use **kotlin-static** in a Kotlin/JVM project.

## 1. Apply the plugin

### Versioning

Artifacts are versioned as:

```text
<kotlinVersion>-<libVersion>   →  2.4.0-0.1.0
```

Use a kotlin-static build that matches your project’s Kotlin major/minor (here **2.4.0**).

### Gradle (Kotlin DSL)

```kotlin
// settings.gradle.kts
pluginManagement {
    repositories {
        mavenCentral()
        // Until published to Plugin Portal / Maven Central:
        maven { url = uri("/absolute/path/to/kotlin-static/build/repo") }
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven { url = uri("/absolute/path/to/kotlin-static/build/repo") }
    }
}
```

```kotlin
// build.gradle.kts
plugins {
    kotlin("jvm") version "2.4.0"
    id("dev.kotlinstatic") version "2.4.0-0.1.0"
}

kotlin {
    jvmToolchain(21)
}
```

Publish the plugin into `build/repo` from this repository:

```bash
git clone <this-repo> && cd kotlin-static
./gradlew ciPublish
```

A minimal standalone consumer lives in [`examples/consumer`](../examples/consumer)
(also compiled by CI after publish).

### What the plugin does for you

1. Adds `-Xplugin=…/static-compiler-plugin-….jar` to Kotlin compilations.
2. Adds `implementation("dev.kotlinstatic:static-annotation:…")` so `@Static` resolves.

You do **not** need a separate annotation dependency when using `id("dev.kotlinstatic")`.

---

## 2. `@Static` — companion members with class-qualified calls

Place `@Static` on **functions** or **properties** of a class (not on an `object`, and not
inside an existing companion — declare them on the outer class).

```kotlin
import dev.kotlinstatic.Static

class MathUtils {
    @Static
    fun clamp(value: Int, min: Int, max: Int): Int =
        value.coerceIn(min, max)

    @Static
    val piApprox: Double = 3.14159
}

fun use() {
    MathUtils.clamp(10, 0, 5)   // 5
    MathUtils.piApprox
}
```

### Existing companion

If the class already has a companion, members are **merged** into it:

```kotlin
class Counter {
    @Static
    fun next(): Int {
        value += 1
        return value
    }

    companion object {
        private var value = 0
        fun reset() { value = 0 }
    }
}

Counter.reset()
Counter.next()
```

### Defaults & overloads

`@Static` functions with default parameters also get `@JvmOverloads` where applicable, so
Java can call the overloads.

---

## 3. `@StaticField` — real Java static fields

`@Static` on a property moves it to the companion (Kotlin-friendly accessors).
`@StaticField` also adds `@JvmField` so Java sees a **field** on the outer class.

```kotlin
import dev.kotlinstatic.StaticField

class Config {
    @StaticField
    val appName: String = "demo"

    @StaticField
    var debug: Boolean = false
}
```

| Call site | Kotlin | Java |
|-----------|--------|------|
| Read | `Config.appName` | `Config.appName` |
| Write | `Config.debug = true` | `Config.debug = true` |

Compare with plain `@Static val answer` → Java uses `Config.Companion.getAnswer()`.

---

## 4. `staticInit { }` — static-locals inside methods

Use `staticInit` when a value should look like a **local**, but must be computed **once**
(class `<clinit>`) and reused on every call.

```kotlin
import dev.kotlinstatic.Static
import dev.kotlinstatic.StaticField

class Parser {
    @StaticField
    val tag: String = "tag"

    @Static
    fun isDigit(text: String): Boolean {
        val digit = staticInit {
            val raw = "\\d+"
            raw.toRegex()
        }
        return digit.containsMatchIn(text)
    }

    fun parse(input: String): Boolean {
        val regex = staticInit {
            "$tag\\s+(.*)".toRegex()
        }
        return regex.matches(input)
    }
}
```

Semantics:

- First class initialization runs the block (eager, in static initializer order).
- Later calls only read the cached field.
- Safe to use `@Static` / `@StaticField` / companion members inside the block.

### Forbidden in `staticInit`

```kotlin
fun bad(input: String): Boolean {
    val pattern = staticInit {
        // ERROR: must not capture parameters / outer locals
        input.toRegex()
    }
    return pattern.containsMatchIn(input)
}

class Host {
    val instanceName = "x"

    fun alsoBad(): Regex = staticInit {
        // ERROR: must not use instance state
        instanceName.toRegex()
    }
}
```

Allowed: locals declared **inside** the block.

```kotlin
fun ok(): Regex = staticInit {
    val raw = "\\w+"
    raw.toRegex()
}
```

---

## 5. Java interop cheat sheet

```java
// @Static fun greet(name: String)
Alone.greet("java");

// @Static var flag
Alone.Companion.setFlag(true);
boolean f = Alone.Companion.getFlag();

// @StaticField var count
Alone.count = 9;
```

Full coverage lives in
[`JavaStaticInteropTest.java`](../test/src/test/java/dev/kotlinstatic/test/JavaStaticInteropTest.java).

---

## 6. Rules of thumb

| Do | Don’t |
|----|--------|
| Put `@Static` / `@StaticField` on class members | Annotate `object` members or members declared inside `companion object` |
| Use `staticInit` for expensive one-time setup | Capture `this`, instance fields, or method parameters in `staticInit` |
| Prefer `@StaticField` when Java must see a field | Expect `@Static` properties to be Java fields |
| Match plugin version to your Kotlin version | Mix Kotlin 2.4 project with a 2.3.x plugin build |

---

## 7. How it works (short)

1. **FIR** — ensure companion; generate companion copies (`@JvmStatic` / `@JvmField`); inject
   private `staticInit` for resolution; run checkers.
2. **IR** — lift `staticInit` call sites to static fields initialized in `<clinit>`; move
   `@Static` bodies onto companion copies; leave private trampolines on the originals.

For IntelliJ resolution (no red symbols), see [IDE setup](ide.md).
