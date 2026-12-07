package com.apkat.app.presentation.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class Tab { HOME, SETTINGS }

/** Long-press duration that opens Advanced Settings (spec: 800–1000 ms). */
const val ADVANCED_LONG_PRESS_MS = 900L

/**
 * Exactly two tabs. A normal tap on Settings opens Settings; holding it for 900 ms opens
 * Advanced Settings (with haptic feedback). TalkBack users get the same choice as a named
 * long-click action.
 */
@Composable
fun ApkatBottomBar(
    selected: Tab,
    onHome: () -> Unit,
    onSettings: () -> Unit,
    onSettingsLongPress: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.navigationBarsPadding()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().height(64.dp)) {
                BottomTab("Home", Icons.Outlined.Home, Icons.Filled.Home, selected == Tab.HOME, onHome, null)
                BottomTab(
                    "Settings", Icons.Outlined.Settings, Icons.Filled.Settings, selected == Tab.SETTINGS,
                    onSettings, onSettingsLongPress,
                )
            }
        }
    }
}

@Composable
private fun RowScope.BottomTab(
    label: String,
    icon: ImageVector,
    selectedIcon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)?,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val hasLongPress = onLongPress != null

    Column(
        modifier = Modifier
            .weight(1f)
            .fillMaxHeight()
            .indication(interaction, ripple(bounded = true))
            .pointerInput(hasLongPress) {
                coroutineScope {
                    detectTapGestures(onPress = { offset ->
                        val press = PressInteraction.Press(offset)
                        interaction.emit(press)
                        var longFired = false
                        val longJob = if (hasLongPress) {
                            launch {
                                delay(ADVANCED_LONG_PRESS_MS)
                                longFired = true
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                currentOnLongPress?.invoke()
                            }
                        } else null
                        val released = tryAwaitRelease()
                        longJob?.cancel()
                        interaction.emit(if (released) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                        if (released && !longFired) currentOnClick()
                    })
                }
            }
            .semantics(mergeDescendants = true) {
                role = Role.Tab
                this.selected = selected
                onClick(label = "Open $label") { currentOnClick(); true }
                if (hasLongPress) {
                    onLongClick(label = "Open advanced settings") { currentOnLongPress?.invoke(); true }
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(width = 56.dp, height = 30.dp)
                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (selected) selectedIcon else icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
