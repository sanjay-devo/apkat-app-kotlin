package com.apkat.app.utils

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.database.DatabaseException

/** User-presentable errors. Messages never contain personal data or server internals. */
sealed class AppError(val userMessage: String) : Exception(userMessage) {
    class Offline : AppError("You're offline. Check your connection and try again.")
    class Timeout : AppError("The server didn't respond in time. Check your connection and try again.")
    class PermissionDenied : AppError("The server refused this change. If this keeps happening, close and reopen the app.")
    class AuthExpired : AppError("Your session ended. Reconnecting…")
    class RecentLoginRequired : AppError("Your session needs to be refreshed. Please try again.")
    class AuthUnavailable : AppError("Apkat couldn't start a secure session. Anonymous sign-in may be turned off for this Firebase project. Check your connection and try again.")
    class TooManyRequests : AppError("Too many attempts. Wait a moment and try again.")
    class Invalid(message: String) : AppError(message)
    class Unknown : AppError("Something went wrong. Please try again.")

    companion object {
        fun from(t: Throwable): AppError = when (t) {
            is AppError -> t
            is FirebaseNetworkException -> Offline()
            is FirebaseTooManyRequestsException -> TooManyRequests()
            is FirebaseAuthRecentLoginRequiredException -> RecentLoginRequired()
            is FirebaseAuthInvalidUserException -> AuthExpired()
            is FirebaseAuthException ->
                if (t.errorCode == "ERROR_OPERATION_NOT_ALLOWED" || t.errorCode == "ERROR_ADMIN_RESTRICTED_OPERATION") AuthUnavailable() else Unknown()
            is DatabaseException -> fromDatabaseMessage(t.message)
            else -> fromDatabaseMessage(t.message)
        }

        private fun fromDatabaseMessage(message: String?): AppError {
            val m = message?.lowercase().orEmpty()
            return when {
                "permission" in m -> PermissionDenied()
                "offline" in m || "network" in m || "disconnected" in m -> Offline()
                "auth" in m && "token" in m -> AuthExpired()
                else -> Unknown()
            }
        }
    }
}
