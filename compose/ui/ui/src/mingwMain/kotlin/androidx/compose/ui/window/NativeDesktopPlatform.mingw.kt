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

import androidx.compose.ui.window.win32.Win32Clock
import androidx.compose.ui.window.win32.Win32DynamicApis
import androidx.compose.ui.window.win32.Win32FrameStats
import androidx.compose.ui.window.win32.Win32MainDispatcher
import androidx.compose.ui.window.win32.Win32Tray
import androidx.compose.ui.window.win32.Win32Window
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import kotlinx.coroutines.MainCoroutineDispatcher
import platform.posix._wfopen
import platform.posix.fclose
import platform.posix.fflush
import platform.posix.fwrite
import platform.windows.CommandLineToArgvW
import platform.windows.CreateDirectoryW
import platform.windows.ERROR_ALREADY_EXISTS
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.GetCommandLineW
import platform.windows.GetEnvironmentVariableW
import platform.windows.GetFileAttributesW
import platform.windows.GetLastError
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.LocalFree
import platform.windows.WCHARVar

internal actual object NativeDesktopPlatform {
    private val dispatcherImpl = Win32MainDispatcher()

    actual val mainDispatcher: MainCoroutineDispatcher
        get() = dispatcherImpl

    actual val defaultDensity: Float
        get() = Win32DynamicApis.systemDefaultDensity()

    actual val isTraySupported: Boolean
        get() = true

    actual val isFrameStatsEnabled: Boolean
        get() = Win32FrameStats.enabled

    actual fun getEnv(name: String): String? = memScoped {
        val nameW = name.wcstr.ptr
        var cap = GetEnvironmentVariableW(nameW, null, 0u)
        if (cap == 0u) return null
        repeat(8) {
            if (cap > (Int.MAX_VALUE / 2).toUInt()) return null
            val buf = allocArray<WCHARVar>(cap.toInt())
            val written = GetEnvironmentVariableW(nameW, buf, cap)
            if (written == 0u) return null
            if (written < cap) return buf.toKStringFromUtf16()
            cap = written
        }
        null
    }

    actual fun getProcessArgs(): List<String> = memScoped {
        val cmdLine = GetCommandLineW() ?: return emptyList()
        val argc = alloc<IntVar>()
        val argv = CommandLineToArgvW(cmdLine, argc.ptr) ?: return emptyList()
        try {
            val result = mutableListOf<String>()
            for (i in 0 until argc.value) {
                argv[i]?.toKStringFromUtf16()?.let { result.add(it) }
            }
            result
        } finally {
            LocalFree(argv)
        }
    }

    actual fun writeBytesToFile(path: String, bytes: ByteArray): Boolean {
        if (!ensureParentDirs(path)) return false
        val file = memScoped {
            _wfopen(path.wcstr.ptr, "wb".wcstr.ptr)
        } ?: return false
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
        val attrs = GetFileAttributesW(path.replace('/', '\\').wcstr.ptr)
        attrs != INVALID_FILE_ATTRIBUTES && (attrs and FILE_ATTRIBUTE_DIRECTORY.toUInt()) != 0u
    }

    private fun ensureParentDirs(path: String): Boolean {
        val normalized = path.replace('\\', '/')
        val lastSlash = normalized.lastIndexOf('/')
        if (lastSlash <= 0) return true
        val cleaned = normalized.substring(0, lastSlash).trimEnd('/')
        if (cleaned.isEmpty() || (cleaned.length == 2 && cleaned[1] == ':')) return true
        if (cleaned.length == 6 && cleaned.startsWith("//?/") && cleaned[5] == ':') return true
        if (isDirectory(cleaned)) return true

        var startIndex = 0
        val prefix = StringBuilder()
        if (cleaned.startsWith("//?/UNC/", ignoreCase = true)) {
            val serverEnd = cleaned.indexOf('/', 8)
            if (serverEnd < 0) return true
            val shareEnd = cleaned.indexOf('/', serverEnd + 1)
            if (shareEnd < 0) return true
            prefix.append(cleaned, 0, shareEnd)
            startIndex = shareEnd
        } else if (cleaned.startsWith("//?/") && cleaned.length >= 6 && cleaned[5] == ':') {
            prefix.append(cleaned, 0, 6)
            startIndex = 6
            if (startIndex < cleaned.length && cleaned[startIndex] == '/') {
                prefix.append('/')
                startIndex++
            }
        } else if (cleaned.length >= 2 && cleaned[1] == ':') {
            prefix.append(cleaned, 0, 2)
            startIndex = 2
            if (startIndex < cleaned.length && cleaned[startIndex] == '/') {
                prefix.append('/')
                startIndex++
            }
        } else if (cleaned.startsWith("//")) {
            val serverEnd = cleaned.indexOf('/', 2)
            if (serverEnd < 0) return true
            val shareEnd = cleaned.indexOf('/', serverEnd + 1)
            if (shareEnd < 0) return true
            prefix.append(cleaned, 0, shareEnd)
            startIndex = shareEnd
        } else if (cleaned.startsWith('/')) {
            prefix.append('/')
            startIndex = 1
        }

        val current = StringBuilder(prefix.toString())
        val segments = cleaned.substring(startIndex).split('/').filter { it.isNotEmpty() }
        for (segment in segments) {
            if (current.isNotEmpty() && current[current.length - 1] != '/') {
                current.append('/')
            }
            current.append(segment)
            val candidate = current.toString()
            if (isDirectory(candidate)) continue
            val created = memScoped {
                CreateDirectoryW(candidate.replace('/', '\\').wcstr.ptr, null) != 0
            }
            if (!created) {
                val err = GetLastError()
                if (err != ERROR_ALREADY_EXISTS.toUInt() || !isDirectory(candidate)) {
                    return false
                }
            }
        }
        return true
    }

    actual fun monotonicTimeNanos(): Long = Win32Clock.monotonicTimeNanos()

    actual fun recordComposePhases(recomposeNs: Long, layoutNs: Long, drawRecNs: Long) {
        Win32FrameStats.recordComposePhases(recomposeNs, layoutNs, drawRecNs)
    }

    actual fun runEventLoop(shouldContinue: () -> Boolean) {
        dispatcherImpl.runLoopUntil(shouldContinue)
    }

    actual fun wakeUpEventLoop() {
        dispatcherImpl.wakeUp()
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
    ): NativeWindowBackend = Win32Window(
        initialTitle = title,
        initialWidthPx = widthPx,
        initialHeightPx = heightPx,
        initialXPx = xPx,
        initialYPx = yPx,
        undecorated = undecorated,
        transparent = transparent,
        resizable = resizable,
        alwaysOnTop = alwaysOnTop,
        focusable = focusable,
        isDialog = isDialog,
        callbacks = callbacks,
        onWakeUp = { dispatcherImpl.wakeUp() },
    )

    actual fun createTray(
        tooltip: String?,
        onAction: () -> Unit,
    ): NativeTrayBackend? = try {
        Win32Tray(tooltip, onAction)
    } catch (_: Throwable) {
        null
    }
}
