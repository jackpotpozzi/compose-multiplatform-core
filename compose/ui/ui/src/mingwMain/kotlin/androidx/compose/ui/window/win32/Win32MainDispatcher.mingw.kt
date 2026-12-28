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

@file:OptIn(ExperimentalForeignApi::class, ExperimentalCoroutinesApi::class, InternalCoroutinesApi::class)

package androidx.compose.ui.window.win32

import androidx.compose.ui.platform.makeSynchronizedObject
import androidx.compose.ui.platform.synchronized
import kotlin.coroutines.CoroutineContext
import kotlinx.atomicfu.atomic
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.Runnable
import platform.windows.CreateWindowExW
import platform.windows.DefWindowProcW
import platform.windows.DispatchMessageW
import platform.windows.GetCurrentThreadId
import platform.windows.GetModuleHandleW
import platform.windows.HWND
import platform.windows.HWND_MESSAGE
import platform.windows.INFINITE
import platform.windows.LARGE_INTEGER
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.MSG
import platform.windows.MWMO_INPUTAVAILABLE
import platform.windows.MsgWaitForMultipleObjectsEx
import platform.windows.PM_NOREMOVE
import platform.windows.PM_REMOVE
import platform.windows.PeekMessageW
import platform.windows.PostMessageW
import platform.windows.QS_ALLINPUT
import platform.windows.QueryPerformanceCounter
import platform.windows.QueryPerformanceFrequency
import platform.windows.RegisterClassExW
import platform.windows.SwitchToThread
import platform.windows.TranslateMessage
import platform.windows.UINT
import platform.windows.WM_MOUSEMOVE
import platform.windows.WM_QUIT
import platform.windows.WNDCLASSEXW
import platform.windows.WPARAM

internal const val WM_APP_WAKEUP: UInt = 0x8001u // WM_APP + 1
internal const val WM_APP_TRAY: UInt = 0x8002u   // WM_APP + 2
private const val MAX_TASKS_PER_TURN = 1024
private const val MAX_COALESCED_MOUSE_MOVES = 256
private const val SUB_MS_YIELD_THRESHOLD_NANOS = 1_000_000L

private fun wakeupWndProc(
    hwnd: HWND?,
    msg: UINT,
    wParam: WPARAM,
    lParam: LPARAM,
): LRESULT {
    return DefWindowProcW(hwnd, msg, wParam, lParam)
}

internal object Win32Clock {
    private val qpcFrequency: Long = memScoped {
        val freq = alloc<LARGE_INTEGER>()
        if (QueryPerformanceFrequency(freq.ptr) != 0 && freq.QuadPart > 0L) {
            freq.QuadPart
        } else {
            1_000_000_000L
        }
    }

    fun monotonicTimeNanos(): Long = memScoped {
        val counter = alloc<LARGE_INTEGER>()
        QueryPerformanceCounter(counter.ptr)
        val ticks = counter.QuadPart
        val seconds = ticks / qpcFrequency
        val remainder = ticks % qpcFrequency
        seconds * 1_000_000_000L + (remainder * 1_000_000_000L) / qpcFrequency
    }

    fun monotonicTimeMillis(): Long = monotonicTimeNanos() / 1_000_000L
}

internal class Win32MainDispatcher : MainCoroutineDispatcher(), Delay {
    private data class DelayedTask(
        val runAtMillis: Long,
        val sequence: Long,
        val runnable: Runnable,
        var cancelled: Boolean = false,
    )

    private val lock = makeSynchronizedObject()
    private val immediateQueue = ArrayDeque<Runnable>()
    private val delayedQueue = mutableListOf<DelayedTask>()
    private var nextSequence = 0L

    private val wakeupPosted = atomic(false)
    private var uiThreadId: UInt = 0u
    private var wakeupHwnd: HWND? = null
    private var wakeupClassRegistered = false

    private val immediateDispatcher: MainCoroutineDispatcher =
        object : MainCoroutineDispatcher(), Delay by this@Win32MainDispatcher {
            override val immediate: MainCoroutineDispatcher get() = this

            override fun isDispatchNeeded(context: CoroutineContext): Boolean {
                return uiThreadId == 0u || GetCurrentThreadId() != uiThreadId
            }

            override fun dispatch(context: CoroutineContext, block: Runnable) {
                this@Win32MainDispatcher.dispatch(context, block)
            }

            override fun scheduleResumeAfterDelay(
                timeMillis: Long,
                continuation: CancellableContinuation<Unit>,
            ) {
                val delayMs = timeMillis.coerceAtLeast(0L)
                val task = enqueueDelayed(delayMs, Runnable {
                    with(continuation) {
                        resumeUndispatched(Unit)
                    }
                })
                continuation.invokeOnCancellation {
                    cancelDelayed(task)
                }
            }
        }

    override val immediate: MainCoroutineDispatcher
        get() = immediateDispatcher

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = true

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        synchronized(lock) {
            immediateQueue.addLast(block)
        }
        wakeUp()
    }

    override fun scheduleResumeAfterDelay(
        timeMillis: Long,
        continuation: CancellableContinuation<Unit>,
    ) {
        val delayMs = timeMillis.coerceAtLeast(0L)
        val task = enqueueDelayed(delayMs, Runnable {
            with(continuation) {
                resumeUndispatched(Unit)
            }
        })
        continuation.invokeOnCancellation {
            cancelDelayed(task)
        }
    }

    override fun invokeOnTimeout(
        timeMillis: Long,
        block: Runnable,
        context: CoroutineContext,
    ): DisposableHandle {
        val task = enqueueDelayed(timeMillis.coerceAtLeast(0L), block)
        return DisposableHandle { cancelDelayed(task) }
    }

    private fun enqueueDelayed(delayMillis: Long, runnable: Runnable): DelayedTask {
        val now = Win32Clock.monotonicTimeMillis()
        val runAt = if (delayMillis > Long.MAX_VALUE - now) Long.MAX_VALUE else now + delayMillis
        val task = synchronized(lock) {
            val item = DelayedTask(runAt, nextSequence++, runnable)
            delayedQueue.add(item)
            item
        }
        wakeUp()
        return task
    }

    private fun cancelDelayed(task: DelayedTask) {
        synchronized(lock) {
            task.cancelled = true
            delayedQueue.remove(task)
        }
    }

    private fun ensureWakeupWindow() {
        if (wakeupHwnd != null) return
        val hInstance = GetModuleHandleW(null)
        val className = "ComposeNativeWin32Wakeup"
        memScoped {
            if (!wakeupClassRegistered) {
                val wc = alloc<WNDCLASSEXW>()
                wc.cbSize = kotlinx.cinterop.sizeOf<WNDCLASSEXW>().toUInt()
                wc.lpfnWndProc = staticCFunction(::wakeupWndProc)
                wc.hInstance = hInstance
                wc.lpszClassName = className.wcstr.ptr
                RegisterClassExW(wc.ptr)
                wakeupClassRegistered = true
            }
            wakeupHwnd = CreateWindowExW(
                0u,
                className.wcstr.ptr,
                "".wcstr.ptr,
                0u,
                0, 0, 0, 0,
                HWND_MESSAGE,
                null,
                hInstance,
                null,
            )
        }
    }

    fun wakeUp() {
        val hwnd = wakeupHwnd ?: return
        if (wakeupPosted.compareAndSet(expect = false, update = true)) {
            PostMessageW(hwnd, WM_APP_WAKEUP, 0u, 0L)
        }
    }

    private fun promoteDueDelayedTasksLocked(nowMillis: Long) {
        if (delayedQueue.isEmpty()) return
        var idx = 0
        val ready = mutableListOf<DelayedTask>()
        while (idx < delayedQueue.size) {
            val t = delayedQueue[idx]
            if (t.cancelled) {
                delayedQueue.removeAt(idx)
            } else if (t.runAtMillis <= nowMillis) {
                delayedQueue.removeAt(idx)
                ready.add(t)
            } else {
                idx++
            }
        }
        if (ready.size > 1) {
            ready.sortWith(compareBy<DelayedTask> { it.runAtMillis }.thenBy { it.sequence })
        }
        for (t in ready) {
            immediateQueue.addLast(t.runnable)
        }
    }

    private fun hasDueDelayedTasksLocked(nowMillis: Long): Boolean {
        for (task in delayedQueue) {
            if (!task.cancelled && task.runAtMillis <= nowMillis) return true
        }
        return false
    }

    fun drainTasks(): Int {
        wakeupPosted.value = false
        val now = Win32Clock.monotonicTimeMillis()
        val batch = synchronized(lock) {
            promoteDueDelayedTasksLocked(now)
            val count = immediateQueue.size.coerceAtMost(MAX_TASKS_PER_TURN)
            if (count == 0) {
                emptyList()
            } else {
                val snapshot = ArrayList<Runnable>(count)
                repeat(count) {
                    snapshot.add(immediateQueue.removeFirst())
                }
                snapshot
            }
        }
        var executed = 0
        try {
            while (executed < batch.size) {
                val task = batch[executed++]
                task.run()
            }
        } catch (t: Throwable) {
            if (executed < batch.size) {
                synchronized(lock) {
                    for (j in batch.size - 1 downTo executed) {
                        immediateQueue.addFirst(batch[j])
                    }
                }
            }
            throw t
        } finally {
            val hasMore = synchronized(lock) {
                immediateQueue.isNotEmpty() || hasDueDelayedTasksLocked(Win32Clock.monotonicTimeMillis())
            }
            if (hasMore) {
                wakeUp()
            }
        }
        return executed
    }

    private fun hasReadyTasks(): Boolean {
        val now = Win32Clock.monotonicTimeMillis()
        return synchronized(lock) {
            immediateQueue.isNotEmpty() || hasDueDelayedTasksLocked(now)
        }
    }

    private fun nextTaskWaitTimeoutMillis(): Long {
        val now = Win32Clock.monotonicTimeMillis()
        return synchronized(lock) {
            if (immediateQueue.isNotEmpty()) return@synchronized 0L
            var earliest = Long.MAX_VALUE
            for (task in delayedQueue) {
                if (!task.cancelled && task.runAtMillis < earliest) {
                    earliest = task.runAtMillis
                }
            }
            if (earliest == Long.MAX_VALUE) {
                -1L
            } else {
                (earliest - now).coerceAtLeast(0L)
            }
        }
    }

    fun runLoopUntil(shouldContinue: () -> Boolean) {
        Win32DynamicApis.ensureInitialized()
        uiThreadId = GetCurrentThreadId()
        ensureWakeupWindow()
        val timerPeriodAcquired = Win32DynamicApis.timeBeginPeriod?.invoke(1u) == 0u
        val previousModalTick = Win32WindowRegistry.onModalLoopTick
        Win32WindowRegistry.onModalLoopTick = { drainTasks() }
        var nextFrameDeadlineNanos = 0L
        try {
            val trace = Win32FrameStats.enabled
            memScoped {
                val msg = alloc<MSG>()
                val nextMsg = alloc<MSG>()
                while (shouldContinue()) {
                    // 1. Drain all currently queued Win32 messages (with gated WM_MOUSEMOVE coalescing)
                    val inputStartNs = if (trace) Win32Clock.monotonicTimeNanos() else 0L
                    var msgCount = 0
                    var maxMsgId = 0u
                    var maxMsgNs = 0L
                    var quitReceived = false
                    while (PeekMessageW(msg.ptr, null, 0u, 0u, PM_REMOVE.toUInt()) != 0) {
                        if (msg.message == WM_QUIT.toUInt()) {
                            quitReceived = true
                            break
                        }
                        var dispatchCurrent = true
                        if (msg.message == WM_MOUSEMOVE.toUInt() &&
                            !Win32WindowRegistry.deferMouseMoveCoalescing
                        ) {
                            var coalesced = 0
                            while (coalesced < MAX_COALESCED_MOUSE_MOVES &&
                                PeekMessageW(nextMsg.ptr, null, 0u, 0u, PM_NOREMOVE.toUInt()) != 0 &&
                                nextMsg.message == WM_MOUSEMOVE.toUInt() &&
                                nextMsg.hwnd == msg.hwnd &&
                                nextMsg.wParam == msg.wParam
                            ) {
                                if (PeekMessageW(nextMsg.ptr, null, 0u, 0u, PM_REMOVE.toUInt()) == 0) {
                                    break
                                }
                                if (nextMsg.message == WM_MOUSEMOVE.toUInt() &&
                                    nextMsg.hwnd == msg.hwnd &&
                                    nextMsg.wParam == msg.wParam
                                ) {
                                    msg.lParam = nextMsg.lParam
                                    msg.time = nextMsg.time
                                    msg.pt.x = nextMsg.pt.x
                                    msg.pt.y = nextMsg.pt.y
                                    coalesced++
                                } else {
                                    // Queue head changed between NOREMOVE and REMOVE: preserve exact order.
                                    val m0 = if (trace) Win32Clock.monotonicTimeNanos() else 0L
                                    val dispatchedId = msg.message
                                    TranslateMessage(msg.ptr)
                                    DispatchMessageW(msg.ptr)
                                    if (trace) {
                                        val elapsed = Win32Clock.monotonicTimeNanos() - m0
                                        msgCount++
                                        if (elapsed > maxMsgNs) {
                                            maxMsgNs = elapsed
                                            maxMsgId = dispatchedId
                                        }
                                    }
                                    if (nextMsg.message == WM_QUIT.toUInt()) {
                                        quitReceived = true
                                        dispatchCurrent = false
                                    } else {
                                        msg.hwnd = nextMsg.hwnd
                                        msg.message = nextMsg.message
                                        msg.wParam = nextMsg.wParam
                                        msg.lParam = nextMsg.lParam
                                        msg.time = nextMsg.time
                                        msg.pt.x = nextMsg.pt.x
                                        msg.pt.y = nextMsg.pt.y
                                    }
                                    break
                                }
                            }
                        }
                        if (quitReceived) break
                        if (dispatchCurrent) {
                            val m0 = if (trace) Win32Clock.monotonicTimeNanos() else 0L
                            val dispatchedId = msg.message
                            TranslateMessage(msg.ptr)
                            DispatchMessageW(msg.ptr)
                            if (trace) {
                                val elapsed = Win32Clock.monotonicTimeNanos() - m0
                                msgCount++
                                if (elapsed > maxMsgNs) {
                                    maxMsgNs = elapsed
                                    maxMsgId = dispatchedId
                                }
                            }
                        }
                    }
                    val inputNs = if (trace) Win32Clock.monotonicTimeNanos() - inputStartNs else 0L
                    if (quitReceived) break

                    // 2. Drain coroutines and timers
                    val t2a = if (trace) Win32Clock.monotonicTimeNanos() else 0L
                    val tasks1 = drainTasks()
                    var tasksNs = if (trace) Win32Clock.monotonicTimeNanos() - t2a else 0L
                    var taskCount = tasks1
                    if (!shouldContinue()) break

                    // 3. Render invalidated windows paced by QPC deadline at monitor refresh rate
                    if (Win32WindowRegistry.hasPendingFrames()) {
                        val nowNanos = Win32Clock.monotonicTimeNanos()
                        val intervalNanos = Win32WindowRegistry.activeFrameIntervalNanos()
                        if (nextFrameDeadlineNanos == 0L || nowNanos >= nextFrameDeadlineNanos) {
                            val rendered = Win32WindowRegistry.renderDirtyWindows(nowNanos)
                            if (rendered) {
                                nextFrameDeadlineNanos = if (
                                    nextFrameDeadlineNanos != 0L &&
                                    nowNanos - nextFrameDeadlineNanos < intervalNanos
                                ) {
                                    nextFrameDeadlineNanos + intervalNanos
                                } else {
                                    nowNanos + intervalNanos
                                }
                            }
                        }
                    } else {
                        nextFrameDeadlineNanos = 0L
                    }
                    if (!shouldContinue()) break

                    // 4. Drain any tasks spawned during rendering
                    val t4a = if (trace) Win32Clock.monotonicTimeNanos() else 0L
                    val tasks2 = drainTasks()
                    if (trace) {
                        val t4b = Win32Clock.monotonicTimeNanos()
                        tasksNs += (t4b - t4a)
                        taskCount += tasks2
                        Win32FrameStats.recordLoopTurn(
                            inputNs = inputNs,
                            msgCount = msgCount,
                            maxMsgId = maxMsgId,
                            maxMsgNs = maxMsgNs,
                            tasksNs = tasksNs,
                            taskCount = taskCount,
                            nowNanos = t4b,
                        )
                    }
                    if (!shouldContinue()) break

                    val hasPendingFrames = Win32WindowRegistry.hasPendingFrames()
                    if (hasPendingFrames && nextFrameDeadlineNanos == 0L) {
                        continue
                    }

                    // 5. Block efficiently until next message, wakeup, delayed task, or QPC frame deadline
                    val taskWaitMs = nextTaskWaitTimeoutMillis()
                    if (taskWaitMs == 0L) continue

                    val waitMs: Long = if (hasPendingFrames && nextFrameDeadlineNanos != 0L) {
                        val remainingNanos = nextFrameDeadlineNanos - Win32Clock.monotonicTimeNanos()
                        if (remainingNanos <= 0L) {
                            continue
                        }
                        if (remainingNanos < SUB_MS_YIELD_THRESHOLD_NANOS) {
                            while (shouldContinue() &&
                                Win32Clock.monotonicTimeNanos() < nextFrameDeadlineNanos
                            ) {
                                if (hasReadyTasks()) break
                                if (PeekMessageW(nextMsg.ptr, null, 0u, 0u, PM_NOREMOVE.toUInt()) != 0) {
                                    break
                                }
                                SwitchToThread()
                            }
                            continue
                        }
                        val frameWaitMs = if (remainingNanos >= 2_000_000L) {
                            (remainingNanos - 1_000_000L) / 1_000_000L
                        } else {
                            1L
                        }
                        if (taskWaitMs < 0L) frameWaitMs else minOf(taskWaitMs, frameWaitMs)
                    } else {
                        taskWaitMs
                    }

                    val timeoutMs: UInt = when {
                        waitMs < 0L -> INFINITE
                        waitMs == 0L -> 0u
                        waitMs > Int.MAX_VALUE.toLong() -> Int.MAX_VALUE.toUInt()
                        else -> waitMs.toUInt()
                    }
                    if (timeoutMs > 0u) {
                        MsgWaitForMultipleObjectsEx(
                            0u,
                            null,
                            timeoutMs,
                            QS_ALLINPUT.toUInt(),
                            MWMO_INPUTAVAILABLE.toUInt(),
                        )
                    }
                }
            }
        } finally {
            Win32WindowRegistry.onModalLoopTick = previousModalTick
            if (timerPeriodAcquired) {
                Win32DynamicApis.timeEndPeriod?.invoke(1u)
            }
        }
    }
}
