package com.ciallo.hyperbackground.hook.materials.compose

import android.graphics.Canvas
import android.view.ViewGroup
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Card-only fallback for shrunk MIUIX builds: identify the library's paint path, not a host screen. */
internal object MiuixCardPaintAbi {
    data class Node(val create: Method, val update: Method, val draw: Method)
    data class Abi(
        val lambda: Method, val color: Field, val paint: Method, val content: Method,
        val layout: Method, val host: Field, val canvasScope: Field, val params: Field,
        val canvas: Field, val size: Field, val native: Field, val coordinator: Field, val localToWindow: Method,
        val pairs: List<Node>, val coordinatorParent: Field? = null,
        val hostViewType: Class<*> = host.type,
        val body: Method? = null, val paintDelegate: Method? = null,
    ) {
        fun coordinatorFor(node: Any): Any? {
            val target = if (coordinatorParent == null) node else coordinatorParent.get(node) ?: return null
            return coordinator.get(target)
        }
    }
    fun restore(loader: ClassLoader, names: List<String>): Abi? {
        val routes = names.size in setOf(20,23)
        val extended = routes || names.size in setOf(18,21)
        if (!extended && names.size !in setOf(16,19)) return null
        fun m(i: Int) = DexMethod(names[i]).getMethodInstance(loader).apply { isAccessible = true }
        fun f(i: Int) = DexField(names[i]).getFieldInstance(loader).apply { isAccessible = true }
        val end = names.size - (if (routes) 4 else if (extended) 2 else 0)
        val n = (13 until end step 3).map { i -> Node(m(i), m(i+1), m(i+2)) }
        val parent = if (extended && names[end] != "direct") f(end) else null
        val host = f(5)
        val hostViewType = if (extended) Class.forName(names[end+1],false,loader) else host.type
        val body = if (routes) m(end+2) else null
        val delegate = if (routes && names[end+3] != "direct") m(end+3) else null
        val a = Abi(m(0),f(1),m(2),m(3),m(4),host,f(6),f(7),f(8),f(9),f(10),f(11),m(12),n,parent,hostViewType,body,delegate)
        val args = a.paint.parameterTypes
        return a.takeIf {
            !Modifier.isStatic(a.lambda.modifiers) && a.lambda.parameterCount == 2 &&
                a.color.type == Long::class.javaPrimitiveType && (args.size == 4 || args.size == 5 && args[4] == Int::class.javaPrimitiveType) &&
                args[0] == a.paint.returnType && args[1] == Long::class.javaPrimitiveType &&
                args[2] == Float::class.javaPrimitiveType && Modifier.isStatic(a.paint.modifiers) &&
                (a.body == null || Modifier.isStatic(a.body.modifiers) && a.body.returnType == Void.TYPE &&
                    a.body.parameterTypes.let { p -> p.size == 6 && p[0] == args[0] &&
                        p[1] == a.color.declaringClass && p[2] == Float::class.javaPrimitiveType &&
                        p[4] == args[3] && p[5] == Int::class.javaPrimitiveType }) &&
                (a.paintDelegate == null || Modifier.isStatic(a.paintDelegate.modifiers) &&
                    a.paintDelegate.returnType == args[0] &&
                    a.paintDelegate.parameterTypes.contentEquals(arrayOf(args[0],Long::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType,Float::class.javaPrimitiveType,Float::class.javaPrimitiveType,
                        Float::class.javaPrimitiveType,args[3],Int::class.javaPrimitiveType))) &&
                a.content.parameterCount == 0 && a.content.returnType == Void.TYPE &&
                Modifier.isStatic(a.layout.modifiers) && a.layout.parameterCount == 1 &&
                a.layout.returnType == a.host.declaringClass && ViewGroup::class.java.isAssignableFrom(a.hostViewType) &&
                a.host.type.isAssignableFrom(a.hostViewType) &&
                a.hostViewType.declaredMethods.any { method -> method.returnType == a.content.declaringClass && method.parameterCount == 0 } &&
                (a.coordinatorParent == null || a.coordinator.declaringClass.isAssignableFrom(a.coordinatorParent.type)) &&
                a.content.declaringClass == a.canvasScope.declaringClass &&
                a.canvasScope.type == a.params.declaringClass && a.params.type == a.canvas.declaringClass &&
                a.size.declaringClass == a.params.type && a.size.type == Long::class.javaPrimitiveType &&
                a.canvas.type.isAssignableFrom(a.native.declaringClass) && a.native.type == Canvas::class.java &&
                a.coordinator.type == a.localToWindow.declaringClass &&
                a.localToWindow.returnType == Long::class.javaPrimitiveType &&
                a.localToWindow.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType)) &&
                n.all { p -> p.create.declaringClass == p.update.declaringClass && p.create.parameterCount == 0 &&
                    p.update.parameterTypes.contentEquals(arrayOf(p.create.returnType)) && p.update.returnType == Void.TYPE &&
                    p.create.returnType.isAssignableFrom(p.draw.declaringClass) && a.layout.parameterTypes[0].isAssignableFrom(p.draw.declaringClass) &&
                    (a.coordinatorParent?.declaringClass ?: a.coordinator.declaringClass).isAssignableFrom(p.draw.declaringClass) &&
                    p.draw.parameterTypes.contentEquals(arrayOf(a.content.declaringClass)) && p.draw.returnType == Void.TYPE }
        }
    }

    fun discover(loader: ClassLoader): List<String>? {
        var stage = "dex"
        var completed = false
        try {
            System.loadLibrary("dexkit")
            return DexKitBridge.create(loader, false).use { b ->
            fun literal(s: String) = b.findMethod(FindMethod.create().matcher { usingStrings(s) })
                .filter { s in it.usingStrings }
            fun type(name: String) = Class.forName(name, false, loader)
            fun data(name: String) = b.getClassData(type(name))!!
            fun linked(from: String,to: String) = data(from).fields.single { it.typeName == to }
            stage = "card-colors"
            val colors = literal("CardColors(color=").singleOrNull { it.name == "toString" &&
                ", contentColor=" in it.usingStrings && it.returnTypeName == "java.lang.String" } ?: return null
            val colorClass = colors.className
            if (data(colorClass).fields.count { it.typeName == "long" && !Modifier.isStatic(it.modifiers) } != 2) return null
            stage = "card-body"
            val card = b.findMethod(FindMethod.create().matcher {
                returnType("void"); paramTypes(null, colorClass, "float", null, null, "int")
            }).singleOrNull { Modifier.isStatic(it.modifiers) && it.usingFields.any { u -> u.field.className == colorClass } }
                ?: return null
            val modifier = card.paramTypeNames[0]
            stage = "card-fill-lambda"
            // R8 can inline an unrelated restart-lambda constructor into BasicCard.
            // Such a path can contain java.lang.Object.<init>; it is not an APK owner.
            // Do not let its missing DEX declaration abort analysis of the actual Card lambda.
            val constructed = card.invokes.filter { it.isConstructor }.map { it.className }.toSet()
            val assigned = card.usingFields.filter { u -> !Modifier.isStatic(u.field.modifiers) &&
                u.field.typeName in setOf(colorClass,"java.lang.Object",modifier) }.map { it.field.className }.toSet()
            val contentColor = card.usingFields.map { it.field }.distinctBy { it.descriptor }
                .singleOrNull { it.className == colorClass && it.typeName == "long" }
            fun classify(methods: List<MethodData>) = methods.distinctBy { it.descriptor }
                .filter { !Modifier.isStatic(it.modifiers) && it.paramTypeNames.size == 2 }
                .mapNotNull { l ->
                    val reads = l.usingFields.map { it.field }.distinctBy { it.descriptor }
                        .filter { it.className == colorClass && it.typeName == "long" }
                    val fill = reads.singleOrNull() ?: contentColor?.let { usedForContent ->
                        reads.singleOrNull { it.descriptor != usedForContent.descriptor }
                    } ?: return@mapNotNull null
                    val paints = l.invokes.distinctBy { it.descriptor }.filter { p ->
                        Modifier.isStatic(p.modifiers) && p.returnTypeName == modifier &&
                        p.paramTypeNames.let { args -> args == listOf(modifier,"long","float",card.paramTypeNames[4]) ||
                            args == listOf(modifier,"long","float",card.paramTypeNames[4],"int") }
                    }
                    paints.singleOrNull()?.let { Triple(l,fill,it) }
                }
            fun declaredMethods(owners: Set<String>) = owners.flatMap { owner ->
                // Cache discovery is limited to this APK. Platform/framework methods are
                // deliberately excluded, including inlined Object constructor calls.
                runCatching { b.getClassData(type(owner))?.methods.orEmpty() }.getOrDefault(emptyList())
            }
            val constructorMethods = declaredMethods(constructed)
            val primary = classify(constructorMethods)
            val candidates = if (primary.isNotEmpty()) primary else {
                // Inlined constructors sometimes leave only captured field assignments.
                // Reverse the exact CardColors field read and require its owner to be
                // constructed or assigned by BasicCard, not an arbitrary application callback.
                val readers = data(colorClass).fields.filter { it.typeName == "long" }
                    .flatMap { it.readers }.filter { it.className in constructed || it.className in assigned }
                classify(constructorMethods + declaredMethods(assigned) + readers)
            }
            val (lambda,fill,paint) = candidates.singleOrNull() ?: run {
                HookRuntime.log("[HyperBackground] MIUIX card lambda candidates=${candidates.size} constructorOwners=${constructed.size} capturedOwners=${assigned.size}")
                return null
            }
            stage = "card-fill-factory"
            val factory = paint.invokes.distinctBy { it.descriptor }.singleOrNull { it.returnTypeName == modifier &&
                it.paramTypeNames == listOf(modifier,"long","float","float","float","float",card.paramTypeNames[4],"int") } ?: paint
            val delegates = factory.invokes.distinctBy { it.descriptor }.filter { it.returnTypeName == modifier &&
                it.paramTypeNames.firstOrNull() == modifier }
            // Standard Compose BackgroundElement and MIUIX smooth shape element; both must be verified.
            val plain = delegates.singleOrNull { it.paramTypeNames.size == 3 && it.paramTypeNames[1] == "long" } ?: return null
            val smooth = delegates.singleOrNull { it.paramTypeNames.size in 7..8 &&
                it.paramTypeNames.drop(2).take(5) == List(5) { "float" } &&
                (it.paramTypeNames.size == 7 || it.paramTypeNames.last() == "boolean") }
            // Older MIUIX emits drawWithCache for smooth corners. Never hook its generic cache node;
            // its verified stock BackgroundElement branch can still be adapted.
            if (smooth == null && paint.invokes.none { it.paramTypeNames == listOf("long","float","float","float","float",card.paramTypeNames[4],"int") }) return null
            val plainEl = plain.invokes.singleOrNull { it.name == "<init>" && it.paramTypeNames.firstOrNull() == "long" } ?: return null
            val smoothOwner = smooth?.let { method ->
                // R8 can inline constructors: prove color wrapper, 5 dimensions and one flag.
                val types = (method.invokes.filter { it.name == "<init>" }.map { it.className } +
                    method.usingFields.map { it.field.className }).distinct()
                types.singleOrNull { candidate -> runCatching {
                    val fields = data(candidate).fields.filter { !Modifier.isStatic(it.modifiers) }
                    fields.size == 7 && fields.count { it.typeName == "float" } == 5 &&
                        fields.count { it.typeName == "boolean" } == 1 &&
                        fields.count { it.typeName == method.paramTypeNames[1] } == 1
                }.getOrDefault(false) } ?: return null
            }
            stage = "draw-scope"
            val content = b.findMethod(FindMethod.create().matcher {
                returnType("void"); paramCount(0); usingStrings("Attempting to drawContent for a `null` node")
            }).singleOrNull { it.usingStrings.any { s -> s.startsWith("Attempting to drawContent for a `null` node") } } ?: return null
            val scope = content.className
            fun node(ownerName: String): List<String> {
                val e = data(ownerName)
                val create = e.methods.single { it.paramTypeNames.isEmpty() && it.returnTypeName !in listOf("void","int","boolean","java.lang.String") && !it.name.startsWith("<") }
                val update = e.methods.single { it.returnTypeName == "void" && it.paramTypeNames == listOf(create.returnTypeName) }
                val base = type(create.returnTypeName)
                val nodeOwner = (create.invokes.map { it.className } + create.usingFields.map { it.field.className })
                    .distinct().filter { it != base.name && base.isAssignableFrom(type(it)) }.single()
                val draw = data(nodeOwner).methods.single { it.returnTypeName == "void" && it.paramTypeNames == listOf(scope) &&
                    it.invokes.any { c -> c.descriptor == content.descriptor } }
                return listOf(create.descriptor,update.descriptor,draw.descriptor)
            }
            stage = "layout-owner"
            val layout = literal("Cannot obtain node coordinator. Is the Modifier.Node attached?").singleOrNull {
                it.paramTypeNames.size == 1 && Modifier.isStatic(it.modifiers)
            } ?: return null
            val fields = data(layout.returnTypeName).fields
            val direct = fields.filter { f ->
                runCatching { ViewGroup::class.java.isAssignableFrom(type(f.typeName)) &&
                    data(f.typeName).methods.any { it.returnTypeName == scope && it.paramTypeNames.isEmpty() } }.getOrDefault(false)
            }
            // Compose may retain Owner as an interface rather than its Android View.
            // Prove the concrete host from drawContent's call to its shared DrawScope;
            // then prove the Owner field through the exact LayoutNode->Owner accessor.
            val (owner,hostClass) = if (direct.size == 1) direct.single().let { it to it.typeName } else {
                if (direct.isNotEmpty()) return null
                val host = content.invokes.distinctBy { it.descriptor }.singleOrNull { c ->
                    c.returnTypeName == scope && c.paramTypeNames.isEmpty() &&
                        runCatching { ViewGroup::class.java.isAssignableFrom(type(c.className)) }.getOrDefault(false)
                } ?: return null
                val link = fields.singleOrNull { field ->
                    !Modifier.isStatic(field.modifiers) &&
                        runCatching { type(field.typeName).isInterface && type(field.typeName).isAssignableFrom(type(host.className)) }
                            .getOrDefault(false) &&
                        content.invokes.any { access -> Modifier.isStatic(access.modifiers) &&
                            access.paramTypeNames == listOf(layout.returnTypeName) && access.returnTypeName == field.typeName &&
                            access.usingFields.any { it.field.descriptor == field.descriptor } }
                } ?: return null
                link to host.className
            }
            stage = "coordinator-link"
            val layoutFields = layout.usingFields.map { it.field }.distinctBy { it.descriptor }
            val coordinatorLink = layoutFields.single { f ->
                layoutFields.any { other -> other.className == f.typeName && other.typeName == layout.returnTypeName }
            }
            val parent = if (direct.size == 1) null else {
                layoutFields.singleOrNull { f ->
                    f.descriptor != coordinatorLink.descriptor &&
                        !Modifier.isStatic(f.modifiers) && f.typeName == coordinatorLink.className &&
                        f.className == coordinatorLink.className &&
                        layoutFields.indexOf(f) < layoutFields.indexOf(coordinatorLink)
                } ?: return null
            }
            // localToWindow: localToRoot (attached guard), host matrix update and matrix map;
            // excludes localToScreen (extra screen offset) and inverse input transforms.
            stage = "window-transform"
            val coords = data(coordinatorLink.typeName)
            val localToWindow = coords.methods.single {
                it.returnTypeName == "long" && it.paramTypeNames == listOf("long") &&
                it.invokes.any { c -> c.className == coords.name && c.returnTypeName == "long" &&
                    c.paramTypeNames == listOf("long") &&
                    c.usingStrings.any { st -> st == "LayoutCoordinate operations are only valid when isAttached is true" } } &&
                it.invokes.any { c -> c.className == hostClass && c.returnTypeName == "void" && c.paramTypeNames.isEmpty() } &&
                it.invokes.any { c -> c.returnTypeName == "long" && c.paramTypeNames in listOf(listOf("long","float[]"),listOf("float[]","long")) } &&
                it.usingFields.any { u -> u.field.className == hostClass && u.field.typeName == "float[]" }
            }
            stage = "canvas-params"
            val dp = literal("DrawParams(density=").singleOrNull { it.name == "toString" &&
                listOf(", canvas=",", size=").all(it.usingStrings::contains) } ?: return null
            val dpClass = data(dp.className)
            val scopeLink = data(scope).fields.single { f -> runCatching {
                data(f.typeName).fields.count { it.typeName == dp.className } == 1 }.getOrDefault(false) }
            val size = dpClass.fields.single { it.typeName == "long" }
            val canvasFieldAndNative = dpClass.fields.mapNotNull { f ->
                val iface = runCatching { type(f.typeName) }.getOrNull() ?: return@mapNotNull null
                if (!iface.isInterface) return@mapNotNull null
                val native = b.findClass(org.luckypray.dexkit.query.FindClass.create().matcher {
                    interfaces { add(f.typeName) }; fields { add { type("android.graphics.Canvas") } }
                }).flatMap { ownerData -> ownerData.fields.filter { it.typeName == "android.graphics.Canvas" && !Modifier.isStatic(it.modifiers) } }.singleOrNull()
                native?.let { f to it }
            }.single()
            stage = "draw-node"
            val descriptors = listOf(lambda.descriptor,fill.descriptor,paint.descriptor,content.descriptor,layout.descriptor,
                owner.descriptor,scopeLink.descriptor,linked(scopeLink.typeName,dp.className).descriptor,
                canvasFieldAndNative.first.descriptor,size.descriptor,canvasFieldAndNative.second.descriptor,
                coordinatorLink.descriptor,localToWindow.descriptor) + node(plainEl.className) +
                smoothOwner?.let(::node).orEmpty() + listOf(parent?.descriptor ?: "direct",hostClass,
                    card.descriptor,if (factory.descriptor == paint.descriptor) "direct" else factory.descriptor)
            completed = true
            descriptors
            }
        } finally {
            if (!completed) HookRuntime.log("[HyperBackground] MIUIX card semantics unresolved: $stage")
        }
    }
}
