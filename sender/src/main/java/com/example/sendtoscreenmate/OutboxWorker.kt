package com.example.sendtoscreenmate

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

/**
 * Delivers the links in the outbox in the background, also with the app closed or after a restart of the
 * phone. As long as there are some it runs again, after 1 minute, then 2, 4... up to every 5 hours.
 */
class OutboxWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = try {
        if (MessageSender.deliverPending(applicationContext)) Result.success() else Result.retry()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("OutboxWorker", "Could not deliver the pending links", e)
        Result.retry()
    }

    companion object {
        private const val WORK_NAME = "outbox"
        private const val RETRY_DELAY_MINUTES = 1L

        /** Runs in [delayMinutes], or as soon as the phone is online after that. Replaces the run already planned. */
        fun schedule(context: Context, delayMinutes: Long = 0) {
            val request = OneTimeWorkRequestBuilder<OutboxWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_DELAY_MINUTES, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
        }

        /** Tries the links still waiting right away, without waiting for the next run's turn. */
        suspend fun scheduleIfPending(context: Context) {
            val hasPending = OutboxRepository(context).items.first().any { it.isRetried(System.currentTimeMillis()) }
            // Not while one is being sent: its own check is planned already
            if (hasPending && MessageSender.inFlight.value.isEmpty()) schedule(context)
        }
    }
}
