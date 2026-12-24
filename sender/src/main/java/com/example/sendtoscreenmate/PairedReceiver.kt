package com.example.sendtoscreenmate

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A Receiver this phone sends to (e.g. the car's screen), with what its QR code says or was typed by hand. */
data class PairedReceiver(
    /** The same also after a new pairing, so that the links waiting for it (see [OutboxItem]) still find it. */
    val id: String,
    /** For the name it has until the user gives it one: "Screen 1", "Screen 2"... */
    val number: Int,
    /** As typed by the user; empty: see [number]. */
    val name: String = "",
    val serverUrl: String = WebhookRepository.DEFAULT_NTFY_SERVER,
    val topic: String = "",
    val secretKey: String = "",
    val isEncryptionEnabled: Boolean = true,
    /** The topic of the last receipt with the link's id in it (see [knowsIds]). */
    val topicWithIds: String = "",
) {
    /** False for one just added by hand, until its topic is typed. */
    val isPaired: Boolean get() = topic.isNotBlank()

    /**
     * See [NtfyConfig.receiverKnowsIds]. Compared with the topic: after a new pairing nothing is known
     * about the Receiver, which may be another device.
     */
    val knowsIds: Boolean get() = isPaired && topicWithIds == topic.trim()

    /** Encryption on but no key: nothing is sent, rather than silently sending in plain text. */
    val isKeyMissing: Boolean get() = isEncryptionEnabled && secretKey.isBlank()

    /** Null if the pairing is missing something. */
    fun toConfig(): NtfyConfig? {
        if (!WebhookRepository.isValidTopic(topic.trim()) || isKeyMissing) return null
        return NtfyConfig(
            receiverId = id,
            serverUrl = WebhookRepository.normalizeServerUrl(serverUrl),
            topic = topic.trim(),
            secretKey = secretKey.takeIf { isEncryptionEnabled },
            receiverKnowsIds = knowsIds,
        )
    }

    fun withPairing(pairing: Pairing): PairedReceiver = copy(
        serverUrl = pairing.serverUrl,
        topic = pairing.topic,
        secretKey = pairing.secretKey,
        isEncryptionEnabled = pairing.secretKey.isNotBlank(),
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("number", number)
        put("name", name)
        put("serverUrl", serverUrl)
        put("topic", topic)
        put("secretKey", secretKey)
        put("isEncryptionEnabled", isEncryptionEnabled)
        put("topicWithIds", topicWithIds)
    }

    companion object {
        /** The only Receiver there was up to v1.6.0, and the first one of a new installation. */
        const val FIRST_ID = "first"

        /** Not paired yet. It gets the first number that none of [others] has. */
        fun createAfter(others: List<PairedReceiver>) = PairedReceiver(
            id = UUID.randomUUID().toString(),
            number = generateSequence(1) { it + 1 }.first { number -> others.none { it.number == number } },
        )

        fun fromJson(json: JSONObject) = PairedReceiver(
            id = json.optString("id"),
            number = json.optInt("number"),
            name = json.optString("name"),
            serverUrl = json.optString("serverUrl"),
            topic = json.optString("topic"),
            secretKey = json.optString("secretKey"),
            isEncryptionEnabled = json.optBoolean("isEncryptionEnabled", true),
            topicWithIds = json.optString("topicWithIds"),
        )

        fun listFromJson(text: String): List<PairedReceiver> {
            val array = JSONArray(text)
            return (0 until array.length()).map { fromJson(array.getJSONObject(it)) }
        }

        fun listToJson(receivers: List<PairedReceiver>): String = JSONArray(receivers.map { it.toJson() }).toString()
    }
}

/** What the Receiver's QR code contains: "server|topic|key", or "server|topic" without encryption. */
data class Pairing(val serverUrl: String, val topic: String, val secretKey: String) {
    companion object {
        /** Null if [text] is from another QR code. */
        fun fromQrCode(text: String): Pairing? {
            val parts = text.split("|")
            return if (parts.size < 2) null else Pairing(parts[0], parts[1], parts.getOrElse(2) { "" })
        }
    }
}

/** Where a link can be sent. */
data class SendTargets(
    /** Never empty. More than one: the user chooses. */
    val receivers: List<PairedReceiver>,
    /** The one the user last sent to, or else the first. */
    val lastUsed: PairedReceiver,
) {
    companion object {
        /** [receivers]: at least one. Those still to be paired are left out, unless there's nothing else. */
        fun from(receivers: List<PairedReceiver>, lastUsedId: String?): SendTargets {
            val targets = receivers.filter { it.isPaired }.ifEmpty { receivers.take(1) }
            return SendTargets(targets, targets.firstOrNull { it.id == lastUsedId } ?: targets.first())
        }
    }
}

/** Its name, or "Screen 1", "Screen 2"... in the phone's language. */
@Composable
fun shownName(receiver: PairedReceiver): String =
    receiver.name.trim().ifEmpty { stringResource(R.string.receiver_default_name, receiver.number) }
