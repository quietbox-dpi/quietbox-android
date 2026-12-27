package org.quietbox.android.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.quietbox.android.MainActivity
import org.quietbox.android.QuietboxApp
import org.quietbox.android.R
import org.quietbox.android.data.SplitTunnelMode
import org.quietbox.android.data.TurkishMapper
import uniffi.quietbox_android.QuietboxException
import uniffi.quietbox_android.checkHealth
import uniffi.quietbox_android.isTunnelRunning
import uniffi.quietbox_android.loadConfig
import uniffi.quietbox_android.reloadTunnel
import uniffi.quietbox_android.startTunnel
import uniffi.quietbox_android.stopTunnel

class QuietboxVpnService : VpnService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var healthJob: Job? = null
    private var startJob: Job? = null
    private val tunnelLock = Any()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                teardown()
                return START_NOT_STICKY
            }
            ACTION_RELOAD -> {
                serviceScope.launch { handleReload() }
                return START_STICKY
            }
            else -> {
                // Covers ACTION_START, ACTION_RESTART and Android Always-on VPN system start (null action).
                promoteToForeground(getString(R.string.status_connecting))
                VpnStateHolder.setError(null)
                VpnStateHolder.setLinkState(LinkState.CONNECTING)
                startJob?.cancel()
                startJob = serviceScope.launch { startVpnTunnel() }
                return START_STICKY
            }
        }
    }

    override fun onRevoke() {
        teardown()
        super.onRevoke()
    }

    override fun onDestroy() {
        teardown(stopService = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun startVpnTunnel() {
        val app = application as QuietboxApp
        val prefs = app.preferencesRepository.current()
        val configPath = app.configFile.absolutePath

        val builder = Builder()
            .setSession(getString(R.string.app_name))
            .setMtu(1500)
            .addAddress("10.10.10.1", 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer("10.10.10.2")
            .addAddress("fd00:10:10::1", 64)
            .addRoute("::", 0)
            .addDnsServer("fd00:10:10::2")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        applySplitTunneling(builder, prefs.splitTunnelMode, prefs.splitTunnelPackages)

        val job = currentCoroutineContext()
        synchronized(tunnelLock) {
            // Stopped or restarted while connecting.
            if (!job.isActive) return

            val tunInterface = try {
                builder.establish()
            } catch (e: Exception) {
                VpnStateHolder.setError(e.message ?: getString(R.string.vpn_permission_denied))
                teardown()
                return
            }

            if (tunInterface == null) {
                VpnStateHolder.setError(getString(R.string.vpn_permission_denied))
                teardown()
                return
            }

            try {
                startTunnel(tunInterface.detachFd(), configPath, prefs.blockQuic)
            } catch (e: QuietboxException) {
                VpnStateHolder.setError(TurkishMapper.error(e.userReason()))
                teardown()
                return
            } catch (e: Exception) {
                VpnStateHolder.setError(TurkishMapper.error(e.message.orEmpty()))
                teardown()
                return
            }

            VpnStateHolder.setLinkState(LinkState.CONNECTED)
            updateNotification(buildStatusSubtitle())
            startHealthMonitor()
        }
    }

    private suspend fun handleReload() {
        if (!isTunnelRunning()) return
        val app = application as QuietboxApp
        val prefs = app.preferencesRepository.current()
        try {
            reloadTunnel(app.configFile.absolutePath, prefs.blockQuic)
            updateNotification(buildStatusSubtitle())
            startHealthMonitor()
        } catch (e: QuietboxException) {
            VpnStateHolder.setError(TurkishMapper.error(e.userReason()))
        }
    }

    private fun applySplitTunneling(
        builder: Builder,
        mode: SplitTunnelMode,
        packages: Set<String>,
    ) {
        when (mode) {
            SplitTunnelMode.EXCLUDE -> {
                runCatching { builder.addDisallowedApplication(packageName) }
                for (pkg in packages) {
                    if (pkg == packageName) continue
                    try {
                        builder.addDisallowedApplication(pkg)
                    } catch (_: PackageManager.NameNotFoundException) {
                        // App may have been uninstalled since selection.
                    }
                }
            }
            SplitTunnelMode.INCLUDE -> {
                var addedAny = false
                for (pkg in packages) {
                    if (pkg == packageName) continue
                    try {
                        builder.addAllowedApplication(pkg)
                        addedAny = true
                    } catch (_: PackageManager.NameNotFoundException) {
                        // Ignore uninstalled package.
                    }
                }
                if (!addedAny) {
                    runCatching { builder.addDisallowedApplication(packageName) }
                }
            }
        }
    }

    private fun startHealthMonitor() {
        healthJob?.cancel()
        healthJob = serviceScope.launch {
            delay(1_500L)
            while (isActive && isTunnelRunning()) {
                val app = application as QuietboxApp
                val cfg = runCatching { loadConfig(app.configFile.absolutePath) }.getOrNull()
                if (cfg != null) {
                    val activeProfile = cfg.profiles.firstOrNull { it.name == cfg.active }
                    val testSite = cfg.healthSite.ifBlank {
                        cfg.categories
                            .asSequence()
                            .filter { it.enabled }
                            .flatMap { it.probes.asSequence() }
                            .filter { it.enabled }
                            .map { it.domain }
                            .firstOrNull()
                            ?: activeProfile?.domains?.firstOrNull()
                    }
                    val health = checkHealth(
                        dnsSpec = cfg.dnsServer,
                        site = testSite,
                        strategyFlags = activeProfile?.strategy,
                    )
                    VpnStateHolder.setHealth(health.dnsLatencyMs, health.bypassOpen)
                    updateNotification(buildStatusSubtitle())
                }
                delay(30_000L)
            }
        }
    }

    private fun buildStatusSubtitle(): String {
        val app = application as QuietboxApp
        val cfg = runCatching { loadConfig(app.configFile.absolutePath) }.getOrNull()
        val profile = cfg?.active?.takeIf { it.isNotBlank() }?.let { TurkishMapper.shownProfile(it) }
        val stateLabel = when (VpnStateHolder.linkState.value) {
            LinkState.BYPASSING -> getString(R.string.status_bypassing)
            LinkState.CONNECTED -> getString(R.string.status_connected)
            LinkState.CONNECTING -> getString(R.string.status_connecting)
            LinkState.DISCONNECTED -> getString(R.string.status_disconnected)
        }
        return if (profile != null) "$stateLabel · $profile" else stateLabel
    }

    private fun teardown(stopService: Boolean = true) {
        synchronized(tunnelLock) {
            healthJob?.cancel()
            healthJob = null
            startJob?.cancel()
            runCatching { stopTunnel() }
            VpnStateHolder.setLinkState(LinkState.DISCONNECTED)
        }
        if (stopService) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun promoteToForeground(subtitle: String) {
        ensureNotificationChannel()
        val notification = buildNotification(subtitle)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(subtitle: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(subtitle))
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.vpn_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.vpn_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(subtitle: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, QuietboxVpnService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_qs_tile)
            .setContentTitle(getString(R.string.vpn_notification_title))
            .setContentText(subtitle)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, getString(R.string.vpn_notification_stop), stopIntent)
            .build()
    }

    companion object {
        const val ACTION_START = "org.quietbox.android.vpn.START"
        const val ACTION_STOP = "org.quietbox.android.vpn.STOP"
        const val ACTION_RELOAD = "org.quietbox.android.vpn.RELOAD"
        const val ACTION_RESTART = "org.quietbox.android.vpn.RESTART"

        private const val CHANNEL_ID = "quietbox_vpn"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, QuietboxVpnService::class.java).apply { action = ACTION_START }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, QuietboxVpnService::class.java).apply { action = ACTION_STOP }
            context.startService(intent)
        }

        fun reload(context: Context) {
            if (VpnStateHolder.linkState.value == LinkState.DISCONNECTED) return
            val intent = Intent(context, QuietboxVpnService::class.java).apply { action = ACTION_RELOAD }
            context.startService(intent)
        }

        fun restartIfRunning(context: Context) {
            if (VpnStateHolder.linkState.value == LinkState.DISCONNECTED) return
            val intent = Intent(context, QuietboxVpnService::class.java).apply { action = ACTION_RESTART }
            ContextCompat.startForegroundService(context, intent)
        }
    }
}

fun QuietboxException.userReason(): String = when (this) {
    is QuietboxException.InvalidInput -> reason
    is QuietboxException.Io -> reason
    is QuietboxException.Tunnel -> reason
}
