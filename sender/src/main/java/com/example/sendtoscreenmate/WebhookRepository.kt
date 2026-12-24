package com.example.sendtoscreenmate

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class WebhookRepository(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.dataStore)

    companion object {
        val WEBHOOK_URL_KEY = stringPreferencesKey("webhook_url")
        val SERVICE_TYPE_KEY = stringPreferencesKey("service_type")
        private val RECEIVERS_KEY = stringPreferencesKey("receivers")
        // The one last sent to
        private val LAST_USED_RECEIVER_KEY = stringPreferencesKey("last_used_receiver")

        // Up to v1.6.0 there was only one Receiver
        private val LEGACY_TOPIC_KEY = stringPreferencesKey("ntfy_topic")
        private val LEGACY_SERVER_KEY = stringPreferencesKey("ntfy_server")
        private val LEGACY_SECRET_KEY_KEY = stringPreferencesKey("secret_key")
        private val LEGACY_ENCRYPTION_ENABLED_KEY = booleanPreferencesKey("encryption_enabled")
        private val LEGACY_TOPIC_WITH_IDS_KEY = stringPreferencesKey("topic_with_ids")

        const val DEFAULT_URL = "https://trigger.macrodroid.com/YOUR-UUID-HERE/your-identifier"
        const val DEFAULT_NTFY_SERVER = "https://ntfy.sh"
        const val SERVICE_MACRODROID = "macrodroid"
        const val SERVICE_NTFY = "ntfy"

        private val TOPIC_REGEX = Regex("^[-_A-Za-z0-9]{1,64}$")

        /** ntfy topic names may only contain letters, digits, '-' and '_' (max 64 characters). */
        fun isValidTopic(topic: String): Boolean = TOPIC_REGEX.matches(topic)

        /** Adds a missing "https://" and drops a trailing slash, so that e.g. "ntfy.sh" works too. */
        fun normalizeServerUrl(server: String): String {
            val trimmed = server.trim().trimEnd('/')
            return if ("://" in trimmed) trimmed else "https://$trimmed"
        }

        /** Until they're first saved: the Receiver paired with an older version, or one still to be paired. */
        private fun readReceivers(preferences: Preferences): List<PairedReceiver> =
            preferences[RECEIVERS_KEY]?.let { PairedReceiver.listFromJson(it) } ?: listOf(
                PairedReceiver(
                    id = PairedReceiver.FIRST_ID,
                    number = 1,
                    serverUrl = preferences[LEGACY_SERVER_KEY] ?: DEFAULT_NTFY_SERVER,
                    topic = preferences[LEGACY_TOPIC_KEY] ?: "",
                    secretKey = preferences[LEGACY_SECRET_KEY_KEY] ?: "",
                    isEncryptionEnabled = preferences[LEGACY_ENCRYPTION_ENABLED_KEY] ?: true,
                    topicWithIds = preferences[LEGACY_TOPIC_WITH_IDS_KEY] ?: "",
                )
            )
    }

    val webhookUrl: Flow<String> = dataStore.data
        .map { preferences ->
            preferences[WEBHOOK_URL_KEY] ?: DEFAULT_URL
        }

    val serviceType: Flow<String> = dataStore.data
        .map { preferences ->
            preferences[SERVICE_TYPE_KEY] ?: SERVICE_NTFY
        }

    /** In the order they were added. Never empty: at first there's one still to be paired. */
    val receivers: Flow<List<PairedReceiver>> = dataStore.data.map { readReceivers(it) }

    val sendTargets: Flow<SendTargets> = dataStore.data
        .map { preferences ->
            SendTargets.from(readReceivers(preferences), preferences[LAST_USED_RECEIVER_KEY])
        }

    suspend fun saveWebhookUrl(url: String) {
        dataStore.edit { preferences ->
            preferences[WEBHOOK_URL_KEY] = url
        }
    }

    suspend fun saveServiceType(type: String) {
        dataStore.edit { preferences ->
            preferences[SERVICE_TYPE_KEY] = type
        }
    }

    suspend fun saveLastUsedReceiver(id: String) {
        dataStore.edit { preferences ->
            preferences[LAST_USED_RECEIVER_KEY] = id
        }
    }

    /** Does nothing if it has been removed in the meantime. */
    suspend fun updateReceiver(id: String, change: (PairedReceiver) -> PairedReceiver) = editReceivers { receivers ->
        receivers.map { if (it.id == id) change(it) else it }
    }

    /**
     * Saves what was read from a Receiver's QR code: as the new pairing of the Receiver [id] or, when it's
     * null, as another Receiver. If one has that topic already it's the same device: that one gets it
     * instead, so that it's never there twice. Returns the Receiver that has it now.
     */
    suspend fun pair(pairing: Pairing, id: String?): PairedReceiver {
        lateinit var paired: PairedReceiver
        editReceivers { receivers ->
            val sameDevice = receivers.filter { it.isPaired && it.topic.trim() == pairing.topic.trim() }
            val old = sameDevice.firstOrNull { it.id == id }
                ?: sameDevice.firstOrNull()
                ?: receivers.firstOrNull { it.id == id }
                // Added by hand but never filled in
                ?: receivers.firstOrNull { !it.isPaired }
            paired = (old ?: PairedReceiver.createAfter(receivers)).withPairing(pairing)
            if (old == null) receivers + paired else receivers.map { if (it.id == paired.id) paired else it }
        }
        return paired
    }

    /** One to be paired by hand: a new one, unless there's one like that already. */
    suspend fun addUnpairedReceiver(): PairedReceiver {
        lateinit var unpaired: PairedReceiver
        editReceivers { receivers ->
            val old = receivers.firstOrNull { !it.isPaired }
            unpaired = old ?: PairedReceiver.createAfter(receivers)
            if (old == null) receivers + unpaired else receivers
        }
        return unpaired
    }

    /** Not the only one left. See [MessageSender.removeReceiver], which takes care of its links too. */
    suspend fun removeReceiver(id: String) = editReceivers { receivers ->
        receivers.filterNot { it.id == id }.ifEmpty { receivers }
    }

    private suspend fun editReceivers(transform: (List<PairedReceiver>) -> List<PairedReceiver>) {
        dataStore.edit { preferences ->
            preferences[RECEIVERS_KEY] = PairedReceiver.listToJson(transform(readReceivers(preferences)))
            // Now they're in the list
            preferences.remove(LEGACY_TOPIC_KEY)
            preferences.remove(LEGACY_SERVER_KEY)
            preferences.remove(LEGACY_SECRET_KEY_KEY)
            preferences.remove(LEGACY_ENCRYPTION_ENABLED_KEY)
            preferences.remove(LEGACY_TOPIC_WITH_IDS_KEY)
        }
    }
}
