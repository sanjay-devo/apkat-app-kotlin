package com.apkat.app

import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.domain.models.CommandStatus
import com.apkat.app.domain.models.CommandType
import com.apkat.app.domain.models.ConsentStatus
import com.apkat.app.domain.models.Contract
import com.apkat.app.domain.models.DataSharingCategory
import com.apkat.app.domain.models.DeviceStatus
import com.apkat.app.domain.models.FeatureState
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.domain.models.RegistryEntry
import com.apkat.app.domain.models.SharingPrefs
import com.apkat.app.domain.models.resolveFeatureState
import com.apkat.app.domain.models.visibleFor
import com.apkat.app.utils.Validators
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractTest {

    @Test
    fun enumsMatchDashboardContract() {
        assertEquals(listOf("GRANTED", "DENIED", "NOT_REQUESTED", "UNAVAILABLE"), DeviceStatus.entries.map { it.name })
        assertEquals(listOf("GIVEN", "DECLINED", "WITHDRAWN", "NOT_ASKED"), ConsentStatus.entries.map { it.name })
        assertEquals(
            listOf("PENDING", "DELIVERED", "USER_APPROVED", "USER_DENIED", "EXPIRED", "CANCELLED"),
            CommandStatus.entries.map { it.name },
        )
        assertEquals(
            listOf("REQUEST_PERMISSION", "SHOW_EXPLANATION", "REQUEST_DATA_SHARING"),
            CommandType.entries.map { it.name },
        )
    }

    @Test
    fun permissionIdPatternMatchesRules() {
        assertTrue(Contract.PERMISSION_ID_PATTERN.matches("camera"))
        assertTrue(Contract.PERMISSION_ID_PATTERN.matches("all_files_access"))
        assertFalse(Contract.PERMISSION_ID_PATTERN.matches("Camera"))
        assertFalse(Contract.PERMISSION_ID_PATTERN.matches("a"))
        assertFalse(Contract.PERMISSION_ID_PATTERN.matches("1camera"))
    }

    @Test
    fun registryFilteringAndOrdering() {
        val entries = listOf(
            RegistryEntry(permissionId = "b", name = "B", enabled = true, displayOrder = 20),
            RegistryEntry(permissionId = "a", name = "A", enabled = true, displayOrder = 10),
            RegistryEntry(permissionId = "off", name = "Off", enabled = false, displayOrder = 1),
            RegistryEntry(permissionId = "arch", name = "Arch", enabled = true, archived = true, displayOrder = 2),
            RegistryEntry(permissionId = "new", name = "New", enabled = true, minSdk = 33, displayOrder = 3),
            RegistryEntry(permissionId = "old", name = "Old", enabled = true, maxSdk = 28, displayOrder = 4),
        )
        assertEquals(listOf("a", "b"), entries.visibleFor(30).map { it.permissionId })
        assertEquals(listOf("new", "a", "b"), entries.visibleFor(34).map { it.permissionId })
        assertEquals(listOf("old", "a", "b"), entries.visibleFor(26).map { it.permissionId })
    }

    @Test
    fun uiStatusMapsToContractStatus() {
        assertEquals(DeviceStatus.DENIED, PermissionUiStatus.PERMANENTLY_DENIED.toDeviceStatus())
        assertEquals(DeviceStatus.UNAVAILABLE, PermissionUiStatus.RESTRICTED.toDeviceStatus())
        assertEquals(DeviceStatus.NOT_REQUESTED, PermissionUiStatus.NOT_REQUESTED.toDeviceStatus())
    }

    @Test
    fun featureFlagNeverOverridesPermissionOrConsent() {
        assertEquals(FeatureState.OFF_BY_ADMIN, resolveFeatureState(null, PermissionUiStatus.GRANTED, ConsentStatus.GIVEN))
        assertEquals(FeatureState.NEEDS_PERMISSION, resolveFeatureState(true, PermissionUiStatus.DENIED, ConsentStatus.GIVEN))
        assertEquals(FeatureState.NEEDS_CONSENT, resolveFeatureState(true, PermissionUiStatus.GRANTED, ConsentStatus.WITHDRAWN))
        assertEquals(FeatureState.ACTIVE, resolveFeatureState(true, PermissionUiStatus.GRANTED, ConsentStatus.GIVEN))
        assertEquals(FeatureState.UNAVAILABLE, resolveFeatureState(true, PermissionUiStatus.UNAVAILABLE, ConsentStatus.GIVEN))
    }

    @Test
    fun onlyTelemetryCategoriesAreOptionalUploads() {
        val optionalUploads = DataSharingCategory.entries.filter { it.uploadable && !it.required }
        assertEquals(setOf(DataSharingCategory.BATTERY_STORAGE, DataSharingCategory.NETWORK), optionalUploads.toSet())
        assertTrue(DataSharingCategory.CONTACTS.let { !it.uploadable })
        assertTrue(DataSharingCategory.FILES.let { !it.uploadable })
    }

    @Test
    fun locationServiceKeepsRealtimeDatabaseOnlineAfterActivityBackgrounds() {
        val calls = mutableListOf<String>()
        val connection = ConnectionManager(
            goOnline = { calls += "online" },
            goOffline = { calls += "offline" },
        )

        connection.onForeground()
        connection.setLocationSharingActive(true)
        connection.onBackground()

        assertEquals(listOf("online", "online"), calls)
        connection.setLocationSharingActive(false)
        assertEquals(listOf("online", "online", "offline"), calls)
    }

    @Test
    fun sharingPrefsToggle() {
        val p = SharingPrefs().with(DataSharingCategory.NETWORK, true, 5L)
        assertTrue(p.anyTelemetry)
        assertTrue(p.isOn(DataSharingCategory.NETWORK))
        assertFalse(p.with(DataSharingCategory.NETWORK, false, 6L).anyTelemetry)
    }

    @Test
    fun profileValidation() {
        assertNotNull(Validators.validateName("  "))
        assertNull(Validators.validateName("Asha Rao"))
        assertNotNull(Validators.validateName("x".repeat(101)))
        assertNull(Validators.validateEmail(""))
        assertNotNull(Validators.validateEmail("", required = true))
        assertNull(Validators.validateEmail("asha@example.com"))
        assertNotNull(Validators.validateEmail("asha@"))
        assertNull(Validators.validatePhone(""))
        assertNull(Validators.validatePhone("+91 90000 00001"))
        assertNull(Validators.validatePhone("+1 202 555 0123"))
        assertNull(Validators.validatePhone("+44 20 7946 0958"))
        assertNull(Validators.validatePhone("+61 2 9374 4000"))
        assertNotNull(Validators.validatePhone("12345"))
        assertNotNull(Validators.validatePhone("90+000000000"))
        assertNotNull(Validators.validatePhone("abc1234567"))
    }

    @Test
    fun profileNeedsOnlyANameNoEmail() {
        // 1.0.2: anonymous auth, so email is never required anywhere.
        assertTrue(Validators.validateProfile("Asha Rao", "", "").isValid)
        assertTrue(Validators.validateProfile("Asha Rao", "  ", "+91 90000 00001").isValid)
        assertFalse(Validators.validateProfile("", "", "").isValid)
        assertFalse(Validators.validateProfile("Asha Rao", "not-an-email", "").isValid)
    }
}
