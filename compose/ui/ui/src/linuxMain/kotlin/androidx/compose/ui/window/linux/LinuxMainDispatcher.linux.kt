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

@file:OptIn(ExperimentalForeignApi::class, InternalCoroutinesApi::class)

package androidx.compose.ui.window.linux

import androidx.compose.ui.platform.makeSynchronizedObject
import androidx.compose.ui.platform.synchronized
import kotlin.coroutines.CoroutineContext
import kotlinx.atomicfu.atomic
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.MainCoroutineDispatcher
import kotlinx.coroutines.Runnable
import platform.linux.EFD_CLOEXEC
import platform.linux.EFD_NONBLOCK
import platform.linux.EPOLLIN
import platform.linux.EPOLL_CLOEXEC
import platform.linux.EPOLL_CTL_ADD
import platform.linux.EPOLL_CTL_DEL
import platform.linux.TFD_CLOEXEC
import platform.linux.TFD_NONBLOCK
import platform.linux.epoll_create1
import platform.linux.epoll_ctl
import platform.linux.epoll_event
import platform.linux.epoll_wait
import platform.linux.eventfd
import platform.linux.timerfd_create
import platform.linux.timerfd_settime
import platform.posix.CLOCK_MONOTONIC
import platform.posix.clock_gettime
import platform.posix.close
import platform.posix.itimerspec
import platform.posix.pthread_self
import platform.posix.read
import platform.posix.timespec
import platform.posix.write

internal interface LinuxDisplayEventSource {
    val displayFd: Int
    fun flushBeforePoll()
    fun processPendingEvents()
    fun hasPendingFrames(): Boolean
    fun renderDirtyWindows(frameTimeNanos: Long)
}

private const val MAX_TASKS_PER_TURN = 1024

internal object LinuxClock {
    fun monotonicTimeNanos(): Long = memScoped {
        val ts = alloc<timespec>()
        clock_gettime(CLOCK_MONOTONIC, ts.ptr)
        ts.tv_sec.toLong() * 1_000_000_000L + ts.tv_nsec.toLong()
    }

    fun monotonicTimeMillis(): Long = monotonicTimeNanos() / 1_000_000L
}

internal class LinuxMainDispatcher : MainCoroutineDispatcher(), Delay {
    private data class DelayedTask(
        val runAtMillis: Long,
        val sequence: Long,
        val runnable: Runnable,
        var cancelled: Boolean = false,
    )

    private val lock = makeSynchronizedObject()
    private val immediateQueue = ArrayDeque<Runnable>()
    private val delayedQueue = mutableListOf<DelayedTask>()
    private val displaySources = mutableListOf<LinuxDisplayEventSource>()
    private var nextSequence = 0L

    private val wakeupPosted = atomic(false)
    private var uiThreadHandle: ULong = 0uL

    private var epollFd: Int = -1
    private var eventFd: Int = -1
    private var timerFd: Int = -1

    private val immediateDispatcher: MainCoroutineDispatcher = object : MainCoroutineDispatcher() {
        override val immediate: MainCoroutineDispatcher get() = this

        override fun isDispatchNeeded(context: CoroutineContext): Boolean {
            return uiThreadHandle == 0uL || pthread_self().toULong() != uiThreadHandle
        }

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            this@LinuxMainDispatcher.dispatch(context, block)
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

    fun registerDisplaySource(source: LinuxDisplayEventSource) {
        ensureEpollInitialized()
        synchronized(lock) {
            if (source !in displaySources) {
                displaySources.add(source)
                addFdToEpoll(source.displayFd)
            }
        }
    }

    fun unregisterDisplaySource(source: LinuxDisplayEventSource) {
        synchronized(lock) {
            if (displaySources.remove(source)) {
                removeFdFromEpoll(source.displayFd)
            }
        }
    }

    private fun enqueueDelayed(delayMillis: Long, runnable: Runnable): DelayedTask {
        val now = LinuxClock.monotonicTimeMillis()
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

    private fun ensureEpollInitialized() {
        if (epollFd >= 0) return
        epollFd = epoll_create1(EPOLL_CLOEXEC)
        eventFd = eventfd(0.convert(), EFD_NONBLOCK or EFD_CLOEXEC)
        timerFd = timerfd_create(CLOCK_MONOTONIC, TFD_NONBLOCK or TFD_CLOEXEC)
        if (epollFd >= 0) {
            if (eventFd >= 0) addFdToEpoll(eventFd)
            if (timerFd >= 0) addFdToEpoll(timerFd)
            synchronized(lock) {
                for (src in displaySources) {
                    addFdToEpoll(src.displayFd)
                }
            }
        }
    }

    private fun addFdToEpoll(fd: Int) {
        if (epollFd < 0 || fd < 0) return
        memScoped {
            val ev = alloc<epoll_event>()
            ev.events = EPOLLIN.toUInt()
            ev.data.fd = fd
            epoll_ctl(epollFd, EPOLL_CTL_ADD, fd, ev.ptr)
        }
    }

    private fun removeFdFromEpoll(fd: Int) {
        if (epollFd < 0 || fd < 0) return
        epoll_ctl(epollFd, EPOLL_CTL_DEL, fd, null)
    }

    fun wakeUp() {
        val fd = eventFd
        if (fd < 0) return
        if (wakeupPosted.compareAndSet(expect = false, update = true)) {
            memScoped {
                val one = alloc<ULongVar>()
                one.value = 1uL
                write(fd, one.ptr, 8uL)
            }
        }
    }

    private fun drainEventFd() {
        val fd = eventFd
        if (fd >= 0) {
            memScoped {
                val buf = alloc<ULongVar>()
                read(fd, buf.ptr, 8uL)
            }
        }
        wakeupPosted.value = false
    }

    private fun drainTimerFd() {
        val fd = timerFd
        if (fd < 0) return
        memScoped {
            val buf = alloc<ULongVar>()
            read(fd, buf.ptr, 8uL)
        }
    }

    private fun armTimerFd(delayMillis: Long) {
        val fd = timerFd
        if (fd < 0) return
        memScoped {
            val spec = alloc<itimerspec>()
            if (delayMillis >= 0L) {
                val safeMs = delayMillis.coerceAtLeast(1L)
                spec.it_value.tv_sec = safeMs / 1000L
                spec.it_value.tv_nsec = (safeMs % 1000L) * 1_000_000L
            }
            timerfd_settime(fd, 0, spec.ptr, null)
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

    internal fun drainTasks(): Int {
        val now = LinuxClock.monotonicTimeMillis()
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
                immediateQueue.isNotEmpty() || hasDueDelayedTasksLocked(LinuxClock.monotonicTimeMillis())
            }
            if (hasMore) {
                wakeUp()
            }
        }
        return executed
    }

    private fun computeNextDelayMillis(sources: List<LinuxDisplayEventSource>): Long {
        if (sources.any { it.hasPendingFrames() }) return 0L
        val now = LinuxClock.monotonicTimeMillis()
        return synchronized(lock) {
            if (immediateQueue.isNotEmpty()) return@synchronized 0L
            var earliest = Long.MAX_VALUE
            for (t in delayedQueue) {
                if (!t.cancelled && t.runAtMillis < earliest) {
                    earliest = t.runAtMillis
                }
            }
            if (earliest == Long.MAX_VALUE) -1L else (earliest - now).coerceAtLeast(0L)
        }
    }

    fun runLoopUntil(shouldContinue: () -> Boolean) {
        uiThreadHandle = pthread_self().toULong()
        ensureEpollInitialized()

        memScoped {
            val events = allocArray<epoll_event>(16)
            while (shouldContinue()) {
                val sources = synchronized(lock) { displaySources.toList() }

                // 1. Process pending display events
                for (src in sources) {
                    src.processPendingEvents()
                }
                if (!shouldContinue()) break

                // 2. Drain coroutines and due timers
                drainTasks()
                if (!shouldContinue()) break

                // 3. Render invalidated windows
                val nowNanos = LinuxClock.monotonicTimeNanos()
                for (src in sources) {
                    src.renderDirtyWindows(nowNanos)
                }
                if (!shouldContinue()) break

                // 4. Drain tasks triggered during render
                drainTasks()
                if (!shouldContinue()) break

                // 5. Flush display protocol queues before sleeping
                val updatedSources = synchronized(lock) { displaySources.toList() }
                for (src in updatedSources) {
                    src.flushBeforePoll()
                }

                val delayMs = computeNextDelayMillis(updatedSources)
                if (delayMs == 0L) continue

                if (delayMs > 0L) {
                    armTimerFd(delayMs)
                } else {
                    armTimerFd(-1L)
                }

                if (epollFd >= 0) {
                    val timeout = if (delayMs < 0L) -1 else delayMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    val count = epoll_wait(epollFd, events, 16, timeout)
                    for (i in 0 until count) {
                        val fd = events[i].data.fd
                        when (fd) {
                            eventFd -> drainEventFd()
                            timerFd -> drainTimerFd()
                        }
                    }
                }
            }
        }
    }

    fun closeFds() {
        if (timerFd >= 0) {
            close(timerFd)
            timerFd = -1
        }
        if (eventFd >= 0) {
            close(eventFd)
            eventFd = -1
        }
        if (epollFd >= 0) {
            close(epollFd)
            epollFd = -1
        }
    }
}
