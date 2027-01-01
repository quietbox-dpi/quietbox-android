package org.quietbox.android.ui.screens.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.quietbox.android.BuildConfig
import org.quietbox.android.R
import org.quietbox.android.data.PreferencesRepository
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.data.SplitTunnelMode
import org.quietbox.android.data.ThemeMode
import org.quietbox.android.ui.components.ChoiceRow
import org.quietbox.android.ui.components.EntryRow
import org.quietbox.android.ui.components.LinkTile
import org.quietbox.android.ui.components.ScreenColumn
import org.quietbox.android.ui.components.SwitchTile
import org.quietbox.android.ui.components.TileBody
import org.quietbox.android.ui.components.TileList
import org.quietbox.android.ui.components.TilePadding
import org.quietbox.android.ui.components.TileText
import org.quietbox.android.ui.components.popIn
import org.quietbox.android.ui.components.tileColors
import org.quietbox.android.ui.theme.QuietboxPalette
import org.quietbox.android.vpn.QuietboxVpnService

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(
    repository: QuietboxRepository,
    preferencesRepository: PreferencesRepository,
    onOpenSetup: () -> Unit,
    onOpenAppFilter: () -> Unit,
    onCheckNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val config by repository.config.collectAsStateWithLifecycle()
    val prefs by preferencesRepository.preferences.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val currentAccentRgb = remember(config.accent) { QuietboxPalette.parseOrDefault(config.accent) }
    var hexInput by remember(config.accent) { mutableStateOf("") }

    val filteredApps = prefs.splitTunnelPackages.size
    val filterSummary = when {
        filteredApps == 0 -> stringResource(R.string.app_filter_all)
        prefs.splitTunnelMode == SplitTunnelMode.EXCLUDE -> stringResource(R.string.app_filter_excluded, filteredApps)
        else -> stringResource(R.string.app_filter_included, filteredApps)
    }

    val hasDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val showAccent = !prefs.dynamicColor || !hasDynamicColor
    val appearanceCount = 2 + (if (hasDynamicColor) 1 else 0) + (if (showAccent) 1 else 0)

    ScreenColumn(
        title = stringResource(R.string.settings_title),
        subtitle = stringResource(R.string.settings_subtitle),
        modifier = modifier,
    ) {
        TileList(title = stringResource(R.string.settings_appearance)) {
            TileBody(0, appearanceCount) {
                Text(text = stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyLarge)
                val themeLabels = mapOf(
                    ThemeMode.SYSTEM to stringResource(R.string.theme_system),
                    ThemeMode.DARK to stringResource(R.string.theme_dark),
                    ThemeMode.LIGHT to stringResource(R.string.theme_light),
                )
                ChoiceRow(
                    options = themeLabels.keys.toList(),
                    isSelected = { it == prefs.themeMode },
                    label = themeLabels::getValue,
                    onSelect = { mode -> scope.launch { preferencesRepository.setThemeMode(mode) } },
                )
            }

            if (hasDynamicColor) {
                SwitchTile(
                    index = 1,
                    count = appearanceCount,
                    title = stringResource(R.string.settings_dynamic_color),
                    supporting = stringResource(R.string.settings_dynamic_color_desc),
                    checked = prefs.dynamicColor,
                    onCheckedChange = { enabled ->
                        scope.launch { preferencesRepository.setDynamicColor(enabled) }
                    },
                )
            }

            AnimatedVisibility(visible = showAccent) {
                TileBody(appearanceCount - 2, appearanceCount) {
                    Text(
                        text = stringResource(R.string.settings_accent_color),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.selectableGroup(),
                    ) {
                        QuietboxPalette.PresetAccents.forEach { rgb ->
                            val selected = rgb == currentAccentRgb
                            Swatch(rgb = rgb, selected = selected) {
                                scope.launch { repository.setAccentHex(QuietboxPalette.toHex(rgb)) }
                            }
                        }
                    }

                    EntryRow(
                        value = hexInput,
                        onValueChange = { hexInput = it },
                        label = stringResource(R.string.settings_custom_color),
                        placeholder = QuietboxPalette.toHex(currentAccentRgb),
                        button = stringResource(R.string.action_apply),
                        onSubmit = {
                            val parsed = QuietboxPalette.parseHex(hexInput)
                            if (parsed != null) {
                                scope.launch {
                                    repository.setAccentHex(QuietboxPalette.toHex(parsed))
                                    hexInput = ""
                                }
                            } else {
                                repository.showNotice(
                                    repository.text(R.string.notice_invalid_color, hexInput.trim()),
                                )
                            }
                        },
                    )
                }
            }

            SwitchTile(
                index = appearanceCount - 1,
                count = appearanceCount,
                title = stringResource(R.string.settings_animations),
                supporting = stringResource(R.string.settings_animations_desc),
                checked = prefs.animations,
                onCheckedChange = { enabled ->
                    scope.launch { preferencesRepository.setAnimations(enabled) }
                },
            )
        }

        TileList(title = stringResource(R.string.settings_vpn_section)) {
            LinkTile(
                index = 0,
                count = 6,
                title = stringResource(R.string.settings_rerun_setup),
                supporting = stringResource(R.string.settings_rerun_setup_desc),
                onClick = onOpenSetup,
            )
            LinkTile(
                index = 1,
                count = 6,
                title = stringResource(R.string.settings_app_filter),
                supporting = "${stringResource(R.string.settings_app_filter_desc)} ($filterSummary)",
                onClick = onOpenAppFilter,
            )
            SwitchTile(
                index = 2,
                count = 6,
                title = stringResource(R.string.settings_block_quic),
                supporting = stringResource(R.string.settings_block_quic_desc),
                checked = prefs.blockQuic,
                onCheckedChange = { enabled ->
                    scope.launch {
                        preferencesRepository.setBlockQuic(enabled)
                        QuietboxVpnService.reload(context)
                    }
                },
            )
            SwitchTile(
                index = 3,
                count = 6,
                title = stringResource(R.string.settings_auto_start),
                supporting = stringResource(R.string.settings_auto_start_desc),
                checked = prefs.autoStartOnBoot,
                onCheckedChange = { enabled ->
                    scope.launch { preferencesRepository.setAutoStartOnBoot(enabled) }
                },
            )
            LinkTile(
                index = 4,
                count = 6,
                title = stringResource(R.string.settings_always_on_vpn),
                supporting = stringResource(R.string.settings_always_on_vpn_desc),
                onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                },
            )
            LinkTile(
                index = 5,
                count = 6,
                title = stringResource(R.string.settings_battery_opt),
                supporting = stringResource(R.string.settings_battery_opt_desc),
                onClick = {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                },
            )
        }

        TileList(title = stringResource(R.string.settings_about)) {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(0, 4),
                colors = tileColors(),
                contentPadding = TilePadding,
            ) {
                TileText(stringResource(R.string.settings_engine), stringResource(R.string.settings_engine_value))
            }
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(1, 4),
                colors = tileColors(),
                contentPadding = TilePadding,
            ) {
                TileText(stringResource(R.string.settings_version), BuildConfig.VERSION_NAME)
            }
            SwitchTile(
                index = 2,
                count = 4,
                title = stringResource(R.string.settings_updates),
                supporting = stringResource(R.string.settings_updates_desc),
                checked = prefs.checkUpdates,
                onCheckedChange = { enabled ->
                    scope.launch { preferencesRepository.setCheckUpdates(enabled) }
                },
            )
            LinkTile(
                index = 3,
                count = 4,
                title = stringResource(R.string.settings_check_now),
                supporting = stringResource(R.string.settings_check_now_desc),
                onClick = onCheckNow,
            )
        }
    }
}

/** A colour to pick: a circle that turns into the wavy shape of the power button when it is picked. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Swatch(rgb: Int, selected: Boolean, onClick: () -> Unit) {
    val picked by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 300f),
        label = "swatch",
    )
    val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
    val path = remember { Path() }
    val haptics = LocalHapticFeedback.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.RadioButton) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }
            .drawBehind {
                morph.toPath(progress = picked.coerceIn(0f, 1f), path = path)
                rotate(120f * picked) {
                    scale(size.width, size.height, Offset.Zero) { drawPath(path, QuietboxPalette.colorFromRgb(rgb)) }
                }
            }
            .semantics { contentDescription = QuietboxPalette.toHex(rgb) },
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                // the presets are light in both themes
                tint = Color.Black,
                modifier = Modifier.popIn(turn = 120f),
            )
        }
    }
}
