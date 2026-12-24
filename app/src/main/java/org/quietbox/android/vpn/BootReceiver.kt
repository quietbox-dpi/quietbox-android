package org.quietbox.android.vpn

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.quietbox.android.QuietboxApp

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as? QuietboxApp ?: return@launch
                val prefs = app.preferencesRepository.current()
                if (prefs.autoStartOnBoot && VpnService.prepare(context) == null) {
                    QuietboxVpnService.start(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
