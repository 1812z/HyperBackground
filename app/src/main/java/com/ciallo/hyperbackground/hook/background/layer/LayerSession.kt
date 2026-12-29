package com.ciallo.hyperbackground.hook.background.layer

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.Window
import android.widget.ImageView
import com.ciallo.hyperbackground.background.config.BackgroundContract
import com.ciallo.hyperbackground.hook.background.media.BackgroundMediaView
import com.ciallo.hyperbackground.hook.targets.contacts.dialpad.DialpadBackdropView
import com.ciallo.hyperbackground.hook.background.layoutCleanupAllowedFor
import com.ciallo.hyperbackground.hook.background.surface.isTransientPopup
import com.ciallo.hyperbackground.hook.runtime.bridge.callMethod
import com.ciallo.hyperbackground.hook.runtime.bridge.getAdditionalInstanceField
import java.util.ArrayList
import java.util.IdentityHashMap

internal class LayerSession(val media: BackgroundMediaView) {
    private companion object {
        const val RESCAN_WINDOW_MS = 2500L
    }

    private val clearedViews = ArrayList<View>()
    private val originalBackgrounds = ArrayList<Drawable>()
    private val clearedImages = ArrayList<ImageView>()
    private val originalImages = ArrayList<Drawable>()
    private val actionBarSurfaces = ArrayList<ActionBarSurface>()
    var observedRoot: ViewGroup? = null
        private set
    private var homeMode = false
    private var transparentTopBar = false
    private var statusBarWindow: Window? = null
    private var originalStatusBarColor = 0
    private var statusBarColorSaved = false
    private var observedActivity: Activity? = null
    private var layoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    private var rescanDeadline = 0L
    private var lastRescanAt = 0L
    private val sampledColors = IdentityHashMap<Drawable.ConstantState, Int>()

    // MIUIX adds child fragments above the live tab. Their window fill is the
    // boundary between pages, including during the slide-in and pop transitions.
    private val fileOverlay = if (media.context.packageName == "com.android.fileexplorer")
        com.ciallo.hyperbackground.hook.targets.filemanager.FilePageBoundary(media) else null

    fun clear(view: View?) {
        if (view == null || view === media || fileOverlay?.contains(view) == true) return
        if (!clearedViews.contains(view)) {
            clearedViews.add(view)
            originalBackgrounds.add(view.background)
        }
        if (view.background != null) {
            if(view.context.packageName=="com.duokan.phone.remotecontroller") {
                val start=view.paddingStart;val end=view.paddingEnd;val top=view.paddingTop;val bottom=view.paddingBottom
                view.background=null
                if(view.paddingStart!=start || view.paddingEnd!=end || view.paddingTop!=top || view.paddingBottom!=bottom)
                    view.setPaddingRelative(start,top,end,bottom)
            } else view.background=null
        }
    }

    fun attach(activity: Activity, root: ViewGroup, home: Boolean, transparentTopBar: Boolean) {
        observedRoot = root
        observedActivity = activity
        homeMode = home
        this.transparentTopBar = transparentTopBar
        if (transparentTopBar) prepareTransparentStatusBar(activity)
        refresh(activity, home)
    }

    fun refresh(activity: Activity, home: Boolean) {
        val root = observedRoot
        if (home || root == null) return
        if (activity.packageName == BackgroundContract.PACKAGE_SECURITY_CENTER) {
            if (layoutCleanupAllowedFor(activity.packageName)) FragmentPageFills.onReady(activity, this)
            else restoreFragmentFills()
        }
        if (activity.packageName == BackgroundContract.PACKAGE_SETTINGS ||
            activity.packageName == BackgroundContract.PACKAGE_CALENDAR ||
            com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.isPanelActivity(activity) ||
            !layoutCleanupAllowedFor(activity.packageName)) {
            removeLayoutRescan()
            return
        }
        sampledColors.clear()
        clearPageSurfaces(activity, root, root, 0)
        if (transparentTopBar) clearActionBarSurfaces(activity, root, 0)
        observedActivity = activity
        rescanDeadline = SystemClock.uptimeMillis() + RESCAN_WINDOW_MS
        if (layoutListener == null) installLayoutRescan(root)
    }

    private fun installLayoutRescan(root: ViewGroup) {
        val observer = root.viewTreeObserver
        if (!observer.isAlive) return
        val listener = ViewTreeObserver.OnGlobalLayoutListener {
            val observed = observedRoot
            val activity = observedActivity
            if (observed == null || activity == null || activity.isFinishing || activity.isDestroyed ||
                !layoutCleanupAllowedFor(activity.packageName)) {
                removeLayoutRescan()
                return@OnGlobalLayoutListener
            }
            val now = SystemClock.uptimeMillis()
            if (now - lastRescanAt < 200L) return@OnGlobalLayoutListener
            lastRescanAt = now
            sampledColors.clear()
            clearPageSurfaces(activity, observed, observed, 0)
            if (transparentTopBar) clearActionBarSurfaces(activity, observed, 0)
            if (now > rescanDeadline) removeLayoutRescan()
        }
        layoutListener = listener
        observer.addOnGlobalLayoutListener(listener)
    }

    private fun removeLayoutRescan() {
        val listener = layoutListener ?: return
        val observer = observedRoot?.viewTreeObserver
        if (observer != null && observer.isAlive) observer.removeOnGlobalLayoutListener(listener)
        layoutListener = null
    }

    fun detach() {
        removeLayoutRescan()
        observedRoot = null
        observedActivity = null
    }

    private var pageCleanup: (() -> Unit)? = null

    // A single activity can create and destroy many secondary fragment trees.
    private var fragmentFills: java.util.WeakHashMap<View, Int>? = null

    fun clearFragmentFill(view: View, native: ColorDrawable) {
        val fills = fragmentFills ?: java.util.WeakHashMap<View, Int>().also { fragmentFills = it }
        fills[view] = native.color
        view.background = null
    }

    private fun restoreFragmentFills() {
        fragmentFills?.forEach { (view, color) ->
            if (view.background == null) view.setBackgroundColor(color)
        }
        fragmentFills = null
    }

    fun restore() {
        restoreFragmentFills()
        pageCleanup?.invoke()
        pageCleanup = null
        for (i in clearedImages.indices) {
            try {
                clearedImages[i].setImageDrawable(originalImages[i])
            } catch (_: Throwable) {
            }
        }
        clearedImages.clear()
        originalImages.clear()
        for (i in clearedViews.indices) {
            try {
                val view=clearedViews[i]
                if(view.context.packageName=="com.duokan.phone.remotecontroller"){
                    val start=view.paddingStart;val end=view.paddingEnd;val top=view.paddingTop;val bottom=view.paddingBottom
                    view.background=originalBackgrounds[i]
                    if(view.paddingStart!=start || view.paddingEnd!=end || view.paddingTop!=top || view.paddingBottom!=bottom)
                        view.setPaddingRelative(start,top,end,bottom)
                }else view.background=originalBackgrounds[i]
            } catch (_: Throwable) {
            }
        }
        clearedViews.clear()
        originalBackgrounds.clear()
        for (state in actionBarSurfaces) {
            try {
                state.view.callMethod("setPrimaryBackground", state.primaryBackground)
            } catch (_: Throwable) {
            }
        }
        actionBarSurfaces.clear()
        val window = statusBarWindow
        if (statusBarColorSaved && window != null) {
            try {
                window.statusBarColor = originalStatusBarColor
            } catch (_: Throwable) {
            }
        }
        statusBarWindow = null
        statusBarColorSaved = false
    }

    private fun prepareTransparentStatusBar(activity: Activity) {
        try {
            val window: Window = activity.window ?: return
            if (!statusBarColorSaved) {
                statusBarWindow = window
                originalStatusBarColor = window.statusBarColor
                statusBarColorSaved = true
            }
            window.statusBarColor = Color.TRANSPARENT
        } catch (_: Throwable) {
        }
    }

    private fun clearActionBarSurfaces(activity: Activity, view: View?, depth: Int) {
        if (view == null || view === media || depth > 8 || fileOverlay?.isPageRoot(view) == true) return
        val idName = resourceEntryName(activity, view)
        val cls = view.javaClass.name.lowercase()

        val actionBarView = containsAny(
            idName,
            "action_bar_overlay_layout", "action_bar_container", "action_bar", "app_bar",
            "collapsing_toolbar", "support_action_bar")
            || cls.contains("actionbaroverlaylayout")
            || cls.contains("actionbarmovablelayout")
            || cls.contains("actionbarcontainer")
            || cls.contains("appbarlayout")
            || cls.contains("collapsingtoolbarlayout")
        if (actionBarView) {
            clear(view)
            clearMiuixPrimaryBackground(view, cls)
        }

        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                clearActionBarSurfaces(activity, view.getChildAt(i), depth + 1)
            }
        }
    }

    private fun clearMiuixPrimaryBackground(view: View, className: String) {
        if (!className.contains("actionbarcontainer")) return
        var saved: ActionBarSurface? = null
        for (state in actionBarSurfaces) {
            if (state.view === view) {
                saved = state
                break
            }
        }
        try {
            val current = view.callMethod("getPrimaryBackground")
            if (saved == null) {
                saved = ActionBarSurface(view, current as? Drawable)
                actionBarSurfaces.add(saved)
            }
            if (current != null) view.callMethod("setPrimaryBackground", null)
        } catch (_: Throwable) {
        }
    }

    private fun clearPageSurfaces(activity: Activity, view: View?, root: View, depth: Int) {
        if (com.ciallo.hyperbackground.hook.targets.securitycenter.home.SecurityHome.matches(activity)) {
            if (depth == 0 && root is ViewGroup)
                pageCleanup = com.ciallo.hyperbackground.hook.targets.securitycenter.home.SecurityHome.bind(root, pageCleanup, ::clear)
            return
        }

        if (view == null || view === media ||
            view.getAdditionalInstanceField(DialpadBackdropView.OWNED_VIEW_FIELD) == true ||
            activity.packageName == BackgroundContract.PACKAGE_PHONE && isTransientPopup(view)) return
        if (activity.packageName == BackgroundContract.PACKAGE_MMS) {
            val idName = resourceEntryName(activity, view.id)
            if (idName == "message_list" || idName == "message_list_animator" ||
                idName == "bottom_panel") return
        }
        if (view.visibility != View.VISIBLE || fileOverlay?.isPageRoot(view) == true) return
        if (view is ImageView && isPageImage(activity, view, root)) clearPageImage(view)
        if (isPageSurface(activity, view, root, depth)) clear(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                clearPageSurfaces(activity, view.getChildAt(i), root, depth + 1)
            }
        }
    }

    private fun isPageImage(activity: Activity, view: ImageView, root: View): Boolean {
        if (view.drawable == null) return false
        val width = maxOf(root.width, activity.resources.displayMetrics.widthPixels)
        val height = maxOf(root.height, activity.resources.displayMetrics.heightPixels)
        if (view.width < width * 0.72f || view.height < height * 0.32f) return false
        val name = resourceEntryName(activity, view.id)
        return containsAny(name, "background", "wallpaper", "backdrop", "mask", "surface") ||
            (view.width >= width * 0.90f && view.height >= height * 0.62f)
    }

    private fun clearPageImage(view: ImageView) {
        if (!clearedImages.contains(view)) {
            clearedImages.add(view)
            originalImages.add(view.drawable)
        }
        view.setImageDrawable(null)
    }

    private fun isPageSurface(activity: Activity, view: View, root: View, depth: Int): Boolean {
        if (view === root) return true
        val bg = view.background ?: return false
        val rootWidth = maxOf(root.width, activity.resources.displayMetrics.widthPixels)
        val rootHeight = maxOf(root.height, activity.resources.displayMetrics.heightPixels)
        val width = view.width
        val height = view.height
        val large = width >= (rootWidth * 0.72f).toInt() && height >= (rootHeight * 0.32f).toInt()
        val idName = resourceEntryName(activity, view.id)
        val pkg = activity.packageName

        if ("com.milink.service" == pkg
            && view is ViewGroup
            && width >= (rootWidth * 0.965f).toInt()
            && height >= (rootHeight * 0.05f).toInt()
            && !containsAny(idName, "card", "button", "switch", "checkbox", "icon", "image", "banner")
        ) return true

        if (isCardView(view)) return false
        val externalSettingsPage = BackgroundContract.PACKAGE_PHONE == pkg
            || BackgroundContract.PACKAGE_ACCOUNT == pkg
            || BackgroundContract.PACKAGE_THEME_MANAGER == pkg
            || BackgroundContract.PACKAGE_SECURITY_CENTER == pkg
            || BackgroundContract.PACKAGE_POWER_KEEPER == pkg
            || BackgroundContract.PACKAGE_MI_SETTINGS == pkg
        if (externalSettingsPage
            && view is ViewGroup
            && depth <= 8
            && width >= (rootWidth * 0.94f).toInt()
            && height >= (rootHeight * 0.15f).toInt()
            && !containsAny(idName, "card", "button", "switch", "checkbox", "icon", "image", "banner")
        ) return true

        if (externalSettingsPage
            && width >= (rootWidth * 0.5f).toInt()
            && height >= (rootHeight * 0.05f).toInt()
            && isOpaqueNeutralColorDrawable(bg)
        ) return true

        if (!large) return false

        // A large ImageView with a neutral opaque background is a valid surface;
        // clear only its background, never its image drawable.
        if (view is ImageView) return isOpaqueNeutralColorDrawable(bg)

        val cls = view.javaClass.name.lowercase()
        if (containsAny(idName, "card", "button", "switch", "checkbox", "icon", "avatar", "image", "banner", "header_card")) return false
        if (containsAny(cls, "cardview", "button", "switch", "checkbox")) return false

        if (containsAny(idName,
                "content", "container", "recycler", "list", "prefs", "preference",
                "nestedheader", "scroll", "fragment", "root", "main", "area", "panel")) return true
        if (containsAny(cls,
                "recyclerview", "nestedscrollview", "scrollview", "listview",
                "coordinatorlayout", "fragmentcontainerview", "viewpager")) return true

        return view is ViewGroup
            && width >= (rootWidth * 0.90f).toInt()
            && height >= (rootHeight * 0.62f).toInt()
    }

    private fun resourceEntryName(activity: Activity, id: Int): String {
        if (id == View.NO_ID || id == 0) return ""
        return try {
            activity.resources.getResourceEntryName(id).lowercase()
        } catch (_: Throwable) {
            ""
        }
    }

    private fun containsAny(value: String?, vararg needles: String): Boolean {
        if (value.isNullOrEmpty()) return false
        for (needle in needles) if (value.contains(needle)) return true
        return false
    }

    // 沿继承链识别 androidx CardView（含各厂商子类，如 com.miui.support.cardview.CardView），
    // 不直接引用 androidx.cardview，避免为一个判断引入编译期依赖。
    private fun isCardView(view: View): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null) {
            if ("androidx.cardview.widget.CardView" == type.name) return true
            type = type.superclass
        }
        return false
    }

    // Sample a copy so the live drawable bounds are not changed.
    private fun isOpaqueNeutralColorDrawable(bg: Drawable?): Boolean {
        if (bg == null) return false
        if (bg is ColorDrawable) return isOpaqueNeutral(bg.color)
        val state = bg.constantState
        val cached = if (state == null) null else sampledColors[state]
        val color = if (cached != null) cached else {
            val sampled = sampleDrawableColor(bg) ?: return false
            if (state != null) sampledColors[state] = sampled
            sampled
        }
        return isOpaqueNeutral(color)
    }

    private fun sampleDrawableColor(bg: Drawable): Int? {
        return try {
            val copy = (bg.constantState ?: return null).newDrawable().mutate()
            val bmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            copy.setBounds(0, 0, 1, 1)
            copy.draw(Canvas(bmp))
            val color = bmp.getPixel(0, 0)
            bmp.recycle()
            color
        } catch (_: Throwable) {
            null
        }
    }

    private fun isOpaqueNeutral(color: Int): Boolean {
        if (Color.alpha(color) != 255) return false
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val max = maxOf(r, maxOf(g, b))
        val min = minOf(r, minOf(g, b))
        return max - min <= 24
    }
}

private class ActionBarSurface(val view: View, val primaryBackground: Drawable?)
