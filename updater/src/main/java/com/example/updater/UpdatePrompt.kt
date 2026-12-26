package com.example.updater

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.withResumed

/**
 * Checks for updates when the app opens, at most once a day, and shows the updater's dialogs: to put
 * once in the app's main screen.
 */
@Composable
fun UpdatePrompt() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val viewModel = viewModel<UpdateViewModel>()
    val state = viewModel.state

    LaunchedEffect(Unit) { viewModel.checkOnLaunch() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }
    LaunchedEffect(state) {
        // Android doesn't let an app in the background open the installer: if the user left during the
        // download, it opens when they come back
        when (state) {
            is UpdateState.Downloaded -> lifecycle.withResumed { viewModel.install(state) }
            is UpdateState.ToConfirm -> lifecycle.withResumed { viewModel.confirmInstall(context, state.question) }
            else -> {}
        }
    }

    when (state) {
        UpdateState.Idle, UpdateState.Checking, is UpdateState.Downloaded -> {}
        is UpdateState.Available -> AvailableDialog(viewModel, state.update)
        is UpdateState.PermissionRequired -> AlertDialog(
            onDismissRequest = viewModel::dismiss,
            title = { Text(stringResource(R.string.update_permission_required_title)) },
            text = { Text(stringResource(R.string.update_permission_required_message)) },
            confirmButton = {
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        viewModel.waitForPermission(state.update)
                        openInstallPermission(context)
                    }
                }) { Text(stringResource(R.string.update_open_settings)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismiss) { Text(stringResource(R.string.update_cancel)) }
            }
        )
        UpdateState.Downloading -> DownloadDialog(viewModel)
        is UpdateState.ToConfirm, UpdateState.Installing -> AlertDialog(
            onDismissRequest = {},
            // As for the download
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            title = { Text(stringResource(R.string.update_installing_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.update_installing_message))
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::cancelInstall) { Text(stringResource(R.string.update_cancel)) }
            }
        )
        is UpdateState.UpToDate -> AlertDialog(
            onDismissRequest = viewModel::dismiss,
            title = { Text(stringResource(R.string.update_up_to_date_title)) },
            text = { Text(stringResource(R.string.update_up_to_date_message, state.version)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismiss) { Text(stringResource(R.string.update_ok)) }
            }
        )
        is UpdateState.Failed -> AlertDialog(
            onDismissRequest = viewModel::dismiss,
            title = { Text(stringResource(R.string.update_failed_title)) },
            text = { Text(stringResource(state.message)) },
            confirmButton = {
                // The update can still be downloaded and installed by hand
                TextButton(onClick = {
                    viewModel.dismiss()
                    openPage(context, AppUpdater.WEBSITE_DOWNLOAD_URL)
                }) { Text(stringResource(R.string.update_download_from_website)) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismiss) { Text(stringResource(R.string.update_cancel)) }
            }
        )
    }
}

@Composable
private fun AvailableDialog(viewModel: UpdateViewModel, update: UpdateInfo) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = viewModel::dismiss,
        title = { Text(stringResource(R.string.update_available_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.update_installed_version, viewModel.installedVersion))
                Text(stringResource(R.string.update_new_version, update.version))
                if (update.assetSize > 0) {
                    val size = Formatter.formatShortFileSize(context, update.assetSize)
                    Text(stringResource(R.string.update_download_size, size))
                }
                TextButton(
                    onClick = { openPage(context, update.pageUrl) },
                    contentPadding = PaddingValues(0.dp) // In line with the text above
                ) {
                    Text(stringResource(R.string.update_whats_new))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { viewModel.startUpdate(update) }) { Text(stringResource(R.string.update_now)) }
        },
        dismissButton = {
            TextButton(onClick = { viewModel.ignore(update) }) { Text(stringResource(R.string.update_ignore)) }
            TextButton(onClick = viewModel::dismiss) { Text(stringResource(R.string.update_later)) }
        }
    )
}

@Composable
private fun DownloadDialog(viewModel: UpdateViewModel) {
    val context = LocalContext.current
    val progress = viewModel.progress
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)

    AlertDialog(
        onDismissRequest = {},
        // The download stops only with Cancel
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(stringResource(R.string.update_downloading_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress.total > 0) {
                    LinearProgressIndicator(
                        progress = { (progress.downloaded.toFloat() / progress.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        if (progress.total > 0) {
                            stringResource(
                                R.string.update_download_progress, size(progress.downloaded), size(progress.total)
                            )
                        } else {
                            size(progress.downloaded)
                        }
                    )
                    if (progress.bytesPerSecond > 0) {
                        Text(stringResource(R.string.update_download_speed, size(progress.bytesPerSecond)))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::cancelDownload) { Text(stringResource(R.string.update_cancel)) }
        }
    )
}

/** The installed version and "Check for updates", for a card in the app's settings. */
@Composable
fun UpdateSettings() {
    val viewModel = viewModel<UpdateViewModel>()
    val isChecking = viewModel.state == UpdateState.Checking

    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = stringResource(R.string.update_installed_version, viewModel.installedVersion),
            style = MaterialTheme.typography.bodyLarge
        )
        Button(
            onClick = viewModel::checkManually,
            enabled = !isChecking,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(
                text = stringResource(if (isChecking) R.string.update_checking else R.string.update_check),
                textAlign = TextAlign.Center
            )
        }
    }
}

@RequiresApi(Build.VERSION_CODES.O)
private fun openInstallPermission(context: Context) {
    val app = "package:${context.packageName}".toUri()
    try {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, app))
    } catch (_: ActivityNotFoundException) {
        // Some head units don't have that screen: the app's own settings lead to it, if anything does
        openOrIgnore(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
    }
}

private fun openPage(context: Context, url: String) = openOrIgnore(context, Intent(Intent.ACTION_VIEW, url.toUri()))

private fun openOrIgnore(context: Context, intent: Intent) {
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        // No browser, or no such settings
    }
}
