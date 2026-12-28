package com.ciallo.hyperbackground.hook.appearance

import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.res.TypedArray
import android.util.AttributeSet
import android.util.TypedValue
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.appearance.MiuixPaletteConfig
import com.ciallo.hyperbackground.appearance.MiuixPaletteConfig.Entry
import com.ciallo.hyperbackground.appearance.MiuixPaletteConfig.Role
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import com.ciallo.hyperbackground.hook.runtime.bridge.log
import java.util.WeakHashMap

/** Theme palette, not a TextView traversal. Only explicit MIUIX text roles are
 * recognized; the shared on-surface token is accepted ONLY for a text attribute.
 * Each Resources instance resolves names once; no remote prefs access in drawing.
 */
internal object MiuixPaletteHook {
    private data class Snapshot(val enabled: Boolean, val colors: Map<Entry, Int>)
    private data class ResourceRoles(val roles: Map<Int, Entry>, val primaryAliases: Map<Int, Entry>)
    private val resources = WeakHashMap<Resources, ResourceRoles>()
    private val typedAttrs = WeakHashMap<TypedArray, IntArray>()
    @Volatile private var snapshot = Snapshot(false, emptyMap())
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var targetPackage: String? = null
    @Volatile private var hooksInstalled = false
    val enabled: Boolean get() = snapshot.enabled
    private val active: Boolean get() = enabled && snapshot.colors.isNotEmpty()

    // Resolved once. If an OEM changes this representation, leave its selectors intact.
    private val stateSpecs by lazy { runCatching {
        ColorStateList::class.java.getDeclaredField("mStateSpecs").apply { isAccessible = true }
    }.getOrNull() }
    private val stateColors by lazy { runCatching {
        ColorStateList::class.java.getDeclaredField("mColors").apply { isAccessible = true }
    }.getOrNull() }

    fun install(packageName: String?) {
        if (packageName.isNullOrEmpty() || listener != null) return
        targetPackage = packageName
        val prefs = HookRuntime.preferences()
        fun refresh() {
            snapshot = Snapshot(
                runCatching { prefs.getBoolean(MiuixPaletteConfig.ENABLED, false) }.getOrDefault(false),
                MiuixPaletteConfig.read(prefs),
            )
            if (active) installHooks()
        }
        refresh()
        listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (MiuixPaletteConfig.affects(key)) refresh()
        }.also(prefs::registerOnSharedPreferenceChangeListener)
    }

    @Synchronized
    private fun installHooks() {
        if (hooksInstalled) return
        hooksInstalled = true
        val int = Int::class.javaPrimitiveType!!
        val bool = Boolean::class.javaPrimitiveType!!
        // Direct Resources APIs, including the old one-argument overload.
        for (signature in listOf(arrayOf(int), arrayOf(int, Resources.Theme::class.java))) {
            installSafely("getColor") {
                hookMethod(Resources::class.java, "getColor", *signature, after = {
                    if (!active) return@hookMethod
                    val res = thisObject as? Resources ?: return@hookMethod
                    val id = args[0] as? Int ?: return@hookMethod
                    val entry = entry(res, id) ?: return@hookMethod
                    snapshot.colors[entry]?.let { setResult(it) }
                })
            }
            installSafely("getColorStateList") {
                hookMethod(Resources::class.java, "getColorStateList", *signature, after = {
                    if (!active) return@hookMethod
                    val res = thisObject as? Resources ?: return@hookMethod
                    val id = args[0] as? Int ?: return@hookMethod
                    val original = result as? ColorStateList ?: return@hookMethod
                    val entry = entry(res, id) ?: return@hookMethod
                    replace(original, entry)?.let { setResult(it) }
                })
            }
        }

        // XML inflation/style values bypass public Resources methods. Use resolved
        // resource IDs, including the primary alias only in a text-attribute slot.
        installSafely("TypedArray.getColor") {
            hookMethod(TypedArray::class.java, "getColor", int, int, after = {
                if (!active) return@hookMethod
                val ta = thisObject as? TypedArray ?: return@hookMethod
                val index = args[0] as? Int ?: return@hookMethod
                arrayEntry(ta, index)?.let { snapshot.colors[it] }?.let { setResult(it) }
            })
        }
        installSafely("TypedArray.getColorStateList") {
            hookMethod(TypedArray::class.java, "getColorStateList", int, after = {
                if (!active) return@hookMethod
                val ta = thisObject as? TypedArray ?: return@hookMethod
                val index = args[0] as? Int ?: return@hookMethod
                val original = result as? ColorStateList ?: return@hookMethod
                val entry = arrayEntry(ta, index) ?: return@hookMethod
                replace(original, entry)?.let { setResult(it) }
            })
        }
        for (signature in listOf(
            arrayOf(IntArray::class.java),
            arrayOf(int, IntArray::class.java),
            arrayOf(AttributeSet::class.java, IntArray::class.java, int, int),
        )) {
            installSafely("Theme.obtainStyledAttributes") {
                hookMethod(Resources.Theme::class.java, "obtainStyledAttributes", *signature, after = {
                    if (!active) return@hookMethod
                    val ta = result as? TypedArray ?: return@hookMethod
                    val attrs = args.firstOrNull { it is IntArray } as? IntArray ?: return@hookMethod
                    // Retain the framework's attribute array only while its pooled TypedArray is in use.
                    if (attrs.any(::isPrimaryTextAttr)) synchronized(typedAttrs) { typedAttrs[ta] = attrs }
                })
            }
        }
        installSafely("TypedArray.recycle") {
            hookMethod(TypedArray::class.java, "recycle", before = {
                val ta = thisObject as? TypedArray ?: return@hookMethod
                synchronized(typedAttrs) { typedAttrs.remove(ta) }
            })
        }
        installSafely("Theme.resolveAttribute") {
            hookMethod(Resources.Theme::class.java, "resolveAttribute", int, TypedValue::class.java, bool, after = {
                if (!active || result != true) return@hookMethod
                val theme = thisObject as? Resources.Theme ?: return@hookMethod
                val attr = args[0] as? Int ?: return@hookMethod
                val value = args[1] as? TypedValue ?: return@hookMethod
                // Do not replace XML selector references with a scalar color.
                if (value.type !in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) return@hookMethod
                val entry = entry(theme.resources, value.resourceId, isPrimaryTextAttr(attr)) ?: return@hookMethod
                snapshot.colors[entry]?.let { value.data = it; value.type = TypedValue.TYPE_INT_COLOR_ARGB8 }
            })
        }
    }

    private fun installSafely(name: String, block: () -> Unit) {
        runCatching(block).onFailure { log("[HyperBackground] MIUIX palette $name unavailable: $it") }
    }

    private fun isPrimaryTextAttr(attr: Int): Boolean =
        attr == android.R.attr.textColorPrimary || attr == android.R.attr.textColorPrimaryInverse ||
            attr == android.R.attr.textColor

    private fun arrayEntry(ta: TypedArray, index: Int): Entry? = runCatching {
        val id = ta.getResourceId(index, 0)
        val attr = synchronized(typedAttrs) { typedAttrs[ta]?.getOrNull(index) }
        entry(ta.resources, id, attr != null && isPrimaryTextAttr(attr))
    }.getOrNull()

    private fun entry(res: Resources, id: Int, primaryAttr: Boolean = false): Entry? {
        if (id == 0) return null
        val names = synchronized(resources) { resources.getOrPut(res) { resolve(res) } }
        return names.roles[id] ?: if (primaryAttr) names.primaryAliases[id] else null
    }

    private fun resolve(res: Resources): ResourceRoles {
        val pkg = targetPackage ?: return ResourceRoles(emptyMap(), emptyMap())
        val ids = mutableMapOf<Int, Entry>()
        val aliases = mutableMapOf<Int, Entry>()
        for (dark in listOf(false, true)) {
            val tone = if (dark) "dark" else "light"
            fun add(name: String, role: Role, into: MutableMap<Int, Entry> = ids) {
                val id = runCatching { res.getIdentifier(name, "color", pkg) }.getOrDefault(0)
                if (id != 0) into[id] = Entry(dark, role)
            }
            add("miuix_appcompat_text_color_primary_$tone", Role.PRIMARY)
            add("miuix_appcompat_secondary_text_$tone", Role.SECONDARY)
            add("miuix_appcompat_disabled_text_$tone", Role.DISABLED)
            if (ids.containsValue(Entry(dark, Role.PRIMARY))) {
                add("miuix_default_color_on_surface_$tone", Role.PRIMARY, aliases)
            }
        }
        return ResourceRoles(ids, aliases)
    }

    private fun replace(original: ColorStateList, entry: Entry): ColorStateList? {
        val colors = snapshot.colors
        val configured = colors[entry]
        if (!original.isStateful) return configured?.let(ColorStateList::valueOf)
        // Verified MIUIX selectors use a disabled state + normal state; preserve any
        // additional pressed/selected states and original alpha/contrast relationships.
        val disabled = colors[Entry(entry.dark, Role.DISABLED)]
        if (configured == null && disabled == null) return null
        return runCatching {
            @Suppress("UNCHECKED_CAST")
            val specs = stateSpecs?.get(original) as? Array<IntArray> ?: return null
            val old = stateColors?.get(original) as? IntArray ?: return null
            if (specs.size != old.size) return null
            val changed = old.mapIndexed { i, color ->
                val state = specs[i]
                when {
                    -android.R.attr.state_enabled in state -> disabled ?: color
                    state.isEmpty() || state.contentEquals(intArrayOf(android.R.attr.state_enabled)) ->
                        configured ?: color
                    // Leave additional OEM semantic states untouched.
                    else -> color
                }
            }.toIntArray()
            ColorStateList(specs, changed)
        }.getOrNull()
    }
}
