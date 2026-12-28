package com.ciallo.hyperbackground.background.config

/** Existing unified values win, even if a user explicitly saved false, zero or an empty set. */
internal fun missingLegacyPreferences(
    existing: Set<String>,
    appearance: Map<String, *>,
    deviceProfile: Map<String, *>,
): Map<String, Any?> = buildMap {
    appearance.forEach { (key, value) -> if (key !in existing) put(key, value) }
    deviceProfile.forEach { (oldKey, value) ->
        val key = "profile_$oldKey"
        if (key !in existing) put(key, value)
    }
}
