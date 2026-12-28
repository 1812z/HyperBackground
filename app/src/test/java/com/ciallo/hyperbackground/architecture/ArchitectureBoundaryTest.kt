package com.ciallo.hyperbackground.architecture

import com.ciallo.hyperbackground.appearance.SETTINGS_APPEARANCE_AUTHORITY
import com.ciallo.hyperbackground.background.config.BackgroundContract
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * Protect the source boundaries and installed component identities during package refactors.
 * Deliberately inspects production/test source roots, never generated build or dependency files.
 */
class ArchitectureBoundaryTest {
    private val module = generateSequence(File(System.getProperty("user.dir")).canonicalFile) { it.parentFile }
        .flatMap { sequenceOf(it, File(it, "app")) }
        .first { File(it, "src/main/AndroidManifest.xml").isFile && File(it, "proguard-rules.pro").isFile }

    private val basePackage = "com.ciallo.hyperbackground"
    private val androidNamespace = "http://schemas.android.com/apk/res/android"

    @Test
    fun ownedAndroidSourcesUseKotlin() {
        val javaSources = File(module, "src").walkTopDown()
            .filter { it.isFile && it.extension.equals("java", ignoreCase = true) }
            .map { it.relativeTo(module).invariantSeparatorsPath }
            .toList()
        assertTrue("Use Kotlin for new application/test sources: $javaSources", javaSources.isEmpty())
    }

    @Test
    fun rootPackageContainsOnlyStablePlatformEntrypoints() {
        val rootFiles = listOf("java", "kotlin")
            .map { File(module, "src/main/$it/${basePackage.replace('.', '/')}") }
            .flatMap { dir -> dir.listFiles().orEmpty().filter { it.isFile && it.extension == "kt" } }
            .map { it.name }
            .toSet()
        assertEquals(
            setOf("HookEntry.kt", "HyperBackgroundApp.kt", "BootRandomReceiver.kt", "PageRandomReceiver.kt"),
            rootFiles,
        )
    }

    @Test
    fun installedComponentNamesAndProviderAuthorityStayCompatible() {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val manifest = factory.newDocumentBuilder().parse(File(module, "src/main/AndroidManifest.xml"))
        fun attr(element: Element, name: String): String = element.getAttributeNS(androidNamespace, name)
        fun components(tag: String): Set<String> {
            val nodes = manifest.getElementsByTagName(tag)
            return (0 until nodes.length).map {
                attr(nodes.item(it) as Element, "name").let { name ->
                    if (name.startsWith(".")) basePackage + name else name
                }
            }.toSet()
        }

        assertTrue("$basePackage.HyperBackgroundApp" in components("application"))
        assertTrue("$basePackage.ui.MainActivity" in components("activity"))
        assertTrue("$basePackage.BootRandomReceiver" in components("receiver"))
        assertTrue("$basePackage.PageRandomReceiver" in components("receiver"))
        assertTrue("$basePackage.appearance.SettingsAppearanceProvider" in components("provider"))
        assertEquals(".ui.MainActivityAlias", BackgroundContract.ACTIVITY_ALIAS_SUFFIX)
        val aliases = manifest.getElementsByTagName("activity-alias")
        val alias = (0 until aliases.length).map { aliases.item(it) as Element }.first {
            attr(it, "name") in setOf(BackgroundContract.ACTIVITY_ALIAS_SUFFIX, basePackage + BackgroundContract.ACTIVITY_ALIAS_SUFFIX)
        }
        assertTrue(attr(alias, "targetActivity") in setOf(".ui.MainActivity", "$basePackage.ui.MainActivity"))
        assertEquals("com.ciallo.hyperbackground.settingsappearance", SETTINGS_APPEARANCE_AUTHORITY)
        val providers = manifest.getElementsByTagName("provider")
        val provider = (0 until providers.length).map { providers.item(it) as Element }.first {
            attr(it, "name") in setOf(".appearance.SettingsAppearanceProvider", "$basePackage.appearance.SettingsAppearanceProvider")
        }
        assertEquals(SETTINGS_APPEARANCE_AUTHORITY, attr(provider, "authorities"))
        // Keep cross-process tokens and preference key contracts independent of Kotlin package paths.
        assertEquals("com.ciallo.hyperbackground.action.RANDOM_BG_PAGE_REQUEST", BackgroundContract.ACTION_RANDOM_BG_PAGE_REQUEST)
        assertEquals("random_bg_slot", BackgroundContract.EXTRA_RANDOM_BG_SLOT)
        assertEquals("random_bg_token", BackgroundContract.EXTRA_RANDOM_BG_TOKEN)
        assertEquals("backgrounds", BackgroundContract.PREFS)
    }

    @Test
    fun externalEntrypointsAreRetainedByR8() {
        val xposedEntries = File(module, "src/main/resources/META-INF/xposed/java_init.list")
            .readLines().map(String::trim).filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
        assertEquals(setOf("$basePackage.HookEntry", "$basePackage.appearance.SettingsDeviceModule"), xposedEntries)
        val rules = File(module, "proguard-rules.pro").readText()
        val stableNames = xposedEntries + setOf(
            "$basePackage.HyperBackgroundApp",
            "$basePackage.ui.MainActivity",
            "$basePackage.appearance.SettingsAppearanceProvider",
        )
        stableNames.forEach { name ->
            assertTrue(
                "Missing explicit retention for $name",
                Regex("(?m)^\\s*-keep\\s+class\\s+${Regex.escape(name)}\\s*\\{").containsMatchIn(rules),
            )
        }
    }
}
