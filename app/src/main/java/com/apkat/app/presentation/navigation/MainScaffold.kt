package com.apkat.app.presentation.navigation

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navigation
import com.apkat.app.AppContainer
import com.apkat.app.presentation.activity.ActivityHistoryScreen
import com.apkat.app.presentation.advanced.AdvancedSettingsScreen
import com.apkat.app.presentation.advanced.AppInfoScreen
import com.apkat.app.presentation.advanced.SyncStatusScreen
import com.apkat.app.presentation.commands.CommandHost
import com.apkat.app.presentation.components.Banner
import com.apkat.app.presentation.components.Tone
import com.apkat.app.presentation.data_sharing.DataSharingScreen
import com.apkat.app.presentation.device_info.DeviceInfoScreen
import com.apkat.app.presentation.home.HomeScreen
import com.apkat.app.presentation.permissions.PermissionsScreen
import com.apkat.app.presentation.settings.SettingsScreen
import com.apkat.app.services.notification.DeepLink
import com.apkat.app.utils.openPlayStore
import kotlinx.coroutines.flow.MutableStateFlow

private fun NavController.switchTab(graphRoute: String) {
    navigate(graphRoute) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Normal tap: show plain Settings (the Settings tab keeps its own state). */
private fun NavController.openSettings() {
    switchTab(Routes.SETTINGS_GRAPH)
    popBackStack(Routes.SETTINGS, inclusive = false)
}

private fun NavController.openAdvanced(section: String? = null) {
    openSettings()
    navigate(Routes.ADVANCED) { launchSingleTop = true }
    if (section != null) navigate(section) { launchSingleTop = true }
}

@Composable
fun MainScaffold(container: AppContainer, deepLinks: MutableStateFlow<DeepLink?>) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val inSettings = backStack?.destination?.hierarchy?.any { it.route == Routes.SETTINGS_GRAPH } == true
    val online by container.networkMonitor.isOnline.collectAsStateWithLifecycle()
    val pendingLink by deepLinks.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(pendingLink) {
        val link = pendingLink ?: return@LaunchedEffect
        deepLinks.value = null
        when (link) {
            is DeepLink.CommandLink -> nav.switchTab(Routes.HOME_GRAPH) // CommandHost shows the request.
            is DeepLink.Open -> when (link.section) {
                DeepLink.Section.HOME -> nav.switchTab(Routes.HOME_GRAPH)
                DeepLink.Section.SETTINGS -> nav.openSettings()
                DeepLink.Section.PERMISSIONS -> nav.openAdvanced(Routes.PERMISSIONS)
                DeepLink.Section.DATA_SHARING -> nav.openAdvanced(Routes.DATA_SHARING)
                DeepLink.Section.DEVICE_INFO -> nav.openAdvanced(Routes.DEVICE_INFO)
                DeepLink.Section.SYNC -> nav.openAdvanced(Routes.SYNC)
                DeepLink.Section.ACTIVITY -> nav.openAdvanced(Routes.ACTIVITY)
                DeepLink.Section.APP_INFO -> nav.openAdvanced(Routes.APP_INFO)
                DeepLink.Section.UPDATE -> context.openPlayStore()
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0.dp),
        bottomBar = {
            ApkatBottomBar(
                selected = if (inSettings) Tab.SETTINGS else Tab.HOME,
                onHome = { nav.switchTab(Routes.HOME_GRAPH) },
                onSettings = { nav.openSettings() },
                onSettingsLongPress = { nav.openAdvanced() },
            )
        },
    ) { inner ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(inner)
                .consumeWindowInsets(inner)
        ) {
            NavHost(
                navController = nav,
                startDestination = Routes.HOME_GRAPH,
                modifier = Modifier.weight(1f),
            ) {
                navigation(startDestination = Routes.HOME, route = Routes.HOME_GRAPH) {
                    composable(Routes.HOME) { HomeScreen(container, onOpenDataSharing = { nav.openAdvanced(Routes.DATA_SHARING) }) }
                }
                navigation(startDestination = Routes.SETTINGS, route = Routes.SETTINGS_GRAPH) {
                    composable(Routes.SETTINGS) { SettingsScreen(container) }
                    composable(Routes.ADVANCED) {
                        AdvancedSettingsScreen(
                            container = container,
                            onBack = { nav.popBackStack() },
                            onOpen = { route -> nav.navigate(route) { launchSingleTop = true } },
                        )
                    }
                    composable(Routes.PERMISSIONS) { PermissionsScreen(container, onBack = { nav.popBackStack() }) }
                    composable(Routes.DATA_SHARING) { DataSharingScreen(container, onBack = { nav.popBackStack() }) }
                    composable(Routes.DEVICE_INFO) { DeviceInfoScreen(container, onBack = { nav.popBackStack() }) }
                    composable(Routes.SYNC) { SyncStatusScreen(container, onBack = { nav.popBackStack() }) }
                    composable(Routes.APP_INFO) { AppInfoScreen(container, onBack = { nav.popBackStack() }) }
                    composable(Routes.ACTIVITY) { ActivityHistoryScreen(container, onBack = { nav.popBackStack() }) }
                }
            }
            if (!online) {
                Banner(
                    "You're offline. Changes will sync when you reconnect.", Tone.WARNING,
                    Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }

    // Admin requests are shown over any screen, one at a time.
    CommandHost(container)
}
