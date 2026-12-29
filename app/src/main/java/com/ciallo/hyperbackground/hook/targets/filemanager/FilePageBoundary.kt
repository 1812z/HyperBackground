package com.ciallo.hyperbackground.hook.targets.filemanager

import android.view.View

/** AndroidX tags the fragment root before attachment. MIUIX ChildFragmentNavInfo
 * adds it to the stack without removing the page underneath. */
internal class FilePageBoundary(host: View) {
    private val resources = host.resources
    private val ownerKey = resources.getIdentifier("fragment_container_view_tag", "id", FileBrowseMaterials.PACKAGE)
    private val getTag = runCatching {
        host.context.classLoader.loadClass("androidx.fragment.app.Fragment").getMethod("getTag")
    }.getOrNull()

    fun isPageRoot(view: View): Boolean {
        if (ownerKey == 0) return false
        val fragment = view.getTag(ownerKey) ?: return false
        // RecentFragment and RecentSecondaryFragment share the same layout and IDs.
        if (fragment.javaClass.name == "com.android.fileexplorer.fragment.RecentSecondaryFragment") return true
        return runCatching { getTag?.invoke(fragment) == "miuix.content.child" }.getOrDefault(false)
    }

    // Named lookups can jump directly into a child without walking its root.
    fun contains(view: View): Boolean {
        var node: View? = view
        while (node != null) {
            if (isPageRoot(node)) return true
            node = node.parent as? View
        }
        return false
    }
}
