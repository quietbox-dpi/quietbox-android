package org.quietbox.android.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import org.quietbox.android.R
import org.quietbox.android.data.Latest

private const val DOWNLOAD_PAGE = "https://quietbox-dpi.github.io/#download"

/** Tells about a newer version of the app. */
@Composable
fun UpdateDialog(latest: Latest, onLater: () -> Unit, onDownload: () -> Unit) {
    val browser = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onLater,
        // a stray touch must not hide the version for good
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.update_title, latest.version)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                latest.changes.forEach { change ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•")
                        Text(change)
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onLater) { Text(stringResource(R.string.update_later)) } },
        confirmButton = {
            Button(
                onClick = {
                    runCatching { browser.openUri(DOWNLOAD_PAGE) } // a phone can be without a browser
                    onDownload()
                },
            ) { Text(stringResource(R.string.update_download)) }
        },
    )
}
