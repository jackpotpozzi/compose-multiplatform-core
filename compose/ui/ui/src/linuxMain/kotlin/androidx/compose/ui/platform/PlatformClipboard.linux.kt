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

package androidx.compose.ui.platform

import kotlin.concurrent.AtomicReference

internal interface LinuxClipboardBackend {
    fun getPlainText(): String?
    fun setPlainText(text: String?)
    fun hasPlainText(): Boolean = !getPlainText().isNullOrEmpty()
}

internal object LinuxClipboardHook {
    private val backendRef = AtomicReference<LinuxClipboardBackend?>(null)
    private val fallbackTextRef = AtomicReference<String?>(null)

    fun registerBackend(backend: LinuxClipboardBackend?) {
        backendRef.value = backend
    }

    fun getPlainText(): String? {
        val backend = backendRef.value
        return if (backend != null) {
            backend.getPlainText() ?: fallbackTextRef.value
        } else {
            fallbackTextRef.value
        }
    }

    fun setPlainText(text: String?) {
        fallbackTextRef.value = text
        backendRef.value?.setPlainText(text)
    }

    fun hasPlainText(): Boolean {
        val backend = backendRef.value
        return (backend?.hasPlainText() == true) || !fallbackTextRef.value.isNullOrEmpty()
    }
}

private val linuxClipboard: NativeDesktopClipboard = NativeDesktopClipboard(
    readTextImpl = { LinuxClipboardHook.getPlainText() },
    writeTextImpl = { LinuxClipboardHook.setPlainText(it) },
    hasTextImpl = { LinuxClipboardHook.hasPlainText() },
)

internal actual fun getPlatformNativeClipboard(): NativeDesktopClipboard = linuxClipboard
