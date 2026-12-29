package com.ciallo.hyperbackground.hook.materials.compose

import android.view.View
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomain
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.wrap.DexMethod
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** The primary MIUIX pager and a pushed navigation entry are different visual owners.
 * A verified tab child can reveal its stationary pager/root wallpaper; independent
 * navigation stacks must continue to paint an opaque wallpaper for isolation. */
internal object ComposeMainPager {
    private data class Deferred(val container:Method,val ctor:Constructor<*>,val callback:Method)
    private data class Abi(val host: Method,val modifier: Method,val child: Method,val deferred:List<Deferred>)
    private val navDepth=ThreadLocal<Int>()
    private val childDepth=ThreadLocal<Int?>()
    private val pagerPending=ThreadLocal<Boolean?>()
    private val rootBackdrops=WeakHashMap<Any,Unit>()
    private val tabBackdrops=WeakHashMap<Any,Unit>()
    private data class PagerRoot(val layout:WeakReference<Any>,val node:WeakReference<Any>)
    private val roots=WeakHashMap<View,PagerRoot>()
    private val tabLayouts=WeakHashMap<Any,WeakReference<View>>()
    private var resolved=false
    private var rootReports=0; private var tabReports=0

    fun enterNavigation(): Int {
        val before=navDepth.get() ?: 0
        navDepth.set(before+1)
        return before
    }
    fun leaveNavigation(before:Int) { if(before==0)navDepth.remove() else navDepth.set(before) }
    fun inTabPage():Boolean = resolved && childDepth.get()?.let { it==(navDepth.get() ?: 0) }==true
    fun inNestedNavigation():Boolean = childDepth.get()?.let { (navDepth.get() ?: 0)>it }==true
    fun attachRoot(backdrop:Any,host:View,layout:Any,node:Any) {
        if(rootBackdrops.containsKey(backdrop) && ComposePageWallpapers.hasActiveLayer(host,node)) {
            val old=roots[host]?.layout?.get()
            roots[host]=PagerRoot(WeakReference(layout),WeakReference(node))
            if(old!==layout && ++rootReports<=3) HookRuntime.log("[HyperBackground] MIUIX stationary pager wallpaper established")
        }
    }
    fun stationaryRoot(backdrop: Any) = rootBackdrops.containsKey(backdrop)
    fun underRoot(root:ComposeRootFill?,host:View,layout:Any):Boolean {
        val owner=roots[host] ?: return false
        val candidate=owner.layout.get() ?: return false
        val node=owner.node.get() ?: return false
        val proved=ComposePageWallpapers.hasActiveLayer(host,node) && root?.isDescendant(layout,candidate)==true
        if(proved && ++tabReports<=8) HookRuntime.log("[HyperBackground] MIUIX primary tab backdrop uses stationary root #$tabReports")
        return proved
    }
    fun tagTabLayout(backdrop:Any,host:View,layout:Any):Boolean {
        if (!tabBackdrops.containsKey(backdrop)) { tabLayouts.remove(layout);return false }
        tabLayouts[layout]=WeakReference(host)
        return true
    }
    // A stock fill recovered during a swipe is only a tab fill if it is on the
    // exact visual LayoutNode already identified by the native tab modifier.
    // Merely being somewhere under the pager is insufficient (nested navigation).
    fun verifiedTabFill(root:ComposeRootFill?,host:View,layout:Any):Boolean =
        tabLayouts[layout]?.get()===host && underRoot(root,host,layout)
    fun tabBackdrop(backdrop:Any,root:ComposeRootFill,host:View,layout:Any):Boolean =
        tabBackdrops.containsKey(backdrop) && underRoot(root,host,layout)

    fun install(a:MiuixCardPaintAbi.Abi,backdropType:Class<*>,domain:MaterialHookDomain) {
        val loader=a.paint.declaringClass.classLoader ?: return
        val token=domain.generation
        VerifiedMethodCache.resolveNames("miuix-main-pager-visual-v2",{domain.isCurrent(token)},
            { names ->
                if(names.size<3 || names.size>27 || (names.size-3)%3!=0) null else runCatching {
                    fun m(i:Int)=DexMethod(names[i]).getMethodInstance(loader).apply{isAccessible=true}
                    val deferred=(3 until names.size step 3).map{i->Deferred(m(i),
                        DexMethod(names[i+1]).getConstructorInstance(loader).apply{isAccessible=true},m(i+2))}
                    Abi(m(0),m(1),m(2),deferred).takeIf {
                        !Modifier.isStatic(it.host.modifiers) && it.host.parameterCount==3 &&
                        Modifier.isStatic(it.modifier.modifiers) &&
                        it.modifier.parameterTypes.contentEquals(arrayOf(a.paint.returnType,backdropType)) &&
                        it.modifier.returnType==a.paint.returnType &&
                        !Modifier.isStatic(it.child.modifiers) && it.child.parameterCount==4 &&
                        it.deferred.all{d->Modifier.isStatic(d.container.modifiers)&&d.container.returnType==Void.TYPE&&
                            d.ctor.declaringClass==d.callback.declaringClass&&!Modifier.isStatic(d.callback.modifiers)&&
                            d.callback.parameterCount==3}
                    }
                }.getOrNull()
            },{discover(loader,a,backdropType)}) { abi ->
            val module=HookRuntime.module()
            domain.hook(module,abi.host).intercept { chain ->
                val before=pagerPending.get()
                pagerPending.set(true)
                try{chain.proceed()}finally{
                    if(before==null)pagerPending.remove() else pagerPending.set(before)
                }
            }
            domain.hook(module,abi.modifier).intercept { chain ->
                val model=chain.getArg(1)
                if(model!=null && backdropType.isInstance(model)) {
                    if(pagerPending.get()==true) {
                        pagerPending.remove()
                        rootBackdrops[model]=Unit
                        tabBackdrops.remove(model)
                    } else if(inTabPage() && !rootBackdrops.containsKey(model)) {
                        tabBackdrops[model]=Unit
                    }
                }
                chain.proceed()
            }
            domain.hook(module,abi.child).intercept { chain ->
                val before=childDepth.get()
                childDepth.set(navDepth.get() ?: 0)
                try{chain.proceed()}finally{
                    if(before==null)childDepth.remove() else childDepth.set(before)
                }
            }
            // Primary tabs have independently recomposed Scaffold content. The
            // child lambda's dynamic scope has ended when that content runs.
            // Bind each verified container's actual closure instance, not its
            // R8-merged callback class or discriminator.
            for(d in abi.deferred) {
                val constructing=ThreadLocal<Int>()
                val owned=WeakHashMap<Any,Unit>()
                domain.hook(module,d.container).intercept{chain->
                    val before=constructing.get() ?: 0
                    constructing.set(before+1)
                    try{chain.proceed()}finally{if(before==0)constructing.remove() else constructing.set(before)}
                }
                domain.hook(module,d.ctor).intercept{chain->
                    val result=chain.proceed()
                    if((constructing.get() ?: 0)>0)chain.thisObject?.let{owned[it]=Unit}
                    result
                }
                domain.hook(module,d.callback).intercept{chain->
                    val instance=chain.thisObject
                    if(instance==null || !owned.containsKey(instance))return@intercept chain.proceed()
                    val before=childDepth.get()
                    childDepth.set(navDepth.get() ?: 0)
                    try{chain.proceed()}finally{if(before==null)childDepth.remove() else childDepth.set(before)}
                }
            }
            resolved=true
            HookRuntime.log("[HyperBackground] MIUIX primary pager visual ownership installed deferred=${abi.deferred.size}")
        }
    }
    fun release() {
        resolved=false;rootReports=0;tabReports=0
        rootBackdrops.clear();tabBackdrops.clear();roots.clear();tabLayouts.clear()
        navDepth.remove();childDepth.remove();pagerPending.remove()
    }

    private fun discover(loader:ClassLoader,a:MiuixCardPaintAbi.Abi,backdrop:Class<*>):List<String>? {
        System.loadLibrary("dexkit")
        return DexKitBridge.create(loader,false).use { bridge ->
            fun literal(s:String)=bridge.findMethod(FindMethod.create().matcher{usingStrings(s)})
                .filter{s in it.usingStrings}
            fun bodies(m:MethodData,count:Int)=m.invokes.filter{it.isConstructor}.mapNotNull{it.declaredClass}
                .distinctBy{it.name}.flatMap{it.methods}.filter{
                    !Modifier.isStatic(it.modifiers)&&it.paramCount==count&&it.returnTypeName=="java.lang.Object"
                }
            val mod=a.paint.returnType.name
            // These stable visual/Compose anchors distinguish the primary tab host
            // from arbitrary pagers in secondary pages. No route/state values read.
            val main=literal("nav_rail_expanded").singleOrNull{
                Modifier.isStatic(it.modifiers)&&it.returnTypeName=="void"
            } ?: return null
            val pager=literal("beyondViewportPageCount should be greater than or equal to 0, you selected ").singleOrNull{
                Modifier.isStatic(it.modifiers)&&it.paramTypeNames.contains(mod)&&it.returnTypeName=="void"
            } ?: return null
            val wrapper=pager.callers.singleOrNull{
                Modifier.isStatic(it.modifiers)&&it.paramTypeNames==pager.paramTypeNames&&it.returnTypeName=="void"
            } ?: return null
            val owners=bodies(main,2).flatMap{bodies(it,3)}.distinctBy{it.descriptor}
                .filter{m->m.invokes.any{it.descriptor==wrapper.descriptor}}
            val host=owners.singleOrNull{m->m.invokes.any{it.returnTypeName==mod&&
                it.paramTypeNames==listOf(mod,backdrop.name)}} ?: return null
            val factory=host.invokes.singleOrNull{
                it.returnTypeName==mod&&it.paramTypeNames==listOf(mod,backdrop.name)
            } ?: return null
            val page=bodies(host,4).singleOrNull{m->m.invokes.any{
                it.className==main.className&&it.returnTypeName=="void"&&
                    it.paramTypeNames.firstOrNull()=="int"
            }} ?: return null
            // Actual primary page content can be executed after the 4-argument
            // pager callback returns. Follow its 2-arg child to the static tab
            // composable, static Scaffold container, and exact 3-arg closure
            // whose body invokes the backdrop modifier. The static container
            // is exclusive to that tab and its own generated recomposition.
            data class Candidate(val owner:MethodData,val ctor:MethodData,val callback:MethodData)
            fun composable(m:MethodData)=Modifier.isStatic(m.modifiers)&&m.returnTypeName=="void"&&
                m.paramTypeNames.contains(main.paramTypeNames[main.paramCount-2])
            fun callbacks(owner:MethodData)=owner.invokes.filter{it.isConstructor}.flatMap{ctor->
                ctor.declaredClass?.methods.orEmpty().filter{m->!Modifier.isStatic(m.modifiers)&&
                    m.paramCount==3&&m.returnTypeName=="java.lang.Object"&&m.invokes.any{it.descriptor==factory.descriptor}}
                    .map{Candidate(owner,ctor,it)}
            }
            val content=bodies(page,2).mapNotNull{body->
                val branches=body.invokes.filter(::composable).distinctBy{it.descriptor}
                val candidates=branches.flatMap{branch->
                    branch.invokes.filter(::composable).flatMap{owner->
                        val ownRecompose=bodies(owner,2).map{it.descriptor}.toSet()
                        if(owner.callers.any{caller->caller.descriptor!=branch.descriptor&&caller.descriptor !in ownRecompose})
                            emptyList() else callbacks(owner)
                    }
                }.distinctBy{listOf(it.owner.descriptor,it.ctor.descriptor,it.callback.descriptor)}
                candidates.takeIf{it.size in 2..8 && it.map{c->c.owner.descriptor}.distinct().size==it.size}
            }.singleOrNull().orEmpty()
            listOf(host.descriptor,factory.descriptor,page.descriptor)+content.flatMap{listOf(it.owner.descriptor,it.ctor.descriptor,it.callback.descriptor)}
        }
    }
}
