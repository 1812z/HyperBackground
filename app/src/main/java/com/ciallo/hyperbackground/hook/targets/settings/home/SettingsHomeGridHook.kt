package com.ciallo.hyperbackground.hook.targets.settings.home

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import com.ciallo.hyperbackground.background.config.SettingsHomeLayoutConfig as C
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.bridge.*
import com.ciallo.hyperbackground.hook.targets.settings.SettingsHeaderBinding
import com.ciallo.hyperbackground.hook.targets.settings.SettingsSurfaceResolver
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap

internal object SettingsHomeGridHook {
    private val installed = HashSet<Method>()
    private val rows = mutableMapOf<Class<*>, HomeRows>()
    private val resolving = mutableSetOf<Class<*>>()
    private var current = WeakReference<Activity>(null)
    private var headers: SettingsHeaderBinding? = null
    private var fragmentList = WeakReference<ViewGroup>(null)
    private var fragmentActivity = WeakReference<Activity>(null)
    private val diagnostics = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    internal fun route(stage: String) {
        if (diagnostics.add(stage)) HookRuntime.log("[HBSettingsHome] route=$stage")
    }
    private fun capture(fragment: Any, activity: Activity, root: View? = null) {
        if (activity.isDestroyed) return
        val id = activity.resources.getIdentifier("scroll_headers", "id", activity.packageName)
        if (id == 0) { route("missing_home_id"); return }
        val view = root ?: runCatching { fragment.callMethod("getView") as? View }.getOrNull()
        val found = view?.findViewById<ViewGroup>(id) ?: runCatching {
            // Only inspect fields declared on the verified fragment owner. The stable
            // resource identity distinguishes the two native RecyclerViews without private names.
            fragment.javaClass.declaredFields.filter {
                !java.lang.reflect.Modifier.isStatic(it.modifiers) && ViewGroup::class.java.isAssignableFrom(it.type)
            }.mapNotNull { f -> f.isAccessible=true; f.get(fragment) as? ViewGroup }
                .filter { it.id == id }.distinct().singleOrNull()
        }.getOrNull()
        if (found != null) {
            fragmentActivity=WeakReference(activity); fragmentList=WeakReference(found)
            route("fragment_home_list")
            if (!found.isAttachedToWindow) {
                val owner = WeakReference(activity)
                found.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        owner.get()?.takeUnless { it.isDestroyed }?.let { refresh(it) }
                    }
                    override fun onViewDetachedFromWindow(v: View) {}
                })
            }
        }
        refresh(activity)
    }
    fun onViewCreated(fragment: Any, root: View) {
        val activity = runCatching { fragment.callMethod("getActivity") as? Activity }.getOrNull() ?: return
        capture(fragment,activity,root)
    }
    private val lists = WeakHashMap<ViewGroup, WeakReference<Session>>()
    private val adapters = WeakHashMap<Any, WeakReference<Session>>()
    private val grids = WeakHashMap<Any, WeakReference<Session>>()
    private val lookups = WeakHashMap<Any, WeakReference<Session>>()
    private val fragmentReady = mutableSetOf<Class<*>>()
    private val int = Integer.TYPE
    private fun hookOnce(m: Method, before: (HookRuntime.LegacyHookParam.() -> Unit)? = null,
                         after: (HookRuntime.LegacyHookParam.() -> Unit)? = null) {
        if (m !in installed) { hookMethod(m, before = before, after = after); installed.add(m) }
    }
    fun headers(binding: SettingsHeaderBinding) {
        headers = binding
        current.get()?.let(::refresh)
    }
    private var discovery: (() -> Unit)? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val prefListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if(key == null || key == C.MODE || key == C.HEIGHT || key == C.DEVICE_INFO) main.post {
            activate()
            current.get()?.let(::refresh)
        }
    }
    private fun activate() {
        val p = HookRuntime.preferences()
        if (p.getInt(C.MODE,C.SYSTEM) != C.DOUBLE && !p.getBoolean(C.DEVICE_INFO,false)) return
        val run = discovery ?: return
        discovery = null
        run()
    }
    fun fragment(owner: Class<*>, loader: ClassLoader) {
        HookRuntime.preferences().registerOnSharedPreferenceChangeListener(prefListener)
        discovery = { discoverBuilder(owner,loader) }
        activate()
    }
    private fun discoverBuilder(owner: Class<*>, loader: ClassLoader) {
        // Independently of titles or class names, this method installs both main/search adapters and decor.
        SettingsSurfaceResolver.member("settings-home-grid-build-v1", owner, loader, Void.TYPE, emptyArray(), { m ->
            m.invokes.any { it.name == "setLayoutManager" } && m.invokes.any { it.name == "setAdapter" } &&
            m.invokes.any { it.name == "addItemDecoration" } && m.invokes.any { it.name == "scrollToPositionWithOffset" }
        }) { build ->
            fragmentReady += owner
            route("builder_verified")
            hookOnce(build, after = {
                val fragment=thisObject ?: return@hookOnce
                (fragment.callMethod("getActivity") as? Activity)?.let { capture(fragment,it) }
            })
            current.get()?.let(::refresh)
        }
    }
    fun refresh(activity: Activity) {
        current = WeakReference(activity)
        val prefs = HookRuntime.preferences()
        val two = prefs.getInt(C.MODE, C.SYSTEM) == C.DOUBLE
        val device = prefs.getBoolean(C.DEVICE_INFO, false)
        if (!two && !device && lists.isEmpty()) return
        val binding = headers ?: run { route("waiting_header_plan"); return }
        if (!binding.update.declaringClass.isInstance(activity) || activity.isDestroyed) return
        if (fragmentReady.isEmpty()) { route("waiting_builder"); return }
        val res = activity.resources
        val id = res.getIdentifier("scroll_headers", "id", activity.packageName)
        if (id == 0) { route("missing_home_id"); return }
        val list = if (fragmentActivity.get() === activity)
            fragmentList.get()?.takeIf { it.id == id && it.isAttachedToWindow }
                ?: activity.findViewById<ViewGroup>(id)
            else activity.findViewById<ViewGroup>(id)
        if (list == null) { route("waiting_home_list"); return }
        route("home_list_verified")
        val loader = activity.classLoader
        runCatching {
            val rv = Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader)
            if (!rv.isInstance(list)) { route("unexpected_list_type"); return }
            val proxy = list.callMethod("getAdapter") ?: run { route("waiting_adapter"); return }
            route("adapter_observed")
            val api = rows[proxy.javaClass]
            if (api == null) {
                if (!device && !two || !resolving.add(proxy.javaClass)) return
                HomeRows.resolve(proxy, loader, activity.applicationInfo.sourceDir, binding) { found ->
                    rows[found.bind.declaringClass] = found
                    hookBind(found)
                    route("proxy_verified")
                    current.get()?.let(::refresh)
                }
                return
            }
            val orig = list.callMethod("getLayoutManager") ?: return
            var old = lists[list]?.get()
            if (old != null && (old.proxy.get() !== proxy || (old.grid != null && old.grid !== orig))) {
                old.detach(); lists.remove(list); old = null
            }
            val height = C.height(prefs.getInt(C.HEIGHT, C.DEFAULT_DP))
            if (old != null && old.two == two && old.device == device && old.height == height) return
            if (list.callMethod("isComputingLayout") == true) { list.post { if (!activity.isDestroyed) refresh(activity) }; return }
            if (old != null) { old.detach(); lists.remove(list) }
            if (two || device) {
                val session = Session(list, proxy, api, two, device, height)
                val started = runCatching { session.start(loader) }.onFailure {
                    HookRuntime.log("[HBSettingsHome] grid initialization failed",it)
                }.getOrDefault(false)
                val active = if (started) session else {
                    session.detach()
                    route("grid_native_fallback")
                    if (!device) return
                    Session(list,proxy,api,false,true,height).also { it.start(loader) }
                }
                active.retain(); lists[list] = WeakReference(active); adapters[proxy] = WeakReference(active)
                route(if (active.grid != null) "grid_installed" else "device_only_installed")
            }
            proxy.callMethod("notifyDataSetChanged")
        }.onFailure { HookRuntime.log("[HyperBackground] Settings home layout unavailable", it) }
    }
    private fun hookBind(api: HomeRows) {
        hookOnce(api.bind, before = {
            val v = args.getOrNull(0)?.let { api.itemView.get(it) } as? View ?: return@hookOnce
            // A recycled view may previously have belonged to a now disabled session.
            SettingsHomeDeviceCard.restore(v)
            HomeTileAppearance.restore(v)
        }, after = {
            val session = adapters[thisObject]?.get() ?: return@hookOnce
            val v = args.getOrNull(0)?.let { api.itemView.get(it) } as? View ?: return@hookOnce
            val position = args.getOrNull(1) as? Int ?: return@hookOnce
            runCatching { session.bind(v, position) }.onFailure {
                route("bind_error_"+it.javaClass.simpleName)
            }
        })
    }

    private class Session(list: ViewGroup, adapter: Any, val api: HomeRows,
                          val two: Boolean, val device: Boolean, val height: Int) {
        private val lifetime = object : View.OnAttachStateChangeListener {
            // List owns its session; no process-level map keeps an Activity/RecyclerView alive.
            override fun onViewAttachedToWindow(v: View) { this@Session.list.get() }
            override fun onViewDetachedFromWindow(v: View) {}
        }
        fun retain() { list.get()?.addOnAttachStateChangeListener(lifetime) }
        val list = WeakReference(list)
        val proxy = WeakReference(adapter)
        val base = WeakReference(api.base.get(adapter))
        var grid: Any? = null
        private var lookup: Any? = null
        private var oldManager: Any? = null
        var plan = HomeTilePlan.build(emptyList())
        private var eligible = BooleanArray(0)
        private var ordinaryTiles = BooleanArray(0)
        private val ids = listOf("my_device","mi_account_settings","account_message_entry","system_apps_updater",
            "wifi_settings","bluetooth_settings","launcher_settings","display_settings","sound_settings").associateWith {
            list.resources.getIdentifier(it,"id",list.context.packageName).toLong()
        }
        private fun realId(key: String, id: Long) = id != 0L && ids[key] == id
        private fun takeModel(pos: Int): Any? {
            val adapter = proxy.get() ?: return null
            val b = base.get() ?: return null
            val fixed = (api.count.invoke(adapter) as Int) - (api.count.invoke(b) as Int)
            return if (pos >= fixed) api.modelAt(b, pos-fixed) else null
        }
        fun snapshot() {
            val adapter = proxy.get() ?: return
            val b = base.get() ?: return
            val count = api.count.invoke(adapter) as Int
            val baseCount = api.count.invoke(b) as Int
            val fixed = count-baseCount
            require(fixed >= 0 && count <= 1024)
            val groups = arrayOfNulls<Int>(count)
            val actions = BooleanArray(count)
            val normalTiles = BooleanArray(count)
            val models = (0 until baseCount).map { api.modelAt(b,it) ?: error("Invalid native header") }
            val idsHere = models.map { api.model.id.getLong(it) }
            val types = IntArray(baseCount) { api.type.invoke(b,it) as Int }
            val samples = listOf("wifi_settings","bluetooth_settings","launcher_settings","display_settings","sound_settings")
            val ordinary = types.filterIndexed { i,_ -> samples.any { realId(it,idsHere[i]) } }.toSet()
            val specials = setOf("my_device","mi_account_settings","account_message_entry","system_apps_updater")
            for (i in models.indices) {
                val p = fixed + i
                val special = specials.any { realId(it,idsHere[i]) } ||
                    idsHere[i] == com.ciallo.hyperbackground.hook.targets.settings.modules.ModuleDirectoryHeader.ID
                val normal = !special && (types[i] in ordinary || api.model.intent.get(models[i]) != null)
                if (normal) groups[p] = api.model.group.getInt(models[i])
                actions[p] = normal || special
                normalTiles[p] = normal
            }
            plan = HomeTilePlan.build(groups.asList()); eligible = actions; ordinaryTiles=normalTiles
            if (count > 0) route(if (plan.spans.any { it == 1 }) "grid_paired_rows" else "grid_without_pairs")
        }
        fun bind(view: View, pos: Int) {
            val m = takeModel(pos) ?: return
            val isDevice = device && realId("my_device", api.model.id.getLong(m))
            if (grid != null && eligible.getOrNull(pos) == true) {
                HomeTileAppearance.apply(view, plan.spans.getOrNull(pos) == 1, plan.columns.getOrNull(pos) ?: 0,
                    height, !isDevice, ordinaryTiles.getOrNull(pos) == true)
            }
            if (isDevice) {
                route("device_row_verified")
                SettingsHomeDeviceCard.bind(view, grid != null || !nativeCardAt(pos))
            }
        }
        private val nativeGroups: Boolean by lazy {
            val owner = this@Session.list.get()
            owner != null && runCatching {
                val count = owner.callMethod("getItemDecorationCount") as Int
                (0 until count).any {
                    owner.callMethod("getItemDecorationAt",it)?.let { dec ->
                        com.ciallo.hyperbackground.hook.materials.card.DynamicCardBackgroundHook.isGroupDecoration(dec.javaClass)
                    } == true
                }
            }.getOrDefault(false)
        }
        private fun nativeCardAt(pos:Int): Boolean = nativeGroups && runCatching {
            (proxy.get()?.callMethod("getItemViewGroupType", pos) as? Int ?: 0) != 0
        }.getOrDefault(false)
        fun start(loader: ClassLoader): Boolean {
            if (!two) return true
            val list = list.get() ?: return false
            val native = list.callMethod("getLayoutManager") ?: return false
            val linear = Class.forName("androidx.recyclerview.widget.LinearLayoutManager",false,loader)
            if (!linear.isInstance(native) || native.callMethod("getOrientation") != 1) return false
            val gridType = Class.forName("androidx.recyclerview.widget.GridLayoutManager",false,loader)
            if (gridType.isInstance(native)) return false
            val rv = Class.forName("androidx.recyclerview.widget.RecyclerView",false,loader)
            val recycler = Class.forName(rv.name+"\$Recycler",false,loader)
            val state = Class.forName(rv.name+"\$State",false,loader)
            val next = gridType.getConstructor(Context::class.java,int).newInstance(list.context,2)
            val lookup = api.spanLookup?.get(next) ?: run { route("grid_span_policy_unavailable"); return false }
            val lookupType = lookup.javaClass
            hookOnce(lookupType.getMethod("getSpanSize",int), before = {
                lookups[thisObject]?.get()?.let { setResult(it.plan.spans.getOrNull(args[0] as Int) ?: 2) }
            })
            // DefaultSpanSizeLookup optimizes this to position % spanCount; that is incorrect for mixed spans.
            hookOnce(lookupType.getMethod("getSpanIndex",int,int), before = {
                lookups[thisObject]?.get()?.let { setResult(it.plan.columns.getOrNull(args[0] as Int) ?: 0) }
            })
            hookOnce(gridType.getMethod("canScrollVertically"), before = {
                grids[thisObject]?.get()?.oldManager?.let { original ->
                    if (original.callMethod("canScrollVertically") == false) setResult(false)
                }
            })
            hookOnce(gridType.getMethod("supportsPredictiveItemAnimations"), before = {
                if (grids[thisObject]?.get() != null) setResult(false)
            })
            hookOnce(gridType.getMethod("onLayoutChildren",recycler,state), before = {
                grids[thisObject]?.get()?.let { s -> runCatching { s.snapshot() }.onFailure {
                    s.plan = HomeTilePlan.build(emptyList()); s.eligible = BooleanArray(0); s.ordinaryTiles = BooleanArray(0)
                } }
            })
            snapshot()
            oldManager = native; grid = next; this.lookup = lookup
            lookups[lookup] = WeakReference(this); grids[next] = WeakReference(this)
            val anchor = anchor(native)
            list.callMethod("setLayoutManager",next)
            if (anchor != null) next.callMethod("scrollToPositionWithOffset", anchor.first,anchor.second)
            return true
        }
        private fun anchor(manager: Any): Pair<Int,Int>? = runCatching {
            val index = manager.callMethod("findFirstVisibleItemPosition") as Int
            if (index < 0) return null
            val view = manager.callMethod("findViewByPosition",index) as? View ?: return null
            index to ((manager.callMethod("getDecoratedTop",view) as Int) - (list.get()?.paddingTop ?: 0))
        }.getOrNull()
        fun detach() {
            val owner = list.get()
            val manager = grid
            if (owner != null) {
                owner.removeOnAttachStateChangeListener(lifetime)
                for (i in 0 until owner.childCount) {
                    val v=owner.getChildAt(i); SettingsHomeDeviceCard.restore(v); HomeTileAppearance.restore(v)
                }
                if (manager != null && owner.callMethod("getLayoutManager") === manager && oldManager != null) {
                    val anchor=anchor(manager)
                    owner.callMethod("setLayoutManager",oldManager)
                    if(anchor!=null) oldManager?.callMethod("scrollToPositionWithOffset",anchor.first,anchor.second)
                }
            }
            adapters.remove(proxy.get()); lookups.remove(lookup); grids.remove(manager)
            grid=null; lookup=null; oldManager=null
        }
    }
}
