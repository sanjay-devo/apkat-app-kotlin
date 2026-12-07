package com.apkat.app.presentation.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.apkat.app.AppContainer
import com.apkat.app.domain.models.SharingPrefs

/** Minimal home: app name and "Coming Soon". A sharing indicator appears only while optional data is shared. */
@Composable
fun HomeScreen(container: AppContainer, onOpenDataSharing: () -> Unit) {
    val sharing by container.localStore.sharing.collectAsStateWithLifecycle(initialValue = SharingPrefs())
    Box(Modifier.fillMaxSize().statusBarsPadding()) {
        if (sharing.anyTelemetry) {
            SharingIndicator(
                text = listOfNotNull(
                    "Battery & storage".takeIf { sharing.batteryStorage },
                    "Network".takeIf { sharing.network },
                ).joinToString(" · "),
                onClick = onOpenDataSharing,
                modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
            )
        }
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("Apkat", style = MaterialTheme.typography.displaySmall, modifier = Modifier.semantics { heading() })
            Spacer(Modifier.height(12.dp))
            Text("Coming Soon", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SharingIndicator(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .clickable(role = Role.Button, onClickLabel = "Review data sharing", onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "Sharing on: $text" },
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sharing on", style = MaterialTheme.typography.labelMedium)
        }
    }
}
