package org.quietbox.android.vpn

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.quietbox.android.MainActivity
import org.quietbox.android.R

class QuietboxTileService : TileService() {

    private var listening: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        listening = CoroutineScope(Dispatchers.Main.immediate).launch {
            VpnStateHolder.linkState.collect { refreshTile(it) }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        super.onStopListening()
    }

    override fun onDestroy() {
        listening?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        super.onClick()
        val state = VpnStateHolder.linkState.value
        if (state != LinkState.DISCONNECTED) {
            QuietboxVpnService.stop(this)
            return
        }
        val consentIntent = VpnService.prepare(this)
        if (consentIntent == null) {
            QuietboxVpnService.start(this)
        } else {
            launchConsentActivity()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun launchConsentActivity() {
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_AUTO_CONNECT, true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                2,
                launch,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launch)
        }
    }

    private fun refreshTile(link: LinkState) {
        val tile = qsTile ?: return
        tile.state = when (link) {
            LinkState.DISCONNECTED -> Tile.STATE_INACTIVE
            LinkState.CONNECTING, LinkState.CONNECTED, LinkState.BYPASSING -> Tile.STATE_ACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (link) {
                LinkState.DISCONNECTED -> getString(R.string.tile_off)
                LinkState.CONNECTING -> getString(R.string.tile_connecting)
                LinkState.CONNECTED, LinkState.BYPASSING -> getString(R.string.tile_on)
            }
        }
        tile.updateTile()
    }
}
