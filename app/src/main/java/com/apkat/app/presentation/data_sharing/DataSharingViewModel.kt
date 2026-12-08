package com.apkat.app.presentation.data_sharing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.DataSharingCategory
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.models.Profile
import com.apkat.app.domain.models.RemoteConsent
import com.apkat.app.domain.models.RemoteDevice
import com.apkat.app.domain.models.SharingPrefs
import com.apkat.app.utils.AppError
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ShareStatus { SHARED_REQUIRED, SHARED, OFF, NEVER_UPLOADED }

data class CategoryUi(
    val category: DataSharingCategory,
    val status: ShareStatus,
    val consentAt: Long?,
    /** For on-device categories: the related permission's consent and status, for the revoke action. */
    val relatedConsentGiven: Boolean,
    val relatedGranted: Boolean,
)

data class DataSharingUiState(
    val categories: List<CategoryUi> = emptyList(),
    val anyOptionalOn: Boolean = false,
    val busyCategory: DataSharingCategory? = null,
    val pendingEnable: DataSharingCategory? = null,
)

class DataSharingViewModel(private val c: AppContainer) : ViewModel() {
    private val uid = c.auth.currentUid

    private val busy = MutableStateFlow<DataSharingCategory?>(null)
    private val pendingEnable = MutableStateFlow<DataSharingCategory?>(null)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages: Flow<String> = _messages.receiveAsFlow()

    private val profileFlow: Flow<Profile?> =
        (if (uid != null) c.users.observeProfile(uid) else emptyFlow()).onStart { emit(null) }.catch { emit(null) }
    private val deviceFlow: Flow<RemoteDevice?> =
        (if (uid != null) c.users.observeDevice(uid) else emptyFlow()).onStart { emit(null) }.catch { emit(null) }

    val state: StateFlow<DataSharingUiState> = combine(
        combine(c.dataSharing.sharing, c.session.consent, profileFlow, deviceFlow) { a, b, p, d -> Quad(a, b, p, d) },
        c.session.checks, c.session.remoteStates, busy, pendingEnable,
    ) { q, checks, remote, busyCat, pending ->
        val prefs: SharingPrefs = q.a
        val consent: RemoteConsent? = q.b
        val telemetryGranted = consent?.telemetryGranted == true
        val categories = DataSharingCategory.entries.map { cat ->
            val related = cat.relatedPermissionIds
            CategoryUi(
                category = cat,
                status = when {
                    cat.uploadsOnPermissionConsent ->
                        if (related.any { remote?.get(it)?.consent == ConsentStatus.GIVEN }) ShareStatus.SHARED else ShareStatus.OFF
                    !cat.uploadable -> ShareStatus.NEVER_UPLOADED
                    cat.required -> ShareStatus.SHARED_REQUIRED
                    prefs.isOn(cat) && telemetryGranted -> ShareStatus.SHARED
                    else -> ShareStatus.OFF
                },
                consentAt = when (cat) {
                    DataSharingCategory.PROFILE -> q.c?.createdAt
                    DataSharingCategory.DEVICE_INFO -> q.d?.registeredAt ?: consent?.termsAcceptedAt
                    DataSharingCategory.BATTERY_STORAGE -> if (prefs.batteryStorage) prefs.batteryStorageAt ?: consent?.telemetryUpdatedAt else null
                    DataSharingCategory.NETWORK -> if (prefs.network) prefs.networkAt ?: consent?.telemetryUpdatedAt else null
                    else -> related.mapNotNull { remote?.get(it)?.takeIf { s -> s.consent == ConsentStatus.GIVEN }?.updatedAt }.maxOrNull()
                },
                relatedConsentGiven = related.any { remote?.get(it)?.consent == ConsentStatus.GIVEN },
                relatedGranted = related.any { checks[it]?.status == PermissionUiStatus.GRANTED },
            )
        }
        DataSharingUiState(categories, prefs.anyTelemetry && telemetryGranted, busyCat, pending)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DataSharingUiState())

    /** Turning a category on first shows exactly what will be sent; turning it off is immediate. */
    fun onToggle(category: DataSharingCategory, on: Boolean) {
        if (on) pendingEnable.value = category else apply(category, false)
    }

    fun confirmEnable() {
        val cat = pendingEnable.value ?: return
        pendingEnable.value = null
        apply(cat, true)
    }

    fun cancelEnable() {
        pendingEnable.value = null
    }

    private fun apply(category: DataSharingCategory, on: Boolean) {
        val id = uid ?: return
        if (busy.value != null) return
        busy.value = category
        viewModelScope.launch {
            try {
                c.dataSharing.setCategory(id, category, on, c.session.consent.value?.telemetryGranted)
                if (category.isTelemetry) {
                    val prefs = c.dataSharing.sharing.first()
                    if (prefs.anyTelemetry && c.session.consent.value?.telemetryGranted == true) c.startTelemetrySharingService()
                    else c.stopTelemetrySharingService()
                }
                _messages.send(if (on) "${category.title} sharing is on." else "${category.title} sharing stopped and its data was removed.")
            } catch (e: Exception) {
                _messages.send("Couldn't change sharing: ${AppError.from(e).userMessage}")
            } finally {
                busy.value = null
            }
        }
    }

    fun stopAll() {
        val id = uid ?: return
        if (busy.value != null) return
        busy.value = DataSharingCategory.BATTERY_STORAGE
        viewModelScope.launch {
            try {
                c.dataSharing.revokeAll(id, c.session.consent.value?.telemetryGranted)
                c.stopTelemetrySharingService()
                _messages.send("All optional sharing stopped. Shared data was erased.")
            } catch (e: Exception) {
                _messages.send("Couldn't stop sharing: ${AppError.from(e).userMessage}")
            } finally {
                busy.value = null
            }
        }
    }

    /** For on-device categories: withdraw consent for every related permission feature. */
    fun withdrawRelated(category: DataSharingCategory) {
        viewModelScope.launch {
            var failed = false
            for (pid in category.relatedPermissionIds) {
                val r = c.session.remoteStates.value?.get(pid)
                if (r?.consent == ConsentStatus.GIVEN) {
                    runCatching { c.session.setConsent(pid, ConsentStatus.WITHDRAWN) }.onFailure { failed = true }
                }
            }
            _messages.send(
                if (failed) "Couldn't save every change. Check your connection and try again."
                else "Consent withdrawn. To remove the Android permission too, use Permission management."
            )
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}

