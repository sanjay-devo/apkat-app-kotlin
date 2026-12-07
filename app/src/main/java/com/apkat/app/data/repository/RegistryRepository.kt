package com.apkat.app.data.repository

import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.data.firebase.valueFlow
import com.apkat.app.data.models.Parsers
import com.apkat.app.domain.models.RegistryEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** permissionRegistry is read live; the app never hardcodes the list (contract §4). */
class RegistryRepository {
    fun observe(): Flow<List<RegistryEntry>> = Db.registry.valueFlow().map { Parsers.registry(it) }

    suspend fun fetch(): List<RegistryEntry> = Parsers.registry(Db.registry.get().awaitOrThrow())

    suspend fun fetchEntry(permissionId: String): RegistryEntry? =
        Parsers.registryEntry(Db.registry.child(permissionId).get().awaitOrThrow())
}
