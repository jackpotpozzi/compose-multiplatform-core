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

package androidx.compose.ui.platform

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.usePinned
import platform.posix.memcpy
import platform.windows.CF_UNICODETEXT
import platform.windows.CloseClipboard
import platform.windows.EmptyClipboard
import platform.windows.GMEM_MOVEABLE
import platform.windows.GetClipboardData
import platform.windows.GlobalAlloc
import platform.windows.GlobalFree
import platform.windows.GlobalLock
import platform.windows.GlobalUnlock
import platform.windows.IsClipboardFormatAvailable
import platform.windows.OpenClipboard
import platform.windows.SetClipboardData

private val win32Clipboard: NativeDesktopClipboard = NativeDesktopClipboard(
    readTextImpl = ::readWin32ClipboardText,
    writeTextImpl = ::writeWin32ClipboardText,
    hasTextImpl = { IsClipboardFormatAvailable(CF_UNICODETEXT.toUInt()) != 0 },
)

internal actual fun getPlatformNativeClipboard(): NativeDesktopClipboard = win32Clipboard

private fun readWin32ClipboardText(): String? {
    if (IsClipboardFormatAvailable(CF_UNICODETEXT.toUInt()) == 0) return null
    if (OpenClipboard(null) == 0) return null
    try {
        val handle = GetClipboardData(CF_UNICODETEXT.toUInt()) ?: return null
        val locked = GlobalLock(handle) ?: return null
        try {
            return locked.reinterpret<UShortVar>().toKStringFromUtf16()
        } finally {
            GlobalUnlock(handle)
        }
    } finally {
        CloseClipboard()
    }
}

private fun writeWin32ClipboardText(text: String?) {
    if (OpenClipboard(null) == 0) return
    try {
        EmptyClipboard()
        if (text == null) return
        val utf16Units = CharArray(text.length + 1)
        for (i in text.indices) {
            utf16Units[i] = text[i]
        }
        utf16Units[text.length] = '\u0000'
        val byteCount = (utf16Units.size * 2).toULong()
        val hMem = GlobalAlloc(GMEM_MOVEABLE.toUInt(), byteCount) ?: return
        val locked = GlobalLock(hMem)
        if (locked == null) {
            GlobalFree(hMem)
            return
        }
        try {
            utf16Units.usePinned { pinned ->
                memcpy(locked, pinned.addressOf(0), byteCount)
            }
        } finally {
            GlobalUnlock(hMem)
        }
        if (SetClipboardData(CF_UNICODETEXT.toUInt(), hMem) == null) {
            GlobalFree(hMem)
        }
    } finally {
        CloseClipboard()
    }
}
