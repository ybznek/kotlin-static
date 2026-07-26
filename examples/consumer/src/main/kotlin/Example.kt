import dev.kotlinstatic.Static
import dev.kotlinstatic.StaticField

class Greeter {
    @StaticField
    val prefix: String = "hello"

    @StaticField
    val punctuation: String = "!"

    @Static
    fun greet(name: String): String = format(name)

    /** Builds the format string once via `static { }` (class `<clinit>`). */
    @Static
    private fun format(name: String): String {
        val template = static { "$prefix, %s$punctuation" }
        return template.format(name)
    }
}

fun main() {
    println(Greeter.greet("world"))
}
