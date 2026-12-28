package com.ciallo.hyperbackground.hook.targets.securitycenter.appmanager

import android.graphics.Rect
import android.view.LayoutInflater
import com.ciallo.hyperbackground.hook.lifecycle.FrameworkLifecycleHooks
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.materials.card.CustomCardMaterials
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook
import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import java.util.WeakHashMap

/** The SecurityCenter shortcuts are a floating sibling of the list, not three list rows. */
internal object SecurityManagerHeader {
    private val known = WeakHashMap<View, Unit>()
    private val active = mutableSetOf<Header>()

    fun install(loader: ClassLoader) {
        if (HookRuntime.targetPackage != BackgroundContract.PACKAGE_SECURITY_CENTER) return
        // The OEM top group inflates one of these two layouts into its own FrameLayout.
        // Enroll only that container, not its buttons or the application's business methods.
        val inflate = LayoutInflater::class.java.getDeclaredMethod("inflate",Int::class.javaPrimitiveType,
            ViewGroup::class.java,Boolean::class.javaPrimitiveType)
        MaterialHookDomains.card.hook(HookRuntime.module(),inflate).intercept { chain ->
            val result = chain.proceed()
            val inflater = chain.thisObject as? LayoutInflater ?: return@intercept result
            if (inflater.context.packageName != BackgroundContract.PACKAGE_SECURITY_CENTER) return@intercept result
            val top = chain.getArg(1) as? FrameLayout ?: return@intercept result
            if (chain.getArg(2) != true) return@intercept result
            val layout = chain.getArg(0)
            val resources = inflater.context.resources
            if (layout !in listOf("app_manager_main_card_layout_top","app_manager_main_card_layout_top_level_large")
                    .map { resources.getIdentifier(it,"layout",inflater.context.packageName) }
                    .filter { it != 0 } || top.find("functions_container") == null) return@intercept result
            known[top] = Unit
            watch(top)
            result
        }
        FrameworkLifecycleHooks.activeDecorViews().forEach { root ->
            if (root.context.packageName == BackgroundContract.PACKAGE_SECURITY_CENTER) {
                root.find("top_view")?.takeIf { it.find("functions_container") != null }?.let { known[it] = Unit }
            }
        }
        known.keys.toList().forEach(::watch)
    }

    private val attach = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { bind(v) }
        override fun onViewDetachedFromWindow(v: View) { release(v) }
    }
    private fun watch(top: View) {
        top.removeOnAttachStateChangeListener(attach)
        top.addOnAttachStateChangeListener(attach)
        if (top.isAttachedToWindow) bind(top)
    }

    private fun View.name() = runCatching { resources.getResourceEntryName(id) }.getOrNull()
    private fun View.find(name: String): View? {
        val key = resources.getIdentifier(name, "id", context.packageName)
        return if (key != 0) findViewById(key) else null
    }
    private fun enabled(top: View) = MaterialHookDomains.card.isActive &&
        DynamicCardBackgroundHook.palette.forContext(top.context)
            .enabledFor(BackgroundContract.PACKAGE_SECURITY_CENTER, ComponentKeys.STANDALONE_CARD)

    private fun bind(top: View) {
        if (!enabled(top) || active.any { it.top === top }) return
        val container = top.parent as? ViewGroup ?: return
        if (container.name() != "top_container" || top.name() != "top_view") return
        val frame = container.parent as? FrameLayout ?: return
        val list = frame.find("app_manager_list_view") ?: frame.find("list_view") ?: return
        val spring = list.parent as? ViewGroup ?: return
        if (spring.javaClass.name != "miuix.springback.view.SpringBackLayout") return
        if (spring.parent !== frame || list.parent !== spring || frame.indexOfChild(spring) >= frame.indexOfChild(container)) return
        val functions = top.find("functions_container") as? FrameLayout ?: return
        val buttons = listOf("v_app_lock", "v_dual_app", "v_auto_start").map { functions.find(it) ?: return }
        val row = buttons[0].parent as? ViewGroup ?: return
        if (row.parent !== functions || buttons.any { it.parent !== row || it.javaClass !== buttons.first().javaClass }) return
        // Put a non-interactive plate below the OEM group; keep its stateful drawable and child handlers.
        val header = Header(top, container, spring, functions, row)
        active += header
        header.start()
    }

    fun refresh() {
        known.keys.toList().filter(View::isAttachedToWindow).forEach { if (enabled(it)) bind(it) else release(it) }
    }
    fun disable() {
        known.keys.toList().forEach { it.removeOnAttachStateChangeListener(attach) }
        active.toList().forEach { it.stop() }; active.clear()
    }
    private fun release(top: View) {
        active.firstOrNull { it.top === top }?.let { active.remove(it); it.stop() }
    }

    private class Header(val top: View, val cover: View, val spring: View, val functions: FrameLayout, val row: View) :
        ViewTreeObserver.OnGlobalLayoutListener {
        private val plate = View(top.context).apply {
            isClickable = false; isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        private var original = spring.clipBounds
        private var installed: Rect? = null
        private val location = IntArray(2)
        private var observer: ViewTreeObserver? = null

        fun start() {
            functions.addView(plate, functions.indexOfChild(row), FrameLayout.LayoutParams(0, 0))
            observer = top.viewTreeObserver.also { it.addOnGlobalLayoutListener(this) }
            onGlobalLayout()
            val key = top.resources.getIdentifier("miuix_default_card_drawable_radius", "dimen", top.context.packageName)
            val r = if (key != 0) top.resources.getDimension(key) else 20f * top.resources.displayMetrics.density
            CustomCardMaterials.applyCustomCardMaterial(plate, r)
        }
        override fun onGlobalLayout() {
            if (row.width > 0 && row.height > 0) {
                if (plate.layoutParams.width != row.width || plate.layoutParams.height != row.height) {
                    plate.layoutParams = FrameLayout.LayoutParams(row.width, row.height)
                }
                plate.x = row.x; plate.y = row.y
            }
            // Native top_container was opaque and covered the scrolled-under rows. A transparent
            // material needs a draw-only clip. Do not change padding, scroll offset or hit targets.
            if (installed != spring.clipBounds) { original = spring.clipBounds; installed = null }
            if (!cover.isShown || !top.isShown || spring.height == 0 || spring.width == 0) { restore(); return }
            cover.getLocationInWindow(location)
            val coverBottom = location[1] + cover.height
            spring.getLocationInWindow(location)
            val cut = (coverBottom - location[1]).coerceIn(0, spring.height)
            if (cut == 0) { restore(); return }
            val desired = original?.let(::Rect) ?: Rect(0, 0, spring.width, spring.height)
            desired.top = maxOf(cut, desired.top).coerceAtMost(desired.bottom)
            if (desired != spring.clipBounds) { spring.clipBounds = desired; installed = desired }
        }
        private fun restore() {
            installed?.let { if (it == spring.clipBounds) spring.clipBounds = original }
            installed = null
        }
        fun stop() {
            observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
            observer = null; restore()
            CustomCardMaterials.releaseCustomCardMaterial(plate)
            functions.removeView(plate)
        }
    }
}
