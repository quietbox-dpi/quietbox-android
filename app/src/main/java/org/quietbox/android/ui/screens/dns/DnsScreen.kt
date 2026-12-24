package org.quietbox.android.ui.screens.dns

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.quietbox.android.R
import org.quietbox.android.ui.components.StatusPill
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

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.dns_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.dns_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (privateDnsActive) {
            Card(
                shape = RoundedCornerShape(16.dp),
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
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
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
                    ) {
                        Text(
                            text = stringResource(R.string.dns_open_network_settings),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }

        Button(
            onClick = { viewModel.runBenchmark() },
            enabled = !state.benchmarking,
        ) {
            Text(
                text = stringResource(if (state.benchmarking) R.string.dns_benchmarking else R.string.dns_benchmark),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.providers.forEach { provider ->
                DnsProviderCard(
                    provider = provider,
                    onSelect = { viewModel.selectDns(it) },
                    onRemove = { viewModel.removeCustomDns(it) },
                )
            }
        }

        Card(
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.dns_custom_heading),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                val submitDns = {
                    val value = customInput.trim()
                    if (value.isNotEmpty()) {
                        viewModel.addCustomDns(value) { customInput = "" }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = customInput,
                        onValueChange = { customInput = it },
                        label = { Text(stringResource(R.string.dns_address_label)) },
                        placeholder = { Text(stringResource(R.string.dns_address_placeholder)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitDns() }),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = submitDns) {
                        Text(stringResource(R.string.action_add))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DnsProviderCard(
    provider: DnsProviderItem,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    val containerColor = if (provider.selected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val inkColor = if (provider.selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val softColor = if (provider.selected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val errorColor = LocalQuietboxColors.current.errorText

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onSelect(provider.shownSpec) },
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                RadioButton(
                    selected = provider.selected,
                    onClick = { onSelect(provider.shownSpec) },
                    colors = RadioButtonDefaults.colors(
                        selectedColor = inkColor,
                        unselectedColor = softColor,
                    ),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = provider.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = inkColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (provider.best) {
                            StatusPill(text = stringResource(R.string.dns_best))
                        }
                        if (provider.poisoned) {
                            StatusPill(
                                text = stringResource(R.string.dns_poisoned),
                                contentColor = errorColor,
                            )
                        }
                    }
                    if (provider.detail.isNotEmpty()) {
                        Text(
                            text = provider.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = softColor,
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.width(72.dp),
                ) {
                    Text(
                        text = provider.latencyLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (provider.failed) errorColor else inkColor,
                        textAlign = TextAlign.End,
                    )
                    LinearProgressIndicator(
                        progress = { provider.barProgress },
                        color = if (provider.poisoned) errorColor else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp)),
                    )
                }
                if (provider.custom) {
                    IconButton(
                        onClick = { onRemove(provider.shownSpec) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            tint = softColor,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            if (provider.options.size > 1) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    provider.options.forEachIndexed { idx, opt ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, provider.options.size),
                            selected = opt.selected,
                            onClick = { onSelect(opt.spec) },
                            label = {
                                Text(
                                    text = opt.protocolLabel,
                                    color = when {
                                        opt.selected -> MaterialTheme.colorScheme.onSecondaryContainer
                                        opt.poisoned || opt.failed -> errorColor
                                        else -> MaterialTheme.colorScheme.onSurface
                                    },
                                )
                            },
                        )
                    }
                }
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
