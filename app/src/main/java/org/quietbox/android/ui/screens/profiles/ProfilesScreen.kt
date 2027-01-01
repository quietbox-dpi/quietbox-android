package org.quietbox.android.ui.screens.profiles

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.data.CoreText
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.ui.components.AnimatedRows
import org.quietbox.android.ui.components.EntryRow
import org.quietbox.android.ui.components.ExpandArrow
import org.quietbox.android.ui.components.ScreenColumn
import org.quietbox.android.ui.components.StatusPill
import org.quietbox.android.ui.components.TileBody
import org.quietbox.android.ui.components.TileList
import org.quietbox.android.ui.components.appear
import org.quietbox.android.ui.components.popIn
import org.quietbox.android.ui.components.pressScale
import org.quietbox.android.ui.components.tileColors
import uniffi.quietbox_android.UiProfile

@Composable
fun ProfilesScreen(
    repository: QuietboxRepository,
    modifier: Modifier = Modifier,
) {
    val config by repository.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var addingNew by rememberSaveable { mutableStateOf(false) }

    ScreenColumn(
        title = stringResource(R.string.profiles_title),
        subtitle = stringResource(R.string.profiles_subtitle),
        modifier = modifier,
    ) {
        if (!addingNew) {
            FilledTonalButton(
                onClick = { addingNew = true },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.appear(),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.profiles_new))
            }
        } else {
            ProfileTile(
                index = null,
                count = 1,
                initialName = "",
                initialStrategy = "",
                initialDomains = emptyList(),
                isActive = false,
                initialExpanded = true,
                repository = repository,
                onSave = { name, strategy, domains ->
                    scope.launch {
                        repository.saveProfile(null, name, strategy, domains)
                            .onSuccess {
                                addingNew = false
                                repository.showNotice(repository.text(R.string.notice_profile_saved))
                            }
                            .onFailure { repository.showNotice(it.message.orEmpty()) }
                    }
                },
                onUse = {},
                onDelete = {},
                onCancelNew = { addingNew = false },
            )
        }

        TileList {
            AnimatedRows(items = config.profiles, key = { it.name }) { index, profile ->
                ExistingProfileTile(
                    index = index,
                    count = config.profiles.size,
                    profile = profile,
                    isActive = profile.name == config.active,
                    repository = repository,
                    onSave = { name, strategy, domains ->
                        scope.launch {
                            repository.saveProfile(index, name, strategy, domains)
                                .onSuccess { repository.showNotice(repository.text(R.string.notice_profile_saved)) }
                                .onFailure { repository.showNotice(it.message.orEmpty()) }
                        }
                    },
                    onUse = { scope.launch { repository.selectProfile(index) } },
                    onDelete = { scope.launch { repository.deleteProfile(index) } },
                )
            }
        }
    }
}

@Composable
private fun ExistingProfileTile(
    index: Int,
    count: Int,
    profile: UiProfile,
    isActive: Boolean,
    repository: QuietboxRepository,
    onSave: (String, String, List<String>) -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
) {
    ProfileTile(
        index = index,
        count = count,
        initialName = CoreText.shownProfile(profile.name) { repository.text(it) },
        initialStrategy = profile.strategy,
        initialDomains = profile.domains,
        isActive = isActive,
        initialExpanded = false,
        repository = repository,
        onSave = onSave,
        onUse = onUse,
        onDelete = onDelete,
        onCancelNew = null,
    )
}

@Composable
private fun ProfileTile(
    index: Int?,
    count: Int,
    initialName: String,
    initialStrategy: String,
    initialDomains: List<String>,
    isActive: Boolean,
    initialExpanded: Boolean,
    repository: QuietboxRepository,
    onSave: (String, String, List<String>) -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
    onCancelNew: (() -> Unit)?,
) {
    var expanded by rememberSaveable(index, initialName) { mutableStateOf(initialExpanded) }
    var name by remember(index, initialName) { mutableStateOf(initialName) }
    var strategy by remember(index, initialStrategy) { mutableStateOf(initialStrategy) }
    val domains = remember(index, initialDomains) {
        mutableStateListOf<String>().apply { addAll(initialDomains) }
    }
    var domainInput by remember { mutableStateOf("") }

    val addDomainsFromInput: () -> Unit = {
        val tokens = domainInput.split(' ', ',', '\n').filter { it.isNotBlank() }
        for (raw in tokens) {
            val normalized = repository.cleanDomain(raw) ?: raw.trim()
            if (!domains.contains(normalized)) {
                domains.add(normalized)
            }
        }
        domainInput = ""
    }

    val position = index ?: 0
    val interaction = remember { MutableInteractionSource() }
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SegmentedListItem(
            onClick = {
                if (onCancelNew != null && expanded) {
                    onCancelNew()
                } else {
                    expanded = !expanded
                }
            },
            interactionSource = interaction,
            modifier = Modifier
                .appear()
                .pressScale(interaction),
            shapes = ListItemDefaults.segmentedShapes(position, if (expanded) count + 1 else count),
            verticalAlignment = Alignment.CenterVertically,
            colors = tileColors(),
            // below the name, so that narrow screens never cut it short
            supportingContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp),
                ) {
                    if (isActive) {
                        StatusPill(
                            text = stringResource(R.string.profiles_active),
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.popIn(turn = 40f),
                        )
                    }
                    if (domains.isEmpty()) {
                        StatusPill(text = stringResource(R.string.label_all_sites))
                    } else {
                        Text(
                            text = stringResource(R.string.profiles_domain_count, domains.size),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            trailingContent = {
                ExpandArrow(expanded)
            },
        ) {
            Text(
                text = if (index == null) stringResource(R.string.profiles_new) else initialName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        AnimatedVisibility(visible = expanded) {
            TileBody(position + 1, count + 1) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.profiles_name_label)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = strategy,
                    onValueChange = { strategy = it },
                    label = { Text(stringResource(R.string.profiles_strategy_label)) },
                    placeholder = { Text(stringResource(R.string.profiles_strategy_placeholder)) },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                    minLines = 2,
                    maxLines = 4,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.profiles_domains_label),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    if (domains.isEmpty()) {
                        Text(
                            text = stringResource(R.string.profiles_domains_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            domains.forEach { domain ->
                                InputChip(
                                    modifier = Modifier.popIn(),
                                    selected = false,
                                    onClick = { domains.remove(domain) },
                                    label = { Text(domain) },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }

                    EntryRow(
                        value = domainInput,
                        onValueChange = { domainInput = it },
                        label = stringResource(R.string.profiles_add_domain_label),
                        placeholder = stringResource(R.string.setup_add_site_placeholder),
                        button = stringResource(R.string.action_add),
                        onSubmit = addDomainsFromInput,
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            val combined = domains.toMutableList()
                            for (raw in domainInput.split(' ', ',', '\n').filter { it.isNotBlank() }) {
                                combined.add(raw.trim())
                            }
                            domainInput = ""
                            onSave(name, strategy, combined)
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                    if (index != null && !isActive) {
                        FilledTonalButton(onClick = onUse, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(R.string.action_use))
                        }
                    }
                    if (index != null) {
                        OutlinedButton(
                            onClick = onDelete,
                            shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                    if (onCancelNew != null) {
                        OutlinedButton(onClick = onCancelNew, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
        }
    }
}
