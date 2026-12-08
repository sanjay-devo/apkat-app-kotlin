package com.apkat.app.presentation.permissions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.apkat.app.domain.models.PermissionUiStatus
import com.apkat.app.presentation.components.PrimaryButton
import com.apkat.app.presentation.components.SecondaryButton
import com.apkat.app.presentation.components.SectionCard

/** Compact permission row: icon, permission name and its action button only. */
@Composable
fun PermissionCard(item: PermissionItemUi, onPrimary: () -> Unit, onManage: () -> Unit, modifier: Modifier = Modifier) {
    val status = item.check?.status
    val label = primaryActionLabel(status)

    SectionCard(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(iconFor(item.entry.icon), contentDescription = null, modifier = Modifier.size(21.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = item.entry.name,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            when {
                label == null && status == null -> SecondaryButton("Checking…", {}, enabled = false)
                label == null -> SecondaryButton(
                    if (status == PermissionUiStatus.RESTRICTED) "Restricted" else "Unavailable",
                    {},
                    enabled = false,
                )
                status == PermissionUiStatus.GRANTED -> SecondaryButton(label, onManage)
                else -> PrimaryButton(label, onPrimary)
            }
        }
    }
}
