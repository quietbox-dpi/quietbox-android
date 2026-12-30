package org.quietbox.android.ui.screens.profiles

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.quietbox.android.R
import org.quietbox.android.data.CoreText
import org.quietbox.android.data.QuietboxRepository
import org.quietbox.android.ui.components.StatusPill
import uniffi.quietbox_android.UiProfile

@Composable
fun ProfilesScreen(
    repository: QuietboxRepository,
    modifier: Modifier = Modifier,
) {
    val config by repository.config.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var addingNew by rememberSaveable { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.profiles_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = stringResource(R.string.profiles_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (!addingNew) {
            FilledTonalButton(onClick = { addingNew = true }) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.profiles_new))
            }
        } else {
            ProfileEditorCard(
                index = null,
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

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            config.profiles.forEachIndexed { index, profile ->
                ExistingProfileCard(
                    index = index,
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

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun ExistingProfileCard(
    index: Int,
    profile: UiProfile,
    isActive: Boolean,
    repository: QuietboxRepository,
    onSave: (String, String, List<String>) -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
) {
    ProfileEditorCard(
        index = index,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditorCard(
    index: Int?,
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

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (expanded) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (onCancelNew != null && expanded) {
                            onCancelNew()
                        } else {
                            expanded = !expanded
                        }
                    }
                    .padding(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (index == null) stringResource(R.string.profiles_new) else initialName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Badges on a dedicated row so narrow screens never truncate profile names like "Otomatik".
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isActive) {
                        StatusPill(
                            text = stringResource(R.string.profiles_active),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (domains.isEmpty()) {
                        StatusPill(text = stringResource(R.string.label_all_sites))
                    } else {
                        Text(
                            text = stringResource(R.string.profiles_domain_count, domains.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                ) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text(stringResource(R.string.profiles_name_label)) },
                        singleLine = true,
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

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = domainInput,
                                onValueChange = { domainInput = it },
                                label = { Text(stringResource(R.string.profiles_add_domain_label)) },
                                placeholder = { Text(stringResource(R.string.setup_add_site_placeholder)) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(onDone = { addDomainsFromInput() }),
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalButton(onClick = addDomainsFromInput) {
                                Text(stringResource(R.string.action_add))
                            }
                        }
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
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                        if (index != null && !isActive) {
                            FilledTonalButton(onClick = onUse) {
                                Text(stringResource(R.string.action_use))
                            }
                        }
                        if (index != null) {
                            OutlinedButton(
                                onClick = onDelete,
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error,
                                ),
                            ) {
                                Text(stringResource(R.string.action_delete))
                            }
                        }
                        if (onCancelNew != null) {
                            OutlinedButton(onClick = onCancelNew) {
                                Text(stringResource(R.string.action_cancel))
                            }
                        }
                    }
                }
            }
        }
    }
}
