package com.apkat.app.data.repository

import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.valueFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** systemSettings/public, readable by any signed-in user (contract §10). */
class AppConfigRepository {
    fun observeMinVersionCode(): Flow<Long?> =
        Db.publicSettings.child("minAppVersionCode").valueFlow().map { (it.value as? Number)?.toLong() }
}
