package com.ciallo.hyperbackground.hook.targets.calculator

import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.card.StandaloneCardHooks
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.ref.WeakReference
import java.lang.reflect.Executable
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodShape
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMembers
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.xmlpull.v1.XmlPullParser

/** Calculator's converter is a GridView of plain layouts. History uses its own editable selector. */
internal object CalculatorMaterials {
    const val PACKAGE = "com.miui.calculator"
    private var standardType:Class<*>?=null
    private var paneType:Class<*>?=null
    private var liteType:Class<*>?=null
    private var keyTypes:Set<Class<*>> = emptySet()
    private var typesGeneration = -1L
    fun isStandard(v:View)=v.javaClass===standardType
    fun isPaired(v:View)=v.javaClass===paneType && v.parent?.javaClass===liteType
    fun isKey(v:View)=v.javaClass in keyTypes
    /** The target's compiled XML supplies actual custom view names before the constructor runs.
     * Only specific layouts, IDs and framework view types are considered. */
    private fun layoutType(r:Resources,loader:ClassLoader,layouts:List<String>,idName:String,
                           base:Class<*>):Class<*>? {
        val id=r.getIdentifier(idName,"id",PACKAGE)
        if(id==0)return null
        val found=layouts.flatMap { layout ->
            val resource=r.getIdentifier(layout,"layout",PACKAGE)
            if(resource==0)emptyList() else runCatching {
                r.getLayout(resource).use { parser ->
                    val matches=mutableListOf<String>()
                    while(parser.next()!=XmlPullParser.END_DOCUMENT) if(parser.eventType==XmlPullParser.START_TAG &&
                        parser.getAttributeResourceValue("http://schemas.android.com/apk/res/android","id",0)==id)
                        parser.name?.let(matches::add)
                    matches
                }
            }.getOrDefault(emptyList())
        }.distinct().singleOrNull() ?: return null
        return runCatching { loader.loadClass(found) }.getOrNull()?.takeIf { base.isAssignableFrom(it) && it !== base }
    }
    private fun ensureTypes(resources:Resources,loader:ClassLoader) {
        val generation=domain.generation
        if(typesGeneration==generation)return
        typesGeneration=generation
        standardType=layoutType(resources,loader,listOf("cal_activity","cal_activity_without_scroll"),"nbp_pad",ViewGroup::class.java)
        liteType=layoutType(resources,loader,listOf("cal_activity_for_lite_phone","cal_activity_without_scroll_for_lite_phone"),"nbp_pad",ViewGroup::class.java)
        paneType=layoutType(resources,loader,listOf("number_pad_efficient_simple"),"lyt_simple",ViewGroup::class.java)
        keyTypes=setOfNotNull(
            layoutType(resources,loader,listOf("number_pad_efficient_simple","number_pad_simple"),"btn_c_s",ImageView::class.java),
            layoutType(resources,loader,listOf("number_pad_efficient_simple","number_pad_simple"),"digit_7",TextView::class.java))
        runCatching { installHistoryBind(loader,resources) }
        runCatching { installPad(loader) }.onFailure { HookRuntime.log("[HyperBackground] Calculator pad hook unavailable: ${it.javaClass.simpleName}") }
    }
    private val mod get() = HookRuntime.module()
    private val domain get() = MaterialHookDomains.card
    private val resources = WeakHashMap<Resources, Ids>()
    private val owners = WeakHashMap<View, Role>()
    private val padReports = WeakHashMap<View, String>()
    private val saved = WeakHashMap<View, Saved>()
    private enum class Role { TILE, HISTORY, PAGE }
    private class Saved(val native: Drawable?, val applied: Drawable?, val plate: WeakReference<View>?)
    // Only the decorative child belongs exclusively to this target. Never discover it twice.
    internal class Plate(host: View) : View(host.context)
    private class Ids(r: Resources) {
        fun id(r: Resources, name: String, kind: String = "id") = r.getIdentifier(name, kind, PACKAGE)
        val grid = id(r,"grid_item","layout"); val row = id(r,"list_view_history_detail_item","layout")
        val page = id(r,"activity_history","layout"); val detail = id(r,"history_detail_item")
        val title = id(r,"txv_title"); val icon = id(r,"icon"); val result = id(r,"result_container")
        val check = id(r,"check_box"); val white = id(r,"actionbar_bg","color")
        val pageId = id(r,"history_view"); val selected = id(r,"history_item_selected_color","color"); val recycler = id(r,"recycler_view")
        val simple = id(r,"lyt_simple"); val science = id(r,"lyt_scientific")
        val radius = id(r,"miuix_theme_radius_common","dimen")
    }
    private fun ids(r: Resources) = resources.getOrPut(r) { Ids(r) }
    private fun enabled(view: View) = domain.isActive &&
        DynamicCardBackgroundHook.palette.forContext(view.context).enabledFor(PACKAGE, ComponentKeys.STANDALONE_CARD)

    fun install(loader: ClassLoader) {
        if (HookRuntime.targetPackage != PACKAGE) return
        // Framework layout identity survives R8 in the Xiaomi adapter. Only three exact
        // layout IDs and their child structure participate, never arbitrary white rows.
        val inflate = LayoutInflater::class.java.getMethod("inflate", Int::class.javaPrimitiveType,
            ViewGroup::class.java, Boolean::class.javaPrimitiveType)
        domain.hook(mod,inflate).intercept { chain ->
            val inflater = chain.thisObject as? LayoutInflater ?: return@intercept chain.proceed()
            if(inflater.context.packageName != PACKAGE)return@intercept chain.proceed()
            runCatching { ensureTypes(inflater.context.resources,loader) }
            val result=chain.proceed()
            val layout = chain.getArg(0) as? Int ?: return@intercept result
            val key = ids(inflater.context.resources)
            if (layout == 0 || layout != key.grid && layout != key.row && layout != key.page) return@intercept result
            val root = result as? ViewGroup ?: return@intercept result
            when (layout) {
                key.grid -> if (root is FrameLayout && root.findViewById<View>(key.icon) is ImageView &&
                    root.findViewById<View>(key.title) is TextView) remember(root, Role.TILE)
                key.row -> history(root,key)?.let { remember(it, Role.HISTORY) }
                key.page -> root.findViewById<ViewGroup>(key.pageId)?.takeIf {
                    it.findViewById<View>(key.recycler) != null
                }?.let { remember(it, Role.PAGE) }
            }
            result
        }
        com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks.activeDecorViews().firstOrNull { it.context.packageName==PACKAGE }?.let { ensureTypes(it.resources,loader) }
        refresh()
    }

    private fun after(method: Executable, callback: (Any?, (Int) -> Any?, Any?) -> Unit) {
        domain.hook(mod, method).intercept { chain ->
            val result = chain.proceed()
            runCatching { callback(chain.thisObject, { chain.getArg(it) }, result) }
            result
        }
    }
    private fun history(root: ViewGroup, k: Ids): RelativeLayout? {
        val row = root.findViewById<View>(k.detail) as? RelativeLayout ?: return null
        return row.takeIf { it.findViewById<View>(k.check) is android.widget.CheckBox &&
            it.findViewById<View>(k.result) is ViewGroup }
    }
    private fun installHistoryBind(loader: ClassLoader,resources:Resources) {
        val id=ids(resources).row
        if(id==0)return
        val holder = loader.loadClass("androidx.recyclerview.widget.RecyclerView\$ViewHolder")
        val field = holder.declaredFields.singleOrNull { !Modifier.isStatic(it.modifiers) &&
            it.type == View::class.java }?.apply { isAccessible = true } ?: return
        fun binding(type:Class<*>)=type.declaredMethods.singleOrNull { CalculatorMethodShape.isBind(it,holder) }
        val token=domain.generation
        VerifiedMethodCache.resolveOwner("calculator-history-adapter-v1",loader,{domain.isCurrent(token)},
            validate={binding(it)!=null},discover={
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader,false).use { bridge ->
                    val owners=bridge.findMethod(FindMethod.create().matcher(MethodMatcher.create().usingNumbers(id)))
                        .filter { m -> m.invokes.any { it.name=="inflate" } &&
                            m.invokes.count { it.name=="findViewById" }>=3 }
                        .mapNotNull { it.getMethodInstance(loader)?.declaringClass }.distinct()
                    owners.singleOrNull { binding(it)!=null }
                }
            },install={type ->
                binding(type)?.let { bind -> after(bind) { _, args, _ ->
                    val h=args(0) ?: return@after
                    val root=field.get(h) as? ViewGroup ?:return@after
                    history(root,ids(root.resources))?.let { remember(it, Role.HISTORY) }
                } }
            })
    }
    private fun installPad(loader: ClassLoader) {
        val pad = standardType
        runCatching {
            val pane = paneType ?: error("No verified efficient keyboard XML")
            val draw = pane.getDeclaredMethod("dispatchDraw",android.graphics.Canvas::class.java)
            val layout = pane.getDeclaredMethod("onLayout",Boolean::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType,Int::class.javaPrimitiveType)
            // Install draw first; only then let the real pane's post-layout enroll its children.
            domain.hook(mod,draw).intercept { chain ->
                val host = chain.thisObject as? ViewGroup
                val canvas = chain.getArg(0) as? android.graphics.Canvas
                if (host != null && canvas != null) runCatching { CalculatorKeyGlass.drawPane(host,canvas) }
                chain.proceed()
            }
            after(layout) { instance,_,_ -> (instance as? ViewGroup)?.let(CalculatorKeyGlass::onPaneLayout) }
        }.onFailure { HookRuntime.log("[HyperBackground] Calculator paired-pane hook unavailable: ${it.javaClass.simpleName}") }
        // Both OEM keyboard key classes obtain their native selector during construction.
        // Install the background carrier before either root participates in its first layout.
        for (key in keyTypes) runCatching {
            val ctor = key.getDeclaredConstructor(android.content.Context::class.java,
                android.util.AttributeSet::class.java, Int::class.javaPrimitiveType)
            after(ctor) { instance, _, _ -> (instance as? View)?.let(CalculatorKeyGlass::register) }
        }
        if(pad==null)return
        runCatching {
            // Standard NumberPad inherits ViewGroup.dispatchDraw and FrameLayout.onLayout;
            // the actual device logs confirm this path, not the LitePhone subclass.
            fun inherited(name: String,vararg parameters: Class<*>): java.lang.reflect.Method =
                generateSequence<Class<*>>(pad) { it.superclass }.mapNotNull {
                    runCatching { it.getDeclaredMethod(name,*parameters) }.getOrNull()
                }.first()
            val draw = inherited("dispatchDraw",android.graphics.Canvas::class.java)
            val layout = inherited("onLayout",Boolean::class.javaPrimitiveType!!,
                Int::class.javaPrimitiveType!!,Int::class.javaPrimitiveType!!,Int::class.javaPrimitiveType!!,Int::class.javaPrimitiveType!!)
            domain.hook(mod,draw).intercept { chain ->
                val host = chain.thisObject as? ViewGroup
                val canvas = chain.getArg(0) as? android.graphics.Canvas
                if (host != null && canvas != null && host.javaClass === pad)
                    runCatching { CalculatorKeyGlass.drawStandardPad(host,canvas) }
                chain.proceed()
            }
            after(layout) { instance,_,_ -> (instance as? ViewGroup)?.takeIf { it.javaClass === pad }
                ?.let(CalculatorKeyGlass::onStandardPadLayout) }
            CalculatorKeyGlass.standardPadHookReady = true
        }.onFailure { HookRuntime.log("[HyperBackground] Calculator standard-pad hook unavailable: ${it.javaClass.simpleName}") }
        val token=domain.generation
        val shape=VerifiedMethodShape(pad,Void.TYPE,arrayOf(View::class.java))
        VerifiedMethodCache.resolve("calculator-key-bind-v1",pad,loader,shape,{domain.isCurrent(token)},discover={
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader,false).use { bridge ->
                bridge.getClassData(pad)?.methods?.filter { m ->
                    m.paramTypeNames==listOf("android.view.View") && m.returnTypeName=="void" &&
                        m.invokes.any { it.name=="findViewById" } &&
                        m.invokes.any { it.name=="setOnTouchListener" } &&
                        m.invokes.any { it.name=="setOnClickListener" } &&
                        m.invokes.any { it.name=="setOnLongClickListener" }
                }?.singleOrNull()?.getMethodInstance(loader)?.let { VerifiedMembers(it) }
            }
        },install={ members -> after(members.method) { instance, arg, _ ->
            val root = arg(0) as? ViewGroup ?: return@after
            val owner = instance as? ViewGroup ?: return@after
            val k = ids(root.resources)
            var matched = 0
            var owned = 0
            fun addKeys(group: ViewGroup) {
                for (i in 0 until group.childCount) {
                    val v = group.getChildAt(i)
                    if (v is ViewGroup) addKeys(v)
                    else if (v.background != null && isKey(v)) {
                        matched++
                        CalculatorKeyGlass.register(v)
                        if (CalculatorKeyGlass.owns(v)) owned++
                    }
                }
            }
            // CalculatorFragment supplies the result of each ViewStub.inflate() to this
            // very method. Those operation roots have no lyt_scientific ID of their own.
            // Verify the receiver/ancestor relation, not a guessed tag or ID.
            val belongs = generateSequence(root as View?) { it.parent as? View }.any { it === owner }
            val ancestor = generateSequence(owner as View?) { it.parent as? View }.any { it === root }
            if (belongs || ancestor) {
                val boundRoot = if (belongs) root else owner
                addKeys(boundRoot)
                CalculatorKeyGlass.onPadBound(owner,boundRoot)
            } else if (root.id == k.simple || root.id == k.science) addKeys(root)
            val report = "binding ${root.javaClass.simpleName} keys=$owned/$matched"
            if (padReports.put(root, report) != report) HookRuntime.log("[HyperBackground] Calculator $report")
        } })
    }

    private fun remember(v: View, role: Role) {
        owners[v] = role
        if (enabled(v)) apply(v,role) else release(v)
    }
    private fun apply(view: View, role: Role) {
        val host = view as? ViewGroup ?: return
        val previous = saved[view]
        if (previous != null && view.background === previous.applied) return
        val key = ids(view.resources)
        val original = view.background
        if (role != Role.HISTORY && (original !is ColorDrawable || key.white == 0 ||
            original.color != view.context.getColor(key.white))) return
        if (role == Role.HISTORY && original != null && original !is StateListDrawable) return
        if (role == Role.HISTORY && key.selected == 0) return
        val states = if (role == Role.HISTORY && original != null) {
            val color = view.context.getColor(key.selected)
            val overlay = (color and 0x00ffffff) or (minOf(color ushr 24, 118) shl 24)
            StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), ColorDrawable(overlay))
                addState(intArrayOf(android.R.attr.state_selected), ColorDrawable(overlay))
                addState(intArrayOf(), ColorDrawable(0))
            }
        } else null
        val replacement: Drawable? = if (role == Role.HISTORY) ColorDrawable(0) else null
        var plate = previous?.plate?.get()
        if (plate == null && role != Role.PAGE) {
            plate = Plate(host).apply {
                isClickable = false; isFocusable = false; isDuplicateParentStateEnabled = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            }
            // Insert under content only; no listener replacement, text reads or adapter data.
            val layout = if (host is FrameLayout) FrameLayout.LayoutParams(-1,-1)
                else RelativeLayout.LayoutParams(-1,-1)
            host.addView(plate,0,layout)
            val radius = if (key.radius != 0) view.resources.getDimension(key.radius)
                else 16f * view.resources.displayMetrics.density
            CustomCardMaterials.applyCustomCardMaterial(plate,radius)
        }
        if (role == Role.HISTORY) plate?.foreground = states
        val originalPadding = intArrayOf(host.paddingLeft,host.paddingTop,host.paddingRight,host.paddingBottom)
        StandaloneCardHooks.withStandaloneWrite { host.background = replacement }
        host.setPadding(originalPadding[0],originalPadding[1],originalPadding[2],originalPadding[3])
        saved[view] = Saved(original,replacement,plate?.let(::WeakReference))
    }
    private fun release(view: View) {
        val record = saved.remove(view) ?: return
        record.plate?.get()?.let { p ->
            CustomCardMaterials.releaseCustomCardMaterial(p)
            (p.parent as? ViewGroup)?.removeView(p)
        }
        if (view.background === record.applied)
            StandaloneCardHooks.withStandaloneWrite { view.background = record.native }
    }
    fun refresh() {
        CalculatorKeyGlass.refresh()
        owners.entries.map { it.key to it.value }.forEach { (v,role) ->
            if (enabled(v)) apply(v,role) else release(v)
        }
    }
    fun disable() {
        CalculatorKeyGlass.disable()
        padReports.clear()
        saved.keys.toList().forEach(::release)
    }
}
