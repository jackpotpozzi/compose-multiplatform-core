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
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fwrite
import platform.windows.CommandLineToArgvW
import platform.windows.GetCommandLineW
import platform.windows.GetEnvironmentVariableW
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

    actual fun getEnv(name: String): String? = memScoped {
        val required = GetEnvironmentVariableW(name.wcstr.ptr, null, 0u)
        if (required == 0u) return null
        val buf = allocArray<WCHARVar>(required.toInt())
        val written = GetEnvironmentVariableW(name.wcstr.ptr, buf, required)
        if (written == 0u) null else buf.toKStringFromUtf16()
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

    actual fun monotonicTimeNanos(): Long = Win32Clock.monotonicTimeNanos()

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
