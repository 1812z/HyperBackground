package com.ciallo.hyperbackground.hook.materials.card

import com.ciallo.hyperbackground.hook.materials.glow.CardTouchGlow

import com.ciallo.hyperbackground.hook.materials.lifecycle.MaterialHookDomains

import com.ciallo.hyperbackground.hook.materials.liquid.LiquidCardDrawable
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_LIQUID
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.Log
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.Button
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_COLOR
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_FROST
import com.ciallo.hyperbackground.appearance.CARD_BACKGROUND_SOFT_GLASS
import com.ciallo.hyperbackground.appearance.ComponentKeys
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines.cloneAndTint
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines.installCardOutline
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines.materialCardRadius
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines.originalCardRadius
import com.ciallo.hyperbackground.hook.materials.card.CardOutlines.restoreCardOutline
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.TAG
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.module
import com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.palette
import com.ciallo.hyperbackground.hook.materials.render.DynamicFrostDrawable
import com.ciallo.hyperbackground.hook.materials.render.DynamicSoftGlassDrawable
import com.ciallo.hyperbackground.hook.materials.popup.DynamicPopupMaterialHook
import com.ciallo.hyperbackground.hook.materials.render.HyperLightSource
import io.github.libxposed.api.XposedInterface.ExceptionMode
import java.util.Collections
import java.util.WeakHashMap

internal interface CardTargetAdapter {
    fun matchesCard(view: View): Boolean
    fun ownsDescendant(view: View): Boolean
    fun release(view: View)
    fun featureInsets(view: View, original: Drawable?): android.graphics.Rect?
    fun record(view: View, inset: android.graphics.Rect?)
}

internal object StandaloneCardHooks {
    var targetAdapter: CardTargetAdapter? = null
    private val standaloneStates = Collections.synchronizedMap(WeakHashMap<View, StandaloneState>())
    /** Settings recommendation card owns a native rounded fill despite living inside a preference row. */
    private val explicitStandaloneCards = Collections.synchronizedMap(WeakHashMap<View, Unit>())
    private val standaloneWrite = ThreadLocal<Boolean>()
    // Only positively identified OEM rows are retained for a future hot enable.
    private val accentRows = Collections.synchronizedMap(WeakHashMap<View, Unit>())
    private const val ACCENT_ROW = "group:accent-row"

    internal class StandaloneState(
        var original: Drawable?,
        val originalClipToOutline: Boolean,
        var originalCardColor: ColorStateList?,
    ) {
        var originalPadding: Rect? = null
        var originalMinimumHeight: Int = 0
        var originalMinimumWidth: Int = 0
        var originalBackgroundTint: ColorStateList? = null
        var originalMeasuredHeight: Int = 0
        var originalForeground: Drawable? = null
        var appliedForeground: Drawable? = null
        var outlineProvider: ViewOutlineProvider? = null
        var outlineInstalled = false
        var outlineListener: View.OnLayoutChangeListener? = null
        var applied: Drawable? = null
        var signature: StandaloneSignature? = null
        var liquid: LiquidCardDrawable? = null
        var nativeAccent: NativeCardAccents.Overlay? = null
        var material = STANDALONE_MATERIAL_NONE
        var failureLogged = false
    }

    internal data class StandaloneSignature(
        val paletteHash: Int,
        val night: Boolean,
        val originalIdentity: Int,
        val rowOnly: Boolean,
    )

    fun clearForDisable() {
        val tracked = synchronized(standaloneStates) {
            standaloneStates.entries.map { it.key to it.value }.also { standaloneStates.clear() }
        }
        tracked.forEach { (view, state) -> runCatching { restoreStandalone(view, state) } }
        targetAdapter = null
        explicitStandaloneCards.clear()
        accentRows.clear()
        standaloneWrite.remove()
    }

    fun refresh() {
        val standalone = synchronized(standaloneStates) { standaloneStates.keys.toList() }
        (standalone + synchronized(accentRows) { accentRows.keys.toList() }).distinct().forEach(::applyStandalone)
    }

    /** Bind the actual rounded `line_layout`, not the transparent preference row or its items. */
    internal fun installSettingsRecommendationCard(classLoader: ClassLoader) {
        val type = classLoader.loadClass("com.android.settings.recommend.RecommendPreference")
        val method = type.getDeclaredMethod("onBindView", View::class.java)
        method.isAccessible = true
        MaterialHookDomains.card.hook(module, method).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:settings-recommendation").intercept { chain ->
                val result = chain.proceed()
                val row = chain.getArg(0) as? View
                if (row != null) {
                    val id = row.resources.getIdentifier("line_layout", "id", "com.android.settings")
                    val card = if (id != 0) row.findViewById<View>(id) else null
                    if (card != null && card.background != null) {
                        explicitStandaloneCards[card] = Unit
                        if (card.isAttachedToWindow) {
                            val generation = MaterialHookDomains.card.generation
                            card.post {
                                if (MaterialHookDomains.card.isCurrent(generation)) applyStandalone(card)
                            }
                        }
                    }
                }
                result
            }
    }

    internal fun installStandaloneCards(classLoader: ClassLoader) {
        val attach = View::class.java.declaredMethods.firstOrNull {
            it.name == "dispatchAttachedToWindow" && it.parameterCount == 2
        } ?: error("View.dispatchAttachedToWindow not found")
        attach.isAccessible = true
        MaterialHookDomains.card.hook(module, attach).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:standalone-attach").intercept { chain ->
                val result = chain.proceed()
                (chain.thisObject as? View)?.let(::applyStandalone)
                result
            }

        View::class.java.declaredMethods.firstOrNull {
            it.name == "dispatchDetachedFromWindow" && it.parameterCount == 0
        }?.apply { isAccessible = true }?.let { detach ->
            MaterialHookDomains.card.hook(module, detach).setExceptionMode(ExceptionMode.PROTECTIVE)
                .setId("dynamic-cards:standalone-detach").intercept { chain ->
                    val view = chain.thisObject as? View
                    val state = view?.let { synchronized(standaloneStates) { standaloneStates[it] } }
                    if (view != null && state != null) {
                        if (view.background === state.applied) restoreStandalone(view, state)
                        else clearStandaloneMaterial(view, state)
                        synchronized(standaloneStates) { standaloneStates.remove(view) }
                        accentRows.remove(view)
                    }
                    chain.proceed()
                }
        }

        // Some feature sessions replace their card drawable after inflation. Treat that new
        // drawable as the native original, then re-apply the selected mode on the next frame.
        val setBackground = View::class.java.getMethod("setBackground", Drawable::class.java)
        MaterialHookDomains.card.hook(module, setBackground).setExceptionMode(ExceptionMode.PROTECTIVE)
            .setId("dynamic-cards:standalone-background").intercept { chain ->
                if (standaloneWrite.get() == true) return@intercept chain.proceed()
                val view = chain.thisObject as? View
                val previous = view?.let { synchronized(standaloneStates) { standaloneStates[it] } }
                val result = chain.proceed()
                if (view != null && previous != null && view.background !== previous.applied) {
                    // Recycler rebound the holder, including setBackground(null). Never put
                    // the previous device's saved blue layer onto the newly bound row.
                    clearStandaloneMaterial(view, previous)
                    restoreCardOutline(view, previous)
                    synchronized(standaloneStates) { standaloneStates.remove(view) }
                    accentRows.remove(view)
                }
                if (view != null && standaloneTarget(view) != null) {
                    val state = standaloneState(view)
                    restoreCardOutline(view, state)
                    if (state.applied !== view.background) state.original = view.background
                    state.originalForeground = view.foreground
                    state.applied = null
                    state.signature = null
                    if (palette.forContext(view.context).enabledFor(HookRuntime.targetPackage) && view.isAttachedToWindow) {
                        // 同步应用：绑定/布局栈内还没 draw，材质能赶在首帧前就位；
                        // 推迟到 post 会让刚写入的原生面先绘制一帧（蓝牙页进入时闪白块）。
                        applyStandalone(view)
                    }
                } else if (view != null &&
                    CardSurfaceDetector.probe(view) == CardSurfaceDetector.REASON_GROUP_LIST_ROW
                ) {
                    // A recycled list item may have been treated as a standalone card
                    // before its parent was attached. Keep the host's newly bound background.
                    val state = synchronized(standaloneStates) { standaloneStates[view] }
                    if (state != null) {
                        clearStandaloneMaterial(view, state)
                        restoreCardOutline(view, state)
                        val stillApplied = state.applied === view.background
                        if (stillApplied) {
                            withStandaloneWrite { view.background = state.original }
                        }
                        if (stillApplied) {
                            view.clipToOutline = state.originalClipToOutline
                        }
                        synchronized(standaloneStates) { standaloneStates.remove(view) }
                    }
                }
                result
            }
    }

    private fun applyStandalone(view: View) {
        val tracked = synchronized(standaloneStates) { standaloneStates[view] }
        val target = standaloneTarget(view)
        if (target == null) {
            // 曾经接管过、但现在已经不是独立卡片的行（蓝牙可用设备行、列表中曾连接过的设备）：
            // 撤掉我们的材质，原生表面以系统最后一次绑定写入的状态为准。
            if (tracked != null &&
                CardSurfaceDetector.probe(view) == CardSurfaceDetector.REASON_GROUP_LIST_ROW
            ) {
                if (tracked.applied === view.background) releaseStandalone(view, tracked)
                else {
                    clearStandaloneMaterial(view, tracked)
                    restoreCardOutline(view, tracked)
                }
                synchronized(standaloneStates) { standaloneStates.remove(view) }
            } else if (tracked != null) releaseStandalone(view, tracked)
            return
        }
        val state = tracked ?: standaloneState(view)
        val colors = palette.forContext(view.context)
        if (!colors.enabledFor(HookRuntime.targetPackage)) {
            restoreStandalone(view, state)
            return
        }
        if (!view.isAttachedToWindow) return

        val night = view.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
            Configuration.UI_MODE_NIGHT_YES
        val signature = StandaloneSignature(
            colors.hashCode(),
            night,
            System.identityHashCode(state.original),
            target == ACCENT_ROW,
        )
        if (state.signature == signature && state.applied === view.background) return

        clearStandaloneMaterial(view, state)
        restoreCardOutline(view, state)
        if (view.foreground !== state.originalForeground) state.originalForeground = view.foreground
        val dark = night && !colors.darkFollowsLight
        val density = view.resources.displayMetrics.density
        val applied = when (colors.mode) {
            CARD_BACKGROUND_COLOR -> {
                val color = if (dark) colors.dark else colors.light
                prepareStandaloneBackground(view, state, color, state.originalClipToOutline).also { ready ->
                    if (ready) installCardOutline(view, state)
                }
            }
            CARD_BACKGROUND_LIQUID -> {
                val config = if (dark) colors.darkLiquidGlass else colors.lightLiquidGlass
                val radius = materialCardRadius(view, state) ?: 0f
                val lens = LiquidCardDrawable(view, config, radius)
                state.liquid = lens
                setStandaloneBackground(view, lens, true)
                installCardOutline(view, state)
                true
            }
            CARD_BACKGROUND_FROST -> {
                val color = if (dark) colors.darkFrost else colors.lightFrost
                if (!prepareStandaloneBackground(view, state, color, true)) false else {
                    val ready = withStandaloneWrite {
                        DynamicFrostDrawable.applyToView(
                            view,
                            if (dark) colors.darkBlur else colors.lightBlur,
                            density,
                        )
                    }
                    if (ready) state.material = STANDALONE_MATERIAL_FROST
                    if (ready) installCardOutline(view, state)
                    ready
                }
            }
            CARD_BACKGROUND_SOFT_GLASS -> {
                val color = if (dark) colors.darkFrost else colors.lightFrost
                val config = if (dark) colors.darkGlass else colors.lightGlass
                val tintColor = DynamicSoftGlassDrawable.materialTintColor(color, config)
                val source = state.original
                val shapes = if (colors.preserveCardAccent) NativeCardAccents.shapes(view, source) else null
                val themedAccent = if (colors.preserveCardAccent && shapes == null)
                    NativeCardAccents.themeFill(view, source, state.originalCardColor, Color.TRANSPARENT) else null
                val rowOnly = shapes != null && target == ACCENT_ROW
                val prepared = if (source != null && (shapes != null || themedAccent != null)) {
                    val radius = if (rowOnly) originalCardRadius(view, source) ?: 0f else materialCardRadius(view, state) ?: 0f
                    val overlay = NativeCardAccents.Overlay(
                        source, shapes, themedAccent, tintColor, config, night, rowOnly, radius
                    )
                    state.nativeAccent = overlay
                    setStandaloneBackground(view, overlay, if (rowOnly) state.originalClipToOutline else true)
                    overlay.bind()
                    module.log(Log.DEBUG, TAG, "Accent material bound: connectedLayer=${shapes != null} rowOnly=$rowOnly sourceAlpha=${shapes?.on?.alpha ?: -1} follow=${HyperLightSource.current(config) != null}")
                    true
                } else prepareStandaloneBackground(view, state, tintColor, true)
                if (rowOnly) true // The group already supplies glass; never blur the whole group twice.
                else if (!prepared) false else {
                    val ready = withStandaloneWrite {
                        DynamicSoftGlassDrawable.applyToView(
                            view,
                            config,
                            density,
                        )
                    }
                    if (ready) {
                        state.material = STANDALONE_MATERIAL_GLASS
                        installCardOutline(view, state)
                        if (config.touchGlow) CardTouchGlow.bind(view, config,
                            radius = materialCardRadius(view, state) ?: 0f)
                    }
                    // If native glass is unavailable, retain the scoped emphasis as a transparent
                    // overlay instead of silently replacing it with an unrelated blank fill.
                    if (!ready && state.nativeAccent != null) {
                        state.nativeAccent?.transparentFallback = true
                        installCardOutline(view, state)
                        true
                    } else ready
                }
            }
            else -> false
        }

        if (!applied) {
            clearStandaloneMaterial(view, state)
            if (!prepareStandaloneBackground(view, state, Color.TRANSPARENT, state.originalClipToOutline)) {
                setStandaloneBackground(view, ColorDrawable(Color.TRANSPARENT), state.originalClipToOutline)
            }
            installCardOutline(view, state)
            if (!state.failureLogged) {
                state.failureLogged = true
                module.log(
                    Log.WARN,
                    TAG,
                    "Standalone card $target cannot use mode=${colors.mode}; using transparent fallback",
                )
            }
        } else {
            state.failureLogged = false
        }
        state.applied = view.background
        state.signature = signature
        view.invalidate()
    }

    private fun restoreStandalone(view: View, state: StandaloneState) {
        targetAdapter?.release(view)
        if (state.applied == null && state.material == STANDALONE_MATERIAL_NONE) return
        clearStandaloneMaterial(view, state)
        restoreCardOutline(view, state)
        withStandaloneWrite {
            view.background = state.original
            if (view is Button) view.backgroundTintList = state.originalBackgroundTint
            if (view is Button) view.minimumHeight = state.originalMinimumHeight
            restoreCardBackgroundColor(view, state.originalCardColor)
            view.clipToOutline = state.originalClipToOutline
        }
        state.applied = null
        state.signature = null
        state.failureLogged = false
        view.invalidate()
    }

    /**
     * Drop our material from a view that stopped being a standalone card. Unlike [restoreStandalone]
     * the saved highlight layer is discarded rather than put back: the view now belongs to the
     * surrounding group card and the native surface was already re-created by the latest bind.
     */
    private fun releaseStandalone(view: View, state: StandaloneState) {
        targetAdapter?.release(view)
        if (state.applied == null && state.material == STANDALONE_MATERIAL_NONE) return
        clearStandaloneMaterial(view, state)
        restoreCardOutline(view, state)
        withStandaloneWrite {
            // CardView rows keep the very same background object, so skip the setter: writing it
            // back would only re-enter the host's background hooks for a no-op change.
            if (view.background !== state.original) view.background = state.original
            if (view is Button) view.backgroundTintList = state.originalBackgroundTint
            if (view is Button) view.minimumHeight = state.originalMinimumHeight
            restoreCardBackgroundColor(view, state.originalCardColor)
            view.clipToOutline = state.originalClipToOutline
        }
        state.applied = null
        state.signature = null
        state.failureLogged = false
        view.invalidate()
    }

    private fun clearStandaloneMaterial(view: View, state: StandaloneState) {
        state.nativeAccent?.close()
        state.nativeAccent = null
        CardTouchGlow.unbind(view)
        state.liquid?.dispose(); state.liquid = null
        when (state.material) {
            STANDALONE_MATERIAL_FROST -> DynamicFrostDrawable.clearFromView(view)
            STANDALONE_MATERIAL_GLASS -> DynamicSoftGlassDrawable.clearFromView(view)
        }
        state.material = STANDALONE_MATERIAL_NONE
    }

    private fun standaloneState(view: View): StandaloneState = synchronized(standaloneStates) {
        standaloneStates.getOrPut(view) {
            StandaloneState(view.background, view.clipToOutline, cardBackgroundColor(view)).apply {
                originalForeground = view.foreground
                originalPadding = Rect(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom)
                originalMinimumHeight = view.minimumHeight
                originalMinimumWidth = view.minimumWidth
                if (view is Button) {
                    originalBackgroundTint = view.backgroundTintList
                    originalMeasuredHeight = maxOf(view.height, view.background?.minimumHeight ?: 0)
                }
            }
        }
    }

    /**
     * 独立卡片路由的入口，返回一个稳定的 key（`null` = 这一行不该被接管）。
     *
     * 纯动态：完全不看资源 id / 类名 / 包名，只看这一行**自己画了什么面**
     * （[CardSurfaceDetector]），因此换页面、换 apk、换机型都不需要再适配。
     */
    /** A verified target adapter can enroll a native rounded surface before its first frame. */
    internal fun registerBoundCard(view: View) {
        explicitStandaloneCards[view] = Unit
        if (view.isAttachedToWindow) applyStandalone(view)
    }

    /** Transfer only the active material lease; retain the native registration so ordinary
     * detection still applies if the user later disables BottomSheet scope. */
    internal fun yieldToSheet(view: View) {
        synchronized(standaloneStates) { standaloneStates.remove(view) }?.let { restoreStandalone(view,it) }
        accentRows.remove(view)
    }

    internal fun releaseBoundCard(view: View) {
        explicitStandaloneCards.remove(view)
        synchronized(standaloneStates) { standaloneStates.remove(view) }?.let { restoreStandalone(view,it) }
        accentRows.remove(view)
    }

    private fun standaloneTarget(view: View): String? {
        if (HookRuntime.targetPackage == "com.android.contacts" && com.ciallo.hyperbackground.hook.targets.contacts.BusinessHallTabs.owns(view)) return null
        if (targetAdapter?.ownsDescendant(view) == true) return null
        if (HookRuntime.targetPackage == "com.android.mms" && com.ciallo.hyperbackground.hook.targets.messaging.MmsVerificationCards.owns(view)) return null
        if (com.ciallo.hyperbackground.hook.targets.filemanager.FileBrowseMaterials.owns(view)) return null
        if (com.ciallo.hyperbackground.hook.targets.notes.NotesMaterials.owns(view)) return null
        if (com.ciallo.hyperbackground.hook.targets.remote.RemotePanelMaterials.owns(view)) return null
        if(com.ciallo.hyperbackground.hook.materials.dialog.SheetMaterialOwner.owns(view)) return null
        if (com.ciallo.hyperbackground.hook.materials.bar.FloatingNavMaterial.owns(view)) return null
        if (HookRuntime.targetPackage == "com.android.deskclock" &&
            com.ciallo.hyperbackground.hook.targets.clock.ClockAlarmPanel.owns(view)) return null
        if (view is com.ciallo.hyperbackground.hook.targets.calculator.CalculatorMaterials.Plate ||
            (HookRuntime.targetPackage == "com.miui.calculator" &&
                com.ciallo.hyperbackground.hook.targets.calculator.CalculatorKeyGlass.owns(view))) return null
        val colors = palette.forContext(view.context)
        val standalone = colors.enabledFor(HookRuntime.targetPackage, ComponentKeys.STANDALONE_CARD)
        if (standalone && targetAdapter?.matchesCard(view) == true)
            return CardSurfaceDetector.key(view)
        // A hot switch from the former flat/glass background to accent must inspect the
        // saved native source, not the module's own current replacement.
        val tracked = synchronized(standaloneStates) { standaloneStates[view] }
        val source = if (tracked?.applied != null && tracked.applied === view.background)
            tracked.original else view.background
        if (source is android.graphics.drawable.LayerDrawable && NativeCardAccents.shapes(view, source) != null) {
            accentRows[view] = Unit
            val reason = CardSurfaceDetector.probe(view)
            if (reason == CardSurfaceDetector.REASON_GROUP_LIST_ROW ||
                reason == CardSurfaceDetector.REASON_OUTER_CARD_SURFACE) {
                val inGroup = reason == CardSurfaceDetector.REASON_GROUP_LIST_ROW &&
                    colors.enabledFor(HookRuntime.targetPackage, ComponentKeys.GROUP_CARD)
                val parentOwned = reason == CardSurfaceDetector.REASON_OUTER_CARD_SURFACE &&
                    generateSequence(view.parent as? View) { it.parent as? View }.take(6).any { parent ->
                        synchronized(standaloneStates) { standaloneStates[parent]?.applied === parent.background &&
                            standaloneStates[parent]?.applied != null }
                    }
                return if (colors.preserveCardAccent && colors.mode == CARD_BACKGROUND_SOFT_GLASS &&
                    (inGroup || parentOwned)) ACCENT_ROW else null
            }
            // A disconnected row can have zero visible fill while its native animator
            // still owns the same gradient and will reveal it again on connect.
            if (colors.preserveCardAccent && standalone && reason == CardSurfaceDetector.REASON_TRANSPARENT_SURFACE)
                return CardSurfaceDetector.key(view)
        }
        if (!standalone) return null
        if (DynamicPopupMaterialHook.owns(view)) return null
        if (explicitStandaloneCards.containsKey(view)) return CardSurfaceDetector.key(view)
        // The suspended action menu has its own material route and scope switch.
        if (view.javaClass.name == "miuix.appcompat.internal.view.menu.action.ResponsiveActionMenuView") return null
        // MIUIX search owns its material and alpha animation; do not repaint it as a card on resize.
        if (isSearchSurface(view)) return null
        val reason = CardSurfaceDetector.probe(view)
        if (reason != null) {
            return null
        }
        // Settings draws its mode illustrations as rounded backgrounds. Soft glass
        // would replace the light illustration with a sample of the wallpaper.
        if (colors.mode == CARD_BACKGROUND_SOFT_GLASS &&
            HookRuntime.targetPackage == "com.android.settings" && view.id > 0
        ) {
            when (runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()) {
                "light_mode_view", "dark_mode_view",
                "light_mode_outer_view", "dark_mode_outer_view" -> return null
            }
        }
        return CardSurfaceDetector.key(view)
    }

    private fun isSearchSurface(view: View): Boolean {
        var current: View? = view
        repeat(6) {
            val node = current ?: return false
            val type = node.javaClass.name
            if (type.contains("SearchModeStubView") || type.contains("SearchActionModeView") ||
                type.contains("SearchView")) return true
            val name = runCatching {
                if (node.id == View.NO_ID || node.id == 0) null
                else node.resources.getResourceEntryName(node.id)
            }.getOrNull()
            if (name == "search_mode_stub" || name == "search_container" ||
                name == "search_panel" || name == "search_view" || name == "search_bar"
            ) return true
            current = node.parent as? View
        }
        return false
    }


    private fun prepareStandaloneBackground(
        view: View,
        state: StandaloneState,
        color: Int,
        clipToOutline: Boolean,
    ): Boolean {
        // A cloned selector/layer may keep an oversized inner rounded fill even when
        // the View's glass outline is correct. Draw the tint through the native card's
        // own round-rect radius instead of tinting every inner layer indiscriminately.
        val drawable = materialCardRadius(view, state)?.let { radius ->
            GradientDrawable().apply {
                setColor(color)
                cornerRadius = radius
            }
        } ?: cloneAndTint(view, state.original, color) ?: return false
        setStandaloneBackground(view, drawable, clipToOutline)
        return true
    }

    private fun cardBackgroundColor(view: View): ColorStateList? = runCatching {
        view.javaClass.getMethod("getCardBackgroundColor").invoke(view) as? ColorStateList
    }.getOrNull()

    private fun setCardBackgroundColor(view: View, color: Int): Boolean = runCatching {
        // A previously applied drawable tint would override CardView's internal base color.
        // Clear it before switching styles or restoring the native ColorStateList.
        view.background?.setTintList(null)
        view.javaClass.getMethod("setCardBackgroundColor", Int::class.javaPrimitiveType!!)
            .invoke(view, color)
        true
    }.getOrDefault(false)

    private fun restoreCardBackgroundColor(view: View, color: ColorStateList?) {
        color ?: return
        view.background?.setTintList(null)
        val restored = runCatching {
            view.javaClass.getMethod("setCardBackgroundColor", ColorStateList::class.java)
                .invoke(view, color)
        }.isSuccess
        if (!restored) setCardBackgroundColor(view, color.defaultColor)
    }

    internal fun cloneDrawable(view: View, source: Drawable?): Drawable? = runCatching {
        source?.constantState?.newDrawable(view.resources, view.context.theme)?.mutate()
            ?: source?.constantState?.newDrawable()?.mutate()
    }.getOrNull()

    private fun setStandaloneBackground(view: View, drawable: Drawable, clipToOutline: Boolean) {
        val state = synchronized(standaloneStates) { standaloneStates[view] }
        val inset = targetAdapter?.featureInsets(view,state?.original)
        targetAdapter?.record(view,inset)
        withStandaloneWrite {
            view.background = if (inset == null) drawable else
                android.graphics.drawable.InsetDrawable(drawable,inset.left,inset.top,inset.right,inset.bottom)
            if (inset != null) state?.originalPadding?.let { view.setPadding(it.left,it.top,it.right,it.bottom) }
            if (view is Button) synchronized(standaloneStates) { standaloneStates[view] }?.let { state ->
                state.originalPadding?.let { view.setPadding(it.left, it.top, it.right, it.bottom) }
                view.minimumWidth = state.originalMinimumWidth
                view.backgroundTintList = null
                // WRAP_CONTENT Buttons can derive their height from the native drawable's
                // intrinsic/minimum height, which disappears when replacing the drawable.
                view.minimumHeight = maxOf(state.originalMinimumHeight, state.originalMeasuredHeight)
            }
            view.clipToOutline = clipToOutline
        }
    }

    internal inline fun <T> withStandaloneWrite(block: () -> T): T {
        val previous = standaloneWrite.get()
        standaloneWrite.set(true)
        return try {
            block()
        } finally {
            if (previous == true) standaloneWrite.set(true) else standaloneWrite.remove()
        }
    }

    /**
     * 布局完成时机。attach / inflate 阶段 `width == 0`，[CardSurfaceDetector.probe] 必然早退成
     * `too-small`，通用路由形同虚设；这里在真实尺寸写回的那一刻补判一次。
     *
     * 由 [DynamicCardMaterialHook] 的 `View.onSizeChanged` hook 调用。
     */
    internal fun onViewLaidOut(view: View) {
        if (view.width <= 0 || view.height <= 0) return
        // A live theme change can turn a tracked card back to system or change its material.
        // applyStandalone already short-circuits unchanged signatures.
        if (synchronized(standaloneStates) { standaloneStates[view] }?.applied != null) {
            applyStandalone(view)
            return
        }
        if (!palette.forContext(view.context).enabledFor(HookRuntime.targetPackage)) return
        if (standaloneTarget(view) == null) return
        // 同步接管：此刻尚未 draw，材质随本帧一起生效，原生面不会先画出去闪一帧。
        applyStandalone(view)
    }

    private const val STANDALONE_MATERIAL_NONE = 0
    private const val STANDALONE_MATERIAL_FROST = 1
    private const val STANDALONE_MATERIAL_GLASS = 2
}
