package com.ciallo.hyperbackground.hook.targets.settings.modules

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.EditText
import android.text.TextWatcher
import android.text.Editable
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.Gravity
import android.text.InputType
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.BuildConfig
import com.ciallo.hyperbackground.background.config.ModuleEntryConfig
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.callMethod
import com.ciallo.hyperbackground.hook.runtime.bridge.hookMethod
import com.ciallo.hyperbackground.hook.runtime.discovery.VerifiedMethodCache
import com.ciallo.hyperbackground.hook.targets.settings.SettingsHeaderBinding
import com.ciallo.hyperbackground.ui.modules.ModuleCatalog
import kotlinx.coroutines.*
import org.luckypray.dexkit.DexKitBridge
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.security.SecureRandom
import java.util.WeakHashMap

/** A native Settings-owned fragment, using the ordinary OEM SubSettings route. The
 * original fragment checks, callers, Back dispatch and security gateways remain untouched. */
internal object ModuleEntryNative {
    private const val SETTINGS = "com.android.settings"
    private const val CARRIER = "$SETTINGS.MiuiSettingsPreferenceFragment"
    private const val SUB_SETTINGS = "$SETTINGS.SubSettings"
    private const val TOKEN_KEY = "com.ciallo.hyperbackground.native_module_nonce"
    private const val TTL = 10_000L
    private val nonce = EntryNonce(SecureRandom())
    @Volatile private var ready = false
    fun available() = ready
    private fun enabled() = HookRuntime.preferences().getBoolean(ModuleEntryConfig.ENABLED, false)
    private val warmScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val warming = java.util.concurrent.atomic.AtomicBoolean()
    fun warm(context: Context) {
        if (!enabled() || !warming.compareAndSet(false, true)) return
        val app = context.applicationContext
        warmScope.launch {
            try { ModuleCatalog(app).load() } catch (_: Exception) {} finally { warming.set(false) }
        }
    }

    fun install(host: Class<*>, loader: ClassLoader, binding: SettingsHeaderBinding) {
        fun restore(names: List<String>): NativePlan? = runCatching {
            require(names.size == 1)
            val click = host.getDeclaredMethod(names[0], binding.model, Int::class.javaPrimitiveType)
            require(click.returnType == Void.TYPE && !Modifier.isStatic(click.modifiers))
            val carrier = Class.forName(CARRIER, false, loader)
            val sub = Class.forName(SUB_SETTINGS, false, loader)
            val fragment = Class.forName("androidx.preference.PreferenceFragmentCompat", false, loader)
            require(carrier.classLoader === host.classLoader && fragment.isAssignableFrom(carrier) &&
                !Modifier.isAbstract(carrier.modifiers) && carrier.declaredMethods.isEmpty())
            carrier.getDeclaredConstructor()
            require(sub.classLoader === host.classLoader && Activity::class.java.isAssignableFrom(sub))
            NativePlan(click, carrier, sub, loader)
        }.getOrNull()

        VerifiedMethodCache.resolveNames("settings-native-module-page-v1", { true }, ::restore, {
            System.loadLibrary("dexkit")
            DexKitBridge.create(loader, false).use { dex ->
                val click = dex.getClassData(host)?.methods?.singleOrNull {
                    it.returnTypeName == "void" && it.paramTypeNames == listOf(binding.model.name, "int") &&
                        "onHeaderClick: jump to addAccount page" in it.usingStrings &&
                        it.invokes.any { m -> m.className == "$SETTINGS.core.SubSettingLauncher" && m.name == "launch" }
                } ?: return@use null
                val sub = Class.forName(SUB_SETTINGS, false, loader)
                val check = dex.getClassData(sub)?.methods?.singleOrNull {
                    it.paramTypeNames == listOf("java.lang.String") && it.returnTypeName == "boolean" &&
                        "Launching fragment " in it.usingStrings
                } ?: return@use null
                // The stock internal page's fragment predicate exists. Never hook it or
                // force the result; all checks still run at normal activity launch.
                require(check.className == SUB_SETTINGS)
                listOf(click.name)
            }
        }) { plan ->
            plan.attach()
            hookMethod(plan.click, before = {
                val header = args.getOrNull(0) ?: return@hookMethod
                if (!binding.model.isInstance(header) || binding.id.getLong(header) != ModuleDirectoryHeader.ID) return@hookMethod
                if (!enabled() || thisObject !is Activity) { setResult(null); return@hookMethod }
                val token = nonce.issue(SystemClock.elapsedRealtime())
                val details = Bundle().apply { putString(TOKEN_KEY, token) }
                val intent = Intent(Intent.ACTION_MAIN)
                    .setComponent(ComponentName(SETTINGS, SUB_SETTINGS))
                    .putExtra(":settings:show_fragment", CARRIER)
                    .putExtra(":settings:show_fragment_args", details)
                    .putExtra(":settings:show_fragment_title", ModuleDirectoryHeader.currentTitle())
                    .putExtra(":settings:is_second_layer_page", true)
                // The original header handler now uses its normal startSplitActivityIfNeed path.
                binding.intent.set(header, intent)
            })
            ready = true
        }
    }

    private class NativePlan(val click: Method, val carrier: Class<*>, val sub: Class<*>, val loader: ClassLoader) {
        private val sessions = WeakHashMap<Any, Session>()
        private val category = Class.forName("miuix.preference.PreferenceCategory", false, loader).getConstructor(Context::class.java, android.util.AttributeSet::class.java)
        private data class SearchHost(val view: View, val edit: EditText, val watcher: TextWatcher, val saved: List<Pair<View, FrameLayout.LayoutParams>>) {
            fun remove() { edit.removeTextChangedListener(watcher); (view.parent as? ViewGroup)?.removeView(view); saved.forEach { (v,p) -> v.layoutParams = p } }
        }
        private class Session(val scope: CoroutineScope, val group: Any, val hint: Any) {
            val items = mutableListOf<Pair<com.ciallo.hyperbackground.ui.modules.ModuleRow, Any>>()
            var query = ""
            var search: SearchHost? = null
            var loaded = false
            var opening = false
            fun filter() {
                val prefs = HookRuntime.preferences()
                val only = prefs.getBoolean(ModuleEntryConfig.WHITELIST_ENABLED, false)
                val allowed = prefs.getStringSet(ModuleEntryConfig.WHITELIST, emptySet()).orEmpty()
                var shown = 0
                items.forEach { (row, item) ->
                    val visible = ModuleEntryConfig.allows(row.packageName, only, allowed) && ModuleEntryConfig.matches(row.label, query)
                    if (visible) shown++
                    item.callMethod("setVisible", visible)
                }
                hint.callMethod("setVisible", loaded && shown == 0)
            }
            fun close() { search?.remove(); search = null; scope.cancel() }
        }
        private val pref = Class.forName("androidx.preference.Preference", false, loader)
        private val listener = Class.forName("androidx.preference.Preference\$OnPreferenceClickListener", false, loader)
        private val constructor = pref.getConstructor(Context::class.java)
        private val onClick = pref.getMethod("setOnPreferenceClickListener", listener)
        fun attach() {
            hookMethod(carrier, "onCreate", Bundle::class.java) {
                val fragment = thisObject ?: return@hookMethod
                if (fragment.javaClass !== carrier || !enabled()) return@hookMethod
                val activity = fragment.callMethod("getActivity") as? Activity ?: return@hookMethod
                if (activity.javaClass !== sub) return@hookMethod
                val arguments = fragment.callMethod("getArguments") as? Bundle ?: return@hookMethod
                val token = arguments.getString(TOKEN_KEY) ?: return@hookMethod
                if (!nonce.consume(token, SystemClock.elapsedRealtime(), TTL)) return@hookMethod
                arguments.remove(TOKEN_KEY)
                runCatching { populate(fragment, activity) }
            }
            hookMethod(carrier, "onViewCreated", View::class.java, Bundle::class.java) {
                val fragment = thisObject ?: return@hookMethod
                val session = sessions[fragment] ?: return@hookMethod
                val activity = fragment.callMethod("getActivity") as? Activity ?: return@hookMethod
                runCatching { attachSearch(fragment, activity, session) }
            }
            hookMethod(carrier, "onResume") {
                thisObject?.let { sessions[it]?.filter() }
            }
            hookMethod(carrier, "onDestroyView") {
                thisObject?.let { sessions[it]?.let { session -> session.search?.remove(); session.search = null } }
            }
            hookMethod(carrier, "onDestroy") {
                val fragment = thisObject ?: return@hookMethod
                if (fragment.javaClass === carrier) sessions.remove(fragment)?.close()
            }
        }

        private fun string(activity: Activity, id: Int, fallback: String): String = runCatching {
            activity.packageManager.getResourcesForApplication(BuildConfig.APPLICATION_ID).getString(id)
        }.getOrDefault(fallback)

        /** Stock MIUIX search edit layout, above the scrolling Preference list. The native
         * EditText owns focus, IME, clear affordance, and Back. Never intercept the Back gesture. */
        private fun attachSearch(fragment: Any, activity: Activity, session: Session) {
            if (session.search != null) return
            val root = fragment.callMethod("getView") as? ViewGroup ?: return
            var scroll = fragment.callMethod("getListView") as? View ?: return
            var parent = scroll.parent
            // The real Settings list root is a FrameLayout holding the SpringBackLayout.
            // Use only this exact verified resource shape; do not reparent or resize unrelated content.
            while (parent is ViewGroup && parent !== root && scroll.id != android.R.id.list_container) {
                scroll = parent; parent = scroll.parent
            }
            val frame = scroll.parent as? FrameLayout ?: return
            if (scroll.id != android.R.id.list_container || scroll.parent !== frame) return
            val layout = activity.resources.getIdentifier("miuix_appcompat_search_view_edit_text", "layout", activity.packageName)
            if (layout == 0) return
            val search = LayoutInflater.from(activity).inflate(layout, frame, false)
            val edit = search.findViewById<EditText>(android.R.id.input) ?: return
            val density = activity.resources.displayMetrics.density
            fun dp(n: Int) = (n * density + 0.5f).toInt()
            val old = scroll.layoutParams as? FrameLayout.LayoutParams ?: return
            val top = old.topMargin
            val saved = mutableListOf<Pair<View, FrameLayout.LayoutParams>>()
            val bar = activity.resources.getIdentifier("scrollBar", "id", activity.packageName)
            for (i in 0 until frame.childCount) {
                val child = frame.getChildAt(i)
                if (child !== scroll && (bar == 0 || child.id != bar)) continue
                val params = child.layoutParams as? FrameLayout.LayoutParams ?: continue
                saved += child to FrameLayout.LayoutParams(params)
                child.layoutParams = FrameLayout.LayoutParams(params).apply { topMargin += dp(56) }
            }
            val params = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), Gravity.TOP).apply {
                marginStart = dp(16); marginEnd = dp(16); topMargin = top + dp(4)
            }
            edit.hint = string(activity, R.string.module_entry_search, "Search module name")
            edit.setSingleLine(true); edit.inputType = InputType.TYPE_CLASS_TEXT; edit.imeOptions = EditorInfo.IME_ACTION_SEARCH
            edit.setText(session.query)
            // Keep page opening focus on its native list; typing begins only after tapping search.
            edit.clearFocus()
            frame.isFocusableInTouchMode = true
            frame.requestFocus()
            edit.setOnEditorActionListener { v, action, _ ->
                if (action != EditorInfo.IME_ACTION_SEARCH) false else {
                    (activity.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.hideSoftInputFromWindow(v.windowToken, 0)
                    edit.clearFocus(); true
                }
            }
            val watcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    session.query = s?.toString().orEmpty(); session.filter()
                }
                override fun afterTextChanged(s: Editable?) = Unit
            }
            edit.addTextChangedListener(watcher)
            frame.addView(search, params)
            session.search = SearchHost(search, edit, watcher, saved)
        }

        private fun populate(fragment: Any, activity: Activity) {
            activity.title = ModuleDirectoryHeader.currentTitle()
            val manager = fragment.callMethod("getPreferenceManager") ?: return
            val screen = manager.callMethod("createPreferenceScreen", activity) ?: return
            fragment.callMethod("setPreferenceScreen", screen)
            // One real MIUIX PreferenceCategory owns all rows. The native adapter's group
            // decoration draws a shared card with its original divider/padding rather than
            // separate standalone card backgrounds.
            val group = category.newInstance(activity, null)
            val categoryLayout = activity.resources.getIdentifier("miuix_preference_category_layout_empty", "layout", activity.packageName)
            if (categoryLayout != 0) group.callMethod("setLayoutResource", categoryLayout)
            val rowLayout = activity.resources.getIdentifier("miuix_preference_layout", "layout", activity.packageName)
            screen.callMethod("addPreference", group)
            val hint = constructor.newInstance(activity)
            hint.callMethod("setTitle", string(activity, R.string.module_entry_no_match, "No matching modules"))
            hint.callMethod("setSelectable", false); hint.callMethod("setVisible", false)
            group.callMethod("addPreference", hint)
            val catalog = ModuleCatalog(activity)
            val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
            val session = Session(scope, group, hint)
            sessions.put(fragment, session)?.close()
            fun render(rows: List<com.ciallo.hyperbackground.ui.modules.ModuleRow>) {
                if (activity.isFinishing || activity.isDestroyed || !enabled()) return
                rows.forEach { row ->
                    val item = constructor.newInstance(activity)
                    item.callMethod("setTitle", row.label)
                    if (rowLayout != 0) item.callMethod("setLayoutResource", rowLayout)
                    row.icon?.let { item.callMethod("setIcon", BitmapDrawable(activity.resources, it)) }
                    val proxy = Proxy.newProxyInstance(loader, arrayOf(listener)) { proxy, method, args ->
                        when (method.name) {
                            "onPreferenceClick" -> {
                                if (!session.opening) scope.launch {
                                    session.opening = true
                                    try {
                                        val prefs = HookRuntime.preferences()
                                        if (!ModuleEntryConfig.allows(row.packageName, prefs.getBoolean(ModuleEntryConfig.WHITELIST_ENABLED, false),
                                                prefs.getStringSet(ModuleEntryConfig.WHITELIST, emptySet()).orEmpty())) return@launch
                                        val intent = runCatching { withContext(Dispatchers.IO) { catalog.resolve(row) } }.getOrNull()
                                        if (intent != null && enabled() && !activity.isFinishing && !activity.isDestroyed &&
                                            fragment.callMethod("isResumed") == true) runCatching { activity.startActivity(intent) }
                                    } finally { session.opening = false }
                                }
                                true
                            }
                            "hashCode" -> System.identityHashCode(proxy)
                            "equals" -> proxy === args?.firstOrNull()
                            "toString" -> "ModulePreferenceClick"
                            else -> null
                        }
                    }
                    onClick.invoke(item, proxy)
                    group.callMethod("addPreference", item)
                    session.items += row to item
                }
                session.loaded = true
                session.filter()
            }
            catalog.peek()?.let(::render) ?: scope.launch {
                val rows = runCatching { withContext(Dispatchers.IO) { catalog.load() } }.getOrDefault(emptyList())
                render(rows)
            }
        }
    }
}

/** One token, single use, process-local, not recoverable from external extras. */
internal class EntryNonce(private val random: SecureRandom) {
    private var pending: String? = null
    private var issued = 0L
    @Synchronized fun issue(now: Long): String {
        val token = ByteArray(24).also(random::nextBytes).joinToString("") { "%02x".format(it.toInt() and 255) }
        pending = token; issued = now
        return token
    }
    @Synchronized fun consume(token: String, now: Long, ttl: Long): Boolean {
        if (pending != token || now - issued !in 0L..ttl) return false
        pending = null; return true
    }
}
