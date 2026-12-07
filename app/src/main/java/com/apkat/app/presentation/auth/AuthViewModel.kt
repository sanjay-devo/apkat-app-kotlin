package com.apkat.app.presentation.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apkat.app.AppContainer
import com.apkat.app.utils.AppError
import com.apkat.app.utils.Validators
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AuthUiState(
    val signUp: Boolean = false,
    val email: String = "",
    val password: String = "",
    val confirm: String = "",
    val showErrors: Boolean = false,
    val busy: Boolean = false,
    val error: String? = null,
    val info: String? = null,
) {
    val emailError: String? get() = Validators.validateEmail(email, required = true)
    val passwordError: String? get() = Validators.validatePassword(password)
    val confirmError: String? get() = if (signUp && confirm != password) "Passwords don't match." else null
    val isValid: Boolean get() = emailError == null && passwordError == null && confirmError == null
}

class AuthViewModel(private val container: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(AuthUiState())
    val state: StateFlow<AuthUiState> = _state.asStateFlow()

    fun setEmail(v: String) = _state.update { it.copy(email = v.trim(), error = null, info = null) }
    fun setPassword(v: String) = _state.update { it.copy(password = v, error = null) }
    fun setConfirm(v: String) = _state.update { it.copy(confirm = v, error = null) }
    fun toggleMode() = _state.update { it.copy(signUp = !it.signUp, error = null, info = null, showErrors = false, confirm = "") }

    fun submit() {
        val s = _state.value
        if (s.busy) return
        if (!s.isValid) {
            _state.update { it.copy(showErrors = true) }
            return
        }
        _state.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            try {
                if (s.signUp) container.auth.signUp(s.email, s.password) else container.auth.signIn(s.email, s.password)
                _state.update { it.copy(busy = false, password = "", confirm = "") }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = AppError.from(e).userMessage) }
            }
        }
    }

    fun resetPassword() {
        val s = _state.value
        val err = Validators.validateEmail(s.email, required = true)
        if (err != null) {
            _state.update { it.copy(showErrors = true, error = "Enter your email above, then tap Forgot password.") }
            return
        }
        _state.update { it.copy(busy = true, error = null, info = null) }
        viewModelScope.launch {
            try {
                container.auth.sendPasswordReset(s.email)
                _state.update { it.copy(busy = false, info = "If an account exists for this email, a reset link is on its way.") }
            } catch (e: Exception) {
                _state.update { it.copy(busy = false, error = AppError.from(e).userMessage) }
            }
        }
    }
}
