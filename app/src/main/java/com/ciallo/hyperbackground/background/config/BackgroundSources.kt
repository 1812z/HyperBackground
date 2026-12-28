package com.ciallo.hyperbackground.background.config

import android.content.SharedPreferences
import com.ciallo.hyperbackground.background.config.BackgroundContract as C

enum class BackgroundSourceMode { DEFAULT, CUSTOM, RANDOM, INHERIT }

/** Source selection and media identity are separate. One shared image may serve many choices. */
internal object BackgroundSources {
    const val MIGRATED = "background_source_selection_v1"
    private const val PREFIX = "background_source:"
    private const val FROZEN = "background_source_pinned:"
    private val builtIns = setOf(C.GLOBAL, C.HOME, C.DEVICE, C.CONTACTS, C.MMS, C.MMS_CHAT, C.RANDOM_SLOT_UI)
    fun valid(slot: String) = slot in builtIns || C.isAppSlot(slot)
    fun key(slot: String) = PREFIX + slot
    fun pinKey(slot: String) = FROZEN + slot
    private fun root(slot: String) = slot == C.GLOBAL || slot == C.RANDOM_SLOT_UI
    private fun default(slot: String) = if (root(slot)) BackgroundSourceMode.DEFAULT else BackgroundSourceMode.INHERIT

    fun read(p: SharedPreferences, slot: String): BackgroundSourceMode {
        if (slot == C.CONTACTS_DIALPAD) return BackgroundSourceMode.CUSTOM
        p.getString(key(slot), null)?.let { stored ->
            return BackgroundSourceMode.entries.firstOrNull { it.name == stored && (!root(slot) || it != BackgroundSourceMode.INHERIT) } ?: default(slot)
        }
        if (p.getBoolean(MIGRATED, false)) return default(slot)
        return legacy(p, slot)
    }

    private fun legacy(p: SharedPreferences, slot: String): BackgroundSourceMode = when {
        p.getBoolean(C.UI_RANDOM_BG_ENABLED, false) && slot in p.getStringSet(C.UI_RANDOM_BG_SLOTS, null).orEmpty() -> BackgroundSourceMode.RANDOM
        slot == C.RANDOM_SLOT_UI && p.contains(C.UI_BG_MIME) -> BackgroundSourceMode.CUSTOM
        p.getLong(C.SIZE_PREFIX + slot, -1) >= 0 || p.contains(C.MIME_PREFIX + slot) -> BackgroundSourceMode.CUSTOM
        else -> default(slot)
    }

    data class Choice(val owner: String, val mode: BackgroundSourceMode)

    fun resolve(p: SharedPreferences, slot: String): Choice {
        if (slot == C.CONTACTS_DIALPAD) return Choice(slot, BackgroundSourceMode.CUSTOM)
        if (!root(slot) && p.getBoolean(C.UNIFIED, false)) return Choice(C.GLOBAL, read(p, C.GLOBAL))
        val mode = read(p, slot)
        return if (!root(slot) && mode == BackgroundSourceMode.INHERIT) Choice(C.GLOBAL, read(p, C.GLOBAL))
        else Choice(slot, mode)
    }

    fun requestSlot(pkg: String, requested: String): String =
        if (requested == C.GLOBAL && C.isAppSlot(C.appSlot(pkg))) C.appSlot(pkg) else requested

    fun frozen(p: SharedPreferences, slot: String): Boolean {
        if (p.contains(pinKey(slot))) return p.getBoolean(pinKey(slot), false)
        return !p.getBoolean(MIGRATED, false) && slot in p.getStringSet(C.UI_RANDOM_BG_PINNED, null).orEmpty()
    }

    fun generation(p: SharedPreferences): String? = p.getString(C.GENERATION, null)?.takeIf {
        it in C.sharedSlots && p.getLong(C.RANDOM_SIZE_PREFIX + it, -1L) > 0L
    }

    fun randomMedia(p: SharedPreferences, owner: String): String {
        val batch = generation(p) ?: return owner
        // Old frozen images may still reside in the last published generation; snapshot before reusing its file.
        if (frozen(p, owner) || !p.getBoolean(MIGRATED, false)) {
            if (owner !in p.getStringSet(C.PARTICIPANTS, null).orEmpty()) return owner
        }
        return batch
    }

    fun candidates(p: SharedPreferences): Set<String> = buildSet {
        addAll(builtIns)
        p.all.keys.forEach { k ->
            val slot = when {
                k.startsWith(PREFIX) -> k.removePrefix(PREFIX)
                k.startsWith(FROZEN) -> k.removePrefix(FROZEN)
                k.startsWith(C.SIZE_PREFIX) -> k.removePrefix(C.SIZE_PREFIX)
                k.startsWith(C.MIME_PREFIX) -> k.removePrefix(C.MIME_PREFIX)
                else -> return@forEach
            }
            if (valid(slot)) add(slot)
        }
        if (!p.getBoolean(MIGRATED, false)) addAll(p.getStringSet(C.UI_RANDOM_BG_SLOTS, null).orEmpty().filter(::valid))
    }

    fun migrate(p: SharedPreferences, manualSlots: Set<String>) {
        if (p.getBoolean(MIGRATED, false)) return
        val editor = p.edit()
        for (slot in candidates(p) + manualSlots.filter(::valid)) {
            if (p.contains(key(slot))) continue
            val old = legacy(p, slot)
            val mode = if (old == default(slot) && slot in manualSlots) BackgroundSourceMode.CUSTOM else old
            if (mode != default(slot)) editor.putString(key(slot), mode.name)
            if (mode == BackgroundSourceMode.RANDOM && frozen(p, slot)) editor.putBoolean(pinKey(slot), true)
        }
        editor.putBoolean(MIGRATED, true).commit()
    }

    /** Only effective, independently selected owners participate. Inheritors use their owner's result. */
    fun consumers(p: SharedPreferences, allowFrozen: Boolean = false): Set<String> = candidates(p).filterTo(mutableSetOf()) { slot ->
        val choice = resolve(p, slot)
        choice.owner == slot && choice.mode == BackgroundSourceMode.RANDOM && (allowFrozen || !frozen(p, slot))
    }
}
