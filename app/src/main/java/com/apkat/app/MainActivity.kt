package com.apkat.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.apkat.app.presentation.navigation.ApkatRoot
import com.apkat.app.presentation.theme.ApkatTheme
import com.apkat.app.services.notification.DeepLink
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    /** The latest deep link from a notification, consumed by the navigation host. */
    val pendingDeepLink = MutableStateFlow<DeepLink?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) pendingDeepLink.value = DeepLink.parse(intent)
        val container = (application as ApkatApp).container
        setContent {
            ApkatTheme {
                ApkatRoot(container = container, deepLinks = pendingDeepLink)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DeepLink.parse(intent)?.let { pendingDeepLink.value = it }
    }
}
