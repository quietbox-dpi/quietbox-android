package org.quietbox.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.window.SplashScreenView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.quietbox.android.data.AndroidPreferences
import org.quietbox.android.data.ThemeMode
import org.quietbox.android.ui.components.AppMotion
import org.quietbox.android.ui.navigation.QuietboxNavHost
import org.quietbox.android.ui.screens.dns.DnsViewModel
import org.quietbox.android.ui.screens.setup.SetupViewModel
import org.quietbox.android.ui.theme.QuietboxTheme
import org.quietbox.android.vpn.LinkState
import org.quietbox.android.vpn.QuietboxVpnService
import org.quietbox.android.vpn.VpnStateHolder

class MainActivity : ComponentActivity() {

    private val app: QuietboxApp
        get() = application as QuietboxApp

    private val vpnConsentLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                QuietboxVpnService.start(this)
            } else {
                app.quietboxRepository.showNotice(getString(R.string.vpn_permission_denied))
            }
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // Proceed regardless: VPN runs even if the user declines notification display.
            launchVpnWithConsent()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val setupViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SetupViewModel(
                    repository = app.quietboxRepository,
                    preferences = app.preferencesRepository,
                    stopVpnBeforeScan = { QuietboxVpnService.stop(this@MainActivity) },
                ) as T
            },
        )[SetupViewModel::class.java]

        val dnsViewModel = ViewModelProvider(
            this,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    DnsViewModel(app.quietboxRepository) as T
            },
        )[DnsViewModel::class.java]

        if (intent?.getBooleanExtra(EXTRA_AUTO_CONNECT, false) == true) {
            requestVpnStart()
        }

        // runs up to the first value at once, so before anything is drawn
        lifecycleScope.launch {
            app.preferencesRepository.preferences.collect { prefs ->
                AppMotion.enabled = prefs.animations
                askForHighRefreshRate(prefs.animations)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    // Android draws the splash before the app runs, so this is for the next launch
                    splashScreen.setSplashScreenTheme(splashTheme(prefs))
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.preferencesRepository.preferences.map { it.checkUpdates }.distinctUntilChanged().collect { on ->
                    if (on) app.updateChecker.check(getString(R.string.language_code))
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && savedInstanceState == null && AppMotion.isOn) {
            AppMotion.contentCovered = true
            splashScreen.setOnExitAnimationListener(::leaveSplash)
        }

        setContent(window.decorView.createLifecycleAwareWindowRecomposer(AppMotion, lifecycle)) {
            val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle()
            val config by app.quietboxRepository.config.collectAsStateWithLifecycle()

            QuietboxTheme(
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor,
                accentHex = config.accent,
            ) {
                QuietboxNavHost(
                    repository = app.quietboxRepository,
                    preferencesRepository = app.preferencesRepository,
                    updateChecker = app.updateChecker,
                    setupViewModel = setupViewModel,
                    dnsViewModel = dnsViewModel,
                    onToggleVpn = { toggleVpn() },
                    onStartVpn = { requestVpnStart() },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        AppMotion.systemScale = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    }

    /** Left alone, Android 15 and later draws most animations at 60 Hz. Battery saver still wins over this. */
    private fun askForHighRefreshRate(high: Boolean) {
        val display = ContextCompat.getDisplayOrDefault(this)
        val now = display.mode
        val fastest = display.supportedModes
            .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate }
        window.attributes = window.attributes.apply { preferredDisplayModeId = if (high) fastest?.modeId ?: 0 else 0 }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            window.isFrameRatePowerSavingsBalanced = !high
        }
    }

    private fun splashTheme(prefs: AndroidPreferences): Int = when (prefs.themeMode) {
        ThemeMode.DARK -> if (prefs.animations) R.style.Theme_Quietbox else R.style.Theme_Quietbox_Still
        ThemeMode.LIGHT -> if (prefs.animations) R.style.Theme_Quietbox_Light else R.style.Theme_Quietbox_Light_Still
        ThemeMode.SYSTEM -> if (prefs.animations) R.style.Theme_Quietbox_System else R.style.Theme_Quietbox_System_Still
    }

    /** Lets the icon finish drawing itself, then flies through it into the app. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun leaveSplash(splash: SplashScreenView) {
        val drawnAt = splash.iconAnimationStart?.plus(splash.iconAnimationDuration ?: Duration.ZERO)
        val wait = drawnAt?.let { Duration.between(Instant.now(), it).toMillis() }?.coerceIn(0, 500) ?: 0
        splash.iconView?.animate()?.scaleX(2.4f)?.scaleY(2.4f)?.alpha(0f)?.setStartDelay(wait)?.setDuration(320)
        splash.animate().alpha(0f).setStartDelay(wait + 60).setDuration(260)
            .withStartAction { AppMotion.contentCovered = false }
            .withEndAction { splash.remove() }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_AUTO_CONNECT, false)) {
            requestVpnStart()
        }
    }

    private fun toggleVpn() {
        if (VpnStateHolder.linkState.value == LinkState.DISCONNECTED) {
            requestVpnStart()
        } else {
            QuietboxVpnService.stop(this)
        }
    }

    private fun requestVpnStart() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        launchVpnWithConsent()
    }

    private fun launchVpnWithConsent() {
        val consent = VpnService.prepare(this)
        if (consent != null) {
            vpnConsentLauncher.launch(consent)
        } else {
            QuietboxVpnService.start(this)
        }
    }

    companion object {
        const val EXTRA_AUTO_CONNECT = "org.quietbox.android.EXTRA_AUTO_CONNECT"
    }
}
