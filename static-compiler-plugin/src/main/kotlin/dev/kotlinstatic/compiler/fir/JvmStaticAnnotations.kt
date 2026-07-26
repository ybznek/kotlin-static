package dev.kotlinstatic.compiler.fir

import org.jetbrains.kotlin.KtSourceElement
import org.jetbrains.kotlin.fir.declarations.FirProperty
import org.jetbrains.kotlin.fir.declarations.FirNamedFunction
import org.jetbrains.kotlin.fir.declarations.hasAnnotation
import org.jetbrains.kotlin.fir.declarations.toAnnotationClassId
import org.jetbrains.kotlin.fir.declarations.utils.isConst
import org.jetbrains.kotlin.fir.expressions.FirAnnotation
import org.jetbrains.kotlin.fir.expressions.builder.buildAnnotation
import org.jetbrains.kotlin.fir.expressions.builder.buildAnnotationArgumentMapping
import org.jetbrains.kotlin.fir.expressions.builder.buildLiteralExpression
import org.jetbrains.kotlin.fir.expressions.impl.FirEmptyAnnotationArgumentMapping
import org.jetbrains.kotlin.fir.symbols.impl.FirPropertySymbol
import org.jetbrains.kotlin.fir.toFirResolvedTypeRef
import org.jetbrains.kotlin.fir.types.constructClassLikeType
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.JvmStandardClassIds
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.types.ConstantValueKind

/**
 * Annotations that make companion members compile to real JVM static members
 * on the enclosing class (Java-callable `Foo.bar()` / `Foo.answer`).
 */
internal object JvmStaticAnnotations {
    val JVM_STATIC: ClassId = JvmStandardClassIds.Annotations.JvmStatic
    val JVM_FIELD: ClassId = JvmStandardClassIds.Annotations.JvmField
    val JVM_OVERLOADS: ClassId = JvmStandardClassIds.JVM_OVERLOADS_CLASS_ID
    val JVM_NAME: ClassId = JvmStandardClassIds.JVM_NAME_CLASS_ID

    private val JVM_NAME_PARAM: Name = Name.identifier("name")

    fun annotation(classId: ClassId, source: KtSourceElement? = null): FirAnnotation = buildAnnotation {
        this.source = source
        annotationTypeRef = classId.constructClassLikeType().toFirResolvedTypeRef()
        argumentMapping = FirEmptyAnnotationArgumentMapping
    }

    /** Mangling name so private trampolines don't clash with `@JvmStatic` bridges. */
    fun jvmName(name: String, source: KtSourceElement? = null): FirAnnotation = buildAnnotation {
        this.source = source
        annotationTypeRef = JVM_NAME.constructClassLikeType().toFirResolvedTypeRef()
        argumentMapping = buildAnnotationArgumentMapping {
            mapping[JVM_NAME_PARAM] = buildLiteralExpression(
                source = source,
                kind = ConstantValueKind.String,
                value = name,
                setType = true,
            )
        }
    }

    fun trampolineJvmName(callableName: Name): String =
        "static\$${callableName.asString()}"
}

internal fun FirNamedFunction.withJvmStaticInterop(): FirNamedFunction {
    val session = moduleData.session
    val extras = buildList {
        if (!hasAnnotation(JvmStaticAnnotations.JVM_STATIC, session)) {
            add(JvmStaticAnnotations.annotation(JvmStaticAnnotations.JVM_STATIC))
        }
        val hasDefaults = valueParameters.any { it.defaultValue != null || it.symbol.hasDefaultValue }
        if (hasDefaults && !hasAnnotation(JvmStaticAnnotations.JVM_OVERLOADS, session)) {
            add(JvmStaticAnnotations.annotation(JvmStaticAnnotations.JVM_OVERLOADS))
        }
    }
    if (extras.isEmpty()) return this
    replaceAnnotations(annotations + extras)
    return this
}

/**
 * `@Static` on a property only moves it to the companion.
 * `@StaticField` also adds `@JvmField` on the backing field for a real Java static field.
 */
internal fun FirProperty.withPropertyInterop(original: FirPropertySymbol): FirProperty {
    if (isConst) return this

    val session = moduleData.session
    val wantsJvmField = original.hasAnnotation(StaticPredicates.STATIC_FIELD_ANNOTATION_CLASS_ID, session)
    if (!wantsJvmField) return this

    val field = backingField ?: return this
    if (field.annotations.any { it.toAnnotationClassId(session) == JvmStaticAnnotations.JVM_FIELD }) {
        return this
    }
    field.replaceAnnotations(
        field.annotations + JvmStaticAnnotations.annotation(
            JvmStaticAnnotations.JVM_FIELD,
            source = source,
        ),
    )
    return this
}
