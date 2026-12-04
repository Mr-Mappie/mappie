package tech.mappie.ir.resolving.classes

import org.jetbrains.kotlin.ir.expressions.IrFunctionReference
import org.jetbrains.kotlin.ir.expressions.IrPropertyReference
import tech.mappie.ir.util.referencedFunction
import tech.mappie.ir.util.dispatchReceiver
import tech.mappie.ir.util.getter
import tech.mappie.ir.util.property
import org.jetbrains.kotlin.backend.common.compilationException
import org.jetbrains.kotlin.ir.expressions.*
import org.jetbrains.kotlin.ir.types.classOrFail
import org.jetbrains.kotlin.ir.types.getClass
import org.jetbrains.kotlin.ir.types.typeWith
import org.jetbrains.kotlin.ir.util.*
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.Name.identifier
import tech.mappie.ir.MappieContext
import tech.mappie.ir.util.BaseVisitor
import tech.mappie.ir.InternalMappieDefinition
import tech.mappie.ir.resolving.classes.sources.*
import tech.mappie.ir.util.isMappieMapFunction
import tech.mappie.util.*

class ClassMappingStatementCollector
    : BaseVisitor<Pair<Name, ExplicitClassMappingSource>?, MappieContext>() {

    override fun visitCall(expression: IrCall, data: MappieContext) = when (expression.symbol.owner.name) {
        IDENTIFIER_FROM_PROPERTY, IDENTIFIER_FROM_PROPERTY_NOT_NULL -> {
            val target = expression.arguments[1]!!.accept(TargetNameCollector(), Unit)
            target to ExplicitPropertyMappingSource(
                expression.arguments[2]!!,
                null,
                expression.symbol.owner.name == IDENTIFIER_FROM_PROPERTY_NOT_NULL
            )
        }
        IDENTIFIER_FROM_VALUE -> {
            val target = expression.arguments[1]!!.accept(TargetNameCollector(), Unit)
            target to ValueMappingSource(expression.arguments[2]!!)
        }
        IDENTIFIER_FROM_EXPRESSION -> {
            val target = expression.arguments[1]!!.accept(TargetNameCollector(), Unit)
            target to ExpressionMappingSource(expression.arguments[2]!!)
        }
        IDENTIFIER_VIA -> {
            expression.dispatchReceiver!!.accept(data)!!.let { (name, source) ->
                name to (source as ExplicitPropertyMappingSource).copy(
                    transformation = expression.arguments[1]!!.accept(MapperReferenceCollector(), data)
                )
            }
        }
        IDENTIFIER_TRANSFORM -> {
            expression.dispatchReceiver!!.accept(data)!!.let { (name, source) ->
                name to (source as ExplicitPropertyMappingSource).copy(
                    transformation = expression.arguments[1]!!.let {
                        when (it) {
                            is IrFunctionExpression -> PropertyMappingTransformTransformation(it)
                            is IrRichFunctionReference, is IrFunctionReference -> PropertyMappingTransformTransformation(it)
                            is IrRichPropertyReference, is IrPropertyReference -> PropertyReferenceMappingTransformTransformation(it)
                            else -> compilationException("Unexpected expression type: ${expression.dumpKotlinLike()}", expression)
                        }
                    }
                )
            }
        }
        else -> {
            super.visitCall(expression, data)
        }
    }

    override fun visitTypeOperator(expression: IrTypeOperatorCall, data: MappieContext) =
        when (expression.operator.name) {
            "IMPLICIT_COERCION_TO_UNIT" -> expression.argument.accept(data)
            else -> super.visitTypeOperator(expression, data)
        }

    override fun visitReturn(expression: IrReturn, data: MappieContext): Pair<Name, ExplicitClassMappingSource>? =
        null
}

private class MapperReferenceCollector : BaseVisitor<PropertyMappingViaMapperTransformation, MappieContext>() {

    override fun visitGetObjectValue(expression: IrGetObjectValue, data: MappieContext): PropertyMappingViaMapperTransformation {
        val mapper = expression.symbol.owner

        val target = mapper.functions
            .first { it.isMappieMapFunction() }
            .returnType
            .classOrFail
            .typeWith(emptyList())

        return context(data) {
            PropertyMappingViaMapperTransformation(InternalMappieDefinition.of(mapper), expression, target)
        }
    }

    override fun visitCall(expression: IrCall, data: MappieContext): PropertyMappingViaMapperTransformation {
        val mapper = expression.type.classOrFail.owner

        val target = mapper.functions
            .first { it.isMappieMapFunction() }
            .returnType
            .classOrFail
            .typeWith(emptyList())

        return context(data) {
            PropertyMappingViaMapperTransformation(InternalMappieDefinition.of(mapper), expression, target)
        }
    }

    override fun visitConstructorCall(expression: IrConstructorCall, data: MappieContext): PropertyMappingViaMapperTransformation {
        val mapper = expression.type.getClass()!!
        val typeArguments = if (expression.typeArguments.isNotEmpty()) {
            listOf(expression.typeArguments.last()!!)
        } else {
            emptyList()
        }

        val target = mapper.functions
            .first { it.isMappieMapFunction() }
            .returnType
            .classOrFail
            .typeWith(typeArguments)

        return context(data) {
            PropertyMappingViaMapperTransformation(InternalMappieDefinition.of(mapper), expression, target)
        }
    }
}

private class TargetNameCollector : BaseVisitor<Name, Unit>() {

    override fun visitRichPropertyReference(expression: IrRichPropertyReference, data: Unit): Name {
        return expression.property.name
    }

    override fun visitPropertyReference(expression: IrPropertyReference, data: Unit): Name {
        return expression.property.name
    }

    override fun visitCall(expression: IrCall, data: Unit): Name {
        return when (expression.symbol.owner.name) {
            IDENTIFIER_TO -> {
                val value = expression.arguments[1]!!
                if (value.isConstantLike && value is IrConst) {
                    identifier(value.value as String)
                } else {
                    compilationException("Identifier must be a compile-time constant", expression)
                }
            }
            else -> {
                super.visitCall(expression, data)
            }
        }
    }
}