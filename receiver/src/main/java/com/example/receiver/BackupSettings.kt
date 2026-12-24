package com.example.receiver

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The settings' section that saves the favorites and the shortcuts in a file and adds them back from it. */
@Composable
fun BackupSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Read from the file chosen, until the user confirms
    var backupToAdd by remember { mutableStateOf<Backup?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BackupFile.MIME_TYPE)) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val backup = BackupFile.current(context)
            if (BackupFile.write(context, uri, backup)) {
                showCounts(context, R.string.backup_exported, backup.favorites.size, backup.shortcuts.size)
            } else {
                showMessage(context, R.string.backup_export_error)
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val backup = BackupFile.read(context, uri)
            if (backup == null || backup.isEmpty) showMessage(context, R.string.backup_invalid) else backupToAdd = backup
        }
    }

    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            stringResource(R.string.backup_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        if (BackupFile.current(context).isEmpty) {
                            showMessage(context, R.string.backup_nothing)
                        } else {
                            // In digits and with this calendar in every language: the files sort by date
                            val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                            exportLauncher.launchOrSay("ScreenMate-Receiver-$date.json", context)
                        }
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(stringResource(R.string.backup_export))
            }
            OutlinedButton(
                // Any type: some apps don't tell that it's JSON. What it is shows when it's read
                onClick = { importLauncher.launchOrSay(arrayOf("*/*"), context) },
                modifier = Modifier.weight(1f).heightIn(min = 56.dp),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(stringResource(R.string.backup_import))
            }
        }
    }

    backupToAdd?.let { backup ->
        AlertDialog(
            onDismissRequest = { backupToAdd = null },
            title = { Text(stringResource(R.string.backup_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val favorites = pluralStringResource(R.plurals.favorites_count, backup.favorites.size, backup.favorites.size)
                    val shortcuts = pluralStringResource(R.plurals.shortcuts_count, backup.shortcuts.size, backup.shortcuts.size)
                    Text(stringResource(R.string.backup_import_msg, favorites, shortcuts))
                    if (backup.shortcuts.isNotEmpty()) Text(stringResource(R.string.backup_import_shortcuts_note))
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        backupToAdd = null
                        scope.launch {
                            try {
                                val added = BackupFile.add(context, backup)
                                if (added.favorites == 0 && added.shortcuts == 0) {
                                    showMessage(context, R.string.backup_nothing_new)
                                } else {
                                    showCounts(context, R.string.backup_imported, added.favorites, added.shortcuts)
                                }
                            } catch (_: IOException) {
                                showMessage(context, R.string.backup_import_error)
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.backup_import))
                }
            },
            dismissButton = {
                TextButton(onClick = { backupToAdd = null }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }
}

/** Some devices, like car screens, come without the app that chooses files. */
private fun <I> ManagedActivityResultLauncher<I, Uri?>.launchOrSay(input: I, context: Context) {
    try {
        launch(input)
    } catch (_: ActivityNotFoundException) {
        showMessage(context, R.string.backup_no_files_app)
    }
}

private fun showMessage(context: Context, @StringRes text: Int, vararg values: Any) =
    Toast.makeText(context, context.getString(text, *values), Toast.LENGTH_LONG).show()

/** [text] says how many favorites and how many shortcuts. */
private fun showCounts(context: Context, @StringRes text: Int, favorites: Int, shortcuts: Int) = showMessage(
    context,
    text,
    context.resources.getQuantityString(R.plurals.favorites_count, favorites, favorites),
    context.resources.getQuantityString(R.plurals.shortcuts_count, shortcuts, shortcuts)
)
