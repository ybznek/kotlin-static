package dev.kotlinstatic.compiler.ir

import dev.kotlinstatic.compiler.fir.StaticPluginKey
import dev.kotlinstatic.compiler.fir.StaticPredicates
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.backend.common.ir.ValueRemapper
import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.ir.IrElement
import org.jetbrains.kotlin.ir.IrStatement
import org.jetbrains.kotlin.ir.UNDEFINED_OFFSET
import org.jetbrains.kotlin.ir.builders.irBlockBody
import org.jetbrains.kotlin.ir.builders.irCall
import org.jetbrains.kotlin.ir.builders.irGet
import org.jetbrains.kotlin.ir.builders.irGetField
import org.jetbrains.kotlin.ir.builders.irGetObject
import org.jetbrains.kotlin.ir.builders.irReturn
import org.jetbrains.kotlin.ir.builders.irSetField
import org.jetbrains.kotlin.ir.declarations.IrClass
import org.jetbrains.kotlin.ir.declarations.IrDeclaration
import org.jetbrains.kotlin.ir.declarations.IrDeclarationOrigin
import org.jetbrains.kotlin.ir.declarations.IrField
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.declarations.IrProperty
import org.jetbrains.kotlin.ir.declarations.IrSimpleFunction
import org.jetbrains.kotlin.ir.declarations.IrValueParameter
import org.jetbrains.kotlin.ir.expressions.IrBody
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrGetField
import org.jetbrains.kotlin.ir.expressions.IrReturn
import org.jetbrains.kotlin.ir.expressions.IrSetField
import org.jetbrains.kotlin.ir.expressions.impl.IrCallImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrGetObjectValueImpl
import org.jetbrains.kotlin.ir.symbols.IrFieldSymbol
import org.jetbrains.kotlin.ir.symbols.IrReturnTargetSymbol
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.IrValueSymbol
import org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI
import org.jetbrains.kotlin.ir.symbols.impl.IrAnonymousInitializerSymbolImpl
import org.jetbrains.kotlin.ir.symbols.impl.IrFieldSymbolImpl
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.util.companionObject
import org.jetbrains.kotlin.ir.util.defaultType
import org.jetbrains.kotlin.ir.util.functions
import org.jetbrains.kotlin.ir.util.hasAnnotation
import org.jetbrains.kotlin.ir.util.isStatic
import org.jetbrains.kotlin.ir.util.properties
import org.jetbrains.kotlin.ir.visitors.IrElementTransformerVoid
import org.jetbrains.kotlin.ir.visitors.IrVisitorVoid
import org.jetbrains.kotlin.ir.visitors.acceptChildrenVoid
import org.jetbrains.kotlin.ir.visitors.acceptVoid
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.jetbrains.kotlin.name.CallableId
import org.jetbrains.kotlin.name.ClassId
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds
import java.util.IdentityHashMap

/**
 * 1. Lifts each `staticInit { }` to a private static field on the outer class whose
 *    initializer runs in `<clinit>`; the call site becomes a field read (static-local).
 * 2. Moves `@Static` / `@StaticField` bodies onto companion copies (trampolines on originals).
 *
 * Declaration source offsets on trampolines / bridges are cleared so IDE
 * "Show Kotlin Bytecode" caret sync via LINENUMBER lands on the real implementation
 * (companion body or instance method), not on synthetic wrappers. Expression offsets
 * inside moved bodies are preserved.
 */
@OptIn(UnsafeDuringIrConstructionAPI::class)
class StaticIrTransformer(
    private val pluginContext: IrPluginContext,
) : IrElementTransformerVoid() {

    private val staticAnnotationId: ClassId = StaticPredicates.STATIC_ANNOTATION_CLASS_ID
    private val staticFieldAnnotationId: ClassId = StaticPredicates.STATIC_FIELD_ANNOTATION_CLASS_ID
    private val pluginOrigin = IrDeclarationOrigin.GeneratedByPlugin(StaticPluginKey)

    override fun visitClass(declaration: IrClass): IrStatement {
        declaration.transformChildrenVoid()

        val companion = declaration.companionObject() ?: return declaration

        val staticFunctions = declaration.functions.filter {
            it.hasAnnotation(staticAnnotationId) && it.name != StaticPredicates.STATIC_INIT_NAME
        }.toList()
        val staticProperties = declaration.properties.filter {
            it.hasAnnotation(staticAnnotationId) || it.hasAnnotation(staticFieldAnnotationId)
        }.toList()

        val functionPairs = staticFunctions.mapNotNull { original ->
            findGeneratedFunction(companion, original)?.let { original to it }
        }
        val propertyPairs = staticProperties.mapNotNull { original ->
            findGeneratedProperty(companion, original)?.let { original to it }
        }

        val callRemap = LinkedHashMap<IrSimpleFunctionSymbol, IrSimpleFunctionSymbol>()
        val fieldRemap = LinkedHashMap<IrFieldSymbol, IrFieldSymbol>()
        for ((original, generated) in functionPairs) {
            callRemap[original.symbol] = generated.symbol
        }
        for ((original, generated) in propertyPairs) {
            original.getter?.let { from ->
                generated.getter?.let { to -> callRemap[from.symbol] = to.symbol }
            }
            original.setter?.let { from ->
                generated.setter?.let { to -> callRemap[from.symbol] = to.symbol }
            }
            original.backingField?.let { from ->
                generated.backingField?.let { to -> fieldRemap[from.symbol] = to.symbol }
            }
        }

        // Move @Static / @StaticField bodies first so field initializers exist.
        for ((original, generated) in functionPairs) {
            clearSourceOffsets(original)
            moveFunctionBody(original, generated, callRemap, fieldRemap, companion)
            clearSourceOffsets(generated)
            original.body = trampolineFunctionBody(original, generated, companion)
            original.visibility = DescriptorVisibilities.PRIVATE
        }

        for ((original, generated) in propertyPairs) {
            clearPropertySourceOffsets(original)
            movePropertyBody(original, generated, callRemap, fieldRemap, companion)
            clearPropertySourceOffsets(generated)
            rewritePropertyAsTrampoline(original, generated, companion)
            original.visibility = DescriptorVisibilities.PRIVATE
        }

        // Ensure stub helpers have a callable body before lift (Analysis API / partial pipelines).
        ensureStaticInitHelperBodies(declaration)

        liftStaticInitCallsToStaticFields(declaration, companion, callRemap, fieldRemap, propertyPairs)
        removeStaticInitHelpers(declaration)

        return declaration
    }

    private fun ensureStaticInitHelperBodies(owner: IrClass) {
        val invoke = pluginContext.referenceFunctions(
            CallableId(StandardClassIds.FunctionN(0), Name.identifier("invoke")),
        ).single()
        for (function in owner.declarations.filterIsInstance<IrSimpleFunction>()) {
            if (!isPluginStaticInit(function) || function.body != null) continue
            val blockParam = function.regularParameters().singleOrNull() ?: continue
            function.body = DeclarationIrBuilder(pluginContext, function.symbol).irBlockBody {
                val call = irCall(invoke).apply {
                    arguments[invoke.owner.dispatchReceiverParameter!!.indexInParameters] = irGet(blockParam)
                }
                +irReturn(call)
            }
        }
    }

    /**
     * ```
     * fun parse(input: String): Boolean {
     *     val regex = staticInit { "$tag\\s+(.*)".toRegex() }
     *     return regex.matches(input)
     * }
     * ```
     * → private static field on the outer class; the block runs in a static initializer
     * (after `@StaticField` assignments in the same block). Call sites become a field
     * read — no per-call initialized check.
     *
     * `@JvmField` statics are normally emitted in `<clinit>` *after* IR static fields,
     * so we move `@StaticField` initializers into the same static anonymous initializer
     * that runs the `staticInit` blocks (fields first, then staticInits).
     */
    private fun liftStaticInitCallsToStaticFields(
        owner: IrClass,
        companion: IrClass,
        callRemap: Map<IrSimpleFunctionSymbol, IrSimpleFunctionSymbol>,
        fieldRemap: Map<IrFieldSymbol, IrFieldSymbol>,
        propertyPairs: List<Pair<IrProperty, IrProperty>>,
    ) {
        val calls = mutableListOf<IrCall>()
        val collector = object : IrVisitorVoid() {
            override fun visitElement(element: IrElement) {
                element.acceptChildrenVoid(this)
            }

            override fun visitCall(expression: IrCall) {
                if (isPluginStaticInit(expression.symbol.owner)) {
                    calls += expression
                }
                expression.acceptChildrenVoid(this)
            }
        }
        // Companion is nested under [owner]; one walk covers outer + companion bodies.
        owner.acceptVoid(collector)
        if (calls.isEmpty()) return

        val invoke = pluginContext.referenceFunctions(
            CallableId(StandardClassIds.FunctionN(0), Name.identifier("invoke")),
        ).single()

        val staticFieldInits = ArrayList<Pair<IrField, IrExpression>>()
        for ((original, generated) in propertyPairs) {
            if (!original.hasAnnotation(staticFieldAnnotationId)) continue
            val field = generated.backingField ?: continue
            val init = field.initializer ?: continue
            staticFieldInits += field to init.expression
            field.initializer = null
        }

        val replacements = IdentityHashMap<IrCall, IrExpression>()
        val staticInitInits = ArrayList<Pair<IrField, IrExpression>>()
        calls.forEachIndexed { index, call ->
            val callee = call.symbol.owner
            val blockParam = callee.regularParameters().singleOrNull() ?: return@forEachIndexed
            val blockArg = call.arguments[blockParam.indexInParameters] ?: return@forEachIndexed

            val valueField = createStaticInitField(owner, call.type, "staticInit\$$index")

            val compute = IrCallImpl(
                call.startOffset,
                call.endOffset,
                call.type,
                invoke,
                typeArgumentsCount = 0,
            ).apply {
                arguments[invoke.owner.dispatchReceiverParameter!!.indexInParameters] = blockArg
            }
            compute.remapStaticMemberReferences(callRemap, fieldRemap, companion)

            owner.declarations.add(valueField)
            staticInitInits += valueField to compute

            val builder = DeclarationIrBuilder(pluginContext, valueField.symbol)
            replacements[call] = builder.irGetField(null, valueField)
        }

        val anonSymbol = IrAnonymousInitializerSymbolImpl(owner.symbol)
        val anon = pluginContext.irFactory.createAnonymousInitializer(
            startOffset = UNDEFINED_OFFSET,
            endOffset = UNDEFINED_OFFSET,
            origin = pluginOrigin,
            symbol = anonSymbol,
            isStatic = true,
        )
        anon.parent = owner
        anon.body = DeclarationIrBuilder(pluginContext, anon.symbol).irBlockBody {
            for ((field, expr) in staticFieldInits) {
                +irSetField(fieldReceiver(field.symbol, companion), field, expr)
            }
            for ((field, expr) in staticInitInits) {
                +irSetField(null, field, expr)
            }
        }
        owner.declarations.add(anon)

        owner.transformChildren(
            object : IrElementTransformerVoid() {
                override fun visitCall(expression: IrCall): IrExpression {
                    expression.transformChildrenVoid()
                    return replacements[expression] ?: expression
                }
            },
            null,
        )
    }

    private fun createStaticInitField(
        owner: IrClass,
        type: IrType,
        name: String,
    ): IrField {
        val field = pluginContext.irFactory.createField(
            startOffset = UNDEFINED_OFFSET,
            endOffset = UNDEFINED_OFFSET,
            origin = pluginOrigin,
            name = Name.identifier(name),
            visibility = DescriptorVisibilities.PRIVATE,
            symbol = IrFieldSymbolImpl(),
            type = type,
            isFinal = true,
            isStatic = true,
        )
        field.parent = owner
        return field
    }

    private fun removeStaticInitHelpers(owner: IrClass) {
        val helpers = owner.declarations.filterIsInstance<IrSimpleFunction>().filter { isPluginStaticInit(it) }
        owner.declarations.removeAll(helpers.toSet())
    }

    private fun isPluginStaticInit(function: IrSimpleFunction): Boolean {
        if (function.name != StaticPredicates.STATIC_INIT_NAME) return false
        return isGeneratedByPlugin(function)
    }

    private fun findGeneratedFunction(companion: IrClass, original: IrSimpleFunction): IrSimpleFunction? {
        val originalRegular = original.regularParameters()
        return companion.functions.firstOrNull { candidate ->
            isGeneratedByPlugin(candidate) &&
                candidate.name == original.name &&
                candidate.regularParameters().size == originalRegular.size
        }
    }

    private fun findGeneratedProperty(companion: IrClass, original: IrProperty): IrProperty? {
        return companion.properties.firstOrNull { candidate ->
            isGeneratedByPlugin(candidate) && candidate.name == original.name
        }
    }

    private fun isGeneratedByPlugin(declaration: IrElement): Boolean {
        val origin = when (declaration) {
            is IrSimpleFunction -> declaration.origin
            is IrProperty -> declaration.origin
            is IrField -> declaration.origin
            else -> return false
        }
        val generated = origin as? IrDeclarationOrigin.GeneratedByPlugin ?: return false
        return generated.pluginKey == StaticPluginKey
    }

    private fun moveFunctionBody(
        original: IrSimpleFunction,
        generated: IrSimpleFunction,
        callRemap: Map<IrSimpleFunctionSymbol, IrSimpleFunctionSymbol>,
        fieldRemap: Map<IrFieldSymbol, IrFieldSymbol>,
        companion: IrClass,
    ) {
        val mapping = buildValueSymbolMapping(original, generated)
        moveDefaultValues(original, generated, mapping, callRemap, fieldRemap, companion)
        val body = original.body ?: return
        body.remapValueSymbols(mapping)
        body.remapStaticMemberReferences(callRemap, fieldRemap, companion)
        body.remapReturnTarget(original.symbol, generated.symbol)
        generated.body = body
        original.body = null
    }

    private fun moveDefaultValues(
        original: IrSimpleFunction,
        generated: IrSimpleFunction,
        mapping: Map<IrValueSymbol, IrValueSymbol>,
        callRemap: Map<IrSimpleFunctionSymbol, IrSimpleFunctionSymbol>,
        fieldRemap: Map<IrFieldSymbol, IrFieldSymbol>,
        companion: IrClass,
    ) {
        original.regularParameters().zip(generated.regularParameters()).forEach { (from, to) ->
            val default = from.defaultValue ?: return@forEach
            default.remapValueSymbols(mapping)
            default.remapStaticMemberReferences(callRemap, fieldRemap, companion)
            to.defaultValue = default
            from.defaultValue = null
        }
    }

    private fun IrBody.remapReturnTarget(from: IrReturnTargetSymbol, to: IrReturnTargetSymbol) {
        transform(
            object : IrElementTransformerVoid() {
                override fun visitReturn(expression: IrReturn): IrExpression {
                    expression.transformChildrenVoid()
                    if (expression.returnTargetSymbol == from) {
                        expression.returnTargetSymbol = to
                    }
                    return expression
                }
            },
            null,
        )
    }

    private fun buildValueSymbolMapping(
        original: IrSimpleFunction,
        generated: IrSimpleFunction,
    ): Map<IrValueSymbol, IrValueSymbol> {
        val mapping = mutableMapOf<IrValueSymbol, IrValueSymbol>()
        fun ofKind(function: IrSimpleFunction, kind: IrParameterKind) =
            function.parameters.filter { it.kind == kind }

        for (kind in listOf(
            IrParameterKind.ExtensionReceiver,
            IrParameterKind.Context,
            IrParameterKind.Regular,
            IrParameterKind.DispatchReceiver,
        )) {
            ofKind(original, kind).zip(ofKind(generated, kind)).forEach { (from, to) ->
                mapping[from.symbol] = to.symbol
            }
        }
        return mapping
    }

    private fun IrElement.remapValueSymbols(mapping: Map<IrValueSymbol, IrValueSymbol>) {
        if (mapping.isEmpty()) return
        transform(ValueRemapper(mapping), null)
    }

    private fun IrElement.remapStaticMemberReferences(
        callRemap: Map<IrSimpleFunctionSymbol, IrSimpleFunctionSymbol>,
        fieldRemap: Map<IrFieldSymbol, IrFieldSymbol>,
        companion: IrClass,
    ) {
        if (callRemap.isEmpty() && fieldRemap.isEmpty()) return
        transform(
            object : IrElementTransformerVoid() {
                override fun visitCall(expression: IrCall): IrExpression {
                    expression.transformChildrenVoid()
                    val newSymbol = callRemap[expression.symbol] ?: return expression
                    expression.symbol = newSymbol
                    newSymbol.owner.dispatchReceiverParameter?.let { dispatch ->
                        expression.arguments[dispatch.indexInParameters] = companionReceiver(companion)
                    }
                    return expression
                }

                override fun visitGetField(expression: IrGetField): IrExpression {
                    expression.transformChildrenVoid()
                    val newSymbol = fieldRemap[expression.symbol] ?: return expression
                    expression.symbol = newSymbol
                    expression.receiver = fieldReceiver(newSymbol, companion)
                    return expression
                }

                override fun visitSetField(expression: IrSetField): IrExpression {
                    expression.transformChildrenVoid()
                    val newSymbol = fieldRemap[expression.symbol] ?: return expression
                    expression.symbol = newSymbol
                    expression.receiver = fieldReceiver(newSymbol, companion)
                    return expression
                }
            },
            null,
        )
    }

    private fun companionReceiver(companion: IrClass): IrExpression =
        IrGetObjectValueImpl(
            UNDEFINED_OFFSET,
            UNDEFINED_OFFSET,
            companion.defaultType,
            companion.symbol,
        )

    private fun fieldReceiver(field: IrFieldSymbol, companion: IrClass): IrExpression? {
        val owner = field.owner
        return when {
            owner.isStatic -> null
            else -> companionReceiver(companion)
        }
    }

    private fun trampolineFunctionBody(
        original: IrSimpleFunction,
        generated: IrSimpleFunction,
        companion: IrClass,
    ): IrBody {
        val builder = DeclarationIrBuilder(pluginContext, original.symbol)
        val originalRegular = original.regularParameters()
        return builder.irBlockBody {
            val call = irCall(generated.symbol).apply {
                generated.dispatchReceiverParameter?.let {
                    arguments[it.indexInParameters] = irGetObject(companion.symbol)
                }
                originalRegular.zip(generated.regularParameters()).forEach { (from, to) ->
                    arguments[to.indexInParameters] = irGet(from)
                }
            }
            +irReturn(call)
        }
    }

    private fun movePropertyBody(
        original: IrProperty,
        generated: IrProperty,
        callRemap: Map<IrSimpleFunctionSymbol, IrSimpleFunctionSymbol>,
        fieldRemap: Map<IrFieldSymbol, IrFieldSymbol>,
        companion: IrClass,
    ) {
        val originalField = original.backingField
        val generatedField = generated.backingField
        if (originalField != null && generatedField != null) {
            val initializer = originalField.initializer
            if (initializer != null) {
                initializer.remapStaticMemberReferences(callRemap, fieldRemap, companion)
                generatedField.initializer = initializer
                originalField.initializer = null
            }
        }

        val originalGetter = original.getter
        val generatedGetter = generated.getter
        if (originalGetter != null && generatedGetter != null && !isSyntheticAccessor(originalGetter)) {
            moveFunctionBody(originalGetter, generatedGetter, callRemap, fieldRemap, companion)
        }

        val originalSetter = original.setter
        val generatedSetter = generated.setter
        if (originalSetter != null && generatedSetter != null && !isSyntheticAccessor(originalSetter)) {
            moveFunctionBody(originalSetter, generatedSetter, callRemap, fieldRemap, companion)
        }
    }

    private fun rewritePropertyAsTrampoline(
        original: IrProperty,
        generated: IrProperty,
        companion: IrClass,
    ) {
        val originalGetter = original.getter
        val generatedGetter = generated.getter
        if (originalGetter != null && generatedGetter != null) {
            originalGetter.body = getterTrampoline(originalGetter, generatedGetter, generated, companion)
        }

        val originalSetter = original.setter
        val generatedSetter = generated.setter
        if (originalSetter != null && generatedSetter != null) {
            originalSetter.body = setterTrampoline(originalSetter, generatedSetter, generated, companion)
        }
    }

    private fun getterTrampoline(
        originalGetter: IrSimpleFunction,
        generatedGetter: IrSimpleFunction,
        generatedProperty: IrProperty,
        companion: IrClass,
    ): IrBody {
        val builder = DeclarationIrBuilder(pluginContext, originalGetter.symbol)
        return builder.irBlockBody {
            val companionReceiver = irGetObject(companion.symbol)
            val value = generatedProperty.backingField?.let { field ->
                irGetField(if (field.isStatic) null else companionReceiver, field)
            } ?: irCall(generatedGetter.symbol).apply {
                generatedGetter.dispatchReceiverParameter?.let {
                    arguments[it.indexInParameters] = companionReceiver
                }
            }
            +irReturn(value)
        }
    }

    private fun setterTrampoline(
        originalSetter: IrSimpleFunction,
        generatedSetter: IrSimpleFunction,
        generatedProperty: IrProperty,
        companion: IrClass,
    ): IrBody {
        val builder = DeclarationIrBuilder(pluginContext, originalSetter.symbol)
        val valueParameter = originalSetter.regularParameters().single()
        return builder.irBlockBody {
            val companionReceiver = irGetObject(companion.symbol)
            val field = generatedProperty.backingField
            if (field != null) {
                +irSetField(if (field.isStatic) null else companionReceiver, field, irGet(valueParameter))
            } else {
                +irCall(generatedSetter.symbol).apply {
                    generatedSetter.dispatchReceiverParameter?.let {
                        arguments[it.indexInParameters] = companionReceiver
                    }
                    val target = generatedSetter.regularParameters().single()
                    arguments[target.indexInParameters] = irGet(valueParameter)
                }
            }
        }
    }

    private fun isSyntheticAccessor(function: IrSimpleFunction): Boolean {
        return function.origin == IrDeclarationOrigin.DEFAULT_PROPERTY_ACCESSOR || function.body == null
    }

    private fun clearPropertySourceOffsets(property: IrProperty) {
        clearSourceOffsets(property)
        property.getter?.let(::clearSourceOffsets)
        property.setter?.let(::clearSourceOffsets)
        property.backingField?.let(::clearSourceOffsets)
    }

    private fun clearSourceOffsets(declaration: IrDeclaration) {
        declaration.startOffset = UNDEFINED_OFFSET
        declaration.endOffset = UNDEFINED_OFFSET
    }

    private fun IrSimpleFunction.regularParameters(): List<IrValueParameter> =
        parameters.filter { it.kind == IrParameterKind.Regular }
}
