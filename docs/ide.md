# IntelliJ IDEA setup

Third-party K2 compiler plugins are **not** loaded by the IDE by default. Gradle may
compile fine while `Factory.create` / `staticInit` stay red in the editor.

## Recommended: KEFS

1. Install **Kotlin External FIR Support (KEFS)** in IntelliJ.
2. Enable **K2 mode** (Settings → Languages & Frameworks → Kotlin).
3. From this repo, publish IDE-matched artifacts:

```bash
./gradlew publishForIde
# uses static.ideKotlinVersion from gradle.properties
# override: -Pstatic.ideKotlinVersion='…' from "KEFS: Copy Kotlin IDE Version"
```

4. Ensure [`.idea/kotlin-plugins.xml`](../.idea/kotlin-plugins.xml) points at `build/repo`
   (already committed for this project).
5. **KEFS: Refresh Plugins**, then reopen
   [`Demo.kt`](../sample/src/main/kotlin/dev/kotlinstatic/sample/Demo.kt).

## Alternative: allow non-bundled plugins

Registry (`Help → Find Action → Registry…`):

```text
kotlin.k2.only.bundled.compiler.plugins.enabled = false
```

Then reimport Gradle. Behavior can be less stable than KEFS for plugin development.

## Show Kotlin Bytecode

After plugin IR changes, caret sync relies on `LINENUMBER` entries. Trampolines / bridges
must not own line numbers; real bodies must keep them. See tests in
`ShowKotlinBytecodeLineNumberTest`.

If the tool window reports backend unresolved references or `Function has no body`, refresh
KEFS plugins so the IDE picks up the latest `static-compiler-plugin` jar from `build/repo`.
