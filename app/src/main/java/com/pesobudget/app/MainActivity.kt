package com.pesobudget.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import com.pesobudget.app.ui.components.LocalAppContainer
import com.pesobudget.app.ui.nav.AppRoot

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PesoBudgetApp).container
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                AppRoot()
            }
        }
    }

    companion object {
        /** Names the screen to open on; the widget sends the dashboard. */
        const val EXTRA_DESTINATION = "destination"
    }
}
