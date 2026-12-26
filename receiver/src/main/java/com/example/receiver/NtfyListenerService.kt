package com.example.receiver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class NtfyListenerService : Service() {

    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var listeningJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastReceivedUrl: String? = null
    private var lastReceivedTitle: String? = null
    private var lastMessageTime: Long = 0
    private var lastMessageId: String = ""
    private var latestServerTime: Long = 0
    // When the user sent the last link shown: one that arrives late doesn't take the place of a newer one
    private var latestSentTime: Long = 0
    // As ReceiverRepository.receivedLinkIds, up to date before they're saved
    private val receivedLinkIds: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private var pendingAutoOpen: Job? = null
    // The key that couldn't decrypt the last link, blank if it could: remembered through the reconnections
    private var rejectedKey: String = ""
    private val networkAvailable = Channel<Unit>(Channel.CONFLATED)

    /**
     * Reconnects right away when the device gets back online or switches network (e.g. Wi-Fi to
     * mobile data), instead of waiting for the retry delay or for the dead connection to time out.
     */
    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        private var currentNetwork: Network? = null
        private var hasSeenNetwork = false

        override fun onAvailable(network: Network) {
            // Not on the first call, made at registration while the listener is already connecting
            val isNewNetwork = hasSeenNetwork && network != currentNetwork
            currentNetwork = network
            hasSeenNetwork = true
            networkAvailable.trySend(Unit) // Ends a pending retry delay
            if (isNewNetwork) {
                Log.d("NtfyListener", "Network changed - reconnecting")
                serviceScope.launch(Dispatchers.Main) { startListening() }
            }
        }

        override fun onLost(network: Network) {
            if (network != currentNetwork) return
            currentNetwork = null
            // The connection itself may take over a minute to notice. Back online, onAvailable reconnects
            if (_status.value == ListenerStatus.Connected || _status.value == ListenerStatus.WrongKey) reportConnectionLost()
        }
    }

    private var prefShowRestartBtn = ReceiverRepository.DEFAULT_SHOW_RESTART_BUTTON
    private var prefShowStopBtn = ReceiverRepository.DEFAULT_SHOW_STOP_BUTTON
    private var prefShowReopenBtn = ReceiverRepository.DEFAULT_SHOW_REOPEN_BUTTON
    private var prefOnlyEncrypted = ReceiverRepository.DEFAULT_ONLY_ENCRYPTED

    private val client = OkHttpClient.Builder()
        // ntfy sends a keepalive line every 45s: if nothing arrives for longer than that,
        // the connection is dead (e.g. after a Wi-Fi/mobile switch) and we must reconnect
        .readTimeout(90, TimeUnit.SECONDS)
        .connectTimeout(1, TimeUnit.MINUTES)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        _status.value = ListenerStatus.Connecting
        acquireWakeLock()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification(getString(R.string.notification_start)))
        observeConnectionSettings()
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(networkCallback)
        serviceScope.launch(Dispatchers.Main) {
            // Not while the device is still busy starting up
            delay(WARM_UP_DELAY_MS)
            ChooserOverlay.warmUp(this@NtfyListenerService)
        }
    }

    /**
     * Reconnects when topic, server or secret key change in the settings, waiting until the user
     * stops typing so we reconnect once instead of on every keystroke.
     */
    private fun observeConnectionSettings() {
        val repository = ReceiverRepository(this)
        serviceScope.launch(Dispatchers.Main) {
            combine(repository.ntfyTopic, repository.ntfyServer, repository.secretKey) { topic, server, key ->
                Triple(topic, server, key)
            }
                .distinctUntilChanged()
                .drop(1) // The current values are already used by startListening()
                .collectLatest {
                    delay(SETTINGS_CHANGE_DEBOUNCE_MS)
                    Log.d("NtfyListener", "Connection settings changed - restarting listener")
                    startListening()
                }
        }
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(POWER_SERVICE) as PowerManager
        val lock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Receiver::NtfyListener").apply {
            setReferenceCounted(false) // Acquiring it again just extends the timeout
        }
        wakeLock = lock
        // The timeout is only a safety net: renew it well before it expires, for as long as the service runs
        serviceScope.launch {
            while (isActive) {
                lock.acquire(WAKE_LOCK_TIMEOUT_MS)
                delay(WAKE_LOCK_RENEW_INTERVAL_MS)
            }
        }
    }

    private fun closeNotificationPanel() {
        try {
            @Suppress("DEPRECATION")
            sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
        } catch (_: SecurityException) {
            // Android 12+ restricts this, but usually allows it if triggered by a notification action
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when (action) {
            ACTION_STOP -> {
                closeNotificationPanel()
                updateNotification(getString(R.string.notification_stopping))
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                closeNotificationPanel()
                Toast.makeText(this, getString(R.string.toast_restarted), Toast.LENGTH_SHORT).show()
                
                // Show "Restarting..." then start listening immediately
                updateNotification(getString(R.string.notification_restarting), isStatus = true)
                startListening()
                return START_STICKY
            }
        }

        startListening()
        return START_STICKY
    }

    private fun startListening() {
        Log.d("NtfyListener", "startListening() called - cancelling previous job if any")
        listeningJob?.cancel()
        listeningJob = serviceScope.launch {
            Log.d("NtfyListener", "Coroutine started: fetching preferences")
            _status.value = ListenerStatus.Connecting
            val repository = ReceiverRepository(this@NtfyListenerService)
            val historyRepo = HistoryRepository(this@NtfyListenerService)
            
            // Monitor preferences
            launch { repository.showRestartButton.collect { prefShowRestartBtn = it } }
            launch { repository.showStopButton.collect { prefShowStopBtn = it } }
            launch { repository.showReopenButton.collect { prefShowReopenBtn = it } }
            launch { repository.onlyEncrypted.collect { prefOnlyEncrypted = it } }
            
            val topic = repository.ntfyTopic.first().trim()
            val server = ReceiverRepository.normalizeServerUrl(repository.ntfyServer.first())
            val secretKey = repository.secretKey.first()
            val persistedLastTime = repository.lastMessageTime.first()
            val persistedLastId = repository.lastMessageId.first()
            receivedLinkIds += repository.receivedLinkIds.first()

            // Initialize lastReceivedUrl from history for the "Reopen" button
            if (lastReceivedUrl == null) {
                historyRepo.historyItems.first().firstOrNull()?.let {
                    lastReceivedUrl = MapsUtils.getGenericMapsUri(it.url)
                    lastReceivedTitle = it.title
                }
            }

            if (topic.isBlank()) {
                _status.value = ListenerStatus.NoTopic
                updateNotification(getString(R.string.notification_topic_not_set), isStatus = true)
                return@launch
            }
            if (!ReceiverRepository.isValidTopic(topic)) {
                _status.value = ListenerStatus.InvalidTopic
                updateNotification(getString(R.string.notification_topic_invalid), isStatus = true)
                return@launch
            }

            if (lastMessageTime == 0L) {
                lastMessageTime = persistedLastTime
            }
            if (lastMessageId.isEmpty()) {
                lastMessageId = persistedLastId
            }

            val backoff = ReconnectBackoff()
            while (isActive) {
                var connectedAt = 0L
                try {
                    // Resume right after the last handled message. A message id is exclusive, while a
                    // timestamp is inclusive and would deliver the last message a second time.
                    // With nothing stored (first run) skip old messages instead of replaying all of them.
                    val sinceParam = when {
                        lastMessageId.isNotEmpty() -> lastMessageId
                        lastMessageTime > 0 -> lastMessageTime.toString()
                        else -> "none"
                    }
                    val url = "${server.trimEnd('/')}/$topic/json?since=$sinceParam"
                    val receiptUrl = "${server.trimEnd('/')}/$topic$DELIVERY_RECEIPT_TOPIC_SUFFIX"
                    val request = Request.Builder()
                        .url(url)
                        .build()

                    Log.d("NtfyListener", "Executing HTTP Request to $url")
                    val call = client.newCall(request)
                    val callGuard = cancelCallWhenCancelled(call)
                    try {
                        call.execute().use { response ->
                            if (!response.isSuccessful) {
                                Log.e("NtfyListener", "HTTP Error: ${response.code}")
                                _status.value = ListenerStatus.ServerError(response.code)
                                updateNotification(getString(R.string.notification_server_error, response.code), isStatus = true)
                                return@use
                            }

                            // Success! Update notification if we just reconnected
                            Log.d("NtfyListener", "Connection successful! Listening for stream...")
                            connectedAt = SystemClock.elapsedRealtime()
                            val isKeyRejected = secretKey.isNotBlank() && rejectedKey == secretKey
                            _status.value = if (isKeyRejected) ListenerStatus.WrongKey else ListenerStatus.Connected
                            updateNotification(getString(R.string.notification_listening, topic, server))

                            val reader = response.body.source().inputStream().bufferedReader()
                            reader.let { br ->
                                while (isActive) {
                                    val line = br.readLine() ?: break
                                    if (!isActive) break
                                    Log.d("NtfyListener", "Received line from stream")
                                    // processLine() updates the notification itself when something changes
                                    processLine(line, secretKey, receiptUrl)
                                }
                                Log.d("NtfyListener", "Stream ended or coroutine inactive")
                            }
                            if (isActive) reportConnectionLost() // The server closed it
                        }
                    } finally {
                        callGuard.cancel()
                    }
                } catch (e: Exception) {
                    Log.e("NtfyListener", "Exception in connection loop", e)
                    if (isActive) reportConnectionLost()
                }
                if (isActive) {
                    val connectedForMs = if (connectedAt > 0) SystemClock.elapsedRealtime() - connectedAt else 0
                    waitBeforeReconnect(backoff.delayAfter(connectedForMs))
                }
            }
        }
    }

    private fun reportConnectionLost() {
        _status.value = ListenerStatus.ConnectionLost
        updateNotification(getString(R.string.notification_conn_lost), isStatus = true)
    }

    private fun processLine(line: String, secretKey: String, receiptUrl: String) {
        try {
            val json = JSONObject(line)
            
            // Store last message time to resume properly after disconnect
            val time = json.optLong("time")
            if (time > 0) {
                lastMessageTime = time
                latestServerTime = maxOf(latestServerTime, time)
                // Persist to storage
                serviceScope.launch {
                    val repository = ReceiverRepository(this@NtfyListenerService)
                    repository.saveLastMessageTime(time)
                }
            }

            if (json.optString("event") == "message") {
                val messageId = json.optString("id")
                if (messageId.isNotEmpty()) {
                    lastMessageId = messageId
                    serviceScope.launch {
                        val repository = ReceiverRepository(this@NtfyListenerService)
                        repository.saveLastMessageId(messageId)
                    }
                }

                val rawMessage = json.optString("message")
                
                val decryptedMessage = if (secretKey.isNotBlank()) {
                    try {
                        CryptoManager.decrypt(rawMessage, secretKey).also {
                            rejectedKey = ""
                            _status.compareAndSet(ListenerStatus.WrongKey, ListenerStatus.Connected)
                        }
                    } catch (_: Exception) {
                        if (CryptoManager.looksEncrypted(rawMessage)) {
                            // Encrypted with a different key: its content is unreadable, don't try to open it
                            Log.w("NtfyListener", "Ignoring message encrypted with a different secret key")
                            rejectedKey = secretKey
                            _status.compareAndSet(ListenerStatus.Connected, ListenerStatus.WrongKey)
                            updateNotification(getString(R.string.notification_message_rejected), isStatus = true)
                            return
                        }
                        // Sent in plain text (encryption turned off in the Sender)
                        if (prefOnlyEncrypted) {
                            Log.w("NtfyListener", "Ignoring plain text message: only encrypted ones are accepted")
                            updateNotification(getString(R.string.notification_plain_rejected), isStatus = true)
                            return
                        }
                        rawMessage
                    }
                } else {
                    rawMessage
                }

                val message = IncomingMessage.parse(decryptedMessage)
                val linkId = message?.id
                // Tell the Sender the message arrived: it sends a link with an id again until it knows. An older
                // Sender only waits a few seconds for this, so skip old messages replayed after a reconnect
                val needsReceipt = messageId.isNotEmpty() &&
                    (linkId != null || IncomingMessage.isRecent(time, latestServerTime, DELIVERY_RECEIPT_MAX_AGE_SECONDS))

                // Nothing in it, or a link received already: the Sender didn't get its receipt, or sent it
                // again while this device was offline, and now both have arrived
                if (message == null || (linkId != null && !receivedLinkIds.add(linkId))) {
                    if (needsReceipt) serviceScope.launch { sendDeliveryReceipt(receiptUrl, messageId, linkId) }
                    return
                }

                val (targetUrl, displayTitle, refinedTitle, isMapsLink, rawMapsUrl, finalUrl) = message
                val sentTime = message.sentTime(time)

                // Add to history, and count it as received for the shortcuts
                serviceScope.launch {
                    val historyRepo = HistoryRepository(this@NtfyListenerService)
                    val statsRepo = DestinationStatsRepository(this@NtfyListenerService)
                    // Before it's in the history, from which the stats are seeded the first time
                    statsRepo.ensureSeeded()
                    val historyTimestamp = if (sentTime > 0) sentTime * 1000 else System.currentTimeMillis()
                    // Not again when the server sends it again
                    val isAdded = historyRepo.addHistoryItem(refinedTitle, targetUrl, historyTimestamp)
                    if (isAdded) statsRepo.recordReceived(targetUrl, refinedTitle, historyTimestamp)
                    // Only now that it's safe in the history: after the receipt the Sender forgets it
                    if (linkId != null) ReceiverRepository(this@NtfyListenerService).addReceivedLinkId(linkId)
                    if (needsReceipt) sendDeliveryReceipt(receiptUrl, messageId, linkId)
                    // Last, since it may take a few seconds
                    if (isAdded) historyRepo.lookUpAddress(targetUrl)
                }

                // Sent before the last link shown, but arrived after it: it only goes to the history
                if (sentTime in 1 until latestSentTime) return
                latestSentTime = sentTime

                // If it's a URL/Location, we process it normally.
                // If it's plain text, we still process it if auto-copy is enabled.
                if (finalUrl.isNotBlank() || decryptedMessage.isNotBlank()) {
                    if (finalUrl.isNotBlank()) {
                        lastReceivedUrl = finalUrl
                        lastReceivedTitle = refinedTitle
                        updateNotification(getString(R.string.notification_title))
                    }

                    // After a reconnect the server replays the missed messages in a quick burst:
                    // only the newest one opens, and only if it is still recent. All of them
                    // are already in the history and the newest one stays in the notification.
                    if (!IncomingMessage.isRecent(sentTime, latestServerTime, MAX_AUTO_OPEN_AGE_SECONDS)) return
                    pendingAutoOpen?.cancel()
                    pendingAutoOpen = serviceScope.launch {
                        delay(BURST_DEBOUNCE_MS)
                        val repository = ReceiverRepository(this@NtfyListenerService)
                        val autoCopyEnabled = repository.copyToClipboard.first()
                        val autoDelay = repository.autoOpenDelay.first()
                        val preferredApp = if (isMapsLink) {
                            repository.autoOpenMapsApp.first()
                        } else {
                            repository.autoOpenGeoApp.first()
                        }
                        val openAction = message.openAction(autoDelay, preferredApp)
                        // With Copy as the default app it's copied right away below: once is enough
                        val isCopiedNow = openAction == OpenAction.NAVIGATOR && preferredApp == ReceiverRepository.APP_COPY
                        if (autoCopyEnabled && !isCopiedNow) {
                            copyReceivedText(targetUrl)
                        }

                        when (openAction) {
                            // THE SPLIT-SCREEN SAVER: If delay is 0, launch directly from Service.
                            // This bypasses ChooserActivity task manipulation and keeps split-screen intact.
                            // NavigatorLauncher, shared with the chooser, uses minimal flags: NEW_TASK is
                            // required from a service, SINGLE_TOP preserves the split-screen activity.
                            // On the main thread for its toasts.
                            OpenAction.NAVIGATOR -> withContext(Dispatchers.Main) {
                                NavigatorLauncher(this@NtfyListenerService, rawMapsUrl, displayTitle, this, fromReceived = true).open(preferredApp)
                            }

                            // For locations with delay, show the chooser and its countdown
                            OpenAction.CHOOSER -> showChooser(rawMapsUrl, displayTitle)

                            OpenAction.DEFAULT_APP -> openUrl(finalUrl)
                        }
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore parse errors
        }
    }

    /**
     * Android 10+ only forbids *reading* the clipboard from the background, not writing to it,
     * so no activity has to be opened for this.
     */
    private suspend fun copyReceivedText(text: String) = withContext(Dispatchers.Main) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("url", text))
        Toast.makeText(this@NtfyListenerService, R.string.text_copied_toast, Toast.LENGTH_SHORT).show()
    }

    /**
     * Shows the navigation chooser drawn over the other apps, which leaves a split screen untouched.
     * Without the "Display over other apps" permission it falls back to ChooserActivity.
     */
    private fun showChooser(url: String, title: String) {
        serviceScope.launch(Dispatchers.Main) {
            ChooserOverlay.open(this@NtfyListenerService, url, title, ChooserOptions(fromReceived = true))
        }
    }

    private fun openUrl(url: String) {
        // If it's a location or Maps link, use our custom chooser
        val isMaps = MapsUtils.isGoogleMapsLink(url)
        val isGeo = url.startsWith("geo:")

        if (isMaps || isGeo) {
            showChooser(url, title = "")
        } else {
            // Direct browser opening for standard links
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            try {
                startActivity(intent)
            } catch (_: Exception) {}
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    /** [isStatus]: [content] reports a problem or state change and is shown as the title. */
    private fun createNotification(content: String, isStatus: Boolean = false): Notification {
        val stopIntent = Intent(this, NtfyListenerService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent, PendingIntent.FLAG_IMMUTABLE
        )
        
        val restartIntent = Intent(this, NtfyListenerService::class.java).apply {
            action = ACTION_RESTART
        }
        val restartPendingIntent = PendingIntent.getService(
            this, 2, restartIntent, PendingIntent.FLAG_IMMUTABLE
        )

        // It opens the app or a shortcut, as set when it's tapped
        val tapIntent = Intent(this, ChooserActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_FROM_NOTIFICATION, true)
        }
        val tapPendingIntent = PendingIntent.getActivity(
            this, 3, tapIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // Title: "Listening", or the status when there is a problem. Content: the last link name
        val notificationTitle = if (isStatus) {
            content
        } else {
            getString(R.string.notification_title)
        }
        
        val lastUrl = lastReceivedUrl
        val notificationContent = if (lastUrl != null) {
            lastReceivedTitle.orEmpty().ifBlank { getString(untitledLabel(lastUrl)) }
        } else if (!isStatus && content.isNotBlank()) {
            content
        } else {
            getString(R.string.notification_active)
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(notificationTitle)
            .setContentText(notificationContent)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(tapPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true) // Status updates must not ring or vibrate every time
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)

        if (prefShowRestartBtn) {
            builder.addAction(android.R.drawable.ic_popup_sync, getString(R.string.btn_restart), restartPendingIntent)
        }
        
        if (prefShowStopBtn) {
            builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.btn_stop), stopPendingIntent)
        }

        lastReceivedUrl?.let { url ->
            if (prefShowReopenBtn) {
                val isMaps = MapsUtils.isGoogleMapsLink(url)
                val isGeo = url.startsWith("geo:")
                
                val reopenIntent = if (isMaps || isGeo) {
                    // An activity, so that the notification shade closes: it shows the chooser overlay
                    Intent(this, ChooserActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra("url", url)
                        putExtra("title", lastReceivedTitle ?: "")
                    }
                } else {
                    Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }

                val reopenPendingIntent = PendingIntent.getActivity(
                    this, 1, reopenIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                builder.addAction(android.R.drawable.ic_menu_revert, getString(R.string.btn_reopen), reopenPendingIntent)
            }
        }

        return builder.build()
    }

    private fun updateNotification(content: String, isStatus: Boolean = false) {
        val notification = createNotification(content, isStatus)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification)
    }

    /**
     * OkHttp's blocking reads ignore coroutine cancellation: without this, a stopped or restarted
     * listener would keep its old connection open (and keep handling messages) until the next line arrives.
     */
    private fun CoroutineScope.cancelCallWhenCancelled(call: Call): Job =
        launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }

    /**
     * Publishes the id of a received message on the receipt topic, where the Sender looks for it, with the
     * link's id as the title: that also tells the Sender that a link sent again is recognized here.
     */
    private fun sendDeliveryReceipt(receiptUrl: String, messageId: String, linkId: String?) {
        try {
            val request = Request.Builder()
                .url(receiptUrl)
                .apply { if (linkId != null) header("Title", linkId) }
                .post(messageId.toRequestBody("text/plain".toMediaType()))
                .build()
            client.newCall(request).execute().close()
        } catch (e: Exception) {
            Log.w("NtfyListener", "Could not send the delivery receipt", e)
        }
    }

    /** Waits [delayMs] before the next connection attempt, or less if a network becomes available. */
    private suspend fun waitBeforeReconnect(delayMs: Long) {
        networkAvailable.tryReceive() // Ignore a signal from before the connection failed
        withTimeoutOrNull(delayMs) { networkAvailable.receive() }
    }

    override fun onDestroy() {
        ChooserOverlay.dismiss()
        try {
            getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(networkCallback)
        } catch (_: IllegalArgumentException) {
            // Not registered
        }
        serviceJob.cancel()
        _status.value = ListenerStatus.Stopped
        wakeLock?.let {
            if (it.isHeld) it.release()
        }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ntfy_listener_channel"
        private const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "STOP_SERVICE"
        const val ACTION_RESTART = "RESTART_SERVICE"

        private const val SETTINGS_CHANGE_DEBOUNCE_MS = 1500L
        private const val WARM_UP_DELAY_MS = 10_000L
        private const val WAKE_LOCK_TIMEOUT_MS = 24 * 60 * 60 * 1000L
        private const val WAKE_LOCK_RENEW_INTERVAL_MS = 12 * 60 * 60 * 1000L
        private const val BURST_DEBOUNCE_MS = 500L
        // Links older than this (e.g. sent while the device was off) go to history but don't open by themselves
        private const val MAX_AUTO_OPEN_AGE_SECONDS = 30 * 60L
        // Must match NtfyDelivery.RECEIPT_TOPIC_SUFFIX in the Sender
        private const val DELIVERY_RECEIPT_TOPIC_SUFFIX = "_ack"
        private const val DELIVERY_RECEIPT_MAX_AGE_SECONDS = 60L

        private val _status = MutableStateFlow<ListenerStatus>(ListenerStatus.Stopped)
        /** Kept here for the settings, which are in the same process: with the process gone, so is the service. */
        val status: StateFlow<ListenerStatus> = _status.asStateFlow()
    }
}
