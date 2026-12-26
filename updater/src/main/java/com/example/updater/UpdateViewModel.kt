/*
 * Copyright (C) 2026 Morphe.
 * https://github.com/MorpheApp/MicroG-RE/pull/373
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Changes for SendTo ScreenMate: the flow of org.microg.gms.ui.updater.AppUpdater (check, ask, get the
 * permission, download, install) as a view model, for the Compose dialogs in UpdatePrompt. The baseline
 * profile is downloaded and installed with the APK.
 */

package com.example.updater

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection

internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class UpToDate(val version: String) : UpdateState
    data class Available(val update: UpdateInfo) : UpdateState
    data class PermissionRequired(val update: UpdateInfo) : UpdateState
    data object Downloading : UpdateState
    /** Without a [profile], Android's own installer takes the [apk]. */
    data class Downloaded(val apk: File, val profile: File?) : UpdateState
    /** Android has the update and its profile, and [question] opens the dialog where the user confirms. */
    data class ToConfirm(val question: Intent) : UpdateState
    data object Installing : UpdateState
    data class Failed(@param:StringRes val message: Int) : UpdateState
}

internal class UpdateViewModel(
    application: Application,
    private val savedState: SavedStateHandle,
) : AndroidViewModel(application) {

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set

    /** Apart from [state], because the download thread writes it. */
    var progress by mutableStateOf(DownloadProgress())
        private set

    val installedVersion: String =
        application.packageManager.getPackageInfo(application.packageName, 0).versionName.orEmpty()

    private val preferences = application.getSharedPreferences("updater", Context.MODE_PRIVATE)
    private var download: Download? = null
    private var installation: Job? = null

    private class Download {
        @Volatile var isCancelled = false
        @Volatile var connection: HttpURLConnection? = null
    }

    /** Called when the app opens: at most one check every [UPDATE_COOLDOWN_MS]. */
    fun checkOnLaunch() {
        // A last check in the future means that the clock was wrong, as at the start of some head units
        val sinceLastCheck = System.currentTimeMillis() - preferences.getLong(LAST_CHECK, 0)
        if (sinceLastCheck !in 0 until UPDATE_COOLDOWN_MS) check(manual = false)
    }

    /** "Check for updates": always runs, and says how it went. */
    fun checkManually() = check(manual = true)

    private fun check(manual: Boolean) {
        if (state != UpdateState.Idle) return
        if (manual) state = UpdateState.Checking
        viewModelScope.launch {
            val application = getApplication<Application>()
            val update = withContext(Dispatchers.IO) {
                AppUpdater.fetchLatestUpdate(application.getString(R.string.update_asset_prefix))
            }
            // Only after a check that worked: opened offline, the app checks again the next time
            if (update != null) preferences.edit { putLong(LAST_CHECK, System.currentTimeMillis()) }
            // The user started something else during the check done at launch
            if (state != if (manual) UpdateState.Checking else UpdateState.Idle) return@launch

            state = when {
                update == null -> {
                    if (manual) Toast.makeText(application, R.string.update_check_failed, Toast.LENGTH_LONG).show()
                    UpdateState.Idle
                }
                AppUpdater.compareVersions(update.version, installedVersion) <= 0 ->
                    if (manual) UpdateState.UpToDate(installedVersion) else UpdateState.Idle
                !manual && isIgnored(update) -> UpdateState.Idle
                else -> UpdateState.Available(update)
            }
        }
    }

    private fun isIgnored(update: UpdateInfo): Boolean {
        val ignored = preferences.getString(IGNORED_VERSION, null) ?: return false
        return AppUpdater.compareVersions(update.version, ignored) <= 0
    }

    /** Not offered again when the app opens, until the version after it. "Check for updates" still does. */
    fun ignore(update: UpdateInfo) {
        preferences.edit { putString(IGNORED_VERSION, update.version) }
        dismiss()
    }

    fun dismiss() {
        state = UpdateState.Idle
    }

    fun startUpdate(update: UpdateInfo) {
        if (canInstall()) download(update) else state = UpdateState.PermissionRequired(update)
    }

    /**
     * The user is going to Android's settings to grant the permission. Saved, because some Android
     * versions stop the app when it's granted.
     */
    fun waitForPermission(update: UpdateInfo) {
        savedState[PENDING_UPDATE] = update
        dismiss()
    }

    /** Back from Android's settings: goes on with the update if the permission was granted. */
    fun onResume() {
        val update = savedState.remove<UpdateInfo>(PENDING_UPDATE) ?: return
        if (canInstall()) download(update)
    }

    private fun canInstall(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            getApplication<Application>().packageManager.canRequestPackageInstalls()

    private fun download(update: UpdateInfo) {
        val application = getApplication<Application>()
        val current = Download()
        download = current
        progress = DownloadProgress(total = update.assetSize)
        state = UpdateState.Downloading
        val meter = DownloadProgressMeter(update.assetSize) { progress = it }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                fun get(url: String, target: File, onProgress: ((Long, Long) -> Unit)? = null) =
                    AppUpdater.downloadUrlCancellable(
                        url, target, { current.isCancelled }, { current.connection = it }, onProgress
                    )

                val apk = get(update.assetUrl, AppUpdater.downloadFile(application), meter::onProgress)
                when {
                    apk == null -> UpdateState.Failed(R.string.update_download_failed)
                    !AppUpdater.checkSignaturesMatch(application, apk) ->
                        UpdateState.Failed(R.string.update_signature_mismatch)
                    // The update can do without the profile, if its download fails
                    else -> UpdateState.Downloaded(
                        apk, update.profileUrl?.let { get(it, AppUpdater.profileFile(application)) }
                    )
                }
            }
            if (!current.isCancelled) state = result
        }
    }

    fun cancelDownload() {
        stopDownload()
        dismiss()
    }

    private fun stopDownload() {
        download?.isCancelled = true
        AppUpdater.disconnectInBackground(download?.connection)
        download = null
    }

    fun install(update: UpdateState.Downloaded) {
        if (update.profile == null) {
            state = if (AppUpdater.launchInstaller(getApplication(), update.apk)) {
                UpdateState.Idle
            } else {
                UpdateState.Failed(R.string.update_installer_failed)
            }
            return
        }
        state = UpdateState.Installing
        installation = viewModelScope.launch {
            UpdateInstaller.install(getApplication(), update.apk, update.profile)
                .catch {
                    Log.w(TAG, "Could not install with the profile", it)
                    emit(InstallStatus.Refused)
                }
                .collect { status ->
                    state = when (status) {
                        is InstallStatus.ToConfirm -> UpdateState.ToConfirm(status.question)
                        InstallStatus.Installed, InstallStatus.Cancelled -> UpdateState.Idle
                        // Tries again without the profile. If the problem is another one, Android's own
                        // installer tells the user.
                        InstallStatus.Refused -> update.copy(profile = null)
                    }
                }
        }
    }

    /** [context] is the activity, so that Android's dialog is still there if the user leaves the app and comes back. */
    fun confirmInstall(context: Context, question: Intent) {
        state = UpdateState.Installing
        try {
            context.startActivity(question)
        } catch (e: Exception) {
            Log.w(TAG, "Could not ask to confirm the update", e)
            cancelInstall()
            state = UpdateState.Downloaded(AppUpdater.downloadFile(getApplication()), profile = null)
        }
    }

    /** Has no effect on an update that the user already confirmed: Android goes on with it. */
    fun cancelInstall() {
        installation?.cancel()
        installation = null
        viewModelScope.launch(Dispatchers.IO) { UpdateInstaller.abandonSessions(getApplication()) }
        dismiss()
    }

    override fun onCleared() = stopDownload()

    private companion object {
        /** Automatic checks run at most once every [UPDATE_COOLDOWN_MS]; manual checks always run. */
        const val UPDATE_COOLDOWN_MS = 24 * 60 * 60 * 1000L
        const val LAST_CHECK = "last_check"
        const val IGNORED_VERSION = "ignored_version"
        const val PENDING_UPDATE = "pending_update"
        const val TAG = "UpdateViewModel"
    }
}
