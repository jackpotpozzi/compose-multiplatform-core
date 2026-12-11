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

    fun getImagePngBytes(): ByteArray? = null
    fun setImagePngBytes(bytes: ByteArray?) = Unit
    fun hasImage(): Boolean = getImagePngBytes()?.isNotEmpty() == true

    fun getFiles(): List<String> = emptyList()
    fun setFiles(paths: List<String>?) = Unit
    fun hasFiles(): Boolean = getFiles().isNotEmpty()

    fun clear() {
        setPlainText(null)
        setImagePngBytes(null)
        setFiles(null)
    }

    fun setRichContent(text: String?, imagePngBytes: ByteArray?, files: List<String>?) {
        val cleanFiles = files?.filter { it.isNotEmpty() } ?: emptyList()
        if (text == null && imagePngBytes == null && cleanFiles.isEmpty()) {
            clear()
        } else {
            if (text != null) setPlainText(text)
            if (imagePngBytes != null) setImagePngBytes(imagePngBytes)
            if (cleanFiles.isNotEmpty()) setFiles(cleanFiles)
        }
    }
}

internal object LinuxClipboardHook {
    private val backendRef = AtomicReference<LinuxClipboardBackend?>(null)
    private val fallbackTextRef = AtomicReference<String?>(null)
    private val fallbackImagePngRef = AtomicReference<ByteArray?>(null)
    private val fallbackFilesRef = AtomicReference<List<String>>(emptyList())

    fun registerBackend(backend: LinuxClipboardBackend?) {
        backendRef.value = backend
    }

    fun onExternalClipboardChanged() {
        fallbackTextRef.value = null
        fallbackImagePngRef.value = null
        fallbackFilesRef.value = emptyList()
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
        if (text != null) {
            fallbackImagePngRef.value = null
            fallbackFilesRef.value = emptyList()
        }
        backendRef.value?.setPlainText(text)
    }

    fun hasPlainText(): Boolean {
        val backend = backendRef.value
        return (backend?.hasPlainText() == true) || !fallbackTextRef.value.isNullOrEmpty()
    }

    fun getImagePngBytes(): ByteArray? {
        val backend = backendRef.value
        val bytes = if (backend != null) {
            backend.getImagePngBytes() ?: fallbackImagePngRef.value
        } else {
            fallbackImagePngRef.value
        }
        return bytes?.copyOf()
    }

    fun setImagePngBytes(bytes: ByteArray?) {
        val copy = bytes?.takeIf { it.isNotEmpty() }?.copyOf()
        fallbackImagePngRef.value = copy
        if (copy != null) {
            fallbackTextRef.value = null
            fallbackFilesRef.value = emptyList()
        }
        backendRef.value?.setImagePngBytes(copy)
    }

    fun hasImage(): Boolean {
        val backend = backendRef.value
        return (backend?.hasImage() == true) || (fallbackImagePngRef.value?.isNotEmpty() == true)
    }

    fun getFiles(): List<String> {
        val backend = backendRef.value
        val files = if (backend != null) {
            backend.getFiles().ifEmpty { fallbackFilesRef.value }
        } else {
            fallbackFilesRef.value
        }
        return files.toList()
    }

    fun setFiles(paths: List<String>?) {
        val list = paths?.filter { it.isNotEmpty() } ?: emptyList()
        fallbackFilesRef.value = list
        if (list.isNotEmpty()) {
            fallbackTextRef.value = null
            fallbackImagePngRef.value = null
        }
        backendRef.value?.setFiles(list.takeIf { it.isNotEmpty() })
    }

    fun hasFiles(): Boolean {
        val backend = backendRef.value
        return (backend?.hasFiles() == true) || fallbackFilesRef.value.isNotEmpty()
    }

    fun clear() {
        fallbackTextRef.value = null
        fallbackImagePngRef.value = null
        fallbackFilesRef.value = emptyList()
        backendRef.value?.clear()
    }

    fun setRichContent(text: String?, imagePngBytes: ByteArray?, files: List<String>?) {
        val copyImg = imagePngBytes?.takeIf { it.isNotEmpty() }?.copyOf()
        val cleanFiles = files?.filter { it.isNotEmpty() } ?: emptyList()
        fallbackTextRef.value = text
        fallbackImagePngRef.value = copyImg
        fallbackFilesRef.value = cleanFiles
        val backend = backendRef.value
        if (backend != null) {
            if (text == null && copyImg == null && cleanFiles.isEmpty()) {
                backend.clear()
            } else {
                backend.setRichContent(text, copyImg, cleanFiles.takeIf { it.isNotEmpty() })
            }
        }
    }
}

private val linuxClipboard: NativeDesktopClipboard = NativeDesktopClipboard(
    readTextImpl = { LinuxClipboardHook.getPlainText() },
    writeTextImpl = { LinuxClipboardHook.setPlainText(it) },
    hasTextImpl = { LinuxClipboardHook.hasPlainText() },
    readImagePngImpl = { LinuxClipboardHook.getImagePngBytes() },
    writeImagePngImpl = { LinuxClipboardHook.setImagePngBytes(it) },
    hasImageImpl = { LinuxClipboardHook.hasImage() },
    readFilesImpl = { LinuxClipboardHook.getFiles() },
    writeFilesImpl = { LinuxClipboardHook.setFiles(it) },
    hasFilesImpl = { LinuxClipboardHook.hasFiles() },
    clearImpl = { LinuxClipboardHook.clear() },
    writeRichImpl = { text, img, files -> LinuxClipboardHook.setRichContent(text, img, files) },
)

internal actual fun getPlatformNativeClipboard(): NativeDesktopClipboard = linuxClipboard
