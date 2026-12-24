package org.quietbox.android.ui.screens.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.quietbox.android.BuildConfig
import org.quietbox.android.R
import org.quietbox.android.data.AndroidPreferences
import org.quietbox.android.data.PreferencesRepository
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.data.SplitTunnelMode
import org.quietbox.android.data.ThemeMode
import org.quietbox.android.ui.theme.QuietboxPalette
import org.quietbox.android.vpn.QuietboxVpnService

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    repository: QuietboxRepository,
    preferencesRepository: PreferencesRepository,
    onOpenSetup: () -> Unit,
    onOpenAppFilter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config by repository.config.collectAsStateWithLifecycle()
    val prefs by preferencesRepository.preferences.collectAsStateWithLifecycle(initialValue = AndroidPreferences())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val currentAccentRgb = remember(config.accent) { QuietboxPalette.parseOrDefault(config.accent) }
    var hexInput by remember(config.accent) { mutableStateOf("") }

    val filterSummary = remember(prefs.splitTunnelMode, prefs.splitTunnelPackages) {
        val count = prefs.splitTunnelPackages.size
        when {
            count == 0 -> "Tüm uygulamalar"
            prefs.splitTunnelMode == SplitTunnelMode.EXCLUDE -> "$count uygulama hariç tutuldu"
            else -> "Yalnızca $count uygulama seçili"
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.settings_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // Appearance card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_appearance),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                Text(
                    text = stringResource(R.string.settings_theme),
                    style = MaterialTheme.typography.bodyMedium,
                )
                val themeOptions = listOf(
                    ThemeMode.SYSTEM to stringResource(R.string.theme_system),
                    ThemeMode.DARK to stringResource(R.string.theme_dark),
                    ThemeMode.LIGHT to stringResource(R.string.theme_light),
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    themeOptions.forEachIndexed { idx, (mode, label) ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(idx, themeOptions.size),
                            selected = prefs.themeMode == mode,
                            onClick = { scope.launch { preferencesRepository.setThemeMode(mode) } },
                            label = { Text(label) },
                        )
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    ToggleSettingRow(
                        title = stringResource(R.string.settings_dynamic_color),
                        description = stringResource(R.string.settings_dynamic_color_desc),
                        checked = prefs.dynamicColor,
                        onCheckedChange = { enabled ->
                            scope.launch { preferencesRepository.setDynamicColor(enabled) }
                        },
                    )
                }

                if (!prefs.dynamicColor || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = stringResource(R.string.settings_accent_color),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        QuietboxPalette.PresetAccents.forEach { rgb ->
                            val selected = rgb == currentAccentRgb
                            val color = QuietboxPalette.colorFromRgb(rgb)
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .then(
                                        if (selected) {
                                            Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable {
                                        scope.launch { repository.setAccentHex(QuietboxPalette.toHex(rgb)) }
                                    },
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(color),
                                ) {
                                    if (selected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val applyCustomHex: () -> Unit = {
                        val parsed = QuietboxPalette.parseHex(hexInput)
                        if (parsed != null) {
                            scope.launch {
                                repository.setAccentHex(QuietboxPalette.toHex(parsed))
                                hexInput = ""
                            }
                        } else {
                            repository.showNotice(
                                "'${hexInput.trim()}' geçerli bir renk değil. #9BD48A gibi altı haneli bir kod girin.",
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedTextField(
                            value = hexInput,
                            onValueChange = { hexInput = it },
                            label = { Text(stringResource(R.string.settings_custom_color)) },
                            placeholder = { Text(QuietboxPalette.toHex(currentAccentRgb)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { applyCustomHex() }),
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(onClick = applyCustomHex) {
                            Text(stringResource(R.string.action_apply))
                        }
                    }
                }
            }
        }

        // VPN & Network card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_vpn_section),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                ActionSettingRow(
                    title = stringResource(R.string.settings_rerun_setup),
                    description = stringResource(R.string.settings_rerun_setup_desc),
                    buttonLabel = stringResource(R.string.setup_start),
                    onClick = onOpenSetup,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ActionSettingRow(
                    title = stringResource(R.string.settings_app_filter),
                    description = "${stringResource(R.string.settings_app_filter_desc)} ($filterSummary)",
                    buttonLabel = stringResource(R.string.action_change),
                    onClick = onOpenAppFilter,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ToggleSettingRow(
                    title = stringResource(R.string.settings_block_quic),
                    description = stringResource(R.string.settings_block_quic_desc),
                    checked = prefs.blockQuic,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            preferencesRepository.setBlockQuic(enabled)
                            QuietboxVpnService.reload(context)
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ToggleSettingRow(
                    title = stringResource(R.string.settings_auto_start),
                    description = stringResource(R.string.settings_auto_start_desc),
                    checked = prefs.autoStartOnBoot,
                    onCheckedChange = { enabled ->
                        scope.launch { preferencesRepository.setAutoStartOnBoot(enabled) }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ActionSettingRow(
                    title = stringResource(R.string.settings_always_on_vpn),
                    description = stringResource(R.string.settings_always_on_vpn_desc),
                    buttonLabel = stringResource(R.string.settings_open),
                    onClick = {
                        runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                ActionSettingRow(
                    title = stringResource(R.string.settings_battery_opt),
                    description = stringResource(R.string.settings_battery_opt_desc),
                    buttonLabel = stringResource(R.string.settings_open),
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    },
                )
            }
        }

        // About card
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_about),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.settings_engine),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = stringResource(R.string.settings_engine_value),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.settings_version),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = BuildConfig.VERSION_NAME,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ActionSettingRow(
    title: String,
    description: String,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FilledTonalButton(onClick = onClick) {
            Text(buttonLabel)
        }
    }
}

@Composable
private fun ToggleSettingRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
