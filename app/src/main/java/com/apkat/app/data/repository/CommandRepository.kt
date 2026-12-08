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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

/**
 * Commands (contract §7–8). Listens to PENDING and DELIVERED commands; a command that leaves
 * both queries (CANCELLED, EXPIRED, answered) disappears from the active list.
 *
 * A response is only reported as successful after Firebase acknowledges it, or after a
 * connected-server read confirms that the same final response was already committed.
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
     * PENDING/DELIVERED -> USER_APPROVED / USER_DENIED.
     *
     * The server security rules remain the authority for expiry and legal transitions. The
     * preflight read avoids needless duplicate writes; the rules prevent races and conflicting
     * final-state overwrites. If the acknowledgement is delayed, verify the final state only
     * while Firebase reports an active connection. A local optimistic cache value is not enough.
     */
    suspend fun respond(uid: String, id: String, approved: Boolean) = responseMutex.withLock {
        val wanted = if (approved) CommandStatus.USER_APPROVED else CommandStatus.USER_DENIED
        val opposite = if (approved) CommandStatus.USER_DENIED else CommandStatus.USER_APPROVED
        val ref = Db.commands(uid).child(id)

        val current = fetch(uid, id) ?: throw AppError.Invalid("This request is no longer available.")
        when (current.status) {
            wanted -> return@withLock
            opposite -> throw AppError.Invalid("This request has already been answered with a different choice.")
            CommandStatus.EXPIRED -> throw AppError.Invalid("This request has expired.")
            CommandStatus.CANCELLED -> throw AppError.Invalid("This request was cancelled.")
            CommandStatus.PENDING, CommandStatus.DELIVERED -> Unit
            CommandStatus.USER_APPROVED, CommandStatus.USER_DENIED ->
                throw AppError.Invalid("This request has already been answered.")
        }

        connection.withConnection {
            try {
                val acknowledged = withTimeoutOrNull(RESPONSE_ACK_TIMEOUT_MS) {
                    ref.updateChildren(
                        mapOf(
                            "status" to wanted.name,
                            "respondedAt" to ServerValue.TIMESTAMP,
                            "updatedAt" to ServerValue.TIMESTAMP,
                        )
                    ).awaitOrThrow()
                    true
                } ?: false

                if (!acknowledged) {
                    verifyAfterUncertainWrite(uid, id, wanted, opposite)
                }
            } catch (e: Exception) {
                // A task can commit on the server even when the client misses its acknowledgement.
                // Only accept a read-back when .info/connected is true; never trust an offline cache.
                if (e is kotlinx.coroutines.CancellationException) throw e
                val verified = runCatching { verifyAfterUncertainWrite(uid, id, wanted, opposite) }
                if (verified.isSuccess) return@withConnection
                throw e
            }
        }
    }

    private suspend fun verifyAfterUncertainWrite(
        uid: String,
        id: String,
        wanted: CommandStatus,
        opposite: CommandStatus,
    ) {
        val connected = withTimeoutOrNull(CONNECTION_CHECK_TIMEOUT_MS) {
            Db.connected.get().awaitOrThrow().getValue(Boolean::class.java) == true
        } ?: false
        if (!connected) throw AppError.Timeout()

        val latest = withTimeoutOrNull(STATUS_VERIFY_TIMEOUT_MS) { fetch(uid, id) }
            ?: throw AppError.Timeout()

        when (latest.status) {
            wanted -> return
            opposite -> throw AppError.Invalid("This request has already been answered with a different choice.")
            CommandStatus.EXPIRED -> throw AppError.Invalid("This request has expired.")
            CommandStatus.CANCELLED -> throw AppError.Invalid("This request was cancelled.")
            CommandStatus.PENDING, CommandStatus.DELIVERED -> throw AppError.Timeout()
            CommandStatus.USER_APPROVED, CommandStatus.USER_DENIED ->
                throw AppError.Invalid("This request has already been answered.")
        }
    }

    /** PENDING/DELIVERED -> EXPIRED, only after expiresAt. */
    suspend fun expire(uid: String, id: String) {
        Db.commands(uid).child(id).updateChildren(
            mapOf("status" to CommandStatus.EXPIRED.name, "updatedAt" to ServerValue.TIMESTAMP)
        ).awaitOrThrow()
    }

    companion object {
        const val RESPONSE_ACK_TIMEOUT_MS = 20_000L
        const val CONNECTION_CHECK_TIMEOUT_MS = 3_000L
        const val STATUS_VERIFY_TIMEOUT_MS = 5_000L
    }
}
