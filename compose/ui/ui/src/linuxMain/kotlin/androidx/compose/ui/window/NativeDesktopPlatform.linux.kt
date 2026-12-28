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

package androidx.compose.ui.window

import androidx.compose.ui.window.linux.LinuxClock
import androidx.compose.ui.window.linux.LinuxMainDispatcher
import androidx.compose.ui.window.linux.LinuxTrayBackend
import androidx.compose.ui.window.linux.LinuxWaylandConnection
import androidx.compose.ui.window.linux.LinuxX11Connection
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.MainCoroutineDispatcher
import platform.posix.EEXIST
import platform.posix.EINTR
import platform.posix.S_IFDIR
import platform.posix.S_IFMT
import platform.posix.clearerr
import platform.posix.errno
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fflush
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.memcpy
import platform.posix.mkdir
import platform.posix.stat

internal actual object NativeDesktopPlatform {
    private val dispatcherImpl = LinuxMainDispatcher()
    private var x11Connection: LinuxX11Connection? = null
    private var waylandConnection: LinuxWaylandConnection? = null
    private var x11InitAttempted = false
    private var waylandInitAttempted = false

    actual val mainDispatcher: MainCoroutineDispatcher
        get() = dispatcherImpl

    actual val defaultDensity: Float
        get() {
            val activeWayland = preferredWaylandConnectionOrNull()
            if (activeWayland != null) return activeWayland.detectedDensity
            val activeX11 = preferredX11ConnectionOrNull()
            if (activeX11 != null) return activeX11.detectedDensity
            return getEnv("GDK_SCALE")?.toFloatOrNull()?.takeIf { it > 0.25f }
                ?: getEnv("QT_SCALE_FACTOR")?.toFloatOrNull()?.takeIf { it > 0.25f }
                ?: 1f
        }

    actual val isTraySupported: Boolean
        get() = true

    actual val isFrameStatsEnabled: Boolean
        get() = false

    actual fun getEnv(name: String): String? = getenv(name)?.toKString()

    actual fun getProcessArgs(): List<String> {
        val file = fopen("/proc/self/cmdline", "rb") ?: return emptyList()
        return try {
            val chunks = ArrayList<ByteArray>()
            var total = 0L
            memScoped {
                val bufferSize = 1024
                val buf = allocArray<ByteVar>(bufferSize)
                while (true) {
                    val readCount = fread(buf, 1uL, bufferSize.toULong(), file)
                    if (readCount > 0uL) {
                        val count = readCount.toInt()
                        total += count.toLong()
                        if (total > Int.MAX_VALUE.toLong()) return emptyList()
                        val chunk = ByteArray(count)
                        chunk.usePinned { pinned ->
                            memcpy(pinned.addressOf(0), buf, readCount)
                        }
                        chunks.add(chunk)
                    }
                    if (readCount < bufferSize.toULong()) {
                        if (ferror(file) != 0) {
                            if (errno == EINTR) {
                                clearerr(file)
                                continue
                            }
                            return emptyList()
                        }
                        break
                    }
                }
            }
            if (total == 0L) return emptyList()
            val raw = ByteArray(total.toInt())
            var offset = 0
            for (chunk in chunks) {
                chunk.copyInto(raw, offset)
                offset += chunk.size
            }
            val args = mutableListOf<String>()
            var start = 0
            for (i in raw.indices) {
                if (raw[i] == 0.toByte()) {
                    if (i > start) {
                        args.add(raw.copyOfRange(start, i).decodeToString())
                    }
                    start = i + 1
                }
            }
            if (start < raw.size) {
                args.add(raw.copyOfRange(start, raw.size).decodeToString())
            }
            args
        } finally {
            fclose(file)
        }
    }

    actual fun writeBytesToFile(path: String, bytes: ByteArray): Boolean {
        if (!ensureParentDirs(path)) return false
        val file = fopen(path, "wb") ?: return false
        var writeOk = false
        try {
            val wroteAll = if (bytes.isEmpty()) {
                true
            } else {
                bytes.usePinned { pinned ->
                    fwrite(pinned.addressOf(0), 1uL, bytes.size.toULong(), file) == bytes.size.toULong()
                }
            }
            writeOk = wroteAll && fflush(file) == 0
        } finally {
            if (fclose(file) != 0) {
                writeOk = false
            }
        }
        return writeOk
    }

    private fun isDirectory(path: String): Boolean = memScoped {
        val st = alloc<stat>()
        if (stat(path, st.ptr) != 0) return false
        (st.st_mode.toInt() and S_IFMT.toInt()) == S_IFDIR.toInt()
    }

    private fun ensureParentDirs(path: String): Boolean {
        val lastSlash = path.lastIndexOf('/')
        if (lastSlash <= 0) return true
        val cleaned = path.substring(0, lastSlash).trimEnd('/')
        if (cleaned.isEmpty() || isDirectory(cleaned)) return true

        val current = StringBuilder()
        var startIndex = 0
        if (cleaned.startsWith('/')) {
            current.append('/')
            startIndex = 1
        }
        val segments = cleaned.substring(startIndex).split('/').filter { it.isNotEmpty() }
        for (segment in segments) {
            if (current.isNotEmpty() && current[current.length - 1] != '/') {
                current.append('/')
            }
            current.append(segment)
            val candidate = current.toString()
            if (isDirectory(candidate)) continue
            if (mkdir(candidate, 0x1ED.convert()) != 0) {
                if (errno != EEXIST || !isDirectory(candidate)) {
                    return false
                }
            }
        }
        return true
    }

    actual fun monotonicTimeNanos(): Long = LinuxClock.monotonicTimeNanos()

    actual fun recordComposePhases(recomposeNs: Long, layoutNs: Long, drawRecNs: Long) = Unit

    actual fun runEventLoop(shouldContinue: () -> Boolean) {
        dispatcherImpl.runLoopUntil(shouldContinue)
    }

    actual fun wakeUpEventLoop() {
        dispatcherImpl.wakeUp()
    }

    private fun getOrInitWayland(): LinuxWaylandConnection? {
        if (!waylandInitAttempted) {
            waylandInitAttempted = true
            waylandConnection = LinuxWaylandConnection.tryCreate(dispatcherImpl)
        }
        return waylandConnection
    }

    private fun getOrInitX11(): LinuxX11Connection? {
        if (!x11InitAttempted) {
            x11InitAttempted = true
            x11Connection = LinuxX11Connection.tryCreate(dispatcherImpl)
        }
        return x11Connection
    }

    private fun shouldPreferWayland(): Pair<String?, Boolean> {
        val explicitBackend = getEnv("COMPOSE_LINUX_BACKEND")?.lowercase()?.trim()
        val hasWaylandDisplay = !getEnv("WAYLAND_DISPLAY").isNullOrBlank()
        val preferWayland = when (explicitBackend) {
            "wayland" -> true
            "x11" -> false
            else -> hasWaylandDisplay
        }
        return explicitBackend to preferWayland
    }

    private fun preferredWaylandConnectionOrNull(): LinuxWaylandConnection? {
        val (explicit, preferWayland) = shouldPreferWayland()
        if (!preferWayland) return null
        val wl = getOrInitWayland()
        if (wl != null) return wl
        return if (explicit == "wayland") null else null
    }

    private fun preferredX11ConnectionOrNull(): LinuxX11Connection? {
        val (explicit, preferWayland) = shouldPreferWayland()
        if (preferWayland && explicit == "wayland") return null
        return getOrInitX11()
    }

    actual fun createWindow(
        title: String,
        widthPx: Int,
        heightPx: Int,
        xPx: Int?,
        yPx: Int?,
        undecorated: Boolean,
        transparent: Boolean,
        resizable: Boolean,
        alwaysOnTop: Boolean,
        focusable: Boolean,
        isDialog: Boolean,
        callbacks: NativeWindowCallbacks,
    ): NativeWindowBackend {
        val (explicitBackend, preferWayland) = shouldPreferWayland()

        if (preferWayland) {
            getOrInitWayland()?.let { wlConn ->
                return wlConn.createWindow(
                    title = title,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    undecorated = undecorated,
                    transparent = transparent,
                    resizable = resizable,
                    callbacks = callbacks,
                )
            }
            if (explicitBackend != "wayland") {
                getOrInitX11()?.let { xConn ->
                    return xConn.createWindow(
                        title = title,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        xPx = xPx,
                        yPx = yPx,
                        undecorated = undecorated,
                        transparent = transparent,
                        resizable = resizable,
                        alwaysOnTop = alwaysOnTop,
                        focusable = focusable,
                        callbacks = callbacks,
                    )
                }
            }
        } else {
            getOrInitX11()?.let { xConn ->
                return xConn.createWindow(
                    title = title,
                    widthPx = widthPx,
                    heightPx = heightPx,
                    xPx = xPx,
                    yPx = yPx,
                    undecorated = undecorated,
                    transparent = transparent,
                    resizable = resizable,
                    alwaysOnTop = alwaysOnTop,
                    focusable = focusable,
                    callbacks = callbacks,
                )
            }
            if (explicitBackend != "x11" && !getEnv("WAYLAND_DISPLAY").isNullOrBlank()) {
                getOrInitWayland()?.let { wlConn ->
                    return wlConn.createWindow(
                        title = title,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        undecorated = undecorated,
                        transparent = transparent,
                        resizable = resizable,
                        callbacks = callbacks,
                    )
                }
            }
        }

        error(
            "Unable to initialize Linux display backend. " +
                "Ensure WAYLAND_DISPLAY or DISPLAY is set (or set COMPOSE_LINUX_BACKEND=x11|wayland)."
        )
    }

    actual fun createTray(
        tooltip: String?,
        onAction: () -> Unit,
    ): NativeTrayBackend? = LinuxTrayBackend(
        initialTooltip = tooltip,
        onAction = onAction,
        dispatcher = dispatcherImpl,
    )
}
