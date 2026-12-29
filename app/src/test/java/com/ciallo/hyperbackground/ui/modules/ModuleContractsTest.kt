package com.ciallo.hyperbackground.ui.modules

import android.content.pm.ActivityInfo
import com.ciallo.hyperbackground.background.config.ModuleEntryConfig
import org.junit.Assert.*
import org.junit.Test

class ModuleContractsTest {
    @Test fun moduleHeaderIconMatchesNativeCenterScaleContract() {
        // Verified Wi-Fi/Bluetooth Header drawables are 28dp; native CENTER scale
        // retains intrinsic size, so 40dp overflowed/cropped the 34dp image slot.
        val module = generateSequence(java.io.File(System.getProperty("user.dir")).canonicalFile) { it.parentFile }
            .flatMap { sequenceOf(it, java.io.File(it, "app")) }
            .first { java.io.File(it, "src/main/AndroidManifest.xml").isFile }
        val resource = java.io.File(module, "src/main/res/drawable/ic_settings_module_root.xml")
        val doc = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }.newDocumentBuilder().parse(resource)
        val ns = "http://schemas.android.com/apk/res/android"
        assertEquals("28dp", doc.documentElement.getAttributeNS(ns, "width"))
        assertEquals("28dp", doc.documentElement.getAttributeNS(ns, "height"))
        val paths = doc.getElementsByTagName("path")
        val glyph = paths.item(paths.length - 1) as org.w3c.dom.Element
        assertEquals(8, glyph.getAttributeNS(ns, "pathData").count { it == 'M' })
    }

    @Test fun entryLabelRetainsUnicodeAndResetsEmptyToDefault() {
        assertEquals("HyperOS", ModuleEntryConfig.title(null))
        assertEquals("HyperOS", ModuleEntryConfig.title(" \n "))
        assertEquals("我的模块", ModuleEntryConfig.title(" 我的模块 "))
        assertFalse(ModuleEntryConfig.acceptsDraft("a\nb"))
        val limit = "🧩".repeat(32)
        assertTrue(ModuleEntryConfig.acceptsDraft(limit))
        assertFalse(ModuleEntryConfig.acceptsDraft(limit + "A"))
        assertEquals(limit, ModuleEntryConfig.title(limit + "A"))
    }

    @Test fun whitelistIsExactAndDefaultOffAndSearchIsCaseInsensitive() {
        assertTrue(ModuleEntryConfig.allows("example.a", false, emptySet()))
        assertFalse(ModuleEntryConfig.allows("example.a", true, emptySet()))
        assertTrue(ModuleEntryConfig.allows("example.a", true, setOf("example.a")))
        assertFalse(ModuleEntryConfig.allows("example.alt", true, setOf("example.a")))
        assertTrue(ModuleEntryConfig.matches("HyperOS", " hyper "))
        assertFalse(ModuleEntryConfig.matches("HyperOS", "other"))
        assertTrue(ModuleEntryConfig.matches("HyperOS", ""))
    }
    @Test fun nativeEntryNonceIsSingleUseAndExpires() {
        val nonce = com.ciallo.hyperbackground.hook.targets.settings.modules.EntryNonce(java.security.SecureRandom())
        val first = nonce.issue(10)
        val second = nonce.issue(11)
        assertFalse(nonce.consume(first, 12, 100))
        assertTrue(nonce.consume(second, 12, 100))
        assertFalse(nonce.consume(second, 13, 100))
        assertFalse(nonce.consume(nonce.issue(20), 121, 100))
        assertFalse(nonce.consume(nonce.issue(21), 20, 100))
    }
    @Test fun onlyUniqueMyDeviceAnchorsCanInsert() {
        assertEquals(1, ModuleEntryConfig.uniqueAnchor(listOf(6L, 10L, 4L), 10, 99))
        assertNull(ModuleEntryConfig.uniqueAnchor(listOf(6L), 10, 99))
        assertNull(ModuleEntryConfig.uniqueAnchor(listOf(10L, 10L), 10, 99))
        assertNull(ModuleEntryConfig.uniqueAnchor(listOf(10L, 99L), 10, 99))
        assertNull(ModuleEntryConfig.uniqueAnchor(listOf(0L), 0, 99))
    }
    @Test fun modernModuleMustDeclareConfigurationAndAnEntryWithoutReadingScopeOrCode() {
        val prop = "META-INF/xposed/module.prop"
        val java = "META-INF/xposed/java_init.list"
        val native = "META-INF/xposed/native_init.list"
        assertFalse(ModuleContracts.modern(setOf(java, native)::contains))
        assertFalse(ModuleContracts.modern(setOf(prop)::contains))
        assertTrue(ModuleContracts.modern(setOf(prop, java)::contains))
        assertTrue(ModuleContracts.modern(setOf(prop, native)::contains))
    }
    @Test fun onlyPublicEnabledInTaskConfigurationIsNavigable() {
        fun allow(exported: Boolean = true, enabled: Boolean = true, permission: String? = null,
            launch: Int = ActivityInfo.LAUNCH_MULTIPLE, document: Int = ActivityInfo.DOCUMENT_LAUNCH_NONE, flags: Int = 0) =
                ModuleContracts.sameTask(exported, enabled, permission, launch, document, flags)
        assertTrue(allow())
        assertTrue(allow(launch = ActivityInfo.LAUNCH_SINGLE_TOP, document = ActivityInfo.DOCUMENT_LAUNCH_NEVER))
        assertFalse(allow(exported = false)); assertFalse(allow(enabled = false)); assertFalse(allow(permission = "private.config"))
        assertFalse(allow(launch = ActivityInfo.LAUNCH_SINGLE_TASK)); assertFalse(allow(launch = ActivityInfo.LAUNCH_SINGLE_INSTANCE))
        assertFalse(allow(document = ActivityInfo.DOCUMENT_LAUNCH_ALWAYS)); assertFalse(allow(document = ActivityInfo.DOCUMENT_LAUNCH_INTO_EXISTING))
        assertFalse(allow(flags = ActivityInfo.FLAG_ALLOW_TASK_REPARENTING))
    }
}
