package com.apkat.app.data.repository

import com.apkat.app.data.firebase.ConnectionManager
import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.awaitOrThrow
import com.apkat.app.data.firebase.valueFlow
import com.apkat.app.data.models.Parsers
import com.apkat.app.domain.models.Command
import com.apkat.app.domain.models.CommandStatus
import com.apkat.app.utils.AppError
import com.google.firebase.database.ServerValue
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Commands (contract §7–8). Listens to PENDING and DELIVERED commands; a command that leaves
 * both queries (CANCELLED, EXPIRED, answered) disappears from the active list.
 *
 * User responses are queued immediately in Realtime Database's local cache. Firebase disk
 * persistence keeps the write pending across connectivity loss/process restarts; the completion
 * callback reports the eventual server result without blocking the UI.
 */
class CommandRepository(private val connection: ConnectionManager) {
    private val responseMutex = Mutex()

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

    /**
     * Queue PENDING/DELIVERED -> USER_APPROVED / USER_DENIED without waiting for the server.
     *
     * Realtime Database applies updateChildren optimistically to its local cache and persists the
     * pending write to disk. The deployed security rules validate the transition, ownership and
     * expiry on the server. Completion is reported asynchronously through [onSyncComplete].
     */
    suspend fun respond(
        uid: String,
        id: String,
        approved: Boolean,
        onSyncComplete: (AppError?) -> Unit = {},
    ) = responseMutex.withLock {
        val wanted = if (approved) CommandStatus.USER_APPROVED else CommandStatus.USER_DENIED
        val ref = Db.commands(uid).child(id)

        // Do not perform a preflight get(): it adds a network round trip and is inherently racy.
        // The security rules are authoritative for status, ownership and expiry.
        val task = try {
            ref.updateChildren(
                mapOf(
                    "status" to wanted.name,
                    "respondedAt" to ServerValue.TIMESTAMP,
                    "updatedAt" to ServerValue.TIMESTAMP,
                )
            )
        } catch (e: Exception) {
            throw AppError.from(e)
        }

        // This only registers a completion listener and keeps a bounded connection lease.
        // It does not await Firebase acknowledgement and returns control to the UI immediately.
        connection.trackWrite(task, onSyncComplete)
    }

    /** PENDING/DELIVERED -> EXPIRED, only after expiresAt. */
    suspend fun expire(uid: String, id: String) {
        Db.commands(uid).child(id).updateChildren(
            mapOf("status" to CommandStatus.EXPIRED.name, "updatedAt" to ServerValue.TIMESTAMP)
        ).awaitOrThrow()
    }
}
