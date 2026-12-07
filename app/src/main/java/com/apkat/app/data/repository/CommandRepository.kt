package com.apkat.app.data.repository

import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.data.firebase.valueFlow
import com.apkat.app.data.models.Parsers
import com.apkat.app.domain.models.Command
import com.apkat.app.domain.models.CommandStatus
import com.google.firebase.database.ServerValue
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Commands (contract §7–8). Listens to PENDING and DELIVERED commands; a command that leaves
 * both queries (CANCELLED, EXPIRED, answered) disappears from the active list, so its UI is
 * dismissed. Only status leaf fields are written, with exactly the transitions the rules allow.
 */
class CommandRepository {

    private fun byStatus(uid: String, status: CommandStatus): Flow<List<Command>> =
        Db.commands(uid).orderByChild("status").equalTo(status.name).valueFlow()
            .map { snap -> snap.children.mapNotNull { Parsers.command(it) }.filter { it.status == status } }

    fun observeActive(uid: String): Flow<List<Command>> =
        combine(byStatus(uid, CommandStatus.PENDING), byStatus(uid, CommandStatus.DELIVERED)) { p, d ->
            (p + d).distinctBy { it.id }.sortedBy { it.createdAt ?: 0L }
        }

    suspend fun fetch(uid: String, commandId: String): Command? =
        Parsers.command(Db.commands(uid).child(commandId).get().awaitOrThrow())

    /** PENDING -> DELIVERED. */
    suspend fun markDelivered(uid: String, id: String) {
        Db.commands(uid).child(id).updateChildren(
            mapOf(
                "status" to CommandStatus.DELIVERED.name,
                "deliveredAt" to ServerValue.TIMESTAMP,
                "updatedAt" to ServerValue.TIMESTAMP,
            )
        ).awaitOrThrow()
    }

    /** PENDING/DELIVERED -> USER_APPROVED / USER_DENIED, only before expiresAt. */
    suspend fun respond(uid: String, id: String, approved: Boolean) {
        Db.commands(uid).child(id).updateChildren(
            mapOf(
                "status" to if (approved) CommandStatus.USER_APPROVED.name else CommandStatus.USER_DENIED.name,
                "respondedAt" to ServerValue.TIMESTAMP,
                "updatedAt" to ServerValue.TIMESTAMP,
            )
        ).awaitOrThrow()
    }

    /** PENDING/DELIVERED -> EXPIRED, only after expiresAt. */
    suspend fun expire(uid: String, id: String) {
        Db.commands(uid).child(id).updateChildren(
            mapOf("status" to CommandStatus.EXPIRED.name, "updatedAt" to ServerValue.TIMESTAMP)
        ).awaitOrThrow()
    }
}
