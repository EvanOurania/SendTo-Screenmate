/*
 * Copyright (C) 2026 Morphe.
 * https://github.com/MorpheApp/MicroG-RE/pull/230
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
 * Changes for SendTo ScreenMate: taken from org.microg.gms.ui.updater.AppUpdater. The latest release
 * is read from this project's GitHub releases, and the APK is picked by the app's name, which also
 * tells its version. The state and the dialogs moved to UpdateViewModel and UpdatePrompt (Compose).
 * A download cut short is discarded.
 * The release can also have the app's baseline profile, installed by UpdateInstaller.
 * Left out: pre-releases, variants of the APK, release notes and the daily check in the background.
 */

package com.example.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.Serializable
import java.net.HttpURLConnection
import java.net.URL

/** A release newer than the installed one, or not: see [AppUpdater.compareVersions]. */
internal data class UpdateInfo(
    /** The app's own version, which can be lower than the release's (see [AppUpdater.parseRelease]). */
    val version: String,
    val assetUrl: String,
    val assetSize: Long,
    /** The app's baseline profile for this version of Android (see [UpdateInstaller]), if there's one. */
    val profileUrl: String?,
    /** The release's page on GitHub, which says what's new. */
    val pageUrl: String,
) : Serializable // Kept while the user grants the permission to install (UpdateViewModel)

/**
 * In-app updater: checks GitHub for the latest release, downloads its APK and opens it with the
 * system package installer. [UpdateInstaller] installs it instead when the release has its profile.
 */
internal object AppUpdater {

    /**
     * The latest release, without drafts and pre-releases. GitHub answers 60 requests an hour from the
     * same IP address without a login: plenty for a check a day.
     */
    private const val RELEASE_JSON_URL = "https://api.github.com/repos/EvanOurania/SendTo-Screenmate/releases/latest"
    const val WEBSITE_DOWNLOAD_URL = "https://github.com/EvanOurania/SendTo-Screenmate/releases/latest"

    private const val DOWNLOAD_DIR = "updater" // As in res/xml/updater_file_paths.xml
    private const val DOWNLOAD_FILE = "update.apk"
    private const val PROFILE_FILE = "update.dm"
    private const val USER_AGENT = "SendTo-ScreenMate-Updater"
    private const val TIMEOUT_MS = 15000
    private const val TAG = "AppUpdater"
    private val PROFILE_NAME = Regex("-api(\\d+)\\.dm$")

    /**
     * Fetches the latest release from GitHub. Returns null on failure. Tries twice: when the network has
     * been idle or has just come back, the first request can fail because GitHub's address isn't found.
     */
    fun fetchLatestUpdate(assetPrefix: String): UpdateInfo? =
        (httpGet(RELEASE_JSON_URL) ?: httpGet(RELEASE_JSON_URL))?.let { parseRelease(it, assetPrefix) }

    /**
     * Both apps are in the same release: [assetPrefix] is what the names of this app's files start with
     * (see .github/workflows/build.yml). The version comes after it, and not from the release's tag:
     * an app that hasn't changed is in the release with the version it already had.
     */
    fun parseRelease(json: String, assetPrefix: String, sdk: Int = Build.VERSION.SDK_INT): UpdateInfo? {
        return try {
            val root = JSONObject(json)
            val assets = root.getJSONArray("assets").let { all -> (0 until all.length()).map { all.getJSONObject(it) } }
                .filter { it.getString("name").startsWith(assetPrefix) }
            val asset = assets.firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
            val profile = assets
                .mapNotNull { file -> profileApi(file.getString("name"))?.let { api -> api to file } }
                .filter { (api) -> api <= sdk }
                .maxByOrNull { (api) -> api }?.second
            UpdateInfo(
                version = normalizeVersion(
                    asset.getString("name").removePrefix(assetPrefix).removeSuffix(".apk")
                ),
                assetUrl = asset.getString("browser_download_url"),
                assetSize = asset.optLong("size"),
                profileUrl = profile?.getString("browser_download_url"),
                pageUrl = root.getString("html_url"),
            )
        } catch (e: Exception) {
            Log.w(TAG, "Could not read the release", e)
            null
        }
    }

    /** "…-api31.dm" is the profile for Android 12 (API 31) and later, up to the API level of the next one. */
    private fun profileApi(name: String): Int? = PROFILE_NAME.find(name)?.groupValues?.get(1)?.toIntOrNull()

    fun downloadFile(context: Context): File = File(context.cacheDir, "$DOWNLOAD_DIR/$DOWNLOAD_FILE")
    fun profileFile(context: Context): File = File(context.cacheDir, "$DOWNLOAD_DIR/$PROFILE_FILE")

    /** Hands [file] to the system installer. Returns whether it opened. */
    fun launchInstaller(context: Context, file: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(context, UpdateFileProvider.authority(context), file)
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            Log.i(TAG, "Launching installer for $uri")
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Installer launch failed", e)
            false
        }
    }

    fun checkSignaturesMatch(context: Context, apkFile: File): Boolean {
        val pm = context.packageManager
        // Read the installed signature from the installed APK file, the same way as the
        // downloaded APK. ROMs with built-in signature spoofing (such as VoltageOS) return the
        // spoofed Google signature from getPackageInfo(), even when the app asks about itself,
        // so it would never match the real signature of the downloaded APK.
        val installedSignatures = context.applicationInfo.sourceDir
            ?.let { getSignatures(pm, null, it) }
            .orEmpty()
            .ifEmpty { getSignatures(pm, context.packageName, null) }
        val apkSignatures = getSignatures(pm, null, apkFile.absolutePath)

        return installedSignatures.isEmpty() || apkSignatures.isEmpty() || apkSignatures.any { apkSig ->
            installedSignatures.any { installedSig ->
                apkSig.toByteArray().contentEquals(installedSig.toByteArray())
            }
        }
    }

    private fun getSignatures(pm: PackageManager, packageName: String?, apkPath: String?): List<android.content.pm.Signature> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            val pkgInfo = if (apkPath != null) {
                pm.getPackageArchiveInfo(apkPath, flags)
            } else if (packageName != null) {
                pm.getPackageInfo(packageName, flags)
            } else null
            val signingInfo = pkgInfo?.signingInfo
            return when {
                signingInfo == null -> emptyList()
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners.toList()
                else -> signingInfo.signingCertificateHistory.toList()
            }
        } else {
            @Suppress("DEPRECATION")
            val flags = PackageManager.GET_SIGNATURES
            val pkgInfo = if (apkPath != null) {
                pm.getPackageArchiveInfo(apkPath, flags)
            } else if (packageName != null) {
                pm.getPackageInfo(packageName, flags)
            } else null
            @Suppress("DEPRECATION")
            return pkgInfo?.signatures?.toList() ?: emptyList()
        }
    }

    fun downloadUrlCancellable(
        initialUrl: String,
        target: File,
        isCancelled: () -> Boolean,
        onConnectionCreated: (HttpURLConnection) -> Unit,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null
    ): File? {
        var currentUrl = initialUrl
        var redirects = 0
        val maxRedirects = 5

        while (redirects < maxRedirects) {
            if (isCancelled()) return null
            try {
                val conn = URL(currentUrl).openConnection() as HttpURLConnection
                onConnectionCreated(conn)
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = 30000
                conn.instanceFollowRedirects = true
                conn.setRequestProperty("User-Agent", USER_AGENT)

                val responseCode = conn.responseCode
                if (responseCode == HttpURLConnection.HTTP_MOVED_TEMP ||
                    responseCode == HttpURLConnection.HTTP_MOVED_PERM ||
                    responseCode == HttpURLConnection.HTTP_SEE_OTHER ||
                    responseCode == 307 || responseCode == 308
                ) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrEmpty()) return null
                    currentUrl = loc
                    redirects++
                    continue
                }

                if (responseCode != HttpURLConnection.HTTP_OK) {
                    conn.disconnect()
                    return null
                }

                target.parentFile?.mkdirs()
                // Content-Length via the header: getContentLengthLong() needs API 24.
                val total = conn.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                var downloaded = 0L
                onProgress?.invoke(0L, total)
                val input = conn.inputStream
                try {
                    FileOutputStream(target).use { out ->
                        val buffer = ByteArray(8192)
                        var bytesRead: Int
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            if (isCancelled()) {
                                conn.disconnect()
                                target.delete()
                                return null
                            }
                            out.write(buffer, 0, bytesRead)
                            downloaded += bytesRead
                            onProgress?.invoke(downloaded, total)
                        }
                    }
                } finally {
                    try { input.close() } catch (_: Exception) {}
                    conn.disconnect()
                }

                // The connection dropped half way: not every HttpURLConnection throws an exception
                if (total > 0 && downloaded != total) {
                    target.delete()
                    return null
                }
                return if (target.length() > 0L && !isCancelled()) target else null
            } catch (e: Exception) {
                Log.w(TAG, "Download failed: $currentUrl", e)
                target.delete()
                return null
            }
        }
        return null
    }

    private fun httpGet(url: String): String? {
        return try {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode != 200) {
                conn.disconnect()
                return null
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            text
        } catch (e: Exception) {
            Log.w(TAG, "Request failed: $url", e)
            null
        }
    }

    /** Closes a download connection off the main thread, where disconnect() may block on the network. */
    fun disconnectInBackground(connection: HttpURLConnection?) {
        if (connection == null) return
        Thread {
            try {
                connection.disconnect()
            } catch (e: Exception) {
                Log.w(TAG, "Failed to close download connection", e)
            }
        }.start()
    }

    private fun normalizeVersion(v: String): String = v.trim().removePrefix("v").removePrefix("V")

    /** Parses a version into (core numbers, pre-release identifiers) per semver. */
    private fun semverParts(v: String): Pair<List<Int>, List<String>> {
        val main = normalizeVersion(v).substringBefore("+") // drop build metadata
        val split = main.split("-", limit = 2)
        val core = split[0].split(".").mapNotNull { it.toIntOrNull() }
        val prerelease = if (split.size > 1) split[1].split(".") else emptyList()
        return Pair(core, prerelease)
    }

    /**
     * Compares two version strings semver-style ("v7.0.0" vs "7.0.0-dev.7" vs "7.0.1").
     * A pre-release of the same base version ranks below the release. Returns <0, 0 or >0.
     */
    fun compareVersions(a: String, b: String): Int {
        val (ca, pa) = semverParts(a)
        val (cb, pb) = semverParts(b)
        for (i in 0 until maxOf(ca.size, cb.size)) {
            val x = ca.getOrElse(i) { 0 }
            val y = cb.getOrElse(i) { 0 }
            if (x != y) return if (x > y) 1 else -1
        }
        // Same core: a release beats its own pre-releases.
        if (pa.isEmpty() && pb.isNotEmpty()) return 1
        if (pa.isNotEmpty() && pb.isEmpty()) return -1
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { null } ?: return -1
            val y = pb.getOrElse(i) { null } ?: return 1
            val xn = x.toIntOrNull()
            val yn = y.toIntOrNull()
            val c = when {
                xn != null && yn != null -> xn.compareTo(yn)
                xn != null -> -1 // numeric identifiers sort below alphanumeric
                yn != null -> 1
                else -> x.compareTo(y)
            }
            if (c != 0) return c
        }
        return 0
    }
}
