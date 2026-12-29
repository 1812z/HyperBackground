package com.ciallo.hyperbackground.hook.materials.compose

import android.graphics.Canvas
import android.view.View
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.materials.liquid.LiquidBackdrops
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.FindField
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * A native MIUIX LayerBackdrop's defaultRecordBlock paints its own backgroundColor
 * with drawRect() before drawContent(): not a stock BackgroundNode. Its sampled-only
 * underlay and child GraphicsLayer ownership remain native.
 */
internal object ComposeNativeBackdropPaint {
    private data class Abi(val draw: Method,val block: Method,val callback: Field,val backdrop: Field,
        val capture: Field,val supplier: Field,val getColor: Method,val packed: Field,val unit: Field,val boxFactory:Method?=null,
        val alternate:Method?=null,val alternateField:Field?=null,val alternateCaptures:List<Field> = emptyList())
    private data class Frame(val callback: Any,val alternate:Any?,val supplier: Any,val width: Float,val height: Float,val host: View,val node: Any,val color: Int,val layout: Any,val backdrop: Any)
    private fun dimensions(a: MiuixCardPaintAbi.Abi,scope: Any): Pair<Float,Float> {
        val size = a.size.getLong(a.params.get(a.canvasScope.get(scope)))
        return Float.fromBits((size ushr 32).toInt()) to Float.fromBits(size.toInt())
    }
    fun install(a: MiuixCardPaintAbi.Abi,root: ComposeRootFill,invalidate: Method?,domain: MaterialHookDomain,pkg: String?) {
        val loader = a.paint.declaringClass.classLoader ?: return
        val token = domain.generation
        VerifiedMethodCache.resolveNames("miuix-native-root-backdrop-v2",{domain.isCurrent(token)},
            { restore(loader,a,it) },{ discover(loader,a) }) { abi ->
            val module = HookRuntime.module()
            val frame = ThreadLocal<Frame?>()
            val activeSupplier = ThreadLocal<Any?>()
            var cleared = 0; var rejected = 0
            fun ready(view: View): Boolean {
                val p = DynamicCardBackgroundHook.palette.forContext(view.context)
                return domain.isCurrent(token) && p.enabledFor(pkg,ComponentKeys.MIUIX_COMPOSE) &&
                    (p.mode == CARD_BACKGROUND_LIQUID || p.mode == CARD_BACKGROUND_SOFT_GLASS) &&
                    PageWallpaperSources.source(view) != null
            }
            val unit = abi.unit.get(null)
            val transparent = runCatching {
                abi.boxFactory?.invoke(null,0L) ?: abi.packed.declaringClass.getDeclaredConstructor(Long::class.javaPrimitiveType)
                    .apply{isAccessible=true}.newInstance(0L)
            }.getOrNull()?.takeIf { abi.getColor.returnType.isInstance(it) && !Modifier.isAbstract(abi.getColor.modifiers) }
            // The actual compiled supplier is concrete. Scoped replacement leaves the native
            // graphics layer record block (including drawRect/drawContent) wholly intact.
            if (transparent != null) {
                domain.hook(module,abi.getColor).intercept { chain ->
                    val supplier = activeSupplier.get()
                    if (supplier == null || supplier !== chain.thisObject) return@intercept chain.proceed()
                    activeSupplier.remove() // consume exactly the backdrop's first fill query.
                    val original = chain.proceed()
                    val neutral = runCatching {
                        abi.packed.declaringClass.isInstance(original) &&
                            MiuixCardPaint.isNeutralOpaqueSrgb(abi.packed.getLong(original))
                    }.getOrDefault(false)
                    if (neutral && domain.isCurrent(token)) {
                        if (++cleared <= 6) HookRuntime.log("[HyperBackground] MIUIX native backdrop source color cleared #$cleared")
                        transparent
                    } else original
                }
            }
            domain.hook(module,abi.draw).intercept { chain ->
                val node = chain.thisObject ?: return@intercept chain.proceed()
                val scope = chain.getArg(0) ?: return@intercept chain.proceed()
                val previous = frame.get()
                frame.remove()
                val candidate = runCatching {
                    val layout = a.layout.invoke(null,node) ?: return@runCatching null
                    val host = a.host.get(layout) as? View ?: return@runCatching null
                    if (!host.isAttachedToWindow || !host.isHardwareAccelerated) return@runCatching null
                    val (w,h) = dimensions(a,scope)
                    if (!root.isLogicalPage(layout,host,w,h) && !root.coversRoot(a,node,layout,host,w,h)) {
                        if (w>=host.width*.85f && h>=host.height*.75f && ++rejected<=3)
                            HookRuntime.log("[HyperBackground] MIUIX native backdrop retained: root geometry ${w.toInt()}x${h.toInt()}/${host.width}x${host.height}")
                        return@runCatching null
                    }
                    val backdrop = abi.backdrop.get(node) ?: return@runCatching null
                    val callback = abi.callback.get(node) ?: return@runCatching null
                    val owner = abi.capture.get(callback)
                    // R8 default callback captures exactly its LayerBackdrop (or its node).
                    if (owner !== backdrop && owner !== node) {
                        if (++rejected<=3) HookRuntime.log("[HyperBackground] MIUIX native root backdrop retained: callback identity")
                        return@runCatching null
                    }
                    val alt=if(abi.alternateField!=null && abi.alternateCaptures.size==2) {
                        abi.alternateField.get(node)?.takeIf{candidate->
                            val captures=abi.alternateCaptures.map{it.get(candidate)}
                            captures.any{it===backdrop}&&captures.any{it===node}
                        }
                    }else null
                    val supplier = abi.supplier.get(backdrop) ?: return@runCatching null
                    val boxed = abi.getColor.invoke(supplier) ?: return@runCatching null
                    val color = abi.packed.getLong(boxed)
                    // Respect intrinsic alpha, gradients, and colored state surfaces.
                    if (!MiuixCardPaint.isNeutralOpaqueSrgb(color)) return@runCatching null
                    val available = ready(host)
                    if (invalidate != null && invalidate.parameterTypes[0].isInstance(node)) {
                        ComposePageInvalidation.watch(host,node,available,::ready) { target -> invalidate.invoke(null,target) }
                    }
                    if (!available) {
                        if (++rejected <= 3) HookRuntime.log("[HyperBackground] MIUIX native root backdrop retained: source not ready")
                        return@runCatching null
                    }
                    Frame(callback,alt,supplier,w,h,host,node,(color ushr 32).toInt(),layout,backdrop)
                }.getOrNull()
                if (candidate != null) frame.set(candidate)
                try { chain.proceed() } finally {
                    frame.remove()
                    if (previous != null) frame.set(previous)
                }
            }
            for(block in listOfNotNull(abi.block,abi.alternate)) domain.hook(module,block).intercept { chain ->
                val actual = frame.get() ?: return@intercept chain.proceed()
                val composite=block==abi.alternate
                val expected=if(composite)actual.alternate else actual.callback
                if (expected==null || expected !== chain.thisObject || (composite&&transparent==null))
                    return@intercept chain.proceed()
                val scope = chain.getArg(0) ?: return@intercept chain.proceed()
                if (!a.content.declaringClass.isInstance(scope)) return@intercept chain.proceed()
                val valid = runCatching {
                    val (w,h) = dimensions(a,scope)
                    kotlin.math.abs(w-actual.width)<1f && kotlin.math.abs(h-actual.height)<1f
                }.getOrDefault(false)
                if (!valid) return@intercept chain.proceed()
                // Paint the isolated wallpaper before the original native fill/content.
                val tab = ComposeMainPager.tagTabLayout(actual.backdrop,actual.host,actual.layout)
                val stationary=ComposeMainPager.stationaryRoot(actual.backdrop)
                val painted = runCatching {
                    val params = a.params.get(a.canvasScope.get(scope))
                    val wrapper = a.canvas.get(params)
                    if (!a.native.declaringClass.isInstance(wrapper) || !ready(actual.host)) return@runCatching false
                    val canvas = a.native.get(wrapper) as Canvas
                    ComposePageWallpapers.draw(actual.host,actual.node,canvas,actual.width,actual.height,actual.color,::ready,
                        { target -> root.coordinatesAttached(a,target) },
                        reveal={ target,host -> tab && ComposeMainPager.verifiedTabFill(root,host,a.layout.invoke(null,target)) },
                        role=if(stationary) "pager-root" else if(tab) "pager-tab-native" else "native-page") { node,host,w,h ->
                        ComposePageWallpapers.transform(a,root,node,host,w,h)
                    }
                }.getOrDefault(false)
                if (!painted) return@intercept chain.proceed()
                if (!tab) ComposeMainPager.attachRoot(actual.backdrop,actual.host,actual.layout,actual.node)
                // Exactly this default record callback is backgroundColor→drawRect→drawContent.
                // No extra underlay, transform, input or content operations may be omitted.
                frame.remove()
                if (transparent != null) {
                    val previous = activeSupplier.get()
                    activeSupplier.set(actual.supplier)
                    try { return@intercept chain.proceed() } finally {
                        if (previous == null) activeSupplier.remove() else activeSupplier.set(previous)
                    }
                }
                // Compatibility for versions whose boxed supplier is an abstract interface.
                // Only the independently verified default block can fall back to native content.
                try {
                    a.content.invoke(scope)
                    if (++cleared <= 4) HookRuntime.log("[HyperBackground] MIUIX native backdrop root fill cleared #$cleared")
                    unit
                } catch(e: java.lang.reflect.InvocationTargetException) {
                    throw e.targetException
                }
            }
            HookRuntime.log("[HyperBackground] MIUIX native root backdrop recording installed source=${transparent != null}")
            ComposeMainPager.install(a,abi.backdrop.type,domain)
        }
    }

    private fun restore(loader: ClassLoader,a: MiuixCardPaintAbi.Abi,names: List<String>): Abi? {
        if (names.size !in setOf(9,10,14)) return null
        fun m(i:Int) = DexMethod(names[i]).getMethodInstance(loader).apply{isAccessible=true}
        fun f(i:Int) = DexField(names[i]).getFieldInstance(loader).apply{isAccessible=true}
        val b = Abi(m(0),m(1),f(2),f(3),f(4),f(5),m(6),f(7),f(8),
            names.getOrNull(9)?.takeIf{it!="-"}?.let{m(9)},if(names.size==14)m(10)else null,
            if(names.size==14)f(11)else null,if(names.size==14)listOf(f(12),f(13))else emptyList())
        return b.takeIf {
            a.layout.parameterTypes[0].isAssignableFrom(b.draw.declaringClass) &&
                b.draw.parameterTypes.contentEquals(arrayOf(a.content.declaringClass)) && b.draw.returnType==Void.TYPE &&
                b.callback.declaringClass==b.draw.declaringClass && b.callback.type==b.block.declaringClass &&
                b.backdrop.declaringClass==b.draw.declaringClass && b.capture.declaringClass==b.block.declaringClass &&
                b.supplier.declaringClass==b.backdrop.type && b.getColor.declaringClass.isAssignableFrom(b.supplier.type) &&
                b.getColor.parameterCount==0 && b.packed.type==Long::class.javaPrimitiveType &&
                b.block.parameterCount==1 && b.block.parameterTypes[0].isAssignableFrom(a.content.declaringClass) &&
                b.block.returnType.isAssignableFrom(b.unit.type) && Modifier.isStatic(b.unit.modifiers) &&
                (b.boxFactory==null || Modifier.isStatic(b.boxFactory.modifiers)&&
                    b.boxFactory.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType))&&
                    b.boxFactory.returnType==b.packed.declaringClass) &&
                (b.alternate==null || b.alternateField!=null&&b.alternateCaptures.size==2&&
                    b.alternateField.declaringClass==b.draw.declaringClass&&
                    b.alternateField.type==b.alternate.declaringClass&&
                    b.alternate.parameterCount==1&&b.alternate.parameterTypes[0].isAssignableFrom(a.content.declaringClass)&&
                    b.alternateCaptures.all{it.declaringClass==b.alternate.declaringClass})
        }
    }

    private fun discover(loader: ClassLoader,a: MiuixCardPaintAbi.Abi): List<String>? {
        var stage = "native-load"
        try {
            System.loadLibrary("dexkit")
            return DexKitBridge.create(loader,false).use { bridge ->
                fun literal(s:String) = bridge.findMethod(FindMethod.create().matcher{usingStrings(s)})
                    .filter{ s in it.usingStrings }
                stage = "layer-backdrop"
                val backdrop = literal("Miuix: Skipping backdrop self-sampling. Place consumers outside the layerBackdrop capture.")
                    .singleOrNull()?.declaredClass ?: return null
                fun nodeOwner(name:String)=runCatching{
                    a.layout.parameterTypes[0].isAssignableFrom(Class.forName(name,false,loader))
                }.getOrDefault(false)
                val directNode=bridge.findMethod(FindMethod.create().matcher{
                    name("<init>");paramTypes(backdrop.name)
                }).mapNotNull{it.declaredClass}.distinctBy{it.name}.singleOrNull{nodeOwner(it.name)}
                // Older optimized Compose builds inline the node constructor into
                // its ModifierNodeElement.create. Prove the typed backdrop field,
                // a real draw reader, and a create writer returning the Node base.
                val node=directNode ?: bridge.findField(FindField.create().matcher{type(backdrop.name)})
                    .filter{f->nodeOwner(f.className)&&f.readers.any{m->
                        m.className==f.className&&m.returnTypeName=="void"&&m.paramTypeNames==listOf(a.content.declaringClass.name)
                    }&&f.writers.any{m->m.paramCount==0&&m.returnTypeName==a.pairs.first().create.returnType.name&&
                        m.usingFields.any{use->use.usingType.isRead()&&use.field.className==m.className&&use.field.typeName==backdrop.name}}}
                    .map{it.declaredClass}.distinctBy{it.name}.singleOrNull() ?: return null
                stage = "native-draw"
                val draw = node.methods.singleOrNull { it.returnTypeName=="void" &&
                    it.paramTypeNames==listOf(a.content.declaringClass.name) &&
                    it.usingFields.any{f-> f.field.typeName==backdrop.name && f.field.className==node.name}
                } ?: return null
                val backdropField = draw.usingFields.map{it.field}.distinctBy{it.descriptor}.single {
                    it.className==node.name && it.typeName==backdrop.name
                }
                val contentDescriptor = bridge.getMethodData(a.content)?.descriptor ?: return null
                stage = "default-record"
                val callbacks = draw.usingFields.map{it.field}.distinctBy{it.descriptor}.filter{it.className==node.name}
                    .mapNotNull { field ->
                        val owner = bridge.getClassData(field.typeName) ?: return@mapNotNull null
                        // The observed default record callback captures one reference; the
                        // underlay composite callback captures a separate content layer.
                        val capture = owner.fields.singleOrNull { f->
                            !Modifier.isStatic(f.modifiers) && (f.typeName=="java.lang.Object" ||
                                f.typeName==backdrop.name || f.typeName==node.name)
                        } ?: return@mapNotNull null
                        if (owner.fields.count { f->!Modifier.isStatic(f.modifiers) &&
                            f.typeName !in listOf("boolean","byte","short","int","long","float","double","char") } != 1)
                            return@mapNotNull null
                        val block = owner.methods.singleOrNull{
                            it.paramCount==1 && it.returnTypeName=="java.lang.Object" &&
                            it.usingFields.any{f->f.field.className==backdrop.name} &&
                            it.invokes.any{call->call.descriptor==contentDescriptor} &&
                            it.invokes.any{call->call.returnTypeName=="void" && call.paramTypeNames.count{p->p=="long"}>=3}
                        } ?: return@mapNotNull null
                        Triple(field,capture,block)
                    }
                val (callback,capture,block) = callbacks.singleOrNull() ?: return null
                val supplier = block.usingFields.map{it.field}.distinctBy{it.descriptor}
                    .singleOrNull{it.className==backdrop.name} ?: return null
                val getColor = block.invokes.singleOrNull{
                    it.className==supplier.typeName && it.paramCount==0 && it.returnTypeName=="java.lang.Object"
                } ?: return null
                stage = "color-and-unit"
                // Reuse the exact Color representation that CardColors.toString calls.
                val colorBox = bridge.getClassData(a.color.declaringClass)?.methods?.singleOrNull{
                    it.name=="toString" && "CardColors(color=" in it.usingStrings
                }?.invokes?.distinctBy{it.descriptor}?.singleOrNull{it.returnTypeName=="java.lang.String" && it.paramTypeNames==listOf("long")}
                    ?.className ?: return null
                val packed = block.usingFields.map{it.field}.distinctBy{it.descriptor}
                    .singleOrNull{it.className==colorBox && it.typeName=="long"} ?: return null
                val unit = literal("kotlin.Unit").singleOrNull{it.name=="toString"&&it.paramCount==0}?.declaredClass?.fields?.singleOrNull {
                    Modifier.isStatic(it.modifiers) && it.typeName==it.className
                } ?: return null
                val boxFactory=getColor.invokes.singleOrNull{m->
                    Modifier.isStatic(m.modifiers)&&m.returnTypeName==colorBox&&m.paramTypeNames==listOf("long")&&
                        m.usingFields.any{f->f.usingType.isWrite()&&f.field.descriptor==packed.descriptor}}
                // On the split recording ABI, an optional compositor records its
                // own background and then the preserved native content layer.
                // Both capture references must be the actual backdrop AND draw node.
                data class Composite(val field:org.luckypray.dexkit.result.FieldData,val body:org.luckypray.dexkit.result.MethodData,
                                     val captures:List<org.luckypray.dexkit.result.FieldData>)
                val composite=draw.usingFields.map{it.field}.distinctBy{it.descriptor}.filter{it.className==node.name&&it.descriptor!=callback.descriptor}
                    .mapNotNull{field->
                        val owner=bridge.getClassData(field.typeName) ?: return@mapNotNull null
                        val refs=owner.fields.filter{!Modifier.isStatic(it.modifiers)&&it.typeName in listOf("java.lang.Object",backdrop.name,node.name)}
                        if(refs.size!=2)return@mapNotNull null
                        val body=owner.methods.singleOrNull{m->m.paramCount==1&&m.returnTypeName=="java.lang.Object"&&
                            m.usingFields.any{it.field.descriptor==supplier.descriptor}&&m.usingFields.any{it.field.className==node.name&&it.usingType.isRead()}&&
                            m.invokes.any{it.descriptor==getColor.descriptor}&&m.invokes.any{it.returnTypeName=="void"&&it.paramTypeNames.count{p->p=="long"}>=3}}
                            ?:return@mapNotNull null
                        Composite(field,body,refs)
                    }.singleOrNull()
                val names = listOf(draw.descriptor,block.descriptor,callback.descriptor,backdropField.descriptor,
                    capture.descriptor,supplier.descriptor,getColor.descriptor,packed.descriptor,unit.descriptor,
                    boxFactory?.descriptor ?: "-") + (composite?.let{listOf(it.body.descriptor,it.field.descriptor)+it.captures.map{f->f.descriptor}} ?: emptyList())
                HookRuntime.log("[HyperBackground] MIUIX native backdrop default recording resolved split=${composite!=null} boxed=${boxFactory!=null}")
                names
            }
        } catch(e: Throwable) {
            HookRuntime.log("[HyperBackground] MIUIX native backdrop discovery failed stage=$stage type=${e.javaClass.simpleName}")
            return null
        } finally {
            HookRuntime.log("[HyperBackground] MIUIX native backdrop discovery reached $stage")
        }
    }
}
