package com.apkat.app.presentation.advanced

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.apkat.app.AppContainer
import com.apkat.app.BuildConfig
import com.apkat.app.domain.models.Contract
import com.apkat.app.presentation.components.InfoRow
import com.apkat.app.presentation.components.ScreenScaffold
import com.apkat.app.presentation.components.SecondaryButton
import com.apkat.app.presentation.components.SectionCard
import com.apkat.app.presentation.components.SectionHeader
import com.apkat.app.utils.openAppSettings
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.flow.catch

@Composable
fun AppInfoScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val minVersion by produceState<Long?>(initialValue = null) {
        container.appConfig.observeMinVersionCode().catch { emit(null) }.collect { value = it }
    }
    val projectId = runCatching { FirebaseApp.getInstance().options.projectId }.getOrNull()

    ScreenScaffold(title = "App information", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionHeader("Build")
            SectionCard {
                InfoRow("App", "Apkat")
                InfoRow("Version", BuildConfig.VERSION_NAME)
                InfoRow("Version code", BuildConfig.VERSION_CODE.toString())
                InfoRow("Build type", BuildConfig.BUILD_TYPE)
                InfoRow("Package", BuildConfig.APPLICATION_ID)
                InfoRow("Minimum supported code", minVersion?.toString() ?: "Not set")
            }
            SectionHeader("Backend")
            SectionCard {
                InfoRow("Firebase project", projectId ?: BuildConfig.FIREBASE_PROJECT_ID)
                InfoRow("Schema version", Contract.SCHEMA_VERSION.toString())
                InfoRow("Privacy notice", BuildConfig.PRIVACY_POLICY_VERSION)
            }
            SectionHeader("Privacy")
            SectionCard {
                Text(
                    "Apkat never collects SMS or message contents, call logs or recordings, contact lists, notification contents, files, location history or credentials. Your organisation sees your profile, basic device details, permission statuses and your consent choices, and optional health data only if you turn it on.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            SecondaryButton("Open Android app settings", { context.openAppSettings() }, modifier = Modifier.fillMaxWidth())
        }
    }
}
