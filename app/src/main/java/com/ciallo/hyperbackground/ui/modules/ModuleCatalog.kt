package com.ciallo.hyperbackground.ui.modules

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.text.Collator
import java.util.zip.ZipFile

internal object ModuleContracts {
    const val CATEGORY = "de.robv.android.xposed.category.MODULE_SETTINGS"
    fun modern(hasEntry: (String) -> Boolean): Boolean =
        hasEntry("META-INF/xposed/module.prop") &&
            (hasEntry("META-INF/xposed/java_init.list") || hasEntry("META-INF/xposed/native_init.list"))

    fun sameTask(exported: Boolean, enabled: Boolean, permission: String?, launch: Int, document: Int, flags: Int): Boolean =
        exported && enabled && permission.isNullOrEmpty() &&
            (launch == ActivityInfo.LAUNCH_MULTIPLE || launch == ActivityInfo.LAUNCH_SINGLE_TOP) &&
            (document == ActivityInfo.DOCUMENT_LAUNCH_NONE || document == ActivityInfo.DOCUMENT_LAUNCH_NEVER) &&
            flags and ActivityInfo.FLAG_ALLOW_TASK_REPARENTING == 0
}

internal data class ModuleRow(val packageName: String, val label: String, val icon: Bitmap?, val page: ComponentName?)

/** Ordinary PackageManager public module-settings query for the current user. No all-package
 * enumeration, system-package targets, cross-user API, privileged permissions or scope data. */
internal class ModuleCatalog(context: Context) {
    private val application = context.applicationContext
    private val pm = context.packageManager
    private val iconPx = (36 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
    private val identified = java.util.concurrent.ConcurrentHashMap<Pair<String, Long>, Boolean>()

    companion object {
        private data class Snapshot(val rows: List<ModuleRow>, val epoch: Int, val key: String, val time: Long)
        private val epoch = java.util.concurrent.atomic.AtomicInteger()
        private val mutex = kotlinx.coroutines.sync.Mutex()
        @Volatile private var snapshot: Snapshot? = null
        private var observerInstalled = false
        @Synchronized private fun observe(context: Context) {
            if (observerInstalled) return
            val filter = android.content.IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_CHANGED); addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            runCatching {
                context.registerReceiver(object : android.content.BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) { epoch.incrementAndGet(); snapshot = null }
                }, filter, Context.RECEIVER_NOT_EXPORTED)
                observerInstalled = true
            }
        }
    }
    private val cacheKey = "${android.os.Process.myUserHandle()}/$iconPx/${context.resources.configuration.locales.toLanguageTags()}"
    init { observe(application) }
    private fun cached(): List<ModuleRow>? = snapshot?.takeIf {
        it.epoch == epoch.get() && it.key == cacheKey && android.os.SystemClock.elapsedRealtime() - it.time in 0..120_000L
    }?.rows
    fun peek(): List<ModuleRow>? = cached()

    private fun isModule(info: ApplicationInfo, updated: Long): Boolean {
        if (info.metaData?.getBoolean("xposedmodule", false) == true) return true
        val path = info.publicSourceDir ?: return false
        return identified.getOrPut(path to updated) {
            try { ZipFile(File(path)).use { z -> ModuleContracts.modern { z.getEntry(it)?.isDirectory == false } } }
            catch (_: java.io.IOException) { false } catch (_: SecurityException) { false }
        }
    }

    private fun settingsIntent() = Intent(Intent.ACTION_MAIN).addCategory(ModuleContracts.CATEGORY)
    private fun compatible(info: ActivityInfo) = !runCatching { pm.isInstantApp(info.packageName) }.getOrDefault(true) &&
        android.os.UserHandle.getUserHandleForUid(info.applicationInfo.uid) == android.os.Process.myUserHandle() &&
        info.applicationInfo.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0 &&
        ModuleContracts.sameTask(info.exported, info.enabled && info.applicationInfo.enabled,
            info.permission, info.launchMode, info.documentLaunchMode, info.flags)

    suspend fun load(): List<ModuleRow> {
        cached()?.let { return it }
        mutex.lock()
        try {
            cached()?.let { return it }
            val generation = epoch.get()
            val rows = scan()
            if (generation == epoch.get()) snapshot = Snapshot(rows, generation, cacheKey, android.os.SystemClock.elapsedRealtime())
            return rows
        } finally { mutex.unlock() }
    }

    private suspend fun scan(): List<ModuleRow> {
        val pages = pm.queryIntentActivities(settingsIntent(), PackageManager.ResolveInfoFlags.of(0))
            .mapNotNull { it.activityInfo }.filter(::compatible).groupBy { it.packageName }
        val out = mutableListOf<ModuleRow>()
        pages.forEach { (packageName, candidates) ->
            val page = candidates.distinctBy { it.name }.singleOrNull() ?: return@forEach
            val pkg = runCatching { pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong())) }.getOrNull() ?: return@forEach
            currentCoroutineContext().ensureActive()
            val info = pkg.applicationInfo ?: return@forEach
            if (!isModule(info, pkg.lastUpdateTime)) return@forEach
            val label = runCatching { pm.getApplicationLabel(info).toString().lineSequence().first().take(120) }
                .getOrNull()?.takeIf { it.isNotBlank() } ?: pkg.packageName
            val icon = runCatching { pm.getApplicationIcon(info).toBitmap(iconPx, iconPx) }.getOrNull()
            out += ModuleRow(pkg.packageName, label, icon, ComponentName(page.packageName, page.name))
        }
        val collator = Collator.getInstance()
        return out.sortedWith(compareBy<ModuleRow, String>(collator) { it.label }.thenBy { it.packageName })
    }

    /** Re-resolve at tap time; do not accept intent extras/components supplied by callers. */
    suspend fun resolve(row: ModuleRow): Intent? {
        val expected = row.page ?: return null
        val pkg = try { pm.getPackageInfo(row.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_META_DATA.toLong())) }
            catch (_: PackageManager.NameNotFoundException) { return null }
        if (!isModule(pkg.applicationInfo ?: return null, pkg.lastUpdateTime)) return null
        val query = settingsIntent().setPackage(row.packageName)
        val target = pm.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0)).mapNotNull { it.activityInfo }
            .filter(::compatible).distinctBy { it.name }.singleOrNull() ?: return null
        if (ComponentName(target.packageName, target.name) != expected) return null
        return query.setComponent(expected)
    }
}
