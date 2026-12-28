/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(ExperimentalForeignApi::class)

package androidx.compose.ui.window.win32

import androidx.compose.ui.window.NativeDesktopPlatform
import kotlinx.cinterop.ExperimentalForeignApi
import platform.posix.fflush

internal object Win32FrameStats {
    private const val SPIKE_THRESHOLD_NANOS = 12_000_000L
    private const val SUMMARY_INTERVAL_NANOS = 1_000_000_000L

    val enabled: Boolean by lazy {
        val raw = NativeDesktopPlatform.getEnv("COMPOSE_FRAME_STATS")?.trim()?.lowercase()
        raw == "1" || raw == "true" || raw == "yes"
    }

    var phaseAcquireNs: Long = 0L
    var phaseRecomposeNs: Long = 0L
    var phaseLayoutNs: Long = 0L
    var phaseDrawRecNs: Long = 0L
    var phaseDrawNs: Long = 0L
    var phaseFlushNs: Long = 0L
    var phasePresentNs: Long = 0L

    private val totalSamples = mutableListOf<Long>()
    private val recomposeSamples = mutableListOf<Long>()
    private val layoutSamples = mutableListOf<Long>()
    private val drawRecSamples = mutableListOf<Long>()
    private val flushSamples = mutableListOf<Long>()
    private val presentSamples = mutableListOf<Long>()

    private var windowStartAtNanos: Long = 0L
    private var lastFrameAtNanos: Long = 0L
    private var lastSummaryApi: String = "UNKNOWN"
    private var windowAcquireMaxNs: Long = 0L
    private var windowInputMaxNs: Long = 0L
    private var windowTasksMaxNs: Long = 0L

    fun resetPhases() {
        phaseAcquireNs = 0L
        phaseRecomposeNs = 0L
        phaseLayoutNs = 0L
        phaseDrawRecNs = 0L
        phaseDrawNs = 0L
        phaseFlushNs = 0L
        phasePresentNs = 0L
    }

    fun recordComposePhases(recomposeNs: Long, layoutNs: Long, drawRecNs: Long) {
        if (!enabled) return
        phaseRecomposeNs += recomposeNs.coerceAtLeast(0L)
        phaseLayoutNs += layoutNs.coerceAtLeast(0L)
        phaseDrawRecNs += drawRecNs.coerceAtLeast(0L)
    }

    fun recordFrame(
        api: String,
        reason: String,
        width: Int,
        height: Int,
        totalNs: Long,
        nowNanos: Long,
    ) {
        if (!enabled) return
        val gapNs = if (lastFrameAtNanos > 0L) (nowNanos - lastFrameAtNanos).coerceAtLeast(0L) else 0L
        lastFrameAtNanos = nowNanos
        if (windowStartAtNanos == 0L) {
            windowStartAtNanos = nowNanos
        }
        lastSummaryApi = api

        val acquireNs = phaseAcquireNs
        val recomposeNs = phaseRecomposeNs
        val layoutNs = phaseLayoutNs
        val drawRecNs = phaseDrawRecNs
        val flushNs = phaseFlushNs
        val presentNs = phasePresentNs

        totalSamples.add(totalNs)
        recomposeSamples.add(recomposeNs)
        layoutSamples.add(layoutNs)
        drawRecSamples.add(drawRecNs)
        flushSamples.add(flushNs)
        presentSamples.add(presentNs)
        if (acquireNs > windowAcquireMaxNs) windowAcquireMaxNs = acquireNs

        if (totalNs >= SPIKE_THRESHOLD_NANOS) {
            println(
                formatFrameSpike(
                    api = api,
                    reason = reason,
                    width = width,
                    height = height,
                    totalNs = totalNs,
                    acquireNs = acquireNs,
                    recomposeNs = recomposeNs,
                    layoutNs = layoutNs,
                    drawRecNs = drawRecNs,
                    flushNs = flushNs,
                    presentNs = presentNs,
                    gapNs = gapNs,
                )
            )
            fflush(null)
        }

        maybeEmitSummary(nowNanos)
    }

    fun recordLoopTurn(
        inputNs: Long,
        msgCount: Int,
        maxMsgId: UInt,
        maxMsgNs: Long,
        tasksNs: Long,
        taskCount: Int,
        nowNanos: Long,
    ) {
        if (!enabled) return
        if (windowStartAtNanos == 0L) {
            windowStartAtNanos = nowNanos
        }
        if (inputNs > windowInputMaxNs) windowInputMaxNs = inputNs
        if (tasksNs > windowTasksMaxNs) windowTasksMaxNs = tasksNs

        if (inputNs >= SPIKE_THRESHOLD_NANOS || tasksNs >= SPIKE_THRESHOLD_NANOS) {
            println(
                "[LOOP_SPIKE] input=${fmtMs(inputNs)}ms(n=$msgCount,maxMsg=0x${maxMsgId.toString(16)}:${fmtMs(maxMsgNs)}ms) " +
                    "tasks=${fmtMs(tasksNs)}ms(n=$taskCount)"
            )
            fflush(null)
        }

        maybeEmitSummary(nowNanos)
    }

    private fun maybeEmitSummary(nowNanos: Long) {
        if (totalSamples.isEmpty() || nowNanos - windowStartAtNanos < SUMMARY_INTERVAL_NANOS) {
            return
        }

        println(
            formatFrameSummary(
                api = lastSummaryApi,
                totals = totalSamples,
                recomposes = recomposeSamples,
                layouts = layoutSamples,
                drawRecs = drawRecSamples,
                flushes = flushSamples,
                presents = presentSamples,
                acquireMaxNs = windowAcquireMaxNs,
                inputMaxNs = windowInputMaxNs,
                tasksMaxNs = windowTasksMaxNs,
            )
        )
        fflush(null)

        totalSamples.clear()
        recomposeSamples.clear()
        layoutSamples.clear()
        drawRecSamples.clear()
        flushSamples.clear()
        presentSamples.clear()
        windowAcquireMaxNs = 0L
        windowInputMaxNs = 0L
        windowTasksMaxNs = 0L
        windowStartAtNanos = nowNanos
    }

    internal fun formatFrameSpike(
        api: String,
        reason: String,
        width: Int,
        height: Int,
        totalNs: Long,
        acquireNs: Long,
        recomposeNs: Long,
        layoutNs: Long,
        drawRecNs: Long,
        flushNs: Long,
        presentNs: Long,
        gapNs: Long,
    ): String =
        "[FRAME_SPIKE] api=$api reason=$reason size=${width}x$height " +
            "total=${fmtMs(totalNs)}ms acquire=${fmtMs(acquireNs)}ms " +
            "recompose=${fmtMs(recomposeNs)}ms layout=${fmtMs(layoutNs)}ms " +
            "drawRec=${fmtMs(drawRecNs)}ms flush=${fmtMs(flushNs)}ms " +
            "present=${fmtMs(presentNs)}ms gap=${fmtMs(gapNs)}ms"

    internal fun formatFrameSummary(
        api: String,
        totals: List<Long>,
        recomposes: List<Long>,
        layouts: List<Long>,
        drawRecs: List<Long>,
        flushes: List<Long>,
        presents: List<Long>,
        acquireMaxNs: Long,
        inputMaxNs: Long,
        tasksMaxNs: Long,
    ): String {
        val totalsSorted = totals.sorted()
        return "[FRAME_SUMMARY] api=$api frames=${totalsSorted.size} " +
            "p50=${fmtMs(percentile(totalsSorted, 50))}ms " +
            "p95=${fmtMs(percentile(totalsSorted, 95))}ms " +
            "max=${fmtMs(totalsSorted.lastOrNull() ?: 0L)}ms | " +
            "${formatPhaseSummary("recompose", recomposes)} " +
            "${formatPhaseSummary("layout", layouts)} " +
            "${formatPhaseSummary("drawRec", drawRecs)} " +
            "${formatPhaseSummary("flush", flushes)} " +
            "${formatPhaseSummary("present", presents)} " +
            "acquireMax=${fmtMs(acquireMaxNs)}ms " +
            "inputMax=${fmtMs(inputMaxNs)}ms " +
            "tasksMax=${fmtMs(tasksMaxNs)}ms"
    }

    private fun formatPhaseSummary(name: String, samples: List<Long>): String {
        val sorted = samples.sorted()
        val p95 = percentile(sorted, 95)
        val max = sorted.lastOrNull() ?: 0L
        return "$name(p95=${fmtMs(p95)}ms,max=${fmtMs(max)}ms)"
    }

    private fun percentile(sorted: List<Long>, p: Int): Long {
        if (sorted.isEmpty()) return 0L
        val idx = ((sorted.size - 1) * p) / 100
        return sorted[idx.coerceIn(0, sorted.lastIndex)]
    }

    private fun fmtMs(nanos: Long): String {
        val safe = nanos.coerceAtLeast(0L)
        val hundredths = (safe + 5_000L) / 10_000L
        val whole = hundredths / 100L
        val frac = (hundredths % 100L).toString().padStart(2, '0')
        return "$whole.$frac"
    }
}
