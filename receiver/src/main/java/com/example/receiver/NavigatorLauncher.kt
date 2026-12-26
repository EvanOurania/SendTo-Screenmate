package com.example.receiver

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.widget.Toast
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Chooser and auto-open settings that apply to a location link. */
data class AutoOpenSettings(
    val preferredApp: String,
    val delaySeconds: Int,
    val chooserApps: Set<String>,
    /** For a route with several stops, Waze goes to the first one instead of the destination. */
    val wazeRouteFirstStop: Boolean,
    /** During the countdown, the chooser is a small card at the bottom of the screen. */
    val isChooserCompact: Boolean,
) {
    /** The app set to open by itself does so at once, without the chooser. */
    val opensAtOnce: Boolean get() = delaySeconds == 0 && preferredApp != ReceiverRepository.APP_NONE

    /** The app set to open by itself does so some seconds after the chooser shows up. */
    val hasCountdown: Boolean get() = delaySeconds > 0 && preferredApp != ReceiverRepository.APP_NONE

    /** Without a countdown there's an app to choose: the chooser shows them all at once. */
    val startsCompact: Boolean get() = isChooserCompact && hasCountdown
}

/** An installed app, besides Google Maps and Waze, that can open locations. */
class OtherApp(val packageName: String, val label: String, val icon: Bitmap)

/**
 * Opens a location link in the navigator apps. Shared by [ChooserOverlay] and [ChooserActivity].
 * [context] may be the application context: activities are started as new tasks.
 * Each opening is counted for the shortcuts (see [DestinationStatsRepository]); [fromReceived]: the link
 * has just arrived, and was counted as received. [navigator]: a shortcut's own settings, instead of the app's.
 * [reportsOpening]: for [awaitOpened], and then [showWarning].
 */
class NavigatorLauncher(
    private val context: Context,
    private val url: String,
    private val title: String,
    scope: CoroutineScope,
    private val fromReceived: Boolean = false,
    private val navigator: NavigatorSettings? = null,
    private val reportsOpening: Boolean = false,
) {
    // Expanded in the background right away (a short link needs the network), so the navigator
    // opens without delay when the countdown ends or it's tapped
    private val fullUrl: Deferred<String> = scope.async { MapsUtils.expandShortLink(url) }

    /** Completes when the app that was started is on the screen; null if none was. */
    private var opening: Deferred<Unit>? = null

    /** For [showWarning]. */
    private var warning: WazeWarning? = null

    fun isInstalled(packageName: String): Boolean = try {
        context.packageManager.getPackageInfo(packageName, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    /** [app] is one of the ReceiverRepository.APP_ constants or another app's package name. */
    suspend fun open(app: String) {
        when (app) {
            ReceiverRepository.APP_NONE -> {}
            ReceiverRepository.APP_MAPS -> openInMaps()
            ReceiverRepository.APP_WAZE -> openInWaze()
            ReceiverRepository.APP_COPY -> copyToClipboard()
            else -> openInApp(app)
        }
    }

    suspend fun openInMaps() {
        // The link as it is, but expanded if it's a short link: Google Maps can't open those
        // (on Android, Google Play services does)
        openWithPackage(fullUrl.await(), MAPS_PACKAGE)
        recordOpen()
    }

    /** Whether the link, once expanded, is a route with stops before its destination, so Waze must pick one. */
    suspend fun hasStopsBeforeDestination(): Boolean = MapsUtils.hasStopsBeforeDestination(fullUrl.await())

    suspend fun openInWaze() {
        val settings = navigator ?: ReceiverRepository(context).navigatorSettings.first()
        val uri = MapsUtils.getWazeUri(url, fullUrl.await(), title, settings.wazeRouteFirstStop, settings.wazeStartNavigation)
        openWithPackage(uri, WAZE_PACKAGE)
        warning = MapsUtils.getWazeWarning(url, fullUrl.await(), title, settings.wazeRouteFirstStop)
        if (!reportsOpening) showWarning()
        recordOpen()
    }

    /**
     * Tells the user if Waze may not go where the link says: Waze itself says nothing, it stays on the map
     * or goes to the place it found. Called from outside with [reportsOpening], when nothing is over Waze
     * anymore; otherwise it's shown as Waze opens. It stays until the user taps OK, but only with the
     * permission to draw over Waze.
     */
    fun showWarning() {
        val text = when (warning) {
            WazeWarning.NO_DESTINATION -> R.string.waze_no_destination
            WazeWarning.NAME_ONLY -> R.string.waze_name_only
            null -> return
        }
        warning = null
        if (ChooserOverlay.canShow(context)) {
            ChooserOverlay.showWarning(context, title, context.getString(text))
        } else {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Opens the location in another app: as a link if the app opens this kind of link, otherwise by
     * sharing it, for apps that only take shares (e.g. ScreenMate Dash).
     */
    suspend fun openInApp(packageName: String) {
        val uri = otherAppUri()
        val packageManager = context.packageManager
        if (!canOpen(packageManager, uri, packageName) && canShareWith(packageManager, packageName)) {
            shareWith(packageName)
        } else {
            openWithPackage(uri, packageName)
        }
        recordOpen()
    }

    /**
     * Waits until the app that was started, if any, is on the screen, perhaps still with its splash screen
     * (see [AppOpeningListener]). Not longer than [OPENING_TIMEOUT_MS]: now and then Android doesn't tell.
     */
    suspend fun awaitOpened() {
        withTimeoutOrNull(OPENING_TIMEOUT_MS) { opening?.await() }
    }

    private fun start(intent: Intent) {
        // It was about the place opened before
        ChooserOverlay.dismissWarning()
        if (reportsOpening) {
            val shown = CompletableDeferred<Unit>()
            context.startActivity(intent, AppOpeningListener { shown.complete(Unit) }.options(context))
            opening = shown
        } else {
            context.startActivity(intent)
        }
    }

    // After the app is started, so that it opens without waiting for this
    private suspend fun recordOpen() = DestinationStatsRepository(context).recordOpen(url, title, fromReceived)

    // As Google Maps shares a place: the short link as it was sent, which such apps expect
    private fun shareWith(packageName: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, MapsUtils.getShareText(url, title))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage(packageName)
        }
        try {
            start(intent)
        } catch (_: Exception) {
            Toast.makeText(context, R.string.error_opening_link, Toast.LENGTH_SHORT).show()
        }
    }

    // The full link: on Android 12+ Google Play services opens short links, and always in Google Maps
    private suspend fun otherAppUri(): String = MapsUtils.getGenericMapsUri(fullUrl.await())

    fun copyToClipboard() {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("url", MapsUtils.getTextToCopy(url)))
        Toast.makeText(context, R.string.text_copied_toast, Toast.LENGTH_SHORT).show()
    }

    private fun openWithPackage(uri: String, packageName: String?) {
        val intent = Intent(Intent.ACTION_VIEW, uri.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            setPackage(packageName)
        }
        try {
            start(intent)
        } catch (_: Exception) {
            if (packageName != null) {
                openWithPackage(uri, null) // App not installed: let Android pick one
            } else {
                Toast.makeText(context, R.string.error_opening_link, Toast.LENGTH_SHORT).show()
            }
        }
    }

    companion object {
        const val MAPS_PACKAGE = "com.google.android.apps.maps"
        const val WAZE_PACKAGE = "com.waze"

        private const val OPENING_TIMEOUT_MS = 3000L

        const val GEO_SAMPLE_LINK = "geo:0,0"
        // The two forms Google Maps short links expand to
        val GOOGLE_MAPS_SAMPLE_LINKS = listOf("https://www.google.com/maps/place/0,0", "https://maps.google.com/?q=0,0")

        /**
         * The installed apps that can open one of [links], sorted by name, except Google Maps and Waze
         * (they're handled apart) and the ScreenMate apps. They're looked for among the apps that open
         * geo: links: for a Google Maps link, Android 12+ would only list the app verified for it.
         */
        suspend fun findOtherApps(context: Context, links: List<String>): List<OtherApp> = withContext(Dispatchers.IO) {
            val packageManager = context.packageManager
            val screenMatePrefix = context.packageName.substringBeforeLast('.') + "."
            packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, GEO_SAMPLE_LINK.toUri()), PackageManager.MATCH_DEFAULT_ONLY)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != MAPS_PACKAGE && it.packageName != WAZE_PACKAGE && !it.packageName.startsWith(screenMatePrefix) }
                // Some of them only open addresses and coordinates, not Google Maps links
                .filter { app -> links.any { canOpen(packageManager, it, app.packageName) } }
                .map { toOtherApp(context, it) }
                .sortedBy { it.label.lowercase() }
        }

        /**
         * The installed apps that take shared text, sorted by name, except Google Maps, Waze and the
         * ScreenMate apps: almost every app does, so the user picks the ones to add (e.g. ScreenMate Dash).
         */
        suspend fun findShareApps(context: Context): List<OtherApp> = withContext(Dispatchers.IO) {
            val packageManager = context.packageManager
            val screenMatePrefix = context.packageName.substringBeforeLast('.') + "."
            packageManager.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("text/plain"), PackageManager.MATCH_DEFAULT_ONLY)
                .map { it.activityInfo.applicationInfo }
                .distinctBy { it.packageName }
                .filter { it.packageName != MAPS_PACKAGE && it.packageName != WAZE_PACKAGE && !it.packageName.startsWith(screenMatePrefix) }
                .map { toOtherApp(context, it) }
                .sortedBy { it.label.lowercase() }
        }

        /** The app with this package name, or null if it isn't installed (or [packageName] is e.g. APP_MAPS). */
        fun loadApp(context: Context, packageName: String): OtherApp? = try {
            toOtherApp(context, context.packageManager.getApplicationInfo(packageName, 0))
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

        private fun canOpen(packageManager: PackageManager, link: String, packageName: String): Boolean {
            val intent = Intent(Intent.ACTION_VIEW, link.toUri()).setPackage(packageName)
            return packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
        }

        private fun canShareWith(packageManager: PackageManager, packageName: String): Boolean {
            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").setPackage(packageName)
            return packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).isNotEmpty()
        }

        private fun toOtherApp(context: Context, info: ApplicationInfo): OtherApp {
            val packageManager = context.packageManager
            val iconSize = (32 * context.resources.displayMetrics.density).toInt()
            val icon = packageManager.getApplicationIcon(info).toBitmap(iconSize, iconSize)
            return OtherApp(info.packageName, packageManager.getApplicationLabel(info).toString(), icon)
        }

        /** [navigator]: a shortcut's own settings, instead of the app's. */
        suspend fun loadSettings(context: Context, url: String, navigator: NavigatorSettings? = null): AutoOpenSettings =
            (navigator ?: ReceiverRepository(context).navigatorSettings.first()).forUrl(url)
    }
}
