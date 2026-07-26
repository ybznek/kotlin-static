package dev.kotlinstatic.test

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Label
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

/**
 * IntelliJ "Show Kotlin Bytecode" syncs the caret via LINENUMBER entries.
 *
 * Contract the IR transformer must preserve after every change:
 * - `@JvmStatic` bridges / private trampolines → **no** LINENUMBERs
 * - companion (or instance) implementation bodies → **keep** LINENUMBERs
 * - `staticInit { }` expansion must not wipe line numbers from the enclosing method
 */
class ShowKotlinBytecodeLineNumberTest {

    @Test
    fun companionStaticLineNumbersPreferCompanionBody() {
        val outer = methodLineNumbers(Alone::class.java, "greet")
        val trampoline = methodLineNumbers(Alone::class.java, "static\$greet")
        val companion = methodLineNumbers(Class.forName("dev.kotlinstatic.test.Alone\$Companion"), "greet")

        assertFalse(outer.hasLineNumbers, "JvmStatic bridge must not own LINENUMBERs: $outer")
        assertFalse(trampoline.hasLineNumbers, "Trampoline must not own LINENUMBERs: $trampoline")
        assertTrue(companion.hasLineNumbers, "Companion body must keep LINENUMBERs: $companion")
    }

    @Test
    fun staticInitMethodsKeepLineNumbersOnImplementation() {
        val bridge = methodLineNumbers(Parser::class.java, "isDigit")
        val trampoline = methodLineNumbers(Parser::class.java, "static\$isDigit")
        val companion = methodLineNumbers(Class.forName("dev.kotlinstatic.test.Parser\$Companion"), "isDigit")
        val parse = methodLineNumbers(Parser::class.java, "parse")
        val digitRegexBridge = methodLineNumbers(Parser::class.java, "digitRegex")
        val digitRegexCompanion = methodLineNumbers(
            Class.forName("dev.kotlinstatic.test.Parser\$Companion"),
            "digitRegex",
        )

        assertFalse(bridge.hasLineNumbers, "JvmStatic bridge must not own LINENUMBERs: $bridge")
        assertFalse(trampoline.hasLineNumbers, "Trampoline must not own LINENUMBERs: $trampoline")
        assertTrue(companion.hasLineNumbers, "Companion @Static body must keep LINENUMBERs: $companion")
        assertTrue(parse.hasLineNumbers, "Instance method with staticInit must keep LINENUMBERs: $parse")
        assertFalse(digitRegexBridge.hasLineNumbers, "digitRegex bridge must not own LINENUMBERs: $digitRegexBridge")
        assertTrue(
            digitRegexCompanion.hasLineNumbers,
            "Companion digitRegex body must keep LINENUMBERs: $digitRegexCompanion",
        )
    }

    private fun methodLineNumbers(
        clazz: Class<*>,
        name: String,
        descriptor: String? = null,
    ): MethodLines {
        val bytes = clazz.getResourceAsStream("/${clazz.name.replace('.', '/')}.class")?.readBytes()
            ?: fail("Missing class bytes for ${clazz.name}")
        var found: MethodLines? = null
        ClassReader(bytes).accept(
            object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(
                    access: Int,
                    methodName: String,
                    methodDescriptor: String,
                    signature: String?,
                    exceptions: Array<out String>?,
                ): MethodVisitor? {
                    if (methodName != name) return null
                    if (descriptor != null && methodDescriptor != descriptor) return null
                    val lines = mutableListOf<Int>()
                    return object : MethodVisitor(Opcodes.ASM9) {
                        override fun visitLineNumber(line: Int, start: Label?) {
                            lines += line
                        }

                        override fun visitEnd() {
                            found = MethodLines(name, methodDescriptor, lines)
                        }
                    }
                }
            },
            ClassReader.SKIP_FRAMES,
        )
        return found ?: fail("Method $name${descriptor ?: ""} not found in ${clazz.name}")
    }

    private data class MethodLines(
        val name: String,
        val descriptor: String,
        val lines: List<Int>,
    ) {
        val hasLineNumbers: Boolean get() = lines.isNotEmpty()
        override fun toString(): String = "$name$descriptor lines=$lines"
    }
}
