package com.apkat.app.presentation.navigation

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SettingsSuggest
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.presentation.onboarding.ProfileSetupScreen
import com.apkat.app.presentation.onboarding.TermsScreen
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.ErrorState
import com.apkat.app.presentation.components.LoadingState
import com.apkat.app.presentation.components.MessageState
import com.apkat.app.services.notification.DeepLink
import com.apkat.app.utils.openPlayStore
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun ApkatRoot(container: AppContainer, deepLinks: MutableStateFlow<DeepLink?>) {
    val app = LocalContext.current.applicationContext as Application
    val vm: AppViewModel = viewModel(factory = AppViewModelFactory(container) { AppViewModel(it, app) })
    val gate by vm.gate.collectAsStateWithLifecycle()
    val action by vm.action.collectAsStateWithLifecycle()
    val context = LocalContext.current

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize()) {
            when (val g = gate) {
                AppGate.Loading -> LoadingState("Getting things ready…")
                AppGate.ConfigMissing -> MessageState(
                    title = "Firebase is not configured",
                    message = "This build has no google-services.json. Add the file for com.apkat.app from the Firebase console and rebuild (see README).",
                    icon = Icons.Outlined.SettingsSuggest,
                )
                AppGate.Connecting -> LoadingState("Setting up a secure session…")
                is AppGate.SessionFailed -> ErrorState(
                    title = "Can't start Apkat",
                    message = g.message,
                    onRetry = vm::retry,
                )
                is AppGate.UpdateRequired -> MessageState(
                    title = "Update required",
                    message = "This version of Apkat is no longer supported. Update the app to continue.",
                    icon = Icons.Outlined.SystemUpdate,
                    actionLabel = "Update Apkat",
                    onAction = { context.openPlayStore() },
                )
                is AppGate.NeedsTerms -> TermsScreen(
                    busy = action.busy, error = action.error,
                    onAccept = vm::acceptTerms,
                )
                is AppGate.NeedsProfile -> ProfileSetupScreen(
                    busy = action.busy, error = action.error,
                    onSubmit = vm::completeProfile,
                )
                is AppGate.Failed -> ErrorState(
                    title = "Can't reach Apkat",
                    message = g.message,
                    onRetry = vm::retry,
                )
                is AppGate.Ready -> MainScaffold(container = container, deepLinks = deepLinks)
            }
        }
    }
}
