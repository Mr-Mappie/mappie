package tech.mappie.ir.util

import org.jetbrains.kotlin.backend.common.lower.DeclarationIrBuilder
import org.jetbrains.kotlin.descriptors.DescriptorVisibilities
import org.jetbrains.kotlin.ir.builders.IrBlockBodyBuilder
import org.jetbrains.kotlin.ir.builders.IrBuilderWithScope
import org.jetbrains.kotlin.ir.builders.IrGeneratorContextBase
import org.jetbrains.kotlin.ir.builders.IrGeneratorContextInterface
import org.jetbrains.kotlin.ir.builders.Scope
import org.jetbrains.kotlin.ir.builders.declarations.buildFun
import org.jetbrains.kotlin.ir.builders.irBlockBody
import org.jetbrains.kotlin.ir.builders.parent
import org.jetbrains.kotlin.ir.declarations.*
import org.jetbrains.kotlin.ir.expressions.IrFunctionExpression
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.IrFunctionReference
import org.jetbrains.kotlin.ir.expressions.IrPropertyReference
import org.jetbrains.kotlin.ir.expressions.IrRichFunctionReference
import org.jetbrains.kotlin.ir.expressions.IrRichPropertyReference
import org.jetbrains.kotlin.ir.expressions.IrStatementOrigin
import org.jetbrains.kotlin.ir.symbols.IrFunctionSymbol
import org.jetbrains.kotlin.ir.symbols.IrSimpleFunctionSymbol
import org.jetbrains.kotlin.ir.util.dump
import org.jetbrains.kotlin.ir.expressions.impl.IrFunctionExpressionImpl
import org.jetbrains.kotlin.ir.symbols.IrClassSymbol
import org.jetbrains.kotlin.ir.types.IrType
import org.jetbrains.kotlin.ir.types.defaultType
import org.jetbrains.kotlin.ir.types.getClass
import org.jetbrains.kotlin.ir.util.SYNTHETIC_OFFSET
import org.jetbrains.kotlin.ir.util.classId
import org.jetbrains.kotlin.ir.util.erasedUpperBound
import org.jetbrains.kotlin.ir.util.isFakeOverride
import org.jetbrains.kotlin.ir.util.isNullable
import org.jetbrains.kotlin.ir.util.parentClassOrNull
import org.jetbrains.kotlin.ir.util.parentDeclarationsWithSelf
import org.jetbrains.kotlin.ir.util.resolveFakeOverride
import org.jetbrains.kotlin.name.Name
import org.jetbrains.kotlin.name.StandardClassIds
import tech.mappie.util.*

fun IrClass.isSubclassOf(clazz: IrClassSymbol) =
    allSuperTypes().any { it.erasedUpperBound == clazz.defaultType.getClass()!! }

fun IrClass.allSuperTypes(): List<IrType> =
    superTypes + superTypes.flatMap { it.erasedUpperBound.allSuperTypes() }

/*
 * Any has no public properties, but on Wasm it has non-public ones, such as _hashCode, which classes read from
 * another module's klib inherit. Mapping them compiles, but fails to link.
 */
fun IrProperty.isInheritedFromAny(): Boolean =
    (if (isFakeOverride) resolveFakeOverride() else this)?.parentClassOrNull?.classId == StandardClassIds.Any

fun IrSimpleFunction.isMappieMapFunction() =
    name == IDENTIFIER_MAP && overriddenSymbols.isNotEmpty()

fun IrSimpleFunction.isMappieMapNullableFunction() =
    name == IDENTIFIER_MAP_NULLABLE
            && parameters.singleOrNull { it.kind == IrParameterKind.Regular }?.type?.isNullable() == true
            && returnType.isNullable()

fun IrGeneratorContextInterface.blockBody(scope: Scope, body: IrBlockBodyBuilder.() -> Unit) =
    IrBlockBodyBuilder(
        IrGeneratorContextBase(irBuiltIns),
        scope,
        scope.scopeOwnerSymbol.owner.startOffset,
        scope.scopeOwnerSymbol.owner.endOffset,
    ).blockBody(body)

fun IrBuilderWithScope.irLambda(
    returnType: IrType,
    lambdaType: IrType,
    block: IrBlockBodyBuilder.() -> Unit,
): IrFunctionExpression {
    val scope = this
    val lambda = context.irFactory.buildFun {
        startOffset = SYNTHETIC_OFFSET
        endOffset = SYNTHETIC_OFFSET
        name = Name.special("<anonymous>")
        this.returnType = returnType
        visibility = DescriptorVisibilities.LOCAL
        origin = IrDeclarationOrigin.LOCAL_FUNCTION_FOR_LAMBDA
    }.apply {
        val bodyBuilder = DeclarationIrBuilder(context, symbol, startOffset, endOffset)
        body = bodyBuilder.irBlockBody {
            block()
        }
        parent = scope.parent
    }
    return IrFunctionExpressionImpl(startOffset, endOffset, lambdaType, lambda, IrStatementOrigin.LAMBDA)
}

fun firstRealParent(declaration: IrDeclaration): IrDeclaration =
    if (declaration.isFakeOverride) firstRealParent(declaration.parentDeclarationsWithSelf.drop(1).first()) else declaration

/*
 * Kotlin 2.5 moves callable references to IrRich*Reference, but a compilation that has not lowered them yet
 * (a Gradle build, for one) still hands plugins the IrPropertyReference / IrFunctionReference of 2.4, so both are read.
 */

/** The property a property reference refers to. */
val IrExpression.property: IrProperty
    get() = when (this) {
        is IrRichPropertyReference -> reflectionTargetSymbol?.owner as? IrProperty
        is IrPropertyReference -> symbol.owner as? IrProperty
        else -> null
    } ?: error("Expression ${dump()} is not a reference to a property.")

val IrExpression.getter: IrSimpleFunctionSymbol?
    get() = property.getter?.symbol

/** The bound receiver of a property reference, if it has one. */
val IrExpression.dispatchReceiver: IrExpression?
    get() = when (this) {
        is IrRichPropertyReference -> boundValues.singleOrNull()
        is IrPropertyReference -> dispatchReceiver
        else -> error("Expression ${dump()} is not a reference to a property.")
    }

/** The function a function reference refers to. */
val IrExpression.referencedFunction: IrFunctionSymbol
    get() = when (this) {
        is IrRichFunctionReference -> reflectionTargetSymbol
        is IrFunctionReference -> symbol
        else -> null
    } ?: error("Expression ${dump()} is not a reference to a function.")
