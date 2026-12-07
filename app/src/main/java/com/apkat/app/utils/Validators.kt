package com.apkat.app.utils

import com.apkat.app.domain.models.Contract

/** Profile validation, matching the Security Rules limits. Pure Kotlin so it is unit-tested. */
object Validators {
    private val EMAIL = Regex("^[A-Za-z0-9._%+'-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val PHONE_CHARS = Regex("^\\+?[0-9 ().-]+$")

    data class ProfileErrors(val name: String? = null, val email: String? = null, val phone: String? = null) {
        val isValid: Boolean get() = name == null && email == null && phone == null
    }

    fun validateName(raw: String): String? {
        val v = raw.trim()
        return when {
            v.isEmpty() -> "Enter your full name."
            v.length > Contract.NAME_MAX -> "Use ${Contract.NAME_MAX} characters or fewer."
            else -> null
        }
    }

    /** Email is optional; when present it must be valid. */
    fun validateEmail(raw: String, required: Boolean = false): String? {
        val v = raw.trim()
        return when {
            v.isEmpty() -> if (required) "Enter your email." else null
            v.length > Contract.EMAIL_MAX -> "Use ${Contract.EMAIL_MAX} characters or fewer."
            !EMAIL.matches(v) -> "Enter a valid email address."
            else -> null
        }
    }

    /** Phone is optional; when present: digits with optional +, spaces, dots, dashes, brackets; 7–15 digits. */
    fun validatePhone(raw: String): String? {
        val v = raw.trim()
        if (v.isEmpty()) return null
        val digits = v.count { it.isDigit() }
        return when {
            v.length > Contract.PHONE_MAX -> "Use ${Contract.PHONE_MAX} characters or fewer."
            !PHONE_CHARS.matches(v) || v.indexOf('+') > 0 -> "Use digits, spaces and an optional leading +."
            digits < 7 || digits > 15 -> "Enter a phone number with 7 to 15 digits."
            else -> null
        }
    }

    fun validateProfile(name: String, email: String, phone: String): ProfileErrors =
        ProfileErrors(validateName(name), validateEmail(email), validatePhone(phone))

    fun validatePassword(raw: String): String? = when {
        raw.length < 6 -> "Use at least 6 characters."
        raw.length > 128 -> "Use 128 characters or fewer."
        else -> null
    }
}
