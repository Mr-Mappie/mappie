package tech.mappie.ir.resolving.classes.sources

import tech.mappie.ir.util.referencedFunction
import tech.mappie.ir.util.dispatchReceiver
import tech.mappie.ir.util.getter
import tech.mappie.ir.util.property
import org.jetbrains.kotlin.backend.common.compilationException
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrRichFunctionReference
import org.jetbrains.kotlin.ir.expressions.IrRichPropertyReference
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.addAnnotations
import org.jetbrains.kotlin.ir.types.makeNullable
import org.jetbrains.kotlin.ir.util.isNullable
import tech.mappie.ir.LocalConversionMethod
import tech.mappie.ir.MappieDefinition
import tech.mappie.ir.resolving.classes.targets.ClassMappingTarget

sealed interface TransformableClassMappingSource : ClassMappingSource {
    val source: IrType
    val transformation: PropertyMappingTransformation?

    fun type(original: IrType): IrType {
        val transformation = transformation ?: return original.type

        val shouldMakeNullable = when (transformation) {
            is PropertyMappingViaMapperTransformation ->
                original.isNullable() && !transformation.mapper.source.isNullable()

            is GeneratedViaMapperTransformation,
            is PropertyMappingViaLocalMethodTransformation ->
                original.isNullable()

            is PropertyMappingTransformTransformation,
            is PropertyReferenceMappingTransformTransformation ->
                false
        }

        return if (shouldMakeNullable) {
            transformation.type.makeNullable().addAnnotations(original.annotations)
        } else {
            transformation.type
        }
    }

    fun clone(transformation: PropertyMappingTransformation?) = when (this) {
        is ExplicitPropertyMappingSource -> copy(transformation = transformation)
        is FunctionMappingSource -> copy(transformation = transformation)
        is ImplicitPropertyMappingSource -> copy(transformation = transformation)
        is ParameterValueMappingSource -> copy(transformation = transformation)
    }
}

sealed interface PropertyMappingTransformation {
    val type: IrType
}

@ConsistentCopyVisibility
data class PropertyMappingTransformTransformation private constructor(
    val function: IrExpression,
    override val type: IrType,
) : PropertyMappingTransformation {
    constructor(functionReference: IrExpression) : this(functionReference, functionReference.referencedFunction.owner.returnType)
    constructor(functionExpression: IrFunctionExpression) : this(functionExpression, functionExpression.function.returnType)
}

data class PropertyReferenceMappingTransformTransformation(
    val property: IrExpression,
) : PropertyMappingTransformation {
    override val type = property.getter?.owner?.returnType
        ?: compilationException("Could not determine return type of getter", property)
}

data class PropertyMappingViaMapperTransformation(
    val mapper: MappieDefinition,
    val dispatchReceiver: IrExpression?,
    val target: IrType
) : PropertyMappingTransformation {
    override val type = target
}

data class GeneratedViaMapperTransformation(
    val source: ClassMappingSource,
    val target: ClassMappingTarget,
) : PropertyMappingTransformation {
    override val type = target.type
}

/**
 * Transformation that uses a local conversion method defined in the ObjectMappie class
 * or one of its implemented interfaces.
 */
data class PropertyMappingViaLocalMethodTransformation(
    val method: LocalConversionMethod,
    override val type: IrType
) : PropertyMappingTransformation
