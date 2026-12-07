package com.apkat.app.presentation.advanced

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.apkat.app.AppContainer
import com.apkat.app.data.firebase.Db
import com.apkat.app.data.firebase.ServerClock
import com.apkat.app.data.firebase.valueFlow
import com.apkat.app.data.repository.SyncRecord
import com.apkat.app.presentation.components.Banner
import com.apkat.app.presentation.components.InfoRow
import com.apkat.app.presentation.components.PrimaryButton
import com.apkat.app.presentation.components.ScreenScaffold
import com.apkat.app.presentation.components.SectionCard
import com.apkat.app.presentation.components.SectionHeader
import com.apkat.app.presentation.components.Tone
import com.apkat.app.services.synchronization.SyncScheduler
import com.apkat.app.utils.Formatters
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

@Composable
fun SyncStatusScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val sync by container.localStore.sync.collectAsStateWithLifecycle(initialValue = SyncRecord())
    val online by container.networkMonitor.isOnline.collectAsStateWithLifecycle()
    val reportError by container.session.reportError.collectAsStateWithLifecycle()
    val lastReport by container.session.lastReportAt.collectAsStateWithLifecycle()
    val connected by produceState<Boolean?>(initialValue = null) {
        Db.connected.valueFlow().map { it.value as? Boolean ?: false }.catch { emit(false) }.collect { value = it }
    }
    val wm = WorkManager.getInstance(context)
    val periodic by wm.getWorkInfosForUniqueWorkFlow(SyncScheduler.PERIODIC_WORK)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val oneTime by wm.getWorkInfosForUniqueWorkFlow(SyncScheduler.ONE_TIME_WORK)
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val running = oneTime.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED }
    val next = periodic.firstOrNull()?.nextScheduleTimeMillis?.takeIf { it > 0 && it < Long.MAX_VALUE }

    ScreenScaffold(title = "Synchronization", onBack = onBack) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                !online -> Banner("You're offline. Sync will resume when you reconnect.", Tone.WARNING)
                sync.lastOk == false -> Banner("Last sync failed: ${sync.lastMessage ?: "unknown error"}", Tone.DANGER)
                reportError != null -> Banner("Couldn't update the server: $reportError", Tone.WARNING)
                else -> Banner("Everything is up to date.", Tone.SUCCESS)
            }
            SectionHeader("Status")
            SectionCard {
                InfoRow("Server connection", when (connected) { true -> "Connected"; false -> "Disconnected"; null -> "Checking…" })
                InfoRow("Last successful sync", Formatters.relative(sync.lastSuccessAt))
                InfoRow("Last attempt", Formatters.relative(sync.lastAttemptAt))
                InfoRow("Permissions last checked", Formatters.relative(lastReport))
                InfoRow("Next background sync", next?.let { Formatters.dateTime(it) } ?: if (periodic.isEmpty()) "Not scheduled" else "When conditions allow")
                InfoRow("Server clock offset", "${ServerClock.offsetMillis} ms")
            }
            SectionHeader("How sync works")
            SectionCard {
                Text(
                    "Apkat syncs about once an hour when you're online and the battery isn't low. It sends only changes: permission statuses, device details after an update, and battery, storage and network only if you turned them on. No background service runs all the time.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(8.dp))
            PrimaryButton(
                if (running) "Syncing…" else "Sync now",
                onClick = {
                    container.session.requestRecheck()
                    SyncScheduler.syncNow(context)
                },
                loading = running,
                enabled = online,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
