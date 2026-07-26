package dev.kotlinstatic.sample

import dev.kotlinstatic.Static
import dev.kotlinstatic.StaticField

/**
 * Companion `@Static` / `@StaticField` + method-local `static { }` (once in `<clinit>`).
 */
class Factory {
    @Static
    fun create(name: String): Item = Item(name)

    @StaticField
    val tag: String = "item"

    @Static
    fun matches(input: String): Boolean {
        val pattern = pattern()
        return pattern.containsMatchIn(input)
    }

    @Static
    private fun pattern(): Regex = static {
        "$tag:\\s*(.*)".toRegex()
    }

    @Static
    val version: String = "1"

    @StaticField
    val buildNumber: Int = 1

    companion object {
        fun describe(): String = "Factory v$version#$buildNumber"
    }
}

data class Item(val name: String)

fun main() {

    val item = Factory.create("idea")
    println("${Factory.describe()}: ${item.name}")
    println("match=${Factory.matches("item: x")}")
}
