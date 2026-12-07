package com.apkat.app.data.repository

import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.UserPaths
import com.apkat.app.data.firebase.valueFlow
import com.apkat.app.data.models.Parsers
import com.apkat.app.domain.models.HistoryEntry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The user's own activity history (users/{uid}/history), newest first. */
class HistoryRepository {
    fun observe(uid: String, limit: Int = 200): Flow<List<HistoryEntry>> =
        Db.user(uid).child(UserPaths.HISTORY).orderByChild("at").limitToLast(limit).valueFlow()
            .map { snap -> snap.children.mapNotNull { Parsers.history(it) }.sortedByDescending { it.at } }
}
