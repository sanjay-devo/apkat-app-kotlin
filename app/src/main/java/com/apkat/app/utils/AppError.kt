package com.apkat.app.utils

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.database.DatabaseException
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeoutException

/** User-presentable errors. Messages never contain personal data or server internals. */
sealed class AppError(val userMessage: String) : Exception(userMessage) {
    class Offline : AppError("You're offline. Check your connection and try again.")
    class Timeout : AppError(
        "The server is taking longer than expected. Your change may still be syncing. Keep the app open and check again before trying again."
    )
    class PermissionDenied : AppError("The server refused this change. If this keeps happening, close and reopen the app.")
    class AuthExpired : AppError("Your session ended. Reconnecting…")
    class RecentLoginRequired : AppError("Your session needs to be refreshed. Please try again.")
    class AuthUnavailable : AppError("Apkat couldn't start a secure session. Anonymous sign-in may be turned off for this Firebase project. Check your connection and try again.")
    class TooManyRequests : AppError("Too many attempts. Wait a moment and try again.")
    class Invalid(message: String) : AppError(message)
    class Unknown : AppError("Something went wrong. Please try again.")

    companion object {
        fun from(t: Throwable): AppError {
            if (t is AppError) return t

            // Firebase Tasks and coroutine adapters may wrap the original network exception.
            val causes = generateSequence(t) { it.cause }.take(8).toList()
            for (cause in causes) {
                when (cause) {
                    is SocketTimeoutException,
                    is TimeoutException -> return Timeout()
                    is FirebaseNetworkException,
                    is UnknownHostException,
                    is SocketException,
                    is IOException -> return Offline()
                    is FirebaseTooManyRequestsException -> return TooManyRequests()
                    is FirebaseAuthRecentLoginRequiredException -> return RecentLoginRequired()
                    is FirebaseAuthInvalidUserException -> return AuthExpired()
                    is FirebaseAuthException -> return if (
                        cause.errorCode == "ERROR_OPERATION_NOT_ALLOWED" ||
                        cause.errorCode == "ERROR_ADMIN_RESTRICTED_OPERATION"
                    ) AuthUnavailable() else Unknown()
                    is DatabaseException -> return fromDatabaseMessage(cause.message)
                    else -> {
                        if (cause is TimeoutCancellationException) return Timeout()
                        val message = cause.message?.lowercase().orEmpty()
                        if ("timed out" in message || "timeout" in message) return Timeout()
                        if ("permission denied" in message || "permission_denied" in message) return PermissionDenied()
                        if ("client is offline" in message || "network is unreachable" in message ||
                            "unable to resolve host" in message || "disconnected" in message
                        ) return Offline()
                    }
                }
            }
            return Unknown()
        }

        private fun fromDatabaseMessage(message: String?): AppError {
            val m = message?.lowercase().orEmpty()
            return when {
                "timed out" in m || "timeout" in m -> Timeout()
                "permission" in m -> PermissionDenied()
                "offline" in m || "network" in m || "disconnected" in m -> Offline()
                "auth" in m && "token" in m -> AuthExpired()
                else -> Unknown()
            }
        }
    }
}
