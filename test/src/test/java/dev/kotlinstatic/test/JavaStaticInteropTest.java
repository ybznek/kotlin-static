package dev.kotlinstatic.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Verifies JVM-static interop from `@Static` functions and `@StaticField` properties. */
class JavaStaticInteropTest {
    @Test
    void callsStaticMethodsAndFieldsFromJava() {
        Counter.Companion.reset();
        assertEquals(1, Counter.next());
        assertEquals(2, Counter.next());
        // `@Static` property → companion accessor only
        assertEquals(42, Counter.Companion.getAnswer());
        // `@StaticField` → real Java static field
        assertEquals(7, Counter.magic);

        assertEquals("hi java", Alone.greet("java"));
        // `@Static` var → companion accessors
        Alone.Companion.setFlag(true);
        assertTrue(Alone.Companion.getFlag());
        // `@StaticField` var → static field
        Alone.count = 9;
        assertEquals(9, Alone.count);

        assertTrue(Parser.isDigit("42"));
        assertEquals("tag", Parser.tag);
        assertTrue(new Parser().parse("tag hello"));
    }
}
