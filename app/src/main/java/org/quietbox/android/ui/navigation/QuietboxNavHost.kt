package org.quietbox.android.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import org.quietbox.android.R
import org.quietbox.android.data.AndroidPreferences
import org.quietbox.android.data.PreferencesRepository
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.ui.screens.dashboard.DashboardScreen
import org.quietbox.android.ui.screens.dns.DnsScreen
import org.quietbox.android.ui.screens.dns.DnsViewModel
import org.quietbox.android.ui.screens.profiles.ProfilesScreen
import org.quietbox.android.ui.screens.settings.AppFilterScreen
import org.quietbox.android.ui.screens.settings.SettingsScreen
import org.quietbox.android.ui.screens.setup.SetupScreen
import org.quietbox.android.ui.screens.setup.SetupViewModel
import org.quietbox.android.vpn.VpnStateHolder

private enum class TopTab(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    HOME("home", R.string.nav_home, Icons.Rounded.Home),
    DNS("dns", R.string.nav_dns, Icons.Rounded.Dns),
    PROFILES("profiles", R.string.nav_profiles, Icons.Rounded.Tune),
    SETTINGS("settings", R.string.nav_settings, Icons.Rounded.Settings),
}

private const val ROUTE_SETUP = "setup"
private const val ROUTE_APP_FILTER = "app_filter"

@Composable
fun QuietboxNavHost(
    repository: QuietboxRepository,
    preferencesRepository: PreferencesRepository,
    setupViewModel: SetupViewModel,
    dnsViewModel: DnsViewModel,
    onToggleVpn: () -> Unit,
    onStartVpn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val notice by repository.notice.collectAsStateWithLifecycle()
    val vpnError by VpnStateHolder.lastError.collectAsStateWithLifecycle()
    val config by repository.config.collectAsStateWithLifecycle()
    val prefs by preferencesRepository.preferences.collectAsStateWithLifecycle(initialValue = AndroidPreferences())

    var checkedInitialSetup by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(config.profiles, prefs.setupCompleted) {
        if (!checkedInitialSetup) {
            checkedInitialSetup = true
            if (config.profiles.isEmpty() && !prefs.setupCompleted) {
                navController.navigate(ROUTE_SETUP) {
                    launchSingleTop = true
                }
            }
        }
    }

    LaunchedEffect(notice) {
        val text = notice
        if (!text.isNullOrBlank()) {
            snackbarHostState.showSnackbar(text)
            repository.dismissNotice()
        }
    }

    LaunchedEffect(vpnError) {
        val err = vpnError
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
            VpnStateHolder.setError(null)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = TopTab.entries.any { it.route == currentRoute }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TopTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopTab.HOME.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            composable(TopTab.HOME.route) {
                DashboardScreen(
                    repository = repository,
                    onToggleVpn = onToggleVpn,
                    onOpenSetup = {
                        setupViewModel.resetToIdle()
                        navController.navigate(ROUTE_SETUP)
                    },
                )
            }
            composable(TopTab.DNS.route) {
                DnsScreen(viewModel = dnsViewModel)
            }
            composable(TopTab.PROFILES.route) {
                ProfilesScreen(repository = repository)
            }
            composable(TopTab.SETTINGS.route) {
                SettingsScreen(
                    repository = repository,
                    preferencesRepository = preferencesRepository,
                    onOpenSetup = {
                        setupViewModel.resetToIdle()
                        navController.navigate(ROUTE_SETUP)
                    },
                    onOpenAppFilter = { navController.navigate(ROUTE_APP_FILTER) },
                )
            }
            composable(ROUTE_SETUP) {
                SetupScreen(
                    viewModel = setupViewModel,
                    repository = repository,
                    canGoBack = config.profiles.isNotEmpty() || prefs.setupCompleted,
                    onFinishAndConnect = {
                        navController.popBackStack(TopTab.HOME.route, inclusive = false)
                        onStartVpn()
                    },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_APP_FILTER) {
                AppFilterScreen(
                    preferencesRepository = preferencesRepository,
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
