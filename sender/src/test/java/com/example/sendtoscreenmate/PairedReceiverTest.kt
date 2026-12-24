package com.example.sendtoscreenmate

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PairedReceiverTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repository: WebhookRepository

    @Before
    fun setUp() {
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "settings.preferences_pb") }
        repository = WebhookRepository(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private val pairing = Pairing("https://ntfy.sh", "sm_car", "key")

    private fun receivers() = runBlocking { repository.receivers.first() }

    private fun lastUsed() = runBlocking { repository.sendTargets.first().lastUsed }

    /** As v1.6.0 saved it. */
    private fun saveLegacyPairing() = runBlocking {
        dataStore.edit {
            it[stringPreferencesKey("ntfy_topic")] = "sm_old"
            it[stringPreferencesKey("ntfy_server")] = "https://ntfy.example.com"
            it[stringPreferencesKey("secret_key")] = "old key"
            it[booleanPreferencesKey("encryption_enabled")] = false
            it[stringPreferencesKey("webhook_url")] = "https://trigger.example.com"
        }
    }

    @Test
    fun newInstallationHasOneReceiverToPair() {
        val receiver = receivers().single()
        assertEquals(PairedReceiver(PairedReceiver.FIRST_ID, number = 1), receiver)
        assertFalse(receiver.isPaired)
        assertNull(receiver.toConfig())
        assertTrue(receiver.isKeyMissing) // Encryption is on by default
        assertEquals(receiver, lastUsed())
    }

    @Test
    fun pairingOfAnOlderVersionIsKept() = runBlocking {
        saveLegacyPairing()
        val old = PairedReceiver(
            PairedReceiver.FIRST_ID, number = 1, serverUrl = "https://ntfy.example.com", topic = "sm_old",
            secretKey = "old key", isEncryptionEnabled = false,
        )
        assertEquals(listOf(old), receivers())
        assertEquals(old, lastUsed())
        assertFalse(old.knowsIds)

        // The same also once it's in the list, where the old settings no longer count
        repository.updateReceiver(old.id) { it.copy(name = "Car") }
        assertEquals(listOf(old.copy(name = "Car")), receivers())
        assertEquals(setOf("receivers", "webhook_url"), dataStore.data.first().asMap().keys.map { it.name }.toSet())
    }

    @Test
    fun whatWasKnownAboutTheReceiverIsKept() = runBlocking {
        saveLegacyPairing()
        dataStore.edit { it[stringPreferencesKey("topic_with_ids")] = "sm_old" }
        assertTrue(receivers().single().knowsIds)

        // Not after a new pairing: it may be another device
        assertFalse(repository.pair(pairing, PairedReceiver.FIRST_ID).knowsIds)
    }

    @Test
    fun jsonRoundTrip() {
        val receivers = listOf(
            PairedReceiver("a", 1, "Auto di \"Teo\" 🚗", "https://ntfy.sh", "sm_a", "key", isEncryptionEnabled = true, topicWithIds = "sm_a"),
            PairedReceiver("b", 2, isEncryptionEnabled = false),
        )
        assertEquals(receivers, PairedReceiver.listFromJson(PairedReceiver.listToJson(receivers)))
    }

    @Test
    fun qrCodes() {
        assertEquals(pairing, Pairing.fromQrCode("https://ntfy.sh|sm_car|key"))
        assertEquals(pairing.copy(secretKey = ""), Pairing.fromQrCode("https://ntfy.sh|sm_car"))
        assertNull(Pairing.fromQrCode("https://example.com"))
    }

    @Test
    fun qrCodeWithoutAKeyTurnsEncryptionOff() {
        val receiver = PairedReceiver("a", 1).withPairing(pairing)
        assertTrue(receiver.isEncryptionEnabled)
        assertEquals("key", receiver.toConfig()?.secretKey)
        val plain = receiver.withPairing(pairing.copy(secretKey = ""))
        assertFalse(plain.isEncryptionEnabled)
        assertFalse(plain.isKeyMissing)
        assertNull(plain.toConfig()!!.secretKey)
    }

    @Test
    fun pairingAgainReplacesThePairingOnly() = runBlocking {
        repository.pair(pairing, PairedReceiver.FIRST_ID)
        repository.updateReceiver(PairedReceiver.FIRST_ID) { it.copy(name = "Car") }

        val paired = repository.pair(Pairing("https://ntfy.sh", "sm_new", "new key"), PairedReceiver.FIRST_ID)
        assertEquals(PairedReceiver(PairedReceiver.FIRST_ID, 1, "Car", topic = "sm_new", secretKey = "new key"), paired)
        assertEquals(listOf(paired), receivers())
    }

    @Test
    fun anotherReceiverIsAddedOnce() = runBlocking {
        val first = repository.pair(pairing, PairedReceiver.FIRST_ID)
        val second = repository.pair(Pairing("https://ntfy.sh", "sm_tablet", "key"), id = null)
        assertEquals(listOf(first, second), receivers())
        assertEquals(2, second.number)
        assertNotEquals(first.id, second.id)

        // The same QR code again, also from the first one's settings: it's the same device
        val withNewKey = second.copy(secretKey = "new key")
        assertEquals(withNewKey, repository.pair(Pairing("https://ntfy.sh", "sm_tablet", "new key"), id = null))
        assertEquals(withNewKey, repository.pair(Pairing("https://ntfy.sh", "sm_tablet", "new key"), id = first.id))
        assertEquals(listOf(first, withNewKey), receivers())
    }

    @Test
    fun receiverAddedByHandIsFilledIn() = runBlocking {
        val first = repository.pair(pairing, PairedReceiver.FIRST_ID)
        val added = repository.addUnpairedReceiver()
        assertEquals(added, repository.addUnpairedReceiver()) // Not one more each time
        assertEquals(listOf(first, added), receivers())
        // Nothing can be sent to it yet, so there's nothing to choose
        assertEquals(listOf(first), repository.sendTargets.first().receivers)

        val scanned = repository.pair(Pairing("https://ntfy.sh", "sm_tablet", "key"), id = null)
        assertEquals(added.id, scanned.id)
        assertEquals(listOf(first, scanned), repository.sendTargets.first().receivers)
    }

    @Test
    fun removedReceiverLeavesItsNumberFree() = runBlocking {
        repository.pair(pairing, PairedReceiver.FIRST_ID)
        val second = repository.pair(Pairing("https://ntfy.sh", "sm_tablet", "key"), id = null)
        repository.saveLastUsedReceiver(PairedReceiver.FIRST_ID)

        repository.removeReceiver(PairedReceiver.FIRST_ID)
        assertEquals(listOf(second), receivers())
        assertEquals(second, lastUsed())
        assertEquals(1, repository.pair(pairing, id = null).number)

        // Never the last one
        for (receiver in receivers()) repository.removeReceiver(receiver.id)
        assertEquals(1, receivers().size)
    }

    @Test
    fun lastUsedReceiverIsRemembered() = runBlocking {
        val first = repository.pair(pairing, PairedReceiver.FIRST_ID)
        val second = repository.pair(Pairing("https://ntfy.sh", "sm_tablet", "key"), id = null)
        assertEquals(first, lastUsed())
        repository.saveLastUsedReceiver(second.id)
        assertEquals(SendTargets(listOf(first, second), second), repository.sendTargets.first())
    }
}
