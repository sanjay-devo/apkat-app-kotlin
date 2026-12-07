package com.apkat.app.presentation.activity

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.HistoryEntry
import com.apkat.app.domain.models.HistoryType
import com.apkat.app.domain.usecases.RegistryState
import com.apkat.app.presentation.components.AppViewModelFactory
import com.apkat.app.presentation.components.EmptyState
import com.apkat.app.presentation.components.ErrorState
import com.apkat.app.presentation.components.LoadingState
import com.apkat.app.presentation.components.ScreenScaffold
import com.apkat.app.presentation.components.SectionCard
import com.apkat.app.utils.AppError
import com.apkat.app.utils.Formatters
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

sealed interface HistoryUi {
    data object Loading : HistoryUi
    data class Error(val message: String) : HistoryUi
    data class Content(val rows: List<Pair<HistoryEntry, String>>) : HistoryUi
}

/** A transparent record of everything this device reported. */
class ActivityHistoryViewModel(c: AppContainer) : ViewModel() {
    private val uid = c.auth.currentUid

    val state: StateFlow<HistoryUi> = combine(
        if (uid != null) c.history.observe(uid) else emptyFlow(),
        c.session.registry,
    ) { entries, registry ->
        val names = (registry as? RegistryState.Loaded)?.entries?.associate { it.permissionId to it.name }.orEmpty()
        HistoryUi.Content(entries.map { it to describe(it, names) }) as HistoryUi
    }.catch { emit(HistoryUi.Error(AppError.from(it).userMessage)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUi.Loading)

    private fun describe(e: HistoryEntry, names: Map<String, String>): String {
        val name = e.permissionId?.let { names[it] ?: it }
        return when (e.type) {
            HistoryType.PERMISSION_CHANGE -> "$name: ${Formatters.enumLabel(e.from)} → ${Formatters.enumLabel(e.to)}"
            HistoryType.CONSENT_CHANGE -> "Consent for $name: ${Formatters.enumLabel(e.from)} → ${Formatters.enumLabel(e.to)}"
            HistoryType.TELEMETRY_CONSENT_CHANGE -> "Optional data sharing: ${Formatters.enumLabel(e.from)} → ${Formatters.enumLabel(e.to)}"
            HistoryType.DEVICE_REGISTERED -> "Device registered"
        }
    }
}

@Composable
fun ActivityHistoryScreen(container: AppContainer, onBack: () -> Unit) {
    val vm: ActivityHistoryViewModel = viewModel(factory = AppViewModelFactory(container) { ActivityHistoryViewModel(it) })
    val s by vm.state.collectAsStateWithLifecycle()

    ScreenScaffold(title = "Activity history", onBack = onBack) {
        when (val st = s) {
            HistoryUi.Loading -> LoadingState("Loading history…")
            is HistoryUi.Error -> ErrorState(st.message, title = "Couldn't load history")
            is HistoryUi.Content -> if (st.rows.isEmpty()) {
                EmptyState("No activity yet", "Changes to your permissions, consent and sharing will appear here.")
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Text(
                            "This is the same history your organisation can see. Old entries are removed by its retention policy.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(st.rows, key = { it.first.id }) { (entry, text) ->
                        SectionCard {
                            Column(Modifier.semantics(mergeDescendants = true) {}) {
                                Text(text, style = MaterialTheme.typography.bodyLarge)
                                Text(Formatters.dateTime(entry.at), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}
