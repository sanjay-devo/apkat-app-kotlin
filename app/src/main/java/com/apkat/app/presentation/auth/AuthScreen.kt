package com.apkat.app.presentation.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.Banner
import com.apkat.app.presentation.components.LabeledField
import com.apkat.app.presentation.components.PasswordField
import com.apkat.app.presentation.components.PrimaryButton
import com.apkat.app.presentation.components.Tone

@Composable
fun AuthScreen(container: AppContainer, initialMessage: String?) {
    val vm: AuthViewModel = viewModel(factory = AppViewModelFactory(container) { AuthViewModel(it) })
    val s by vm.state.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Column(Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
            Text("Apkat", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(8.dp))
            Text(
                if (s.signUp) "Create your account" else "Sign in to continue",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            if (initialMessage != null && s.error == null && s.info == null) {
                Banner(initialMessage, Tone.INFO)
                Spacer(Modifier.height(16.dp))
            }
            s.error?.let { Banner(it, Tone.DANGER); Spacer(Modifier.height(16.dp)) }
            s.info?.let { Banner(it, Tone.SUCCESS); Spacer(Modifier.height(16.dp)) }

            LabeledField(
                s.email, vm::setEmail, "Email",
                error = if (s.showErrors) s.emailError else null,
                keyboardType = KeyboardType.Email, enabled = !s.busy,
            )
            Spacer(Modifier.height(8.dp))
            PasswordField(
                s.password, vm::setPassword,
                error = if (s.showErrors) s.passwordError else null,
                imeAction = if (s.signUp) ImeAction.Next else ImeAction.Done,
                onDone = vm::submit, enabled = !s.busy,
            )
            if (s.signUp) {
                Spacer(Modifier.height(8.dp))
                PasswordField(
                    s.confirm, vm::setConfirm, label = "Confirm password",
                    error = if (s.showErrors) s.confirmError else null, onDone = vm::submit, enabled = !s.busy,
                )
            }
            Spacer(Modifier.height(20.dp))
            PrimaryButton(
                if (s.signUp) "Create account" else "Sign in", vm::submit,
                loading = s.busy, modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = vm::toggleMode, enabled = !s.busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(if (s.signUp) "I already have an account" else "Create an account")
            }
            if (!s.signUp) {
                TextButton(onClick = vm::resetPassword, enabled = !s.busy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                    Text("Forgot password")
                }
            }
        }
    }
}
