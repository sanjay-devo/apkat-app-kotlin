package com.apkat.app.domain.usecases

import com.apkat.app.domain.models.FeatureState
import com.apkat.app.domain.models.PermissionCheck
import com.apkat.app.domain.models.RemotePermissionState
import com.apkat.app.domain.models.resolveFeatureState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Turns the app's own features on or off from permissions/{id}/featureEnabled, which the app
 * only reads (contract §5). A flag is not a permission: the feature is ACTIVE only when the admin
 * flag is on, Android reports the permission granted, and the user gave consent.
 */
class FeatureController {
    private val _states = MutableStateFlow<Map<String, FeatureState>>(emptyMap())
    val states: StateFlow<Map<String, FeatureState>> = _states.asStateFlow()

    private val listeners = mutableListOf<(Map<String, FeatureState>) -> Unit>()

    fun isActive(permissionId: String): Boolean = _states.value[permissionId] == FeatureState.ACTIVE

    fun addListener(listener: (Map<String, FeatureState>) -> Unit) {
        synchronized(listeners) { listeners += listener }
    }

    fun update(checks: Map<String, PermissionCheck>, remote: Map<String, RemotePermissionState>) {
        val next = checks.mapValues { (id, check) ->
            val r = remote[id]
            resolveFeatureState(r?.featureEnabled, check.status, r?.consent)
        }
        if (next == _states.value) return
        _states.value = next
        val snapshot = synchronized(listeners) { listeners.toList() }
        snapshot.forEach { it(next) }
    }

    fun clear() {
        _states.value = emptyMap()
    }
}
