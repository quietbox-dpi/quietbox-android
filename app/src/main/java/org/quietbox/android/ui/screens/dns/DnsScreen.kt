package org.quietbox.android.ui.screens.dns

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.quietbox.android.R
import org.quietbox.android.ui.components.AnimatedRows
import org.quietbox.android.ui.components.BigButton
import org.quietbox.android.ui.components.ChoiceRow
import org.quietbox.android.ui.components.EntryRow
import org.quietbox.android.ui.components.ScreenColumn
import org.quietbox.android.ui.components.StatusPill
import org.quietbox.android.ui.components.TileBody
import org.quietbox.android.ui.components.TileList
import org.quietbox.android.ui.components.appear
import org.quietbox.android.ui.components.popIn
import org.quietbox.android.ui.components.pressScale
import org.quietbox.android.ui.components.tileColors
import org.quietbox.android.ui.theme.LocalQuietboxColors

@Composable
fun DnsScreen(
    viewModel: DnsViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var customInput by remember { mutableStateOf("") }
    val privateDnsActive = remember(context) { isPrivateDnsActive(context) }

    ScreenColumn(
        title = stringResource(R.string.dns_title),
        subtitle = stringResource(R.string.dns_subtitle),
        modifier = modifier,
    ) {
        if (privateDnsActive) {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(16.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        Text(
                            text = stringResource(R.string.dns_private_dns_warning_title),
                            style = MaterialTheme.typography.titleSmallEmphasized,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    Text(
                        text = stringResource(R.string.dns_private_dns_warning_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                            }
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(
                            text = stringResource(R.string.dns_open_network_settings),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }

        BigButton(
            text = stringResource(if (state.benchmarking) R.string.dns_benchmarking else R.string.dns_benchmark),
            onClick = { viewModel.runBenchmark() },
            enabled = !state.benchmarking,
            busy = state.benchmarking,
        )

        TileList {
            AnimatedRows(items = state.providers, key = { it.name }, moves = true) { index, provider ->
                DnsProviderTile(
                    index = index,
                    count = state.providers.size,
                    provider = provider,
                    onSelect = { viewModel.selectDns(it) },
                    onRemove = { viewModel.removeCustomDns(it) },
                )
            }
        }

        TileList(title = stringResource(R.string.dns_custom_heading)) {
            TileBody(0, 1) {
                EntryRow(
                    value = customInput,
                    onValueChange = { customInput = it },
                    label = stringResource(R.string.dns_address_label),
                    placeholder = stringResource(R.string.dns_address_placeholder),
                    button = stringResource(R.string.action_add),
                    onSubmit = {
                        val value = customInput.trim()
                        if (value.isNotEmpty()) {
                            viewModel.addCustomDns(value) { customInput = "" }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun DnsProviderTile(
    index: Int,
    count: Int,
    provider: DnsProviderItem,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val errorColor = LocalQuietboxColors.current.errorText
    val interaction = remember { MutableInteractionSource() }
    // both count up from zero when a speed test ends
    val latency by animateIntAsState(provider.latencyMs?.toInt() ?: 0, tween(900, easing = FastOutSlowInEasing), label = "latency")
    val bar = animateFloatAsState(provider.barProgress, tween(900, easing = FastOutSlowInEasing), label = "bar")

    SegmentedListItem(
        selected = provider.selected,
        onClick = { onSelect(provider.shownSpec) },
        interactionSource = interaction,
        modifier = Modifier
            .appear()
            .pressScale(interaction),
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = tileColors(),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                RadioButton(selected = provider.selected, onClick = null)
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = provider.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (provider.best) {
                            StatusPill(
                                text = stringResource(R.string.dns_best),
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.popIn(turn = 40f),
                            )
                        }
                        if (provider.poisoned) {
                            StatusPill(
                                text = stringResource(R.string.dns_poisoned),
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.popIn(),
                            )
                        }
                    }
                    if (provider.detail.isNotEmpty()) {
                        Text(text = provider.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.width(72.dp),
                ) {
                    Text(
                        text = when {
                            provider.failed -> stringResource(R.string.dns_failed)
                            provider.latencyMs == null -> "–"
                            else -> "$latency ms"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (provider.failed) errorColor else LocalContentColor.current,
                        textAlign = TextAlign.End,
                    )
                    LinearProgressIndicator(
                        progress = { bar.value },
                        color = if (provider.poisoned) errorColor else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        drawStopIndicator = {},
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (provider.custom) {
                    IconButton(
                        onClick = { onRemove(provider.shownSpec) },
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_delete),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (provider.options.size > 1) {
                ChoiceRow(
                    options = provider.options,
                    isSelected = { it.selected },
                    label = { it.protocolLabel },
                    onSelect = { onSelect(it.spec) },
                    isFailed = { it.poisoned || it.failed },
                )
            }
        }
    }
}

private fun isPrivateDnsActive(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
    val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val active = cm.activeNetwork ?: return false
    val props = cm.getLinkProperties(active) ?: return false
    return props.isPrivateDnsActive
}
