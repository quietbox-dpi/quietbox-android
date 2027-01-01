package org.quietbox.android.ui.screens.settings

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.quietbox.android.R
import org.quietbox.android.data.PreferencesRepository
import org.quietbox.android.data.SplitTunnelMode
import org.quietbox.android.ui.components.ChoiceRow
import org.quietbox.android.ui.components.appear
import org.quietbox.android.ui.components.pressScale
import org.quietbox.android.ui.components.tileColors
import org.quietbox.android.vpn.QuietboxVpnService

private data class InstalledAppEntry(
    val packageName: String,
    val label: String,
    val isSystem: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppFilterScreen(
    preferencesRepository: PreferencesRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs by preferencesRepository.preferences.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var apps by remember { mutableStateOf<List<InstalledAppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var showSystemApps by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val ownPkg = context.packageName
            pm.getInstalledApplications(PackageManager.GET_META_DATA)
                .asSequence()
                .filter { it.packageName != ownPkg }
                .map { info ->
                    val label = pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
                        ?: info.packageName
                    val isSystem = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                    InstalledAppEntry(info.packageName, label, isSystem)
                }
                .sortedWith(compareBy<InstalledAppEntry>({ it.label.lowercase() }, { it.packageName }))
                .toList()
        }
        loading = false
    }

    val filteredApps = remember(apps, query, showSystemApps, prefs.splitTunnelPackages) {
        val needle = query.trim().lowercase()
        apps.filter { app ->
            (showSystemApps || !app.isSystem || prefs.splitTunnelPackages.contains(app.packageName)) &&
                (needle.isEmpty() ||
                    app.label.lowercase().contains(needle) ||
                    app.packageName.lowercase().contains(needle))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_filter_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
        ) {
            val modeLabels = mapOf(
                SplitTunnelMode.EXCLUDE to stringResource(R.string.app_filter_mode_exclude),
                SplitTunnelMode.INCLUDE to stringResource(R.string.app_filter_mode_include),
            )
            ChoiceRow(
                options = modeLabels.keys.toList(),
                isSelected = { it == prefs.splitTunnelMode },
                label = modeLabels::getValue,
                onSelect = { mode ->
                    scope.launch {
                        preferencesRepository.setSplitTunnelMode(mode)
                        QuietboxVpnService.restartIfRunning(context)
                    }
                },
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.app_filter_search)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = showSystemApps,
                    onClick = { showSystemApps = !showSystemApps },
                    label = { Text(stringResource(R.string.app_filter_show_system)) },
                )
            }

            if (loading) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    LoadingIndicator(modifier = Modifier.size(64.dp))
                }
            } else if (filteredApps.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Text(
                        text = stringResource(R.string.app_filter_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
                    contentPadding = PaddingValues(bottom = 16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(items = filteredApps, key = { _, app -> app.packageName }) { index, app ->
                        val checked = prefs.splitTunnelPackages.contains(app.packageName)
                        AppTile(
                            index = index,
                            count = filteredApps.size,
                            app = app,
                            checked = checked,
                            modifier = Modifier.animateItem(),
                            onToggle = {
                                scope.launch {
                                    preferencesRepository.toggleSplitTunnelPackage(app.packageName)
                                    QuietboxVpnService.restartIfRunning(context)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppTile(
    index: Int,
    count: Int,
    app: InstalledAppEntry,
    checked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val context = LocalContext.current
    var iconBitmap by remember(app.packageName) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(app.packageName) {
        iconBitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.packageManager.getApplicationIcon(app.packageName).toBitmap(96, 96).asImageBitmap()
            }.getOrNull()
        }
    }

    SegmentedListItem(
        checked = checked,
        onCheckedChange = { on ->
            haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
            onToggle()
        },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        interactionSource = interaction,
        modifier = modifier
            .appear()
            .pressScale(interaction),
        colors = tileColors(),
        leadingContent = {
            Box(modifier = Modifier.size(40.dp)) {
                iconBitmap?.let { Image(bitmap = it, contentDescription = null, modifier = Modifier.fillMaxSize()) }
            }
        },
        supportingContent = { Text(text = app.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        trailingContent = { Checkbox(checked = checked, onCheckedChange = null) },
    ) {
        Text(text = app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
