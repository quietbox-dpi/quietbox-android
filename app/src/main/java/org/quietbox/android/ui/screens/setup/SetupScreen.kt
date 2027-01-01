package org.quietbox.android.ui.screens.setup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.data.CoreText
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.ui.components.AnimatedRows
import org.quietbox.android.ui.components.BigButton
import org.quietbox.android.ui.components.CheckSwitch
import org.quietbox.android.ui.components.EntryRow
import org.quietbox.android.ui.components.ExpandArrow
import org.quietbox.android.ui.components.Overshoot
import org.quietbox.android.ui.components.ScreenColumn
import org.quietbox.android.ui.components.StatusPill
import org.quietbox.android.ui.components.TechnicalDetails
import org.quietbox.android.ui.components.TileBody
import org.quietbox.android.ui.components.TileList
import org.quietbox.android.ui.components.TilePadding
import org.quietbox.android.ui.components.TileText
import org.quietbox.android.ui.components.appear
import org.quietbox.android.ui.components.popIn
import org.quietbox.android.ui.components.pressScale
import org.quietbox.android.ui.components.tileColors
import org.quietbox.android.ui.theme.LocalQuietboxColors
import uniffi.quietbox_android.UiCategory

@Composable
fun SetupScreen(
    viewModel: SetupViewModel,
    repository: QuietboxRepository,
    canGoBack: Boolean,
    onFinishAndConnect: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val config by repository.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var newSiteInput by remember { mutableStateOf("") }
    val expandedCategories = remember { mutableStateMapOf<String, Boolean>() }

    val stepIndex = when (state.phase) {
        SetupPhase.IDLE -> 0
        SetupPhase.DNS -> 1
        SetupPhase.SITES -> 2
        SetupPhase.STRATEGIES -> 3
        SetupPhase.DONE -> 4
    }

    ScreenColumn(
        title = stringResource(if (canGoBack) R.string.setup_title else R.string.setup_welcome_title),
        subtitle = stringResource(R.string.setup_subtitle),
        modifier = modifier,
    ) {
        TileList {
            StepTile(index = 1, current = stepIndex, text = stringResource(R.string.setup_step_dns))
            StepTile(index = 2, current = stepIndex, text = stringResource(R.string.setup_step_sites))
            StepTile(
                index = 3,
                current = stepIndex,
                text = stringResource(R.string.setup_step_strategy),
                progress = if (state.phase == SetupPhase.STRATEGIES) {
                    {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(top = 6.dp),
                        ) {
                            LinearWavyProgressIndicator(
                                progress = { state.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(text = state.tryingText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    null
                },
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.phase == SetupPhase.DONE) {
                BigButton(text = stringResource(R.string.setup_open_app), onClick = onFinishAndConnect)
            }
            if (state.isRunning) {
                BigButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = { viewModel.cancelScan() },
                    tonal = true,
                )
            } else {
                val idle = state.phase == SetupPhase.IDLE
                BigButton(
                    text = stringResource(if (idle) R.string.setup_start else R.string.setup_run_again),
                    onClick = { viewModel.startScan() },
                    tonal = !idle,
                )
                if (idle && canGoBack) {
                    BigButton(text = stringResource(R.string.action_back), onClick = onBack, tonal = true)
                }
            }
        }

        AnimatedVisibility(
            visible = state.phase == SetupPhase.DONE,
            enter = expandVertically(tween(420, easing = Overshoot)) +
                scaleIn(tween(460, easing = Overshoot), initialScale = 0.7f) + fadeIn(),
            // its text is already gone when a new scan starts
            exit = ExitTransition.None,
        ) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(20.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setup_done_heading),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                    Text(text = state.resultText, style = MaterialTheme.typography.bodyMedium)
                    if (state.resultStrategy.isNotEmpty()) {
                        TechnicalDetails(
                            flags = state.resultStrategy,
                            inkColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            softColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
        }

        TileList(title = stringResource(R.string.setup_sites_heading)) {
            // the entry field is the first tile while it is shown
            val offset = if (state.isRunning) 0 else 1
            val count = config.categories.size + offset
            if (!state.isRunning) {
                TileBody(0, count) {
                    EntryRow(
                        value = newSiteInput,
                        onValueChange = { newSiteInput = it },
                        label = stringResource(R.string.setup_add_site_label),
                        placeholder = stringResource(R.string.setup_add_site_placeholder),
                        button = stringResource(R.string.action_add),
                        onSubmit = {
                            val value = newSiteInput.trim()
                            if (value.isNotEmpty()) {
                                scope.launch {
                                    val res = repository.addCustomProbe(value)
                                    res.onSuccess { newSiteInput = "" }
                                        .onFailure { repository.showNotice(it.message.orEmpty()) }
                                }
                            }
                        },
                    )
                }
            }

            config.categories.forEachIndexed { index, category ->
                CategoryTile(
                    index = index + offset,
                    count = count,
                    category = category,
                    expanded = expandedCategories[category.name] ?: false,
                    locked = state.isRunning,
                    checks = state.checks,
                    onToggleExpand = {
                        expandedCategories[category.name] = !(expandedCategories[category.name] ?: false)
                    },
                    onToggleCategory = { scope.launch { repository.toggleCategory(index) } },
                    onToggleProbe = { domain -> scope.launch { repository.toggleProbe(domain) } },
                    onRemoveProbe = { domain -> scope.launch { repository.removeCustomProbe(domain) } },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StepTile(index: Int, current: Int, text: String, progress: @Composable (() -> Unit)? = null) {
    val done = current > index
    val active = current == index

    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index - 1, 3),
        colors = tileColors(),
        modifier = Modifier.appear(),
        leadingContent = {
            when {
                done -> Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .popIn(turn = 180f)
                        .size(32.dp)
                        .background(MaterialTheme.colorScheme.primary, MaterialShapes.Cookie9Sided.toShape())
                        .padding(6.dp),
                )
                active -> CircularWavyProgressIndicator(
                    modifier = Modifier
                        .popIn()
                        .size(32.dp),
                )
                else -> Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(32.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                ) {
                    Text(text = index.toString(), style = MaterialTheme.typography.labelLarge)
                }
            }
        },
        supportingContent = progress,
    ) {
        Text(
            text = text,
            style = if (active) MaterialTheme.typography.bodyLargeEmphasized else MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun CategoryTile(
    index: Int,
    count: Int,
    category: UiCategory,
    expanded: Boolean,
    locked: Boolean,
    checks: Map<String, SiteCheckBadge>,
    onToggleExpand: () -> Unit,
    onToggleCategory: () -> Unit,
    onToggleProbe: (String) -> Unit,
    onRemoveProbe: (String) -> Unit,
) {
    val activeCount = if (category.enabled) category.probes.count { it.enabled } else 0
    val isCustom = category.name == CoreText.CUSTOM_CATEGORY
    val semantic = LocalQuietboxColors.current
    val interaction = remember { MutableInteractionSource() }

    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SegmentedListItem(
            onClick = onToggleExpand,
            interactionSource = interaction,
            modifier = Modifier
                .appear()
                .pressScale(interaction),
            shapes = ListItemDefaults.segmentedShapes(index, if (expanded) count + 1 else count),
            colors = tileColors(),
            contentPadding = TilePadding,
            leadingContent = {
                ExpandArrow(expanded)
            },
            trailingContent = {
                CheckSwitch(
                    checked = category.enabled,
                    onCheckedChange = { onToggleCategory() },
                    enabled = !locked,
                )
            },
        ) {
            TileText(
                title = CoreText.category(category.name)?.let { stringResource(it) } ?: category.name,
                supporting = "$activeCount / ${category.probes.size}",
            )
        }

        AnimatedVisibility(visible = expanded) {
            TileBody(index + 1, count + 1) {
                Column {
                    if (category.probes.isEmpty()) {
                        Text(
                            text = stringResource(R.string.setup_custom_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        AnimatedRows(items = category.probes, key = { it.domain }) { _, probe ->
                            val effectiveEnabled = category.enabled && probe.enabled
                            val badge = checks[probe.domain]
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                            ) {
                                Text(
                                    text = probe.domain,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (effectiveEnabled) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (effectiveEnabled && badge != null) {
                                    val pillInk = when (badge.severity) {
                                        SiteCheckSeverity.BLOCKED -> semantic.errorText
                                        SiteCheckSeverity.UNFIXABLE -> semantic.warn
                                        else -> MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                    StatusPill(text = badge.label, contentColor = pillInk, modifier = Modifier.popIn())
                                }
                                if (isCustom && !locked) {
                                    IconButton(
                                        onClick = { onRemoveProbe(probe.domain) },
                                        shapes = IconButtonDefaults.shapes(),
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = stringResource(R.string.action_delete),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                CheckSwitch(
                                    checked = effectiveEnabled,
                                    onCheckedChange = { onToggleProbe(probe.domain) },
                                    enabled = category.enabled && !locked,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
