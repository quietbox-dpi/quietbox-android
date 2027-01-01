package org.quietbox.android.ui.screens.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.quietbox.android.R
import org.quietbox.android.data.CoreText
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.ui.components.LinkTile
import org.quietbox.android.ui.components.Overshoot
import org.quietbox.android.ui.components.PowerButton
import org.quietbox.android.ui.components.TileList
import org.quietbox.android.ui.components.appear
import org.quietbox.android.vpn.LinkState
import org.quietbox.android.vpn.VpnStateHolder

@Composable
fun DashboardScreen(
    repository: QuietboxRepository,
    onToggleVpn: () -> Unit,
    onOpenSetup: () -> Unit,
    onOpenProfiles: () -> Unit,
    onOpenDns: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config by repository.config.collectAsStateWithLifecycle()
    val linkState by VpnStateHolder.linkState.collectAsStateWithLifecycle()

    val activeProfile = remember(config) {
        config.profiles.firstOrNull { it.name == config.active }
    }
    val isOn = linkState == LinkState.CONNECTED
    val isBusy = linkState == LinkState.CONNECTING

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 32.dp, end = 16.dp, bottom = 24.dp),
    ) {
        PowerButton(
            linkState = linkState,
            contentDesc = stringResource(if (isOn || isBusy) R.string.action_turn_off else R.string.action_turn_on),
            onClick = onToggleVpn,
            modifier = Modifier.appear(),
        )

        Spacer(modifier = Modifier.height(12.dp))

        AnimatedContent(
            targetState = linkState,
            transitionSpec = {
                val up = if (targetState == LinkState.DISCONNECTED) -1 else 1
                (slideInVertically(tween(380, easing = Overshoot)) { up * it / 2 } + fadeIn(tween(220, 80)))
                    .togetherWith(slideOutVertically(tween(220)) { -up * it / 2 } + fadeOut(tween(140)))
                    .using(SizeTransform(clip = false))
            },
            contentAlignment = Alignment.TopCenter,
            label = "status",
            modifier = Modifier.appear(),
        ) { state ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = when (state) {
                        LinkState.CONNECTED -> stringResource(R.string.status_connected)
                        LinkState.CONNECTING -> stringResource(R.string.status_connecting)
                        LinkState.DISCONNECTED -> stringResource(R.string.status_disconnected)
                    },
                    style = MaterialTheme.typography.headlineMediumEmphasized,
                    textAlign = TextAlign.Center,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = when (state) {
                        LinkState.CONNECTED -> stringResource(R.string.status_connected_detail)
                        LinkState.CONNECTING -> stringResource(R.string.status_connecting_detail)
                        LinkState.DISCONNECTED -> stringResource(R.string.status_disconnected_detail)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        TileList {
            if (activeProfile != null) {
                LinkTile(
                    index = 0,
                    count = 2,
                    icon = R.drawable.ic_tune,
                    title = stringResource(R.string.label_strategy),
                    supporting = CoreText.shownProfile(activeProfile.name) { repository.text(it) },
                    onClick = onOpenProfiles,
                )
            } else {
                LinkTile(
                    index = 0,
                    count = 2,
                    icon = R.drawable.ic_setup,
                    title = stringResource(R.string.action_start_setup),
                    supporting = stringResource(R.string.start_setup_detail),
                    onClick = onOpenSetup,
                )
            }
            LinkTile(
                index = 1,
                count = 2,
                icon = R.drawable.ic_dns,
                title = stringResource(R.string.label_dns_server),
                supporting = formatDnsLabel(config.dnsServer, plain = stringResource(R.string.dns_plain)),
                onClick = onOpenDns,
            )
        }
    }
}

internal fun formatDnsLabel(spec: String, plain: String): String {
    val proto = when {
        spec.startsWith("https://") -> "DoH"
        spec.startsWith("tls://") -> "DoT"
        else -> plain
    }
    val host = spec.substringAfter("://", spec).substringBefore("/")
    val provider = when (host) {
        "1.1.1.1" -> "Cloudflare"
        "9.9.9.9" -> "Quad9"
        "94.140.14.14" -> "AdGuard"
        "8.8.8.8" -> "Google"
        else -> host
    }
    return "$provider · $proto"
}
