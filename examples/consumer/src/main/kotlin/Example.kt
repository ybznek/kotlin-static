import dev.kotlinstatic.Static
import dev.kotlinstatic.StaticField

class Greeter {
    @StaticField
    val prefix: String = "hello"

    @Static
    fun greet(name: String): String {
        val template = staticInit { "$prefix, %s!" }
        return template.format(name)
    }
}

fun main() {
    println(Greeter.greet("world"))
}
