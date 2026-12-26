package com.example.receiver

import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject

/**
 * How places open in the navigation apps: the settings' section "Navigation Apps and Auto-Open"
 * ([ReceiverRepository.navigatorSettings]), or a shortcut's own ([HomeShortcut.navigator]).
 * Google Maps links and the other places (addresses, coordinates) each have their apps, since some
 * apps open only the latter.
 */
data class NavigatorSettings(
    /** Seconds before the default app opens by itself; with 0 it opens without the chooser. */
    val delaySeconds: Int = ReceiverRepository.DEFAULT_AUTO_OPEN_DELAY,
    /** See [AutoOpenSettings.isChooserCompact]. */
    val isChooserCompact: Boolean = ReceiverRepository.DEFAULT_COMPACT_CHOOSER,
    val mapsApps: Set<String> = ReceiverRepository.DEFAULT_CHOOSER_APPS,
    val mapsDefaultApp: String = ReceiverRepository.DEFAULT_AUTO_OPEN_APP,
    val geoApps: Set<String> = ReceiverRepository.DEFAULT_CHOOSER_APPS,
    val geoDefaultApp: String = ReceiverRepository.DEFAULT_AUTO_OPEN_APP,
    val wazeStartNavigation: Boolean = ReceiverRepository.DEFAULT_WAZE_START_NAVIGATION,
    val wazeRouteFirstStop: Boolean = ReceiverRepository.DEFAULT_WAZE_ROUTE_FIRST_STOP,
) {
    /** The chooser's settings for [url]. */
    fun forUrl(url: String): AutoOpenSettings = if (MapsUtils.isGoogleMapsLink(url)) {
        AutoOpenSettings(mapsDefaultApp, delaySeconds, mapsApps, wazeRouteFirstStop, isChooserCompact)
    } else {
        AutoOpenSettings(geoDefaultApp, delaySeconds, geoApps, wazeRouteFirstStop, isChooserCompact)
    }

    /** An app the user added was removed: no longer in the chooser, nor the default. */
    fun withoutApp(app: String) = copy(
        mapsApps = mapsApps - app,
        mapsDefaultApp = mapsDefaultApp.takeIf { it != app } ?: ReceiverRepository.APP_NONE,
        geoApps = geoApps - app,
        geoDefaultApp = geoDefaultApp.takeIf { it != app } ?: ReceiverRepository.APP_NONE,
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("delaySeconds", delaySeconds)
        put("compactChooser", isChooserCompact)
        put("mapsApps", JSONArray(mapsApps.toList()))
        put("mapsDefaultApp", mapsDefaultApp)
        put("geoApps", JSONArray(geoApps.toList()))
        put("geoDefaultApp", geoDefaultApp)
        put("wazeStartNavigation", wazeStartNavigation)
        put("wazeRouteFirstStop", wazeRouteFirstStop)
    }

    companion object {
        fun fromJson(json: JSONObject?): NavigatorSettings? {
            json ?: return null
            val defaults = NavigatorSettings()
            fun apps(key: String, default: Set<String>): Set<String> =
                json.optJSONArray(key)?.let { array -> (0 until array.length()).map { array.getString(it) }.toSet() } ?: default
            return NavigatorSettings(
                delaySeconds = json.optInt("delaySeconds", defaults.delaySeconds),
                isChooserCompact = json.optBoolean("compactChooser", defaults.isChooserCompact),
                mapsApps = apps("mapsApps", defaults.mapsApps),
                mapsDefaultApp = json.optString("mapsDefaultApp", defaults.mapsDefaultApp),
                geoApps = apps("geoApps", defaults.geoApps),
                geoDefaultApp = json.optString("geoDefaultApp", defaults.geoDefaultApp),
                wazeStartNavigation = json.optBoolean("wazeStartNavigation", defaults.wazeStartNavigation),
                wazeRouteFirstStop = json.optBoolean("wazeRouteFirstStop", defaults.wazeRouteFirstStop),
            )
        }
    }
}

/** How a navigation app chooser opens: see [ChooserOverlay] and [ChooserActivity]. */
data class ChooserOptions(
    /** The link has just arrived (see [NavigatorLauncher]). */
    val fromReceived: Boolean = false,
    /** A shortcut's settings, instead of the app's. */
    val navigator: NavigatorSettings? = null,
) {
    /** For [ChooserActivity], when the chooser can't be drawn over the other apps. */
    fun putIn(intent: Intent): Intent = intent.apply {
        putExtra(EXTRA_FROM_RECEIVED, fromReceived)
        navigator?.let { putExtra(EXTRA_NAVIGATOR, it.toJson().toString()) }
    }

    companion object {
        private const val EXTRA_FROM_RECEIVED = "fromReceived"
        private const val EXTRA_NAVIGATOR = "navigator"

        fun from(intent: Intent) = ChooserOptions(
            fromReceived = intent.getBooleanExtra(EXTRA_FROM_RECEIVED, false),
            navigator = intent.getStringExtra(EXTRA_NAVIGATOR)?.let { NavigatorSettings.fromJson(JSONObject(it)) },
        )
    }
}
