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
import androidx.compose.ui.window.linux.LinuxWaylandConnection
import androidx.compose.ui.window.linux.LinuxX11Connection
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.MainCoroutineDispatcher
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fwrite
import platform.posix.getenv

internal actual object NativeDesktopPlatform {
    private val dispatcherImpl = LinuxMainDispatcher()
    private var x11Connection: LinuxX11Connection? = null
    private var waylandConnection: LinuxWaylandConnection? = null
    private var backendInitialized = false

    actual val mainDispatcher: MainCoroutineDispatcher
        get() = dispatcherImpl

    actual val defaultDensity: Float
        get() {
            ensureBackendInitialized()
            return x11Connection?.detectedDensity
                ?: getEnv("GDK_SCALE")?.toFloatOrNull()?.takeIf { it > 0.25f }
                ?: getEnv("QT_SCALE_FACTOR")?.toFloatOrNull()?.takeIf { it > 0.25f }
                ?: 1f
        }

    actual val isTraySupported: Boolean
        get() = false

    actual fun getEnv(name: String): String? = getenv(name)?.toKString()

    actual fun getProcessArgs(): List<String> {
        val file = fopen("/proc/self/cmdline", "rb") ?: return emptyList()
        return try {
            val raw = mutableListOf<Byte>()
            memScoped {
                val buf = allocArray<ByteVar>(1024)
                while (true) {
                    val readCount = fread(buf, 1uL, 1024uL, file).toInt()
                    if (readCount <= 0) break
                    for (i in 0 until readCount) {
                        raw.add(buf[i])
                    }
                }
            }
            if (raw.isEmpty()) return emptyList()
            val args = mutableListOf<String>()
            var start = 0
            for (i in raw.indices) {
                if (raw[i] == 0.toByte()) {
                    if (i > start) {
                        val slice = ByteArray(i - start) { idx -> raw[start + idx] }
                        args.add(slice.decodeToString())
                    }
                    start = i + 1
                }
            }
            if (start < raw.size) {
                val slice = ByteArray(raw.size - start) { idx -> raw[start + idx] }
                args.add(slice.decodeToString())
            }
            args
        } finally {
            fclose(file)
        }
    }

    actual fun writeBytesToFile(path: String, bytes: ByteArray): Boolean {
        val file = fopen(path, "wb") ?: return false
        return try {
            if (bytes.isEmpty()) {
                true
            } else {
                bytes.usePinned { pinned ->
                    fwrite(pinned.addressOf(0), 1uL, bytes.size.toULong(), file) == bytes.size.toULong()
                }
            }
        } finally {
            fclose(file)
        }
    }

    actual fun monotonicTimeNanos(): Long = LinuxClock.monotonicTimeNanos()

    actual fun runEventLoop(shouldContinue: () -> Boolean) {
        dispatcherImpl.runLoopUntil(shouldContinue)
    }

    actual fun wakeUpEventLoop() {
        dispatcherImpl.wakeUp()
    }

    private fun ensureBackendInitialized() {
        if (backendInitialized) return
        backendInitialized = true

        val explicitBackend = getEnv("COMPOSE_LINUX_BACKEND")?.lowercase()?.trim()
        val hasWaylandDisplay = !getEnv("WAYLAND_DISPLAY").isNullOrBlank()
        val preferWayland = when (explicitBackend) {
            "wayland" -> true
            "x11" -> false
            else -> hasWaylandDisplay
        }

        if (preferWayland) {
            waylandConnection = LinuxWaylandConnection.tryCreate(dispatcherImpl)
            if (waylandConnection == null && explicitBackend != "wayland") {
                x11Connection = LinuxX11Connection.tryCreate(dispatcherImpl)
            }
        } else {
            x11Connection = LinuxX11Connection.tryCreate(dispatcherImpl)
            if (x11Connection == null && explicitBackend != "x11" && hasWaylandDisplay) {
                waylandConnection = LinuxWaylandConnection.tryCreate(dispatcherImpl)
            }
        }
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
        ensureBackendInitialized()
        waylandConnection?.let { wlConn ->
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
        x11Connection?.let { xConn ->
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
        error(
            "Unable to initialize Linux display backend. " +
                "Ensure WAYLAND_DISPLAY or DISPLAY is set (or set COMPOSE_LINUX_BACKEND=x11|wayland)."
        )
    }

    actual fun createTray(
        tooltip: String?,
        onAction: () -> Unit,
    ): NativeTrayBackend? = null
}
