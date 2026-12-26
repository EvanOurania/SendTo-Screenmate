package com.example.receiver

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "receiver_settings")

class ReceiverRepository(val context: Context) {

    companion object {
        val NTFY_TOPIC_KEY = stringPreferencesKey("ntfy_topic")
        val NTFY_SERVER_KEY = stringPreferencesKey("ntfy_server")
        val SECRET_KEY_KEY = stringPreferencesKey("secret_key")
        val COPY_TO_CLIPBOARD_KEY = booleanPreferencesKey("copy_to_clipboard")
        val ONLY_ENCRYPTED_KEY = booleanPreferencesKey("only_encrypted")
        val LAST_MESSAGE_TIME_KEY = longPreferencesKey("last_message_time")
        val LAST_MESSAGE_ID_KEY = stringPreferencesKey("last_message_id")
        // The ids of the links received (IncomingMessage.id), separated by spaces, the latest last
        private val RECEIVED_LINK_IDS_KEY = stringPreferencesKey("received_link_ids")
        // The Sender gives up after 7 days: more links than can arrive in that time
        private const val MAX_RECEIVED_LINK_IDS = 500
        val AUTO_OPEN_MAPS_APP_KEY = stringPreferencesKey("auto_open_maps_app")
        val AUTO_OPEN_GEO_APP_KEY = stringPreferencesKey("auto_open_geo_app")
        // The apps shown in the chooser
        val CHOOSER_MAPS_APPS_KEY = stringSetPreferencesKey("chooser_maps_apps")
        val CHOOSER_GEO_APPS_KEY = stringSetPreferencesKey("chooser_geo_apps")
        // Apps that only take shares, added by the user to both lists of apps (e.g. ScreenMate Dash)
        val SHARE_APPS_KEY = stringSetPreferencesKey("share_apps")
        // For a route with several stops, Waze goes to the first stop instead of the destination
        val WAZE_ROUTE_FIRST_STOP_KEY = booleanPreferencesKey("waze_route_first_stop")
        // Waze starts navigating right away, instead of showing the place until "Go" is tapped
        val WAZE_START_NAVIGATION_KEY = booleanPreferencesKey("waze_start_navigation")
        val AUTO_OPEN_DELAY_KEY = intPreferencesKey("auto_open_delay")
        // During the countdown the chooser is a small card at the bottom of the screen
        val COMPACT_CHOOSER_KEY = booleanPreferencesKey("compact_chooser")
        
        val SHOW_RESTART_BUTTON_KEY = booleanPreferencesKey("show_restart_button")
        val SHOW_STOP_BUTTON_KEY = booleanPreferencesKey("show_stop_button")
        val SHOW_REOPEN_BUTTON_KEY = booleanPreferencesKey("show_reopen_button")
        // What tapping the notification opens (see NotificationTap)
        val NOTIFICATION_TAP_KEY = stringPreferencesKey("notification_tap")
        // Until a shortcut could be chosen too: the favorites instead of the history
        private val LEGACY_NOTIFICATION_OPENS_FAVORITES_KEY = booleanPreferencesKey("notification_opens_favorites")
        
        const val DEFAULT_NTFY_SERVER = "https://ntfy.sh"
        const val APP_NONE = "none"
        const val APP_MAPS = "maps"
        const val APP_WAZE = "waze"
        // The chooser's Copy button, which can be hidden or be the default too
        const val APP_COPY = "copy"
        // Any other app is saved by its package name

        // "Let Android pick the app", until v1.2.2: replaced by choosing the app
        private const val LEGACY_APP_OTHER = "other"

        // Defaults used until the user changes a setting (e.g. on first launch)
        const val DEFAULT_AUTO_OPEN_APP = APP_WAZE
        val DEFAULT_CHOOSER_APPS = setOf(APP_MAPS, APP_WAZE, APP_COPY)
        const val DEFAULT_WAZE_ROUTE_FIRST_STOP = false
        const val DEFAULT_WAZE_START_NAVIGATION = true
        const val DEFAULT_AUTO_OPEN_DELAY = 5 // seconds
        const val DEFAULT_COMPACT_CHOOSER = true
        const val DEFAULT_COPY_TO_CLIPBOARD = true
        const val DEFAULT_ONLY_ENCRYPTED = false
        const val DEFAULT_SHOW_RESTART_BUTTON = true
        const val DEFAULT_SHOW_STOP_BUTTON = false
        const val DEFAULT_SHOW_REOPEN_BUTTON = true

        private val TOPIC_REGEX = Regex("^[-_A-Za-z0-9]{1,64}$")

        /** ntfy topic names may only contain letters, digits, '-' and '_' (max 64 characters). */
        fun isValidTopic(topic: String): Boolean = TOPIC_REGEX.matches(topic)

        /** Adds a missing "https://" and drops a trailing slash, so that e.g. "ntfy.sh" works too. */
        fun normalizeServerUrl(server: String): String {
            val trimmed = server.trim().trimEnd('/')
            return if ("://" in trimmed) trimmed else "https://$trimmed"
        }
    }

    val ntfyTopic: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[NTFY_TOPIC_KEY] ?: ""
        }

    val ntfyServer: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[NTFY_SERVER_KEY] ?: DEFAULT_NTFY_SERVER
        }

    val secretKey: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[SECRET_KEY_KEY] ?: ""
        }

    val copyToClipboard: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[COPY_TO_CLIPBOARD_KEY] ?: DEFAULT_COPY_TO_CLIPBOARD
        }

    val onlyEncrypted: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[ONLY_ENCRYPTED_KEY] ?: DEFAULT_ONLY_ENCRYPTED
        }

    val showRestartButton: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[SHOW_RESTART_BUTTON_KEY] ?: DEFAULT_SHOW_RESTART_BUTTON
        }

    val showStopButton: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[SHOW_STOP_BUTTON_KEY] ?: DEFAULT_SHOW_STOP_BUTTON
        }

    val showReopenButton: Flow<Boolean> = context.dataStore.data
        .map { preferences ->
            preferences[SHOW_REOPEN_BUTTON_KEY] ?: DEFAULT_SHOW_REOPEN_BUTTON
        }

    val lastMessageTime: Flow<Long> = context.dataStore.data
        .map { preferences ->
            preferences[LAST_MESSAGE_TIME_KEY] ?: 0L
        }

    val lastMessageId: Flow<String> = context.dataStore.data
        .map { preferences ->
            preferences[LAST_MESSAGE_ID_KEY] ?: ""
        }

    /** To recognize a link that the Sender sends again. */
    val receivedLinkIds: Flow<List<String>> = context.dataStore.data
        .map { preferences ->
            preferences[RECEIVED_LINK_IDS_KEY].orEmpty().split(' ').filter { it.isNotEmpty() }
        }

    val autoOpenMapsApp: Flow<String> = context.dataStore.data
        .map { preferences ->
            defaultApp(preferences[AUTO_OPEN_MAPS_APP_KEY])
        }

    val autoOpenGeoApp: Flow<String> = context.dataStore.data
        .map { preferences ->
            defaultApp(preferences[AUTO_OPEN_GEO_APP_KEY])
        }

    val shareApps: Flow<Set<String>> = context.dataStore.data
        .map { preferences ->
            preferences[SHARE_APPS_KEY] ?: emptySet()
        }

    /** As saved: it may be a shortcut since deleted (see [NotificationTap.withShortcuts]). */
    val notificationTap: Flow<NotificationTap> = context.dataStore.data
        .map { preferences ->
            NotificationTap.fromKey(preferences[NOTIFICATION_TAP_KEY], preferences[LEGACY_NOTIFICATION_OPENS_FAVORITES_KEY])
        }

    val autoOpenDelay: Flow<Int> = context.dataStore.data
        .map { preferences ->
            preferences[AUTO_OPEN_DELAY_KEY] ?: DEFAULT_AUTO_OPEN_DELAY
        }

    /** The section "Navigation Apps and Auto-Open" as a whole. */
    val navigatorSettings: Flow<NavigatorSettings> = context.dataStore.data
        .map { preferences ->
            NavigatorSettings(
                delaySeconds = preferences[AUTO_OPEN_DELAY_KEY] ?: DEFAULT_AUTO_OPEN_DELAY,
                isChooserCompact = preferences[COMPACT_CHOOSER_KEY] ?: DEFAULT_COMPACT_CHOOSER,
                mapsApps = preferences[CHOOSER_MAPS_APPS_KEY] ?: DEFAULT_CHOOSER_APPS,
                mapsDefaultApp = defaultApp(preferences[AUTO_OPEN_MAPS_APP_KEY]),
                geoApps = preferences[CHOOSER_GEO_APPS_KEY] ?: DEFAULT_CHOOSER_APPS,
                geoDefaultApp = defaultApp(preferences[AUTO_OPEN_GEO_APP_KEY]),
                wazeStartNavigation = preferences[WAZE_START_NAVIGATION_KEY] ?: DEFAULT_WAZE_START_NAVIGATION,
                wazeRouteFirstStop = preferences[WAZE_ROUTE_FIRST_STOP_KEY] ?: DEFAULT_WAZE_ROUTE_FIRST_STOP,
            )
        }

    suspend fun saveNavigatorSettings(settings: NavigatorSettings) {
        context.dataStore.edit { preferences ->
            preferences[AUTO_OPEN_DELAY_KEY] = settings.delaySeconds
            preferences[COMPACT_CHOOSER_KEY] = settings.isChooserCompact
            preferences[CHOOSER_MAPS_APPS_KEY] = settings.mapsApps
            preferences[AUTO_OPEN_MAPS_APP_KEY] = settings.mapsDefaultApp
            preferences[CHOOSER_GEO_APPS_KEY] = settings.geoApps
            preferences[AUTO_OPEN_GEO_APP_KEY] = settings.geoDefaultApp
            preferences[WAZE_START_NAVIGATION_KEY] = settings.wazeStartNavigation
            preferences[WAZE_ROUTE_FIRST_STOP_KEY] = settings.wazeRouteFirstStop
        }
    }

    private fun defaultApp(saved: String?): String = (saved ?: DEFAULT_AUTO_OPEN_APP).takeIf { it != LEGACY_APP_OTHER } ?: APP_NONE

    suspend fun saveNtfyConfig(topic: String, server: String) {
        context.dataStore.edit { preferences ->
            preferences[NTFY_TOPIC_KEY] = topic
            preferences[NTFY_SERVER_KEY] = server
        }
    }

    suspend fun saveSecretKey(key: String) {
        context.dataStore.edit { preferences ->
            preferences[SECRET_KEY_KEY] = key
        }
    }

    suspend fun saveCopyToClipboard(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[COPY_TO_CLIPBOARD_KEY] = enabled
        }
    }

    suspend fun saveOnlyEncrypted(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[ONLY_ENCRYPTED_KEY] = enabled
        }
    }

    suspend fun saveShowRestartButton(show: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[SHOW_RESTART_BUTTON_KEY] = show
        }
    }

    suspend fun saveShowStopButton(show: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[SHOW_STOP_BUTTON_KEY] = show
        }
    }

    suspend fun saveShowReopenButton(show: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[SHOW_REOPEN_BUTTON_KEY] = show
        }
    }

    suspend fun saveLastMessageTime(time: Long) {
        context.dataStore.edit { preferences ->
            preferences[LAST_MESSAGE_TIME_KEY] = time
        }
    }

    suspend fun saveLastMessageId(id: String) {
        context.dataStore.edit { preferences ->
            preferences[LAST_MESSAGE_ID_KEY] = id
        }
    }

    suspend fun addReceivedLinkId(id: String) {
        context.dataStore.edit { preferences ->
            val ids = preferences[RECEIVED_LINK_IDS_KEY].orEmpty().split(' ').filter { it.isNotEmpty() && it != id }
            preferences[RECEIVED_LINK_IDS_KEY] = (ids + id).takeLast(MAX_RECEIVED_LINK_IDS).joinToString(" ")
        }
    }

    suspend fun addShareApp(packageName: String) {
        context.dataStore.edit { preferences ->
            preferences[SHARE_APPS_KEY] = (preferences[SHARE_APPS_KEY] ?: emptySet()) + packageName
        }
    }

    /** Also takes it out of the chooser, and away from being the default app. */
    suspend fun removeShareApp(packageName: String) {
        context.dataStore.edit { preferences ->
            preferences[SHARE_APPS_KEY] = (preferences[SHARE_APPS_KEY] ?: emptySet()) - packageName
            for (key in listOf(CHOOSER_MAPS_APPS_KEY, CHOOSER_GEO_APPS_KEY)) {
                preferences[key]?.let { preferences[key] = it - packageName }
            }
            for (key in listOf(AUTO_OPEN_MAPS_APP_KEY, AUTO_OPEN_GEO_APP_KEY)) {
                if (preferences[key] == packageName) preferences[key] = APP_NONE
            }
        }
    }

    suspend fun saveNotificationTap(tap: NotificationTap) {
        context.dataStore.edit { preferences ->
            preferences[NOTIFICATION_TAP_KEY] = tap.key
            preferences.remove(LEGACY_NOTIFICATION_OPENS_FAVORITES_KEY)
        }
    }
}
