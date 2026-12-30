package org.quietbox.android.ui.screens.setup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.data.CoreText
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.ui.components.StatusPill
import org.quietbox.android.ui.components.TechnicalDetails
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

    Column(
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(if (canGoBack) R.string.setup_title else R.string.setup_welcome_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.setup_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(20.dp),
            ) {
                StepRow(index = 1, current = stepIndex, text = stringResource(R.string.setup_step_dns))
                StepRow(index = 2, current = stepIndex, text = stringResource(R.string.setup_step_sites))
                StepRow(index = 3, current = stepIndex, text = stringResource(R.string.setup_step_strategy))

                if (state.phase == SetupPhase.STRATEGIES) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(start = 36.dp),
                    ) {
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                        )
                        Text(
                            text = state.tryingText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    if (state.phase == SetupPhase.DONE) {
                        Button(onClick = onFinishAndConnect) {
                            Text(stringResource(R.string.setup_open_app))
                        }
                    }
                    if (!state.isRunning) {
                        if (state.phase == SetupPhase.IDLE) {
                            Button(onClick = { viewModel.startScan() }) {
                                Text(stringResource(R.string.setup_start))
                            }
                        } else {
                            FilledTonalButton(onClick = { viewModel.startScan() }) {
                                Text(stringResource(R.string.setup_run_again))
                            }
                        }
                    } else {
                        OutlinedButton(onClick = { viewModel.cancelScan() }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                    if (state.phase == SetupPhase.IDLE && canGoBack) {
                        OutlinedButton(onClick = onBack) {
                            Text(stringResource(R.string.action_back))
                        }
                    }
                }
            }
        }

        if (state.phase == SetupPhase.DONE) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(20.dp),
                ) {
                    Text(
                        text = stringResource(R.string.setup_done_heading),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = state.resultText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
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

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = stringResource(R.string.setup_sites_heading),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )

            if (!state.isRunning) {
                val submitSite = {
                    val value = newSiteInput.trim()
                    if (value.isNotEmpty()) {
                        scope.launch {
                            val res = repository.addCustomProbe(value)
                            res.onSuccess { newSiteInput = "" }
                                .onFailure { repository.showNotice(it.message.orEmpty()) }
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinedTextField(
                        value = newSiteInput,
                        onValueChange = { newSiteInput = it },
                        label = { Text(stringResource(R.string.setup_add_site_label)) },
                        placeholder = { Text(stringResource(R.string.setup_add_site_placeholder)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submitSite() }),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(onClick = submitSite) {
                        Text(stringResource(R.string.action_add))
                    }
                }
            }

            config.categories.forEachIndexed { index, category ->
                CategoryCard(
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

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun StepRow(index: Int, current: Int, text: String) {
    val done = current > index
    val active = current == index

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(24.dp),
        ) {
            when {
                done -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                active -> {
                    CircularProgressIndicator(
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(24.dp),
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    )
                }
            }
        }

        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            color = if (done || active) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun CategoryCard(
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

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = CoreText.category(category.name)?.let { stringResource(it) } ?: category.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$activeCount / ${category.probes.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = category.enabled,
                    onCheckedChange = { onToggleCategory() },
                    enabled = !locked,
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (category.probes.isEmpty()) {
                        Text(
                            text = stringResource(R.string.setup_custom_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 14.dp),
                        )
                    } else {
                        category.probes.forEach { probe ->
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
                                    StatusPill(text = badge.label, contentColor = pillInk)
                                }
                                if (isCustom && !locked) {
                                    IconButton(
                                        onClick = { onRemoveProbe(probe.domain) },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Switch(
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
