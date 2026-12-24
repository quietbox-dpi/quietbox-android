package org.quietbox.android.ui.screens.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.data.TurkishMapper
import org.quietbox.android.ui.components.PowerButton
import org.quietbox.android.ui.components.TechnicalDetails
import org.quietbox.android.vpn.LinkState
import org.quietbox.android.vpn.VpnStateHolder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    repository: QuietboxRepository,
    onToggleVpn: () -> Unit,
    onOpenSetup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config by repository.config.collectAsStateWithLifecycle()
    val linkState by VpnStateHolder.linkState.collectAsStateWithLifecycle()
    val dnsLatencyMs by VpnStateHolder.dnsLatencyMs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var showProfilePicker by remember { mutableStateOf(false) }

    val activeProfile = remember(config) {
        config.profiles.firstOrNull { it.name == config.active }
    }
    val modeText = remember(activeProfile) {
        activeProfile?.let {
            TurkishMapper.modeLabel(it.name, repository.streamModeDescription(it.strategy))
        }.orEmpty()
    }
    val dnsDisplay = remember(config.dnsServer, dnsLatencyMs) {
        val base = formatDnsLabel(config.dnsServer)
        if (dnsLatencyMs != null) "$base · ${dnsLatencyMs} ms" else base
    }
    val isOn = linkState == LinkState.CONNECTED || linkState == LinkState.BYPASSING
    val isBusy = linkState == LinkState.CONNECTING

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
    ) {
        PowerButton(
            linkState = linkState,
            contentDesc = stringResource(if (isOn || isBusy) R.string.action_turn_off else R.string.action_turn_on),
            onClick = onToggleVpn,
        )

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = when (linkState) {
                LinkState.BYPASSING -> stringResource(R.string.status_bypassing)
                LinkState.CONNECTED -> stringResource(R.string.status_connected)
                LinkState.CONNECTING -> stringResource(R.string.status_connecting)
                LinkState.DISCONNECTED -> stringResource(R.string.status_disconnected)
            },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = when (linkState) {
                LinkState.BYPASSING -> stringResource(R.string.status_bypassing_detail)
                LinkState.CONNECTED -> stringResource(R.string.status_connected_detail)
                LinkState.CONNECTING -> stringResource(R.string.status_connecting_detail)
                LinkState.DISCONNECTED -> stringResource(R.string.status_disconnected_detail)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(24.dp))

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.label_active_profile),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (activeProfile != null) {
                                TurkishMapper.shownProfile(activeProfile.name)
                            } else {
                                stringResource(R.string.label_none)
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (config.profiles.isEmpty()) {
                        FilledTonalButton(onClick = onOpenSetup) {
                            Text(stringResource(R.string.action_start_setup))
                        }
                    } else {
                        FilledTonalButton(onClick = { showProfilePicker = true }) {
                            Text(stringResource(R.string.action_change))
                        }
                    }
                }

                if (activeProfile != null) {
                    InfoRow(
                        label = stringResource(R.string.label_mode),
                        value = modeText,
                    )
                }
                InfoRow(
                    label = stringResource(R.string.label_dns_server),
                    value = dnsDisplay,
                )
                if (activeProfile != null) {
                    InfoRow(
                        label = stringResource(R.string.label_covered_domains),
                        value = if (activeProfile.domains.isEmpty()) {
                            stringResource(R.string.label_all_sites)
                        } else {
                            activeProfile.domains.size.toString()
                        },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    TechnicalDetails(flags = activeProfile.strategy)
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(if (isOn) R.string.vpn_footer_active else R.string.vpn_footer_ready),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showProfilePicker) {
        val sheetState = rememberModalBottomSheetState()
        ModalBottomSheet(
            onDismissRequest = { showProfilePicker = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.label_active_profile),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
                config.profiles.forEachIndexed { index, profile ->
                    val selected = profile.name == config.active
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            .clickable {
                                showProfilePicker = false
                                scope.launch { repository.selectProfile(index) }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                        }
                        Text(
                            text = TurkishMapper.shownProfile(profile.name),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

internal fun formatDnsLabel(spec: String): String {
    val proto = when {
        spec.startsWith("https://") -> "DoH"
        spec.startsWith("tls://") -> "DoT"
        else -> "Düz DNS"
    }
    val host = spec.substringAfter("://", spec).substringBefore("/")
    val provider = when (host) {
        "1.1.1.1" -> "Cloudflare"
        "9.9.9.9" -> "Quad9"
        "94.140.14.14" -> "AdGuard"
        "8.8.8.8" -> "Google"
        else -> host
    }
    return "$provider $proto"
}
