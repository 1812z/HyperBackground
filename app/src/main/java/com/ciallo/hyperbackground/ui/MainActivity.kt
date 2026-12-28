package com.ciallo.hyperbackground.ui

import android.app.LocaleManager
import android.os.Bundle
import android.os.LocaleList
import androidx.activity.compose.setContent
import com.ciallo.hyperbackground.ui.navigation.AppShell

/** Android entry point. Page state and navigation are owned exclusively by the Compose shell. */
class MainActivity : BackgroundActivityServices() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Older versions offered five more locales. Return that legacy selection to system
        // default; Android uses the default English resources if no supported locale matches.
        val localeManager = getSystemService(LocaleManager::class.java)
        val locales = localeManager.applicationLocales
        if (!locales.isEmpty && locales[0].language !in setOf("zh", "en")) {
            localeManager.applicationLocales = LocaleList.getEmptyLocaleList()
        }
        setContent { AppShell(this) }
    }
}
