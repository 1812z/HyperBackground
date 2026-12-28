package com.ciallo.hyperbackground.hook.runtime.discovery

import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import com.ciallo.hyperbackground.hook.runtime.HookRuntime
import com.ciallo.hyperbackground.hook.runtime.StartupTiming
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/** Verified results and opt-in bounded misses go to the host's disposable cache. No DEX parsing or waiting on UI. */
internal object VerifiedMethodCache {
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private val worker by lazy { Executors.newSingleThreadExecutor { action ->
        Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); action.run() },
            "HB-method-discovery").apply { isDaemon = true }
    } }
    @Volatile private var identity: Lazy<Identity?>? = null
    private data class Identity(val dir: File, val fingerprint: String)

    fun initialize(info: ApplicationInfo) {
        identity = lazy { runCatching {
            val apk = info.sourceDir ?: return@runCatching null
            val paths = (listOf(apk) + info.splitSourceDirs.orEmpty() + info.sharedLibraryFiles.orEmpty()).distinct()
            val material = buildString {
                append(info.packageName).append('\n').append(Build.FINGERPRINT).append('\n')
                for (path in paths) {
                    val file = File(path)
                    val modified = file.lastModified()
                    val size = file.length()
                    if (modified <= 0 || size <= 0) return@runCatching null
                    append(path).append('\t').append(size).append('\t').append(modified).append('\n')
                }
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(material.toByteArray())
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            val dir = File(info.dataDir ?: return@runCatching null, "cache/hyperbackground-methods")
            Identity(dir, digest)
        }.getOrNull() }
    }

    fun resolve(
        key: String, owner: Class<*>, loader: ClassLoader, shape: VerifiedMethodShape,
        current: () -> Boolean, discover: () -> VerifiedMembers?, install: (VerifiedMembers) -> Unit,
    ) = resolve(key, owner, loader, shape, current, discover, install, cacheMiss = false)

    fun resolve(
        key: String, owner: Class<*>, loader: ClassLoader, shape: VerifiedMethodShape,
        current: () -> Boolean, discover: () -> VerifiedMembers?, install: (VerifiedMembers) -> Unit, cacheMiss: Boolean,
    ) {
        if (!current() || runCatching { Class.forName(owner.name, false, loader) }.getOrNull() !== owner) return
        val start = StartupTiming.start()
        val id = identity?.value
        // AtomicFile coordinates a single writer; isolate concurrent target processes.
        val process = android.app.Application.getProcessName().orEmpty().replace(':', '_')
        val record = id?.let { AtomicFile(File(it.dir, "$key-$process.bin")) }
        fun deliver(result: VerifiedMembers) {
            if (current()) runCatching {
                StartupTiming.measure("resolver/$key/install") { install(result) }
            }.onFailure {
                HookRuntime.log("[HyperBackground] method installation unavailable: $key", it)
            }
        }
        if (record != null && id != null) {
            var negative = false
            val found = runCatching {
                DataInputStream(record.openRead()).use { input ->
                    if (input.readUTF() != id.fingerprint || input.readUTF() != owner.name) return@use null
                    val method = input.readUTF()
                    if (method.isEmpty()) {
                        negative = cacheMiss && System.currentTimeMillis() - input.readLong() in 0L until 86_400_000L
                        return@use null
                    }
                    shape.resolve(method, input.readUTF())
                }
            }.getOrNull()
            if (negative) {
                StartupTiming.finish("resolver/$key/negative_hit", start)
                return
            }
            if (found != null) {
                StartupTiming.finish("resolver/$key/cache_hit", start)
                deliver(found)
                return
            }
        }
        StartupTiming.finish("resolver/$key/cache_miss", start)
        worker.execute {
            if (!current()) return@execute
            val clock = StartupTiming.start()
            val attempt = runCatching { discover() }
            val result = attempt.getOrNull()?.takeIf {
                it.method.declaringClass === owner && (it.field == null || it.field.declaringClass === owner)
            }?.let { shape.resolve(it.method.name, it.field?.name.orEmpty()) }
            StartupTiming.finish("resolver/$key/" + if (result == null) "unresolved" else "discovered", clock)
            if (!current() || (result == null && (!cacheMiss || attempt.isFailure || attempt.getOrNull() != null))) return@execute
            if (id != null && record != null) runCatching {
                id.dir.mkdirs()
                val stream = record.startWrite()
                try {
                    DataOutputStream(stream).apply {
                        writeUTF(id.fingerprint); writeUTF(owner.name)
                        if (result == null) {
                            writeUTF("")
                            writeLong(System.currentTimeMillis())
                        } else {
                            writeUTF(result.method.name)
                            writeUTF(result.field?.name.orEmpty())
                        }
                        flush()
                    }
                    record.finishWrite(stream)
                } catch (failure: Throwable) {
                    record.failWrite(stream)
                    throw failure
                }
            }
            if (result != null) main.post { deliver(result) }
        }
    }

    /**
     * Resolve an APK-owned class without baking an obfuscated owner into the caller.
     * A cache key identifies one semantic matcher and must change when that matcher
     * changes. Only uniquely discovered classes are cached; caller validates shape
     * again before using a cached class.
     */
    fun resolveOwner(
        key: String,
        loader: ClassLoader,
        current: () -> Boolean,
        validate: (Class<*>) -> Boolean,
        discover: () -> Class<*>?,
        install: (Class<*>) -> Unit,
    ) {
        if (!current() || !key.matches(Regex("[a-zA-Z0-9_.-]{1,100}"))) return
        val start = StartupTiming.start()
        val id = identity?.value
        val process = android.app.Application.getProcessName().orEmpty().replace(':', '_')
        val record = id?.let { AtomicFile(File(it.dir, "owner-v1-$key-$process.bin")) }
        fun verified(owner: Class<*>): Boolean = runCatching {
            owner.classLoader != null &&
                Class.forName(owner.name, false, loader) === owner && validate(owner)
        }.getOrDefault(false)
        fun deliver(owner: Class<*>) {
            if (current() && verified(owner)) runCatching {
                StartupTiming.measure("resolver/owner/$key/install") { install(owner) }
            }.onFailure {
                HookRuntime.log("[HyperBackground] owner installation unavailable: $key", it)
            }
        }
        if (record != null && id != null) {
            val found = runCatching {
                DataInputStream(record.openRead()).use { input ->
                    if (input.readUTF() != id.fingerprint) return@use null
                    val name = input.readUTF()
                    if (name.isEmpty() || name.length > 512) return@use null
                    Class.forName(name, false, loader).takeIf(::verified)
                }
            }.getOrNull()
            if (found != null) {
                StartupTiming.finish("resolver/owner/$key/cache_hit", start)
                deliver(found)
                return
            }
        }
        StartupTiming.finish("resolver/owner/$key/cache_miss", start)
        worker.execute {
            if (!current()) return@execute
            val clock = StartupTiming.start()
            val result = runCatching { discover() }.getOrNull()?.takeIf(::verified)
            StartupTiming.finish("resolver/owner/$key/" +
                if (result == null) "unresolved" else "discovered", clock)
            if (result == null || !current()) return@execute
            if (id != null && record != null) runCatching {
                id.dir.mkdirs()
                val stream = record.startWrite()
                try {
                    DataOutputStream(stream).apply {
                        writeUTF(id.fingerprint); writeUTF(result.name); flush()
                    }
                    record.finishWrite(stream)
                } catch (failure: Throwable) {
                    record.failWrite(stream)
                    throw failure
                }
            }
            main.post { deliver(result) }
        }
    }

    /** Cache an atomic group of semantically linked JVM descriptors. The caller
     * must restore and revalidate the whole group (including class-loader identity
     * and exact member shapes), rather than use individual unverified names.
     */
    fun <T : Any> resolveNames(
        key: String,
        current: () -> Boolean,
        restore: (List<String>) -> T?,
        discover: () -> List<String>?,
        install: (T) -> Unit,
    ) {
        if (!current() || !key.matches(Regex("[a-zA-Z0-9_.-]{1,100}"))) return
        val start = StartupTiming.start()
        val id = identity?.value
        val process = android.app.Application.getProcessName().orEmpty().replace(':', '_')
        val record = id?.let { AtomicFile(File(it.dir, "group-v1-$key-$process.bin")) }
        fun valid(names: List<String>) = names.size in 1..32 &&
            names.all { it.isNotEmpty() && it.length <= 2048 }
        fun verified(names: List<String>): T? =
            if (valid(names)) runCatching { restore(names) }.getOrNull() else null
        fun deliver(group: T) {
            if (current()) runCatching {
                StartupTiming.measure("resolver/group/$key/install") { install(group) }
            }.onFailure { HookRuntime.log("[HyperBackground] member group unavailable: $key", it) }
        }
        if (record != null && id != null) {
            val result = runCatching {
                DataInputStream(record.openRead()).use { input ->
                    if (input.readUTF() != id.fingerprint) return@use null
                    val count = input.readInt()
                    if (count !in 1..32) return@use null
                    verified(List(count) { input.readUTF() })
                }
            }.getOrNull()
            if (result != null) {
                StartupTiming.finish("resolver/group/$key/cache_hit", start)
                deliver(result)
                return
            }
        }
        StartupTiming.finish("resolver/group/$key/cache_miss", start)
        worker.execute {
            if (!current()) return@execute
            val clock = StartupTiming.start()
            val names = runCatching { discover() }.getOrNull()
            val result = names?.let(::verified)
            StartupTiming.finish("resolver/group/$key/" +
                if (result == null) "unresolved" else "discovered", clock)
            if (names == null || result == null || !current()) return@execute
            if (id != null && record != null) runCatching {
                id.dir.mkdirs()
                val stream = record.startWrite()
                try {
                    DataOutputStream(stream).apply {
                        writeUTF(id.fingerprint); writeInt(names.size)
                        names.forEach { writeUTF(it) }; flush()
                    }
                    record.finishWrite(stream)
                } catch (failure: Throwable) {
                    record.failWrite(stream)
                    throw failure
                }
            }
            main.post {
                if (current()) verified(names)?.let(::deliver)
            }
        }
    }
}