/*
 * Copyright (C) 2026 Morphe.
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
 * Changes for SendTo ScreenMate: only the part of org.microg.gms.ui.updater.DownloadProgressDialog
 * that measures the download. The dialog itself is in UpdatePrompt (Compose).
 */

package com.example.updater

import android.os.SystemClock

/** [total] is 0 when unknown, [bytesPerSecond] until there is a rate to show. */
internal data class DownloadProgress(val downloaded: Long = 0, val total: Long = 0, val bytesPerSecond: Long = 0)

/**
 * Turns the download thread's callbacks into at most a few [onUpdate] per second, and samples the
 * transfer rate (smoothed, so that the speed doesn't jump around).
 *
 * @param expectedSize size reported by the release, used when the server sends no Content-Length.
 */
internal class DownloadProgressMeter(
    private val expectedSize: Long,
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val onUpdate: (DownloadProgress) -> Unit,
) {
    private var lastUiUpdate = 0L
    private var sampleTime = 0L
    private var sampleBytes = 0L
    private var smoothedRate = -1.0

    /** Download thread callback. [reportedTotal] is the Content-Length, or -1 if unknown. */
    fun onProgress(downloaded: Long, reportedTotal: Long) {
        val now = now()
        if (sampleTime == 0L) {
            sampleTime = now
            sampleBytes = downloaded
        } else if (now - sampleTime >= RATE_SAMPLE_MS) {
            val instant = (downloaded - sampleBytes) * 1000.0 / (now - sampleTime)
            smoothedRate = if (smoothedRate < 0) instant else smoothedRate * 0.7 + instant * 0.3
            sampleTime = now
            sampleBytes = downloaded
        }
        val total = if (reportedTotal > 0) reportedTotal else expectedSize
        val finished = total in 1..downloaded
        if (!finished && now - lastUiUpdate < UI_UPDATE_MS) return
        lastUiUpdate = now
        onUpdate(DownloadProgress(downloaded, total, smoothedRate.toLong().coerceAtLeast(0)))
    }

    private companion object {
        const val RATE_SAMPLE_MS = 500L
        const val UI_UPDATE_MS = 200L
    }
}
