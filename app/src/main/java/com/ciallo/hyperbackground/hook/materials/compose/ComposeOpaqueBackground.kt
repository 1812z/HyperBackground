package com.ciallo.hyperbackground.hook.materials.compose

import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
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
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * A Compose root remains visually opaque after the Android wallpaper is inserted.
 * Only the MIUIX Scaffold's verified Surface fill is a page backdrop. For card
 * descendants, only an explicitly rectangular, same neutral fill covering nearly
 * the whole card can be redundant, and only while our card actually paints.
 * Never modify theme colors, permissions, content, selection, or generic drawRect.
 */
internal object ComposeOpaqueBackground {
    private data class Abi(val factory: Method, val surface: Method, val surfaceColor: Field, val rectangle: Class<*>, val navigation: Method?, val invalidateDraw: Method?, val rootFill: ComposeRootFill?, val scaffold: Method? = null, val surfaceCtor: Constructor<*>? = null)
    private data class Frame(val color: Int, val w: Float, val h: Float)
    private val card = ThreadLocal<Frame?>()
    private fun dimensions(a: MiuixCardPaintAbi.Abi, scope: Any): Pair<Float,Float> {
        val size = a.size.getLong(a.params.get(a.canvasScope.get(scope)))
        return Float.fromBits((size ushr 32).toInt()) to Float.fromBits(size.toInt())
    }
    fun <T> withCard(color: Int, scope: Any, a: MiuixCardPaintAbi.Abi, draw: () -> T): T {
        val previous = card.get()
        val frame = runCatching { dimensions(a,scope).let { Frame(color,it.first,it.second) } }.getOrNull()
        card.set(frame)
        try { return draw() } finally { if (previous == null) card.remove() else card.set(previous) }
    }
    private data class Result(val abi: Abi?)
    fun install(a: MiuixCardPaintAbi.Abi, domain: MaterialHookDomain, pkg: String?) {
        val loader = a.paint.declaringClass.classLoader ?: return
        val token = domain.generation
        VerifiedMethodCache.resolveNames("miuix-opaque-surface-v7", { domain.isCurrent(token) },
            { names ->
                if (names == listOf("native-only")) Result(null) else restore(loader,a,names)?.let(::Result)
            }, { discover(loader,a) }) { result ->
            result.abi?.let { verified ->
                bind(a,verified,domain,pkg)
                verified.rootFill?.let { root ->
                    ComposePageWallpapers.installHostCommit(a,domain)
                    ComposeNativeBackdropPaint.install(a,root,verified.invalidateDraw,domain,pkg)
                }
            }
        }
    }
    private fun restore(loader: ClassLoader, a: MiuixCardPaintAbi.Abi,names: List<String>): Abi? {
        if (names.size !in setOf(6,8,12,14)) return null
        val scoped=names.size==8 || names.size==14
        val rootEnd=names.size-(if(scoped) 2 else 0)
        fun m(i: Int) = DexMethod(names[i]).getMethodInstance(loader).apply { isAccessible = true }
        val abi = Abi(m(0),m(1),DexField(names[2]).getFieldInstance(loader).apply { isAccessible = true },
            Class.forName(names[3],false,loader), names[4].takeIf { it != "-" }?.let { m(4) },
            names[5].takeIf { it != "-" }?.let { m(5) },
            if(rootEnd == 12) ComposeRootFill.restore(loader,a,m(0).parameterTypes[2],names.subList(6,12)) else null,
            if(scoped)m(rootEnd) else null,
            if(scoped)DexMethod(names[rootEnd+1]).getConstructorInstance(loader).apply{isAccessible=true} else null)
        return abi.takeIf {
            Modifier.isStatic(abi.factory.modifiers) && abi.factory.returnType == a.paint.returnType &&
                abi.factory.parameterCount == 3 && abi.factory.parameterTypes[0] == a.paint.returnType &&
                abi.factory.parameterTypes[1] == Long::class.javaPrimitiveType &&
                abi.factory.parameterTypes[2].isAssignableFrom(abi.rectangle) &&
                !Modifier.isStatic(abi.surface.modifiers) && abi.surface.parameterCount == 2 &&
                abi.surfaceColor.declaringClass == abi.surface.declaringClass &&
                abi.surfaceColor.type == Long::class.javaPrimitiveType &&
                ((abi.scaffold==null && abi.surfaceCtor==null) ||
                    (abi.scaffold!=null && abi.surfaceCtor!=null && Modifier.isStatic(abi.scaffold.modifiers) &&
                        abi.scaffold.returnType==Void.TYPE && abi.scaffold.parameterTypes.firstOrNull()==a.paint.returnType &&
                        abi.scaffold.parameterTypes.count{it==Long::class.javaPrimitiveType}==1 &&
                        abi.surfaceCtor.declaringClass==abi.surface.declaringClass)) &&
                (abi.navigation == null || Modifier.isStatic(abi.navigation.modifiers) && abi.navigation.returnType == Void.TYPE &&
                    abi.navigation.parameterTypes.contains(a.paint.returnType)) &&
                (abi.invalidateDraw == null || Modifier.isStatic(abi.invalidateDraw.modifiers) &&
                    abi.invalidateDraw.returnType == Void.TYPE && abi.invalidateDraw.parameterCount == 1 &&
                    abi.invalidateDraw.parameterTypes[0].isAssignableFrom(a.pairs.first().draw.declaringClass))
        }
    }
    private fun discover(loader: ClassLoader,a: MiuixCardPaintAbi.Abi): List<String>? {
        var phase = "native-load"
        var resolved = false
        try {
            // A card-cache hit does not initialize the DexKit native library in this process.
            // Each independent resolver must load it; otherwise the worker swallows the linkage error.
            System.loadLibrary("dexkit")
            return DexKitBridge.create(loader,false).use { bridge ->
                fun exactStrings(vararg values: String) = bridge.findMethod(FindMethod.create().matcher { usingStrings(*values) })
                    .filter { it.usingStrings.containsAll(values.toList()) }
                fun constructors(method: MethodData) = method.declaredClass?.methods.orEmpty().filter { it.isConstructor }
                fun lambdaBodies(method: MethodData): List<MethodData> {
                    // R8 can inline an entire synthetic closure constructor; its
                    // writes to the closure's capture fields are then stronger
                    // evidence than a conjectured constructor invocation.
                    val ctorOwners=method.invokes.filter { it.isConstructor }.mapNotNull { it.declaredClass }
                    val captures=method.usingFields.filter{it.usingType.isWrite() && !Modifier.isStatic(it.field.modifiers)}
                        .mapNotNull{it.field.declaredClass}
                    return (ctorOwners+captures).distinctBy{it.name}.flatMap{it.methods}.filter{
                        !Modifier.isStatic(it.modifiers) && it.returnTypeName=="java.lang.Object" && it.paramCount==2
                    }
                }
                fun hasRect(method: MethodData,shape: String) = method.usingFields.any {
                    it.field.typeName == shape && Modifier.isStatic(it.field.modifiers)
                }
                val element = a.pairs.first().create.declaringClass.name
                val mod = a.paint.returnType.name
                phase = "plain-factory"
                val paint = bridge.getMethodData(a.paint) ?: return null
                // Same verified element creation as the actual painting ABI: optional wrapper
                // and direct delegates rather than a global Composer/Canvas search.
                val directDelegates = paint.invokes.filter { it.returnTypeName == mod && it.paramTypeNames.firstOrNull() == mod }
                val plain = (directDelegates + directDelegates.flatMap { it.invokes }).distinctBy { it.descriptor }
                    .singleOrNull { it.paramCount == 3 && it.returnTypeName == mod &&
                        it.paramTypeNames.take(2) == listOf(mod,"long") &&
                        it.invokes.any { ctor -> ctor.isConstructor && ctor.className == element } } ?: return null
                phase = "rectangle"
                val rectangle = exactStrings("RectangleShape").singleOrNull {
                    it.name == "toString" && it.paramCount == 0 && it.returnTypeName == "java.lang.String"
                } ?: return null
                phase = "scaffold-slots"
                val slots = exactStrings("TopBar","BottomBar","Snackbar","FloatingToolbar","Fab","Popup","MainContent")
                    .singleOrNull { it.isStaticInitializer } ?: return null
                fun slotReader(m: MethodData) = m.usingFields.map { it.field }.distinctBy { it.descriptor }
                    .count { f -> f.className == slots.className && f.typeName == slots.className } >= 6
                phase = "surface-lambda"
                // The actual host's plain Surface reads its captured color and RectangleShape.
                // Require its construction by the root Scaffold that contributes all seven slots.
                val wrappers=plain.callers.filter{ Modifier.isStatic(it.modifiers) && it.returnTypeName==mod &&
                    it.paramCount==4 && it.paramTypeNames==listOf(mod,plain.paramTypeNames[2],"long","float") &&
                    hasRect(it,rectangle.className) && it.invokes.any{call->call.descriptor==plain.descriptor} }
                fun surfaceShape(m:MethodData)=!Modifier.isStatic(m.modifiers) && m.returnTypeName=="java.lang.Object" &&
                    m.paramCount==2 && m.usingFields.map{it.field}.distinctBy{it.descriptor}
                        .count{it.className==m.className && it.typeName=="long"}==1
                val directSurfaces=plain.callers.filter{surfaceShape(it)&&hasRect(it,rectangle.className)}
                val wrappedSurfaces=wrappers.flatMap{it.callers}.filter(::surfaceShape).distinctBy{it.descriptor}
                phase = "scaffold-proof"
                fun provenScaffold(scaffold:MethodData):Boolean =
                    Modifier.isStatic(scaffold.modifiers) && scaffold.returnTypeName=="void" &&
                        scaffold.paramTypeNames.firstOrNull()==mod && scaffold.paramTypeNames.count{it=="long"}==1 &&
                        lambdaBodies(scaffold).any{provider->lambdaBodies(provider).any{container->
                            container.invokes.any{layout->Modifier.isStatic(layout.modifiers)&&layout.returnTypeName=="void"&&
                                layout.paramCount>=10&&lambdaBodies(layout).any(::slotReader)}
                        }}
                data class SurfaceProof(val body:MethodData,val scaffold:MethodData?,val ctor:MethodData?)
                val direct=directSurfaces.singleOrNull{body->constructors(body).flatMap{it.callers}
                    .distinctBy{it.descriptor}.any(::provenScaffold)}
                val proof=if(direct!=null) SurfaceProof(direct,null,null) else wrappedSurfaces.flatMap{body->
                    constructors(body).flatMap{ctor->ctor.callers.filter{scaffold->
                        hasRect(scaffold,rectangle.className)&&provenScaffold(scaffold)&&
                            scaffold.usingFields.any{f->f.usingType.isWrite()&&f.field.className==body.className&&f.field.typeName=="long"}&&
                            scaffold.usingFields.any{f->f.usingType.isWrite()&&f.field.className==body.className&&f.field.typeName=="java.lang.Object"}
                    }.map{scaffold->SurfaceProof(body,scaffold,ctor)}}
                }.distinctBy{listOf(it.body.descriptor,it.scaffold?.descriptor,it.ctor?.descriptor)}.singleOrNull() ?: return null
                val outer=proof.body
                phase = "surface-color"
                val color = outer.usingFields.map { it.field }.distinctBy { it.descriptor }
                    .singleOrNull { it.className == outer.className && it.typeName == "long" } ?: return null
                phase = "nav-optional"
                // NavDisplay has a separate full-page fill. The exact pair of error strings
                // belongs to its back-stack layout and survives R8; no route or security code.
                val nav = exactStrings("Duplicate contentKey on the back stack: ").singleOrNull {
                    Modifier.isStatic(it.modifiers) && it.returnTypeName == "void" &&
                        it.paramTypeNames.contains(mod) &&
                        it.usingStrings.any { st -> st.startsWith("Distinct contentKeys collapse to the same saveable-state key") } &&
                        it.invokes.any { call -> call.descriptor == plain.descriptor } &&
                        hasRect(it,rectangle.className)
                }
                phase = "invalidate-draw"
                // Compose's own BackgroundElement.update calls invalidateDraw. Prove its
                // exact path: node→Coordinator(kind), recursively invalidates a retained layer.
                val coordinate = a.coordinator.type.name
                val drawNode = a.pairs.first().draw.declaringClass
                val invalidate = bridge.getMethodData(a.pairs.first().update)?.invokes?.singleOrNull { method ->
                    Modifier.isStatic(method.modifiers) && method.returnTypeName == "void" && method.paramCount == 1 &&
                    runCatching { Class.forName(method.paramTypeNames.single(),false,loader).isAssignableFrom(drawNode) }.getOrDefault(false) &&
                    method.invokes.any { it.returnTypeName == coordinate && it.paramTypeNames.lastOrNull() == "int" } &&
                    method.invokes.any { call -> call.className == coordinate && call.returnTypeName == "void" &&
                        call.paramCount == 0 && call.invokes.any { next -> next.descriptor == call.descriptor } }
                }
                val rootFill = runCatching { ComposeRootFill.discover(bridge,a,plain) }.getOrNull()
                resolved = true
                HookRuntime.log("[HyperBackground] MIUIX opaque semantic discovery scaffold=true nav=${nav != null} invalidate=${invalidate != null} root=${rootFill != null}")
                listOf(plain.descriptor,outer.descriptor,color.descriptor,rectangle.className,nav?.descriptor ?: "-",invalidate?.descriptor ?: "-") +
                    rootFill.orEmpty() + if(proof.scaffold!=null && proof.ctor!=null) listOf(proof.scaffold.descriptor,proof.ctor.descriptor) else emptyList()
            }
        } catch (e: Throwable) {
            // Log exception type only, never host content, text or state.
            HookRuntime.log("[HyperBackground] MIUIX opaque semantic error stage=$phase type=${e.javaClass.simpleName}")
            return null
        } finally {
            if (!resolved) HookRuntime.log("[HyperBackground] MIUIX opaque semantic unresolved stage=$phase")
        }
    }

    private data class Tag(val color: Long,val page: Boolean,val inferredRoot: Boolean = false,val mainTab: Boolean = false,val navigationBoundary: Boolean = false)
    private data class K(val ref: WeakReference<Any>,val hash: Int) {
        constructor(value: Any):this(WeakReference(value),System.identityHashCode(value))
        override fun hashCode() = hash
        override fun equals(other: Any?): Boolean = this === other || other is K && ref.get() != null && ref.get() === other.ref.get()
    }
    private fun bind(a: MiuixCardPaintAbi.Abi, b: Abi, domain: MaterialHookDomain, pkg: String?) {
        val generation = domain.generation
        val module = HookRuntime.module()
        val plain = a.pairs.first()
        val elementType = plain.create.declaringClass
        val elements = HashMap<K,Tag>()
        val nodes = WeakHashMap<Any,Tag>()
        val pageColor = ThreadLocal<Long?>()
        val navPending = ThreadLocal<Boolean>()
        val cardDepth = ThreadLocal<Int>()
        val inFactory = ThreadLocal<Boolean>()
        val combineFields = WeakHashMap<Class<*>,List<Field>>()
        var pageTagged = 0; var pageDrawn = 0; var pageRejected = 0; var childDrawn = 0; var rootDrawn = 0
        fun findElement(root: Any?,stop: Any?,depth: Int): Any? {
            if (root == null || root === stop || depth > 12) return null
            if (root.javaClass == elementType) return root
            val fields = combineFields.getOrPut(root.javaClass) { root.javaClass.declaredFields
                .filter { it.type == a.paint.returnType && !Modifier.isStatic(it.modifiers) }
                .takeIf { it.size == 2 }.orEmpty().onEach { it.isAccessible = true } }
            return fields.mapNotNull { findElement(it.get(root),stop,depth+1) }.singleOrNull()
        }
        val scopedSurfaces=WeakHashMap<Any,Unit>()
        val scaffoldDepth=ThreadLocal<Int>()
        if(b.scaffold!=null && b.surfaceCtor!=null) {
            domain.hook(module,b.scaffold).intercept{chain->
                val before=scaffoldDepth.get() ?: 0
                scaffoldDepth.set(before+1)
                try{chain.proceed()}finally{if(before==0)scaffoldDepth.remove() else scaffoldDepth.set(before)}
            }
            domain.hook(module,b.surfaceCtor).intercept{chain->
                val result=chain.proceed()
                if((scaffoldDepth.get() ?: 0)>0)chain.thisObject?.let{scopedSurfaces[it]=Unit}
                result
            }
        }
        val shapeCaptures=b.surface.declaringClass.declaredFields.filter{!Modifier.isStatic(it.modifiers)&&
            it.type.isAssignableFrom(b.rectangle)}.onEach{it.isAccessible=true}
        domain.hook(module,b.surface).intercept { chain ->
            val instance=chain.thisObject
            if(b.scaffold!=null && (instance==null || !scopedSurfaces.containsKey(instance) ||
                !runCatching{shapeCaptures.count{f->val shape=f.get(instance);b.rectangle.isInstance(shape)&&shape.toString()=="RectangleShape"}==1}.getOrDefault(false)))return@intercept chain.proceed()
            val previous = pageColor.get()
            pageColor.set(runCatching { b.surfaceColor.getLong(instance) }.getOrNull())
            try { chain.proceed() } finally { if (previous == null) pageColor.remove() else pageColor.set(previous) }
        }
        b.navigation?.let { owner ->
            domain.hook(module,owner).intercept { chain ->
                val previous = navPending.get()
                navPending.set(true)
                val navBefore=ComposeMainPager.enterNavigation()
                try { chain.proceed() } finally {
                    if (previous == null) navPending.remove() else navPending.set(previous)
                    ComposeMainPager.leaveNavigation(navBefore)
                }
            }
        }
        domain.hook(module,a.lambda).intercept { chain ->
            val previous = cardDepth.get() ?: 0
            cardDepth.set(previous+1)
            try { chain.proceed() } finally { if (previous==0) cardDepth.remove() else cardDepth.set(previous) }
        }
        domain.hook(module,a.paint).intercept { chain ->
            val previous = inFactory.get()
            inFactory.set(true)
            try { chain.proceed() } finally { if (previous == null) inFactory.remove() else inFactory.set(previous) }
        }
        domain.hook(module,b.factory).intercept { chain ->
            val packed = chain.getArg(1) as? Long
            val page = packed != null && (pageColor.get() == packed || navPending.get() == true)
            val boundary=navPending.get()==true || ComposeMainPager.inNestedNavigation()
            val interior = (cardDepth.get() ?: 0) > 0 && inFactory.get() != true
            val result = chain.proceed()
            if (packed != null && (page || interior) && b.rectangle.isInstance(chain.getArg(2)) &&
                chain.getArg(2)?.toString() == "RectangleShape" &&
                MiuixCardPaint.isNeutralOpaqueSrgb(packed)) {
                if (page) { pageColor.remove(); navPending.remove() }
                runCatching { findElement(result,chain.getArg(0),0)?.let {
                    if (elements.size >= 256) elements.keys.removeAll { k -> k.ref.get() == null }
                    elements[K(it)] = Tag(packed,page,mainTab=page && !boundary && ComposeMainPager.inTabPage(),navigationBoundary=boundary)
                    if (page && ++pageTagged <= 3) HookRuntime.log("[HyperBackground] MIUIX opaque page tag #$pageTagged")
                } }
            }
            result
        }
        domain.hook(module,plain.create).intercept { chain ->
            val node = chain.proceed()
            if (node != null) elements[K(chain.thisObject!!)]?.let { nodes[node] = it }
            node
        }
        domain.hook(module,plain.update).intercept { chain ->
            chain.getArg(0)?.let { n ->
                val tag = elements[K(chain.thisObject!!)]
                val oldTag=nodes[n]
                val wasPage = oldTag?.page == true
                if (tag == null) nodes.remove(n) else nodes[n] = if (tag.page && !tag.navigationBoundary && oldTag?.mainTab==true && oldTag.color==tag.color) {
                    // Same retained stock node and same color. Its current root ancestry is still rechecked on draw.
                    tag.copy(mainTab=true)
                } else tag
                if (wasPage && tag?.page != true) { ComposePageInvalidation.forget(n); ComposePageWallpapers.forget(n) }
            }
            chain.proceed()
        }
        domain.hook(module,plain.draw).intercept { chain ->
            val node = chain.thisObject ?: return@intercept chain.proceed()
            var tag = nodes[node]
            val scope = chain.getArg(0) ?: return@intercept chain.proceed()
            // Untagged fills may only be recovered by the independent viewport proof.
            if (tag == null && (b.rootFill == null || card.get() != null)) return@intercept chain.proceed()
            var reason = "host"
            val clear = runCatching {
                // Reject non-color/rounded/brush nodes before any layout reflection.
                val inferredColor = if (tag == null || tag?.inferredRoot == true)
                    b.rootFill?.neutralRect(node,b.rectangle) ?: return@runCatching false else null
                val rawLayout = a.layout.invoke(null,node) ?: return@runCatching false
                val view = a.host.get(rawLayout) as? View ?: return@runCatching false
                reason = "attachment"
                if (!view.isAttachedToWindow || !view.isHardwareAccelerated) return@runCatching false
                reason = "dimensions"
                val (w,h) = dimensions(a,scope)
                if (!w.isFinite() || !h.isFinite() || w < 1 || h < 1) return@runCatching false
                reason = "canvas"
                val params = a.params.get(a.canvasScope.get(scope))
                val wrapper = a.canvas.get(params)
                if (!a.native.declaringClass.isInstance(wrapper)) return@runCatching false
                val canvas = a.native.get(wrapper) as Canvas
                if (!canvas.isHardwareAccelerated)
                    return@runCatching false
                fun hasWallpaper(host: View): Boolean {
                    val p = DynamicCardBackgroundHook.palette.forContext(host.context)
                    return domain.isCurrent(generation) && p.enabledFor(pkg,ComponentKeys.MIUIX_COMPOSE) &&
                        (p.mode == CARD_BACKGROUND_LIQUID || p.mode == CARD_BACKGROUND_SOFT_GLASS) &&
                        PageWallpaperSources.source(host) != null
                }
                reason = "source"
                val ready = hasWallpaper(view)
                if (tag == null || tag?.inferredRoot == true) {
                    reason = "root-proof"
                    val verified = b.rootFill ?: return@runCatching false
                    val color = inferredColor ?: return@runCatching false
                    if (!verified.coversRoot(a,node,rawLayout,view,w,h) &&
                        !ComposeMainPager.verifiedTabFill(verified,view,rawLayout)) {
                        if (tag?.inferredRoot == true) { nodes.remove(node); ComposePageInvalidation.forget(node); ComposePageWallpapers.forget(node); tag = null }
                        return@runCatching false
                    }
                    tag = Tag(color,true,true).also { nodes[node] = it }
                }
                val current = tag ?: return@runCatching false
                if (current.page) {
                    reason = "geometry ${w.toInt()}x${h.toInt()}/${view.width}x${view.height}"
                    if (view.width <= 0 || view.height <= 0 || w < view.width*.80f || h < view.height*.60f)
                        return@runCatching false
                    reason = "backdrop-not-ready"
                    // Register even when the first draw precedes the wallpaper. The Compose
                    // page can keep its original recording forever until invalidateDraw().
                    b.invalidateDraw?.let { method ->
                        ComposePageInvalidation.watch(view,node,ready,{ host -> hasWallpaper(host) }) { target ->
                            if (nodes[target]?.page == true) method.invoke(null,target)
                        }
                    }
                    reason = "wallpaper-replacement"
                    if (!ready) return@runCatching false
                    ComposePageWallpapers.draw(view,node,canvas,w,h,(current.color ushr 32).toInt(),::hasWallpaper,
                        { target -> b.rootFill?.coordinatesAttached(a,target)==true },
                        reveal={ target,host ->
                            val live=nodes[target]
                            val layout=a.layout.invoke(null,target)
                            live?.page==true && !live.navigationBoundary && layout!=null &&
                                (if(live.mainTab) ComposeMainPager.underRoot(b.rootFill,host,layout)
                                else live.inferredRoot && ComposeMainPager.verifiedTabFill(b.rootFill,host,layout))
                        },role=if(current.inferredRoot) "stock-inferred" else if(current.mainTab) "stock-tab" else if(current.navigationBoundary) "stock-navigation" else "stock-page") { target,host,width,height ->
                        ComposePageWallpapers.transform(a,b.rootFill,target,host,width,height)
                    }
                } else {
                    if (!ready) return@runCatching false
                    val parent = card.get() ?: return@runCatching false
                    val color = (current.color ushr 32).toInt()
                    // Not a button, accent, selected state, badge, or arbitrary inner Surface:
                    // exact same original neutral fill, and nearly full card content bounds.
                    color == parent.color && w >= parent.w*.78f && h >= parent.h*.60f &&
                        w <= parent.w+1f && h <= parent.h+1f
                }
            }.onFailure { reason = "failure:${it.javaClass.simpleName}" }.getOrDefault(false)
            if (!clear) {
                if (tag?.page == true && ++pageRejected <= 3) HookRuntime.log("[HyperBackground] MIUIX opaque page retained #$pageRejected reason=$reason")
                chain.proceed()
            } else {
                if (tag?.inferredRoot == true && ++rootDrawn <= 4) HookRuntime.log("[HyperBackground] MIUIX verified viewport fill cleared #$rootDrawn")
                if (tag?.page == true && ++pageDrawn <= 3) HookRuntime.log("[HyperBackground] MIUIX opaque page cleared #$pageDrawn")
                if (tag?.page != true && ++childDrawn <= 3) HookRuntime.log("[HyperBackground] MIUIX opaque card inner fill cleared #$childDrawn")
                try { a.content.invoke(scope) } catch(e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
                null
            }
        }
        HookRuntime.log("[HyperBackground] MIUIX scoped opaque Surface cleanup installed")
    }
}
