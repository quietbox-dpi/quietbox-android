package org.quietbox.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.quietbox.android.data.AndroidPreferences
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

        setContent {
            val prefs by app.preferencesRepository.preferences.collectAsStateWithLifecycle(
                initialValue = AndroidPreferences(),
            )
            val config by app.quietboxRepository.config.collectAsStateWithLifecycle()

            QuietboxTheme(
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor,
                accentHex = config.accent,
            ) {
                QuietboxNavHost(
                    repository = app.quietboxRepository,
                    preferencesRepository = app.preferencesRepository,
                    setupViewModel = setupViewModel,
                    dnsViewModel = dnsViewModel,
                    onToggleVpn = { toggleVpn() },
                    onStartVpn = { requestVpnStart() },
                )
            }
        }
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
