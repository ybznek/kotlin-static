package dev.kotlinstatic.compiler.checkers

import org.jetbrains.kotlin.diagnostics.KtDiagnosticFactoryToRendererMap
import org.jetbrains.kotlin.diagnostics.rendering.BaseDiagnosticRendererFactory

object StaticErrorMessages : BaseDiagnosticRendererFactory() {
    override val MAP by KtDiagnosticFactoryToRendererMap("Static") { map ->
        map.put(
            StaticErrors.STATIC_NOT_IN_CLASS,
            "'@Static' / '@StaticField' is only allowed on members of a class, interface, or enum class",
        )
        map.put(
            StaticErrors.STATIC_IN_COMPANION,
            "'@Static' / '@StaticField' is not allowed inside a companion object; declare the member on the outer class instead",
        )
        map.put(
            StaticErrors.STATIC_IN_OBJECT,
            "'@Static' / '@StaticField' is not allowed on members of object declarations",
        )
        map.put(
            StaticErrors.STATIC_NAME_CONFLICT,
            "'@Static' / '@StaticField' member conflicts with an existing companion object member of the same name",
        )
        map.put(
            StaticErrors.STATIC_INIT_NOT_IN_CLASS_MEMBER,
            "'staticInit' may only be used in members of a class that can host '@Static' (the block is lifted to the companion and runs once)",
        )
        map.put(
            StaticErrors.STATIC_INIT_CAPTURES_INSTANCE,
            "'staticInit' block must not use instance state of the enclosing class (no 'this', instance members, or instance receivers)",
        )
        map.put(
            StaticErrors.STATIC_INIT_CAPTURES_LOCAL,
            "'staticInit' block must not capture local variables or parameters of the enclosing function (the block runs once in <clinit>)",
        )
    }
}
