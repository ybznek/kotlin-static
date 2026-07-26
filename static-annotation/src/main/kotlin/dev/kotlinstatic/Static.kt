package dev.kotlinstatic

/**
 * Marks a class member as static. The K2 compiler plugin moves it into the
 * enclosing class's companion object (creating one if needed, or merging into
 * an existing companion).
 *
 * - On **functions**: also adds `@JvmStatic` (and `@JvmOverloads` when defaults
 *   are present) so Java sees `Foo.bar()`.
 * - On **properties**: moves the property into the companion. For a real Java
 *   static field, use [StaticField].
 *
 * Use `staticInit { }` **inside a method** for a value computed once in the class
 * static initializer and re-read from a private static field (static-local). The block
 * must not use instance state, and must not capture locals or parameters of the
 * enclosing function.
 *
 * ```
 * class Foo {
 *     @StaticField
 *     val tag: String = "x"
 *
 *     @Static
 *     fun parse(input: String): Boolean {
 *         val regex = staticInit {
 *             "$tag\\s+(.*)".toRegex()
 *         }
 *         return regex.matches(input)
 *     }
 * }
 * ```
 */
@Target(
    AnnotationTarget.FUNCTION,
    AnnotationTarget.PROPERTY,
)
@Retention(AnnotationRetention.BINARY)
annotation class Static

/**
 * Like [Static] for properties, but also adds `@JvmField` on the companion copy
 * so the enclosing class exposes a real Java static field (`Foo.answer`).
 */
@Target(AnnotationTarget.PROPERTY)
@Retention(AnnotationRetention.BINARY)
annotation class StaticField
