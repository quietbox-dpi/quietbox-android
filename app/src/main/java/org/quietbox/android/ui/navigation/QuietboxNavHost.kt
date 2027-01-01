package org.quietbox.android.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlin.math.sign
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.data.PreferencesRepository
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.data.UpdateChecker
import org.quietbox.android.ui.components.Overshoot
import org.quietbox.android.ui.components.UpdateDialog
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
    @DrawableRes val icon: Int,
    @DrawableRes val selectedIcon: Int,
) {
    HOME("home", R.string.nav_home, R.drawable.ic_home, R.drawable.ic_home_filled),
    DNS("dns", R.string.nav_dns, R.drawable.ic_dns, R.drawable.ic_dns_filled),
    PROFILES("profiles", R.string.nav_profiles, R.drawable.ic_tune, R.drawable.ic_tune),
    SETTINGS("settings", R.string.nav_settings, R.drawable.ic_settings, R.drawable.ic_settings_filled),
}

private const val ROUTE_SETUP = "setup"
private const val ROUTE_APP_FILTER = "app_filter"

private typealias Pages = AnimatedContentTransitionScope<NavBackStackEntry>

/** Which way the tab bar moves: -1 left, 1 right, 0 when one of the two pages is not a tab. */
private fun Pages.tabStep(): Int {
    val from = TopTab.entries.indexOfFirst { it.route == initialState.destination.route }
    val to = TopTab.entries.indexOfFirst { it.route == targetState.destination.route }
    return if (from < 0 || to < 0) 0 else (to - from).sign
}

/** Tabs come from their side of the bar. Other pages come forward out of the one they were opened from. */
private fun enter(step: Int, slide: FiniteAnimationSpec<IntOffset>, forward: Boolean): EnterTransition =
    fadeIn(tween(200, 40)) + if (step != 0) {
        slideInHorizontally(slide) { it * step / 3 }
    } else {
        scaleIn(tween(360, easing = Overshoot), initialScale = if (forward) 0.86f else 1.08f)
    }

private fun exit(step: Int, slide: FiniteAnimationSpec<IntOffset>, forward: Boolean): ExitTransition =
    fadeOut(tween(140)) + if (step != 0) {
        slideOutHorizontally(slide) { -it * step / 3 }
    } else {
        scaleOut(tween(240), targetScale = if (forward) 1.08f else 0.86f)
    }

/** Looks like the iOS one; Material's own item has a narrower indicator. */
@Composable
private fun TabItem(tab: TopTab, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val open by animateFloatAsState(if (selected) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "tab")
    val interaction = remember { MutableInteractionSource() }

    // swings out and back when the tab is opened
    val swing = remember { Animatable(0f) }
    var wasSelected by remember { mutableStateOf(selected) }
    LaunchedEffect(selected) {
        if (selected && !wasSelected) {
            swing.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 260f), initialVelocity = 14f)
        }
        wasSelected = selected
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .selectable(selected, interaction, indication = null, role = Role.Tab, onClick = onClick)
            .padding(top = 10.dp, bottom = 4.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 64.dp, height = 32.dp)
                .clip(CircleShape)
                .indication(interaction, ripple()),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 0.4f + 0.6f * open
                        alpha = open
                    }
                    .background(colors.secondaryContainer, CircleShape),
            )
            Icon(
                painter = painterResource(if (selected) tab.selectedIcon else tab.icon),
                contentDescription = null,
                tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant,
                modifier = Modifier.graphicsLayer {
                    when (tab) {
                        TopTab.HOME -> translationY = -swing.value * 9.dp.toPx()
                        TopTab.SETTINGS -> rotationZ = swing.value * 120f
                        TopTab.DNS, TopTab.PROFILES -> rotationZ = swing.value * 32f
                    }
                },
            )
        }
        Text(
            text = stringResource(tab.labelRes),
            color = if (selected) colors.onSurface else colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun QuietboxNavHost(
    repository: QuietboxRepository,
    preferencesRepository: PreferencesRepository,
    updateChecker: UpdateChecker,
    setupViewModel: SetupViewModel,
    dnsViewModel: DnsViewModel,
    onToggleVpn: () -> Unit,
    onStartVpn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navController = rememberNavController()
    val haptics = LocalHapticFeedback.current
    val snackbarHostState = remember { SnackbarHostState() }
    val notice by repository.notice.collectAsStateWithLifecycle()
    val vpnError by VpnStateHolder.lastError.collectAsStateWithLifecycle()
    val config by repository.config.collectAsStateWithLifecycle()
    val prefs by preferencesRepository.preferences.collectAsStateWithLifecycle()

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
            haptics.performHapticFeedback(HapticFeedbackType.Reject)
            snackbarHostState.showSnackbar(err)
            VpnStateHolder.setError(null)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val openTab = { tab: TopTab ->
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }
    val slide = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val showBottomBar = TopTab.entries.any { it.route == currentRoute }

    val update by updateChecker.update.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    update?.takeIf { currentRoute != ROUTE_SETUP }?.let { latest ->
        UpdateDialog(
            latest = latest,
            onLater = { scope.launch { updateChecker.hide(latest.version) } },
            onDownload = updateChecker::close,
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                ShortNavigationBar {
                    TopTab.entries.forEach { tab ->
                        TabItem(
                            tab = tab,
                            selected = currentRoute == tab.route,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                openTab(tab)
                            },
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
            enterTransition = { enter(tabStep(), slide, forward = true) },
            exitTransition = { exit(tabStep(), slide, forward = true) },
            popEnterTransition = { enter(tabStep(), slide, forward = false) },
            popExitTransition = { exit(tabStep(), slide, forward = false) },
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
                    onOpenProfiles = { openTab(TopTab.PROFILES) },
                    onOpenDns = { openTab(TopTab.DNS) },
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
                    onCheckNow = {
                        scope.launch {
                            repository.showNotice(repository.text(R.string.update_checking))
                            when (updateChecker.checkNow(repository.text(R.string.language_code))) {
                                true -> repository.dismissNotice()
                                false -> repository.showNotice(repository.text(R.string.update_none))
                                null -> repository.showNotice(repository.text(R.string.update_failed))
                            }
                        }
                    },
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
