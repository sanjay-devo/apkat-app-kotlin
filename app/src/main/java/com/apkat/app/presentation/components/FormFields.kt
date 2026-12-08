package com.apkat.app.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.apkat.app.utils.Validators

@Composable
fun LabeledField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    supporting: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    imeAction: ImeAction = ImeAction.Next,
    onDone: (() -> Unit)? = null,
    enabled: Boolean = true,
    maxLength: Int = 254,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= maxLength) onValueChange(it) },
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        isError = error != null,
        supportingText = (error ?: supporting)?.let { msg -> { Text(msg) } },
        keyboardOptions = KeyboardOptions(capitalization = capitalization, keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        shape = androidx.compose.material3.MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth(),
    )
}

/** Full name (required), email and phone (optional) with inline validation shown after the first submit attempt. */
@Composable
fun ProfileFields(
    name: String, onName: (String) -> Unit,
    email: String, onEmail: (String) -> Unit,
    phone: String, onPhone: (String) -> Unit,
    showErrors: Boolean,
    enabled: Boolean = true,
    onDone: (() -> Unit)? = null,
) {
    val errors = Validators.validateProfile(name, email, phone)
    Column {
        LabeledField(
            name, onName, "Full name",
            error = if (showErrors) errors.name else null,
            capitalization = KeyboardCapitalization.Words, enabled = enabled, maxLength = 100,
        )
        Spacer(Modifier.height(8.dp))
        LabeledField(
            email, onEmail, "Email (optional)",
            error = if (showErrors) errors.email else null,
            keyboardType = KeyboardType.Email, enabled = enabled, maxLength = 254,
        )
        Spacer(Modifier.height(8.dp))
        LabeledField(
            phone, onPhone, "Phone (optional)",
            error = if (showErrors) errors.phone else null,
            supporting = "Include your country calling code, e.g. +1 202 555 0123",
            keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done, onDone = onDone, enabled = enabled, maxLength = 32,
        )
    }
}
