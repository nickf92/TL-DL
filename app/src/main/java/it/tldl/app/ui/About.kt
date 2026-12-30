package it.tldl.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import it.tldl.app.R

private const val SOURCE_CODE_ADDRESS = "github.com/nickf92/TL-DL"

/** The last section of the settings: version, source code and licenses. */
fun LazyListScope.aboutItems(onLicensesClick: () -> Unit) {
    item(key = "section_about") { SettingsSection(stringResource(R.string.settings_section_about)) }
    item(key = "version") {
        val context = LocalContext.current
        val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
        ListItem(
            headlineContent = { Text(stringResource(R.string.settings_version)) },
            supportingContent = { Text(version) }
        )
    }
    item(key = "source_code") {
        val context = LocalContext.current
        ValueSetting(
            title = stringResource(R.string.settings_source_code),
            value = SOURCE_CODE_ADDRESS,
            onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, "https://$SOURCE_CODE_ADDRESS".toUri()))
                } catch (_: ActivityNotFoundException) {
                    // No browser: the address is written on the row.
                }
            }
        )
    }
    item(key = "licenses") {
        ValueSetting(
            title = stringResource(R.string.settings_licenses),
            value = stringResource(R.string.settings_licenses_description),
            onClick = onLicensesClick
        )
    }
}

/** The notices that the licenses of the app, the models and the libraries ask to show. */
internal fun readLicenses(context: Context): String =
    context.assets.open("licenses.txt").bufferedReader().use { it.readText() }

@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    // One item per paragraph: the text is too long to lay out at once.
    val paragraphs = remember { readLicenses(context).split("\n\n") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_licenses)) },
        text = {
            LazyColumn {
                items(paragraphs) { Text(it.trim('\n'), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 12.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } }
    )
}
