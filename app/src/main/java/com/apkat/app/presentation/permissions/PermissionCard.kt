package com.apkat.app.presentation.permissions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.presentation.components.PrimaryButton
import com.apkat.app.presentation.components.SecondaryButton
import com.apkat.app.presentation.components.SectionCard
import com.apkat.app.presentation.components.StatusChip
import com.apkat.app.presentation.components.Tone
import com.apkat.app.utils.Formatters

/**
 * One reusable card per registry entry. Everything shown comes from the registry and from real
 * OS checks, so a registry change re-renders without any redesign.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PermissionCard(item: PermissionItemUi, onPrimary: () -> Unit, onManage: () -> Unit, modifier: Modifier = Modifier) {
    val status = item.check?.status
    val (statusText, statusTone) = statusLabel(status)
    val (riskText, riskTone) = riskLabel(item.entry.riskLevel)

    SectionCard(modifier) {
        Row(verticalAlignment = Alignment.Top, modifier = Modifier.semantics(mergeDescendants = true) {}) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.size(44.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(iconFor(item.entry.icon), contentDescription = null, modifier = Modifier.size(22.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.entry.name, style = MaterialTheme.typography.titleMedium)
                if (item.entry.description.isNotBlank()) {
                    Text(
                        item.entry.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusChip(statusText, statusTone)
            StatusChip(riskText, riskTone)
            if (item.entry.category.isNotBlank()) StatusChip(item.entry.category, Tone.NEUTRAL)
        }
        item.check?.reason?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item.dataSharingNote?.let {
            Spacer(Modifier.height(6.dp))
            Text("Data sharing: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        featureLabel(item.feature)?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "Consent: ${consentLabel(item.consent)} · Updated ${Formatters.relative(item.updatedAt)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val label = primaryActionLabel(status)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            when {
                label == null && status == null -> SecondaryButton("Checking…", {}, enabled = false)
                label == null -> SecondaryButton(if (status == PermissionUiStatus.RESTRICTED) "Restricted" else "Not available", {}, enabled = false)
                status == PermissionUiStatus.GRANTED -> SecondaryButton(label, onManage)
                else -> PrimaryButton(label, onPrimary)
            }
        }
    }
}
