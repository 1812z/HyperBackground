package com.ciallo.hyperbackground.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import com.ciallo.hyperbackground.ui.navigation.AppShell

/** Android entry point. Page state and navigation are owned exclusively by the Compose shell. */
class MainActivity : BackgroundActivityServices() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AppShell(this) }
    }
}
