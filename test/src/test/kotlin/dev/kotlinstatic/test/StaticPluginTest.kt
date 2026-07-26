package dev.kotlinstatic.test

import dev.kotlinstatic.Static
import dev.kotlinstatic.StaticField
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Counter {
    @Static
    fun next(): Int {
        value += 1
        return value
    }

    @Static
    val answer: Int = 42

    @StaticField
    val magic: Int = 7

    companion object {
        private var value: Int = 0

        fun reset() {
            value = 0
        }

        fun current(): Int = value
    }
}

class Alone {
    @Static
    fun greet(name: String): String = "hi $name"

    @Static
    var flag: Boolean = false

    @StaticField
    var count: Int = 0
}

/**
 * `staticInit { }` inside a method is a static-local: evaluated once in `<clinit>`,
 * re-read on every call.
 */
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
        val regex: Regex = staticInit {
            "$tag\\s+(.*)".toRegex()
        }
        return regex.matches(input)
    }

    /** Exposes the cached Regex identity for tests. */
    @Static
    fun digitRegex(): Regex = staticInit {
        "\\d+".toRegex()
    }
}

class StaticPluginTest {
    @Test
    fun mergesIntoExistingCompanion() {
        Counter.reset()
        assertEquals(0, Counter.current())
        assertEquals(1, Counter.next())
        assertEquals(2, Counter.next())
        assertEquals(2, Counter.current())
        assertEquals(42, Counter.answer)
        assertEquals(7, Counter.magic)
    }

    @Test
    fun createsCompanionWhenMissing() {
        assertEquals("hi world", Alone.greet("world"))
        Alone.flag = true
        assertEquals(true, Alone.flag)
        Alone.count = 3
        assertEquals(3, Alone.count)
    }

    @Test
    fun staticInitIsEvaluatedOnceInCompanion() {
        assertTrue(Parser.isDigit("x9y"))
        assertFalse(Parser.isDigit("abc"))
        // Same instance across calls → companion field, not per-invocation lambda.
        assertTrue(Parser.digitRegex() === Parser.digitRegex())

        val parser = Parser()
        assertTrue(parser.parse("tag hello"))
        assertFalse(parser.parse("nope"))
        // Second call still works (cached regex).
        assertTrue(parser.parse("tag world"))
    }
}
