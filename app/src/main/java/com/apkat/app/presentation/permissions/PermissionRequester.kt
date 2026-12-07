package com.apkat.app.presentation.permissions

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import com.apkat.app.domain.usecases.RequestAction
import com.apkat.app.utils.findActivity

/** What happened after the app launched a request. The real status is always re-checked afterwards. */
sealed interface RequestOutcome {
    data class Runtime(val granted: Boolean, val permanentlyDenied: Boolean, val dismissed: Boolean) : RequestOutcome
    data object ReturnedFromSettings : RequestOutcome
}

/**
 * Launches official Android permission flows: ActivityResultContracts.RequestPermission /
 * RequestMultiplePermissions for runtime permissions, and Settings intents (overlay, usage access,
 * accessibility, all-files, device admin) via StartActivityForResult.
 */
class PermissionRequester internal constructor(
    private val launchSingle: (String) -> Unit,
    private val launchMultiple: (Array<String>) -> Unit,
    private val launchIntent: (Intent) -> Unit,
    private val setPending: (String?) -> Unit,
) {
    /** Returns null on success, or a user-facing message when nothing could be launched. */
    fun launch(permissionId: String, action: RequestAction): String? {
        when (action) {
            is RequestAction.Blocked -> return action.reason
            is RequestAction.Runtime -> {
                setPending(permissionId)
                if (action.permissions.size == 1) launchSingle(action.permissions.first())
                else launchMultiple(action.permissions.toTypedArray())
                return null
            }
            is RequestAction.OpenSettings -> {
                for (intent in action.intents) {
                    try {
                        setPending(permissionId)
                        launchIntent(intent)
                        return null
                    } catch (e: ActivityNotFoundException) {
                        setPending(null)
                    } catch (e: SecurityException) {
                        setPending(null)
                    }
                }
                return "This device doesn't provide the ${action.screenName} settings screen."
            }
        }
    }

    /** Opens a settings screen for a revoke action; the result triggers a re-check. */
    fun openSettings(permissionId: String, intents: List<Intent>, screenName: String): String? =
        launch(permissionId, RequestAction.OpenSettings(intents, screenName))
}

@Composable
fun rememberPermissionRequester(onFinished: (permissionId: String, outcome: RequestOutcome) -> Unit): PermissionRequester {
    val activity: Activity? = LocalContext.current.findActivity()
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingSinglePermission by rememberSaveable { mutableStateOf<String?>(null) }
    val currentOnFinished by rememberUpdatedState(onFinished)

    fun finishRuntime(results: Map<String, Boolean>) {
        val id = pendingId ?: return
        pendingId = null
        if (results.isEmpty()) {
            currentOnFinished(id, RequestOutcome.Runtime(granted = false, permanentlyDenied = false, dismissed = true))
            return
        }
        val granted = results.values.all { it }
        val permanently = !granted && activity != null && results.filterValues { !it }.keys.all {
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, it)
        }
        currentOnFinished(id, RequestOutcome.Runtime(granted, permanently, dismissed = false))
    }

    val single = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val perm = pendingSinglePermission
        pendingSinglePermission = null
        finishRuntime(if (perm != null) mapOf(perm to granted) else emptyMap())
    }
    val multiple = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
        finishRuntime(results)
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val id = pendingId ?: return@rememberLauncherForActivityResult
        pendingId = null
        currentOnFinished(id, RequestOutcome.ReturnedFromSettings)
    }

    return remember(single, multiple, settings) {
        PermissionRequester(
            launchSingle = { perm -> pendingSinglePermission = perm; single.launch(perm) },
            launchMultiple = { perms -> multiple.launch(perms) },
            launchIntent = { intent -> settings.launch(intent) },
            setPending = { pendingId = it },
        )
    }
}
