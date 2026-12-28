package com.ciallo.hyperbackground.hook.targets.phone

import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.view.View
import android.view.LayoutInflater
import android.view.ViewTreeObserver
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import java.lang.reflect.Modifier
import java.lang.reflect.Method
import android.view.ViewGroup
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/** TeleService owns the SIM picker, not Contacts. Never read the holder's text or its SIM model. */
internal object SimTileMaterials {
    const val PACKAGE = "com.android.phone"
    private val tiles = WeakHashMap<View, WeakReference<Tile>>()
    private val ids = WeakHashMap<Resources, Ids>()

    private class Ids(r: Resources) {
        private fun Resources.id(n: String) = getIdentifier(n, "id", PACKAGE)
        val slots = listOf(r.id("sim_1"), r.id("sim_2")).filter { it != 0 }
        val upper = r.id("sim_info")
        val lower = r.id("extra_info")
        val divider = r.id("divider")
        val radius = r.getIdentifier("multi_sim_bg_radius", "dimen", PACKAGE)
    }

    private fun binding(type: Class<*>): Method? = type.declaredMethods.singleOrNull {
        it.name == "onBindViewHolder" && !Modifier.isStatic(it.modifiers) &&
            it.returnType == Void.TYPE && it.parameterCount == 1 &&
            it.parameterTypes[0].name == "androidx.preference.PreferenceViewHolder" &&
            runCatching { View::class.java.isAssignableFrom(it.parameterTypes[0].getField("itemView").type) }
                .getOrDefault(false)
    }

    private fun verifiedOwner(resources: Resources, loader: ClassLoader, token: Long) {
        val r = ids.getOrPut(resources) { Ids(resources) }
        if (r.slots.size != 2 || discoveryGeneration == token) return
        discoveryGeneration = token
        // The native preference binding method concretely looks up both SIM slot ids.
        // Use runtime resources, never an APK-specific integer or a private owner name.
        VerifiedMethodCache.resolveOwner("phone-sim-tile-bind-v1",loader,
            { MaterialHookDomains.card.isCurrent(token) && HookRuntime.targetPackage == PACKAGE },
            { binding(it) != null }, {
                System.loadLibrary("dexkit")
                DexKitBridge.create(loader,false).use { bridge ->
                    bridge.findMethod(FindMethod.create().searchPackages(PACKAGE).matcher {
                        name("onBindViewHolder")
                        returnType("void")
                        paramTypes("androidx.preference.PreferenceViewHolder")
                        usingNumbers(r.slots)
                    }).filter { data ->
                        data.invokes.any { it.className == "android.view.View" && it.name == "findViewById" }
                    }.mapNotNull { runCatching { it.getMethodInstance(loader).declaringClass }.getOrNull() }
                        .distinct().singleOrNull()
                }
            }) { owner ->
                val bind = binding(owner) ?: return@resolveOwner
                val item = bind.parameterTypes[0].getField("itemView")
                MaterialHookDomains.card.hook(HookRuntime.module(),bind).intercept { chain ->
                    val result = chain.proceed()
                    (runCatching { item.get(chain.getArg(0)) }.getOrNull() as? View)?.let { row ->
                        runCatching { bindRow(row) }
                    }
                    result
                }
            }
    }

    private var discoveryGeneration = -1L
    fun install(loader: ClassLoader) {
        if (HookRuntime.targetPackage != PACKAGE) return
        val token = MaterialHookDomains.card.generation
        // On the first inflation, resources are available even if the R class was removed.
        // Also adapt the newly bound row before the first draw while discovery is on the worker.
        val inflate = LayoutInflater::class.java.getDeclaredMethod("inflate",Int::class.javaPrimitiveType,
            ViewGroup::class.java,Boolean::class.javaPrimitiveType)
        MaterialHookDomains.card.hook(HookRuntime.module(),inflate).intercept { chain ->
            val result = chain.proceed()
            val inflater = chain.thisObject as? LayoutInflater ?: return@intercept result
            if (inflater.context.packageName != PACKAGE) return@intercept result
            val resources = inflater.context.resources
            val requested = chain.getArg(0)
            if (requested !in listOf("sim_preference","sim_preference_large_font").map {
                    resources.getIdentifier(it,"layout",PACKAGE) }.filter { it != 0 }) return@intercept result
            val row = result as? View ?: return@intercept result
            verifiedOwner(resources,loader,token)
            if (row.isAttachedToWindow) bindRow(row) else {
                // The preference will bind its native backgrounds before the first drawn frame.
                row.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        v.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                            override fun onPreDraw(): Boolean {
                                if (v.viewTreeObserver.isAlive) v.viewTreeObserver.removeOnPreDrawListener(this)
                                if (MaterialHookDomains.card.isCurrent(token)) bindRow(v)
                                return true
                            }
                        })
                    }
                    override fun onViewDetachedFromWindow(v: View) = Unit
                })
            }
            result
        }
        FrameworkLifecycleHooks.activeDecorViews().forEach {
            if (it.context.packageName == PACKAGE) {
                verifiedOwner(it.resources,loader,token)
                bindRow(it)
            }
        }
    }

    private fun bindRow(row: View) {
        val r = row.resources
        val id = ids.getOrPut(r) { Ids(r) }
        if (id.upper == 0 || id.lower == 0 || id.divider == 0 || id.radius == 0) return
        for (slot in id.slots) {
            val root = row.findViewById<ViewGroup>(slot) ?: continue
            val upper = root.findViewById<View>(id.upper) ?: continue
            val lower = root.findViewById<View>(id.lower) ?: continue
            val divider = root.findViewById<View>(id.divider) ?: continue
            if (upper.parent !== root || lower.parent !== root || divider.parent !== root) continue
            val tile = tiles[root]?.get() ?: Tile(root, upper, lower, r.getDimension(id.radius)).also {
                tiles[root] = WeakReference(it)
                root.addOnAttachStateChangeListener(it)
            }
            tile.apply()
        }
    }

    // Keep the slot as one outline. Only clear the verified solid OEM half backgrounds;
    // leave the divider, badge/name, balance, Folme press handlers and enabled state alone.
    private class Half(val view: View) {
        private var hidden: Drawable? = null
        fun clear() {
            val bg = view.background ?: return
            if (bg.javaClass.name !in setOf("miuix.smooth.SmoothContainerDrawable",
                    "miuix.smooth.SmoothContainerDrawable2", "android.graphics.drawable.GradientDrawable")) return
            hidden = bg
            view.background = null
        }
        fun restore() {
            if (view.background == null && hidden != null) view.background = hidden
            hidden = null
        }
    }

    private class Tile(val root: View, upper: View, lower: View, val radius: Float) : View.OnAttachStateChangeListener {
        private val parts = listOf(Half(upper), Half(lower))
        private var original: Drawable? = null
        private var active = false
        fun apply() {
            if (!root.isAttachedToWindow || !MaterialHookDomains.card.isActive ||
                !DynamicCardBackgroundHook.palette.forContext(root.context).enabledFor(PACKAGE, ComponentKeys.STANDALONE_CARD)) {
                restore()
                return
            }
            if (!active) original = root.background
            active = true
            parts.forEach { it.clear() }
            DynamicCardBackgroundHook.applyCustomCardMaterial(root, radius)
        }
        fun restore() {
            if (!active) return
            CustomCardMaterials.releaseCustomCardMaterial(root)
            if (root.background == null) root.background = original
            parts.forEach { it.restore() }
            original = null
            active = false
        }
        override fun onViewAttachedToWindow(v: View) = apply()
        override fun onViewDetachedFromWindow(v: View) = restore()
    }
    fun refresh() = tiles.values.mapNotNull { it.get() }.forEach { it.apply() }
    fun disable() {
        tiles.values.mapNotNull { it.get() }.forEach { t ->
            t.root.removeOnAttachStateChangeListener(t)
            t.restore()
        }
        tiles.clear()
        ids.clear()
    }
}
