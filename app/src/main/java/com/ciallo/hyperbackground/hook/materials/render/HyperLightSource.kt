package com.ciallo.hyperbackground.hook.materials.render

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.View
import com.ciallo.hyperbackground.appearance.HyperLightCompatibility
import com.ciallo.hyperbackground.appearance.SoftGlassParams
import java.util.WeakHashMap
import kotlin.math.roundToInt

/** One event-driven subscription per injected app process, only while a following view is attached. */
internal object HyperLightSource {
    private val main = Handler(Looper.getMainLooper())
    private val worker by lazy { Handler(HandlerThread("HyperBackground-HyperLight").apply { start() }.looper) }
    private val clients = WeakHashMap<View, (View) -> Unit>()
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) { reconcile(v.context) }
        override fun onViewDetachedFromWindow(v: View) { main.post { reconcile(v.context) } }
    }
    private var session: Session? = null
    @Volatile private var snapshot: HyperLightSnapshot? = null
    private val callUri = Uri.parse("content://${HyperLightCompatibility.PACKAGE_NAME}.provider.softglass")
    private val notifyUri = Uri.withAppendedPath(callUri, "snapshot")
    private const val EXTERNAL_MANAGED_TAG = 0x484C5347

    /** Called by the same main-thread material lifecycle as the native setter. Callback must not capture its View. */
    fun watch(view: View, enabled: Boolean, changed: (View) -> Unit = {}) {
        if (!enabled) {
            if (clients.remove(view) == null) return
            view.removeOnAttachStateChangeListener(attachListener)
        } else {
            val registered = clients.put(view, changed) != null
            if (registered) return
            view.addOnAttachStateChangeListener(attachListener)
        }
        reconcile(view.context)
    }

    private fun reconcile(context: Context) {
        if (clients.keys.none { it.isAttachedToWindow }) {
            val old = session ?: return
            session = null
            snapshot = null
            worker.post(old::stop)
        } else if (session == null) {
            val active = Session(context.applicationContext ?: return)
            session = active
            worker.post(active::start)
        }
    }

    fun current(config: SoftGlassParams): HyperLightSnapshot? = if (config.syncHyperLight) snapshot else null

    fun submit(view: View, synced: Boolean, write: () -> Unit) {
        if (!synced) return write()
        val previous = view.getTag(EXTERNAL_MANAGED_TAG)
        view.setTag(EXTERNAL_MANAGED_TAG, true)
        try { write() } finally { view.setTag(EXTERNAL_MANAGED_TAG, previous) }
    }

    private class Session(private val context: Context) {
        private val resolver = context.contentResolver
        private var supported = false
        private val refresh = Runnable {
            val next = if (supported) runCatching {
                resolver.call(callUri, "get_snapshot", null, null)?.let(HyperLightSnapshot::fromBundle)
            }.getOrNull() else null
            main.post {
                if (session !== this || next?.matches(snapshot) == true || (next == null && snapshot == null)) return@post
                snapshot = next
                clients.entries.map { it.key to it.value }.forEach { (view, onChanged) ->
                    if (view.isAttachedToWindow && clients.containsKey(view)) runCatching { onChanged(view) }
                }
                reconcile(context)
            }
        }
        private val observer = object : ContentObserver(worker) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                if (!worker.hasCallbacks(refresh)) worker.post(refresh)
            }
        }
        private val packages = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { connect() }
        }
        fun start() {
            runCatching {
                context.registerReceiver(packages, HyperLightCompatibility.packageChanges(), null, worker, Context.RECEIVER_NOT_EXPORTED)
            }
            connect()
        }
        fun stop() {
            disconnect()
            runCatching { context.unregisterReceiver(packages) }
        }
        private fun connect() {
            disconnect()
            supported = HyperLightCompatibility.check(context) == HyperLightCompatibility.Supported
            if (supported) runCatching { resolver.registerContentObserver(notifyUri, false, observer) }
            worker.post(refresh)
        }
        private fun disconnect() {
            worker.removeCallbacks(refresh)
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }
}

/** Validated HyperLight v1 offsets are relative to HyperLight's OWN base array, not ours. */
internal class HyperLightSnapshot(
    private val mask: Long,
    offsets: FloatArray,
    base: FloatArray,
    val blurPercent: Int,
) {
    private val offsets = offsets.copyOf()
    private val base = base.copyOf()
    init {
        require(mask ushr 42 == 0L)
        require(this.offsets.size == 42 && this.offsets.all { it in -50f..50f })
        require(this.base.size == 42 && this.base.all { it.isFinite() })
        require(blurPercent in 0..200)
        require(tune().all { it.isFinite() })
    }

    fun tune(): FloatArray = base.copyOf().also { params ->
        for (i in params.indices) if ((mask and (1L shl i)) != 0L) {
            params[i] = if (base[i] == 0f) offsets[i] else base[i] * (1f + offsets[i] / 10f)
        }
    }

    fun matches(other: HyperLightSnapshot?): Boolean = other != null &&
        mask == other.mask && blurPercent == other.blurPercent &&
        offsets.contentEquals(other.offsets) && base.contentEquals(other.base)

    companion object {
        fun fromBundle(bundle: Bundle): HyperLightSnapshot {
            require(bundle.getInt("api_version", -1) == 1 && bundle.getBoolean("soft_glass_enabled"))
            return HyperLightSnapshot(bundle.getLong("slot_mask", -1L),
                requireNotNull(bundle.getFloatArray("slot_offsets")),
                requireNotNull(bundle.getFloatArray("unified_base_params")),
                bundle.getInt("glass_blur_percent", -1))
        }
    }
}

/** External mode follows the same small/large OEM radii as HyperIsland; local cards keep dp. */
internal data class GlassRadii(val small: Int, val large: Int)
internal fun glassRadii(config: SoftGlassParams, density: Float, external: HyperLightSnapshot?): GlassRadii {
    if (external != null) {
        val small = (50 * external.blurPercent + 50) / 100
        return GlassRadii(small, small * 10)
    }
    val radius = (config.blurRadiusDp * density).roundToInt().coerceIn(0, 500)
    return GlassRadii(radius, radius)
}

/** The external shader owns ALL 42 channels including white tint and both interior layers. */
internal fun followedShader(source: FloatArray, config: SoftGlassParams, external: HyperLightSnapshot?): FloatArray {
    if (external == null) return customizeParams(source, config)
    return external.tune().apply {
        if (!config.highlight) { this[24] = 0f; this[28] = 0f }
    }
}
