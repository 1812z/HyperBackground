package com.ciallo.hyperbackground.background.config

/** Independent from the existing HyperBG shortcut and from Settings-home layout. */
internal object ModuleEntryConfig {
    const val ENABLED = "settings_home_module_directory_enabled"
    const val TITLE = "HyperOS"
    const val LABEL_KEY = "settings_home_module_directory_label"
    private const val LABEL_LIMIT = 32

    /** Keep a single display line and never trim in the middle of a supplementary character. */
    fun title(raw: String?): String {
        val clean = raw.orEmpty().trim().filterNot { it.isISOControl() }.trim()
        if (clean.isEmpty()) return TITLE
        val count = clean.codePointCount(0, clean.length)
        return if (count <= LABEL_LIMIT) clean else clean.substring(0, clean.offsetByCodePoints(0, LABEL_LIMIT))
    }

    fun acceptsDraft(raw: String) = raw.codePointCount(0, raw.length) <= LABEL_LIMIT &&
        raw.none { it.isISOControl() }
    const val WHITELIST_ENABLED = "settings_home_module_directory_whitelist_enabled"
    const val WHITELIST = "settings_home_module_directory_whitelist"
    fun allows(packageName: String, onlyWhitelist: Boolean, whitelist: Set<String>) = !onlyWhitelist || packageName in whitelist
    fun matches(label: String, query: String) = label.contains(query.trim(), ignoreCase = true)
    fun uniqueAnchor(ids: List<Long>, anchor: Long, own: Long): Int? =
        if (anchor == 0L || own in ids) null else ids.indices.singleOrNull { ids[it] == anchor }
}
