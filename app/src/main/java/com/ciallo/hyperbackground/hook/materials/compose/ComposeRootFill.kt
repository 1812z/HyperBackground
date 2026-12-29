package com.ciallo.hyperbackground.hook.materials.compose

import android.view.View
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.math.abs

/** Secondary root backgrounds can be produced independently of Scaffold. Only the
 * actual stock color BackgroundNode, not any canvas or composable, can qualify. */
internal class ComposeRootFill private constructor(
    val color: Field,
    val shape: Field,
    val brush: Field,
    val parent: Method,
    val root: Method,
    val attached: Method?,
) {
    fun coordinatesAttached(a: MiuixCardPaintAbi.Abi,node: Any): Boolean = runCatching {
        val target = a.coordinatorFor(node) ?: return@runCatching false
        attached?.invoke(target) == true
    }.getOrDefault(false)

    fun isDescendant(layout: Any,ancestor: Any): Boolean = runCatching {
        var cursor: Any? = layout
        repeat(64) {
            val current = cursor ?: return@runCatching false
            if(current===ancestor) return@runCatching true
            val next=parent.invoke(current)
            if(next===current) return@runCatching false
            cursor=next
        }
        false
    }.getOrDefault(false)
    fun neutralRect(node: Any, rectangle: Class<*>): Long? {
        val value = color.getLong(node)
        if (!MiuixCardPaint.isNeutralOpaqueSrgb(value) || brush.get(node) != null) return null
        val nativeShape = shape.get(node)
        return value.takeIf { rectangle.isInstance(nativeShape) && nativeShape.toString() == "RectangleShape" }
    }

    /** Page transitions translate/scale the full logical viewport before recording. The
     * fill color has no coordinate dependence, unlike bitmap sampling. An exact host-sized
     * attached layout on the verified Compose root is enough to recognize that page. */
    fun isLogicalPage(layout: Any,view: View,w: Float,h: Float): Boolean {
        if (!w.isFinite() || !h.isFinite() || view.width<=0 || view.height<=0) return false
        val tolerance = maxOf(2f,view.resources.displayMetrics.density*4f)
        if (abs(w-view.width)>tolerance || abs(h-view.height)>tolerance) return false
        val target = root.invoke(view) ?: return false
        var cursor: Any? = layout
        repeat(64) {
            val current = cursor ?: return false
            if (current===target) return true
            val next = parent.invoke(current)
            if (next===current) return false
            cursor=next
        }
        return false
    }

    fun coversRoot(a: MiuixCardPaintAbi.Abi,node: Any,layout: Any,view: View,w: Float,h: Float): Boolean {
        if (view.width <= 0 || view.height <= 0 || w < view.width*.94f || h < view.height*.82f) return false
        val expectedRoot = root.invoke(view) ?: return false
        var cursor: Any? = layout
        var reached = false
        repeat(64) {
            val current = cursor ?: return@repeat
            if (current === expectedRoot) { reached = true; cursor = null }
            else {
                val next = parent.invoke(current)
                if (next === current) return false
                cursor = next
            }
        }
        if (!reached) return false
        if (!coordinatesAttached(a,node)) return false
        val coordinator = a.coordinatorFor(node) ?: return false
        fun at(x: Float,y: Float) = a.localToWindow.invoke(coordinator,
            (x.toRawBits().toLong() shl 32) or (y.toRawBits().toLong() and 0xffffffffL)) as Long
        fun x(value: Long) = Float.fromBits((value ushr 32).toInt())
        fun y(value: Long) = Float.fromBits(value.toInt())
        val origin = at(0f,0f);val horiz = at(w,0f);val vert = at(0f,h)
        val position = IntArray(2).also(view::getLocationInWindow)
        val margin = view.resources.displayMetrics.density*4f
        // Positive translation only: no overlays, sheets, scaled/rotated or side panels.
        return x(origin).isFinite() && y(origin).isFinite() &&
            abs(x(horiz)-x(origin)-w) < 1f && abs(y(horiz)-y(origin)) < 1f &&
            abs(x(vert)-x(origin)) < 1f && abs(y(vert)-y(origin)-h) < 1f &&
            abs(x(origin)-position[0]) <= margin &&
            x(horiz) >= position[0]+view.width-margin &&
            y(origin) >= position[1]-margin &&
            y(origin) <= position[1]+view.height*.14f &&
            y(vert) >= position[1]+view.height-margin
    }

    companion object {
        fun discover(bridge: DexKitBridge,a: MiuixCardPaintAbi.Abi,plain: MethodData): List<String>? {
            val node = a.pairs.first().draw.declaringClass
            val element = a.pairs.first().create.declaringClass
            val update = bridge.getMethodData(a.pairs.first().update) ?: return null
            val ctor = plain.invokes.singleOrNull { it.isConstructor && it.className == element.name &&
                it.paramCount == 4 && it.paramTypeNames.firstOrNull() == "long" &&
                it.paramTypeNames[2] == plain.paramTypeNames[2] } ?: return null
            val fields = update.usingFields.map { it.field }.distinctBy { it.descriptor }.filter { it.className == node.name }
            val color = fields.singleOrNull { it.typeName == "long" } ?: return null
            val shape = fields.singleOrNull { it.typeName == ctor.paramTypeNames[2] } ?: return null
            val brush = fields.singleOrNull { it.typeName == ctor.paramTypeNames[1] } ?: return null
            val layout = a.layout.returnType
            val parent = bridge.getClassData(layout)?.methods?.singleOrNull {
                !Modifier.isStatic(it.modifiers) && it.paramCount == 0 && it.returnTypeName == layout.name &&
                    it.usingFields.any { use -> use.field.className == layout.name && use.field.typeName == layout.name } &&
                    it.usingFields.any { use -> use.field.className == layout.name && use.field.typeName == "boolean" }
            } ?: return null
            val root = bridge.getClassData(a.hostViewType)?.methods?.singleOrNull {
                !Modifier.isStatic(it.modifiers) && it.paramCount == 0 && it.returnTypeName == layout.name &&
                    it.usingFields.any { use -> use.field.className == a.hostViewType.name && use.field.typeName == layout.name }
            } ?: return null
            // localToWindow delegates to a guarded coordinate transform. The native
            // isAttached getter reads the same Node boolean and invokes the same node getter.
            val coordinate = a.coordinator.type
            val transform = bridge.getMethodData(a.localToWindow)
            val guard = transform?.invokes?.singleOrNull {
                it.className == coordinate.name && it.paramTypeNames == listOf("long") &&
                    it.usingStrings.any { st -> st == "LayoutCoordinate operations are only valid when isAttached is true" }
            }
            val attached = guard?.let { guarded ->
                val fields = guarded.usingFields.map { it.field }.filter { it.typeName=="boolean" }
                bridge.getClassData(coordinate)?.methods?.singleOrNull { m ->
                    m.returnTypeName=="boolean" && m.paramCount==0 && !Modifier.isStatic(m.modifiers) &&
                    m.usingFields.map { it.field }.distinctBy { it.descriptor }.let { used ->
                        used.size==1 && fields.any { it.descriptor==used.single().descriptor }
                    } &&
                    m.invokes.any { call -> call.className==coordinate.name &&
                        guarded.invokes.any { it.descriptor==call.descriptor } }
                }
            }
            return listOf(color.descriptor,shape.descriptor,brush.descriptor,parent.descriptor,root.descriptor,attached?.descriptor ?: "-")
        }

        fun restore(loader: ClassLoader,a: MiuixCardPaintAbi.Abi,shapeType: Class<*>,names: List<String>): ComposeRootFill? {
            if (names.size !in 5..6) return null
            fun field(i: Int) = DexField(names[i]).getFieldInstance(loader).apply { isAccessible = true }
            fun method(i: Int) = DexMethod(names[i]).getMethodInstance(loader).apply { isAccessible = true }
            val f = ComposeRootFill(field(0),field(1),field(2),method(3),method(4),names.getOrNull(5)?.takeIf { it != "-" }?.let { method(5) })
            val draw = a.pairs.first().draw.declaringClass
            val layout = a.layout.returnType
            return f.takeIf {
                listOf(f.color,f.shape,f.brush).all { fld -> fld.declaringClass == draw && !Modifier.isStatic(fld.modifiers) } &&
                    f.color.type == Long::class.javaPrimitiveType && f.shape.type == shapeType &&
                    !f.brush.type.isPrimitive && f.brush.type != f.shape.type &&
                    f.parent.declaringClass == layout && f.parent.returnType == layout && f.parent.parameterCount == 0 &&
                    f.root.declaringClass == a.hostViewType && f.root.returnType == layout && f.root.parameterCount == 0 &&
                    (f.attached == null || f.attached.declaringClass == a.coordinator.type &&
                        f.attached.returnType == Boolean::class.javaPrimitiveType && f.attached.parameterCount == 0)
            }
        }
    }
}
