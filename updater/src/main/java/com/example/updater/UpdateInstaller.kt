package com.example.updater

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import java.io.File

/** What Android says about an update handed to [UpdateInstaller]. */
internal sealed interface InstallStatus {
    /** The user has to confirm: [question] opens Android's dialog. */
    data class ToConfirm(val question: Intent) : InstallStatus
    /** Rarely seen: Android stops the app to update it. */
    data object Installed : InstallStatus
    /** The user said no. */
    data object Cancelled : InstallStatus
    data object Refused : InstallStatus
}

/**
 * Installs an update together with its baseline profile (.dm), so that Android compiles the app right
 * away. With the APK alone it may take days, or never happen, and until then the app opens more slowly.
 */
internal object UpdateInstaller {
    private const val ACTION_STATUS = "com.example.updater.INSTALL_STATUS"
    private const val TAG = "UpdateInstaller"

    /** Fails with an exception if Android doesn't take the files. */
    fun install(context: Context, apk: File, profile: File): Flow<InstallStatus> = callbackFlow {
        abandonSessions(context) // Left over from updates that were never confirmed
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length() + profile.length())
        val sessionId = installer.createSession(params)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1) != sessionId) return
                val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                Log.i(TAG, "Status $status: ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                trySend(installStatus(status, question))
                if (status != PackageInstaller.STATUS_PENDING_USER_ACTION) close()
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(ACTION_STATUS), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        try {
            installer.openSession(sessionId).use { session ->
                // Android pairs the profile with the APK by its name
                session.write("base.apk", apk)
                session.write("base.dm", profile)
                session.commit(statusSender(context, sessionId))
            }
        } catch (e: Exception) {
            context.unregisterReceiver(receiver)
            installer.abandonSession(sessionId)
            throw e
        }
        awaitClose { context.unregisterReceiver(receiver) }
    }.flowOn(Dispatchers.IO)

    /** Gives up the updates still waiting for the user's confirmation. */
    fun abandonSessions(context: Context) {
        val installer = context.packageManager.packageInstaller
        for (session in installer.mySessions) {
            try {
                installer.abandonSession(session.sessionId)
            } catch (e: SecurityException) {
                Log.w(TAG, "Session ${session.sessionId} is already gone", e)
            }
        }
    }

    fun installStatus(status: Int, question: Intent?): InstallStatus = when (status) {
        PackageInstaller.STATUS_PENDING_USER_ACTION ->
            if (question != null) InstallStatus.ToConfirm(question) else InstallStatus.Refused
        PackageInstaller.STATUS_SUCCESS -> InstallStatus.Installed
        PackageInstaller.STATUS_FAILURE_ABORTED -> InstallStatus.Cancelled
        else -> InstallStatus.Refused
    }

    private fun PackageInstaller.Session.write(name: String, file: File) {
        openWrite(name, 0, file.length()).use { out ->
            file.inputStream().use { it.copyTo(out) }
            fsync(out)
        }
    }

    private fun statusSender(context: Context, sessionId: Int) = PendingIntent.getBroadcast(
        context,
        sessionId,
        Intent(ACTION_STATUS).setPackage(context.packageName),
        // Android adds the status to the intent
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    ).intentSender
}
