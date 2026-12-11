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

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.AnnotatedString
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/**
 * Native desktop clipboard abstraction backing [Clipboard] and [ClipboardManager]
 * on Windows (`mingwMain`) and Linux (`linuxMain`).
 */
class NativeDesktopClipboard internal constructor(
    private val readTextImpl: () -> String?,
    private val writeTextImpl: (String?) -> Unit,
    private val hasTextImpl: () -> Boolean,
    private val readImagePngImpl: () -> ByteArray? = { null },
    private val writeImagePngImpl: (ByteArray?) -> Unit = {},
    private val hasImageImpl: () -> Boolean = { readImagePngImpl()?.isNotEmpty() == true },
    private val readFilesImpl: () -> List<String> = { emptyList() },
    private val writeFilesImpl: (List<String>?) -> Unit = {},
    private val hasFilesImpl: () -> Boolean = { readFilesImpl().isNotEmpty() },
    private val clearImpl: () -> Unit = { writeTextImpl(null) },
    private val writeRichImpl: ((String?, ByteArray?, List<String>?) -> Unit)? = null,
) {
    fun getPlainText(): String? = readTextImpl()

    fun setPlainText(text: String?) = writeTextImpl(text)

    fun hasPlainText(): Boolean = hasTextImpl()

    fun getImagePngBytes(): ByteArray? = readImagePngImpl()

    fun setImagePngBytes(bytes: ByteArray?) = writeImagePngImpl(bytes)

    fun getImageBitmap(): ImageBitmap? = readImagePngImpl()?.let { decodePngBytesToImageBitmap(it) }

    fun setImageBitmap(bitmap: ImageBitmap?) {
        if (bitmap == null) {
            writeImagePngImpl(null)
        } else {
            val pngBytes = encodeImageBitmapToPngBytes(bitmap)
            if (pngBytes != null) {
                writeImagePngImpl(pngBytes)
            }
        }
    }

    fun hasImage(): Boolean = hasImageImpl()

    fun getFiles(): List<String> = readFilesImpl()

    fun setFiles(paths: List<String>?) = writeFilesImpl(paths)

    fun hasFiles(): Boolean = hasFilesImpl()

    fun clear() = clearImpl()

    internal fun setRichContent(
        text: String?,
        imagePngBytes: ByteArray?,
        files: List<String>?,
    ) {
        val richWriter = writeRichImpl
        if (richWriter != null) {
            richWriter(text, imagePngBytes, files)
            return
        }
        val nonEmptyFiles = files?.takeIf { it.isNotEmpty() }
        val nonEmptyImage = imagePngBytes?.takeIf { it.isNotEmpty() }
        when {
            nonEmptyImage != null -> writeImagePngImpl(nonEmptyImage)
            nonEmptyFiles != null -> writeFilesImpl(nonEmptyFiles)
            text != null -> writeTextImpl(text)
            else -> clearImpl()
        }
    }
}

@Suppress("DEPRECATION")
actual typealias NativeClipboard = NativeDesktopClipboard

internal expect fun getPlatformNativeClipboard(): NativeDesktopClipboard

@Suppress("DEPRECATION")
private class NativeDesktopClipboardManager(
    private val clipboard: NativeDesktopClipboard,
) : ClipboardManager {
    override fun getText(): AnnotatedString? =
        clipboard.getPlainText()?.let { AnnotatedString(it) }

    override fun setText(annotatedString: AnnotatedString) {
        clipboard.setPlainText(annotatedString.text)
    }

    override fun hasText(): Boolean = clipboard.hasPlainText()

    override fun getClip(): ClipEntry? = readClipEntryFromNativeClipboard(clipboard)

    @Suppress("GetterSetterNames")
    override fun setClip(clipEntry: ClipEntry?) {
        writeClipEntryToNativeClipboard(clipboard, clipEntry)
    }

    override val nativeClipboard: NativeClipboard
        get() = clipboard
}

internal class NativeDesktopPlatformClipboard(
    private val clipboard: NativeDesktopClipboard,
) : Clipboard {
    override suspend fun getClipEntry(): ClipEntry? = readClipEntryFromNativeClipboard(clipboard)

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        writeClipEntryToNativeClipboard(clipboard, clipEntry)
    }

    @Suppress("DEPRECATION")
    override val nativeClipboard: NativeClipboard
        get() = clipboard
}

private fun readClipEntryFromNativeClipboard(clipboard: NativeDesktopClipboard): ClipEntry? {
    val text = if (clipboard.hasPlainText()) clipboard.getPlainText() else null
    val imagePng = if (clipboard.hasImage()) clipboard.getImagePngBytes()?.takeIf { it.isNotEmpty() } else null
    val files = if (clipboard.hasFiles()) clipboard.getFiles().takeIf { it.isNotEmpty() } else null
    if (text.isNullOrEmpty() && imagePng == null && files == null) return null
    return NativeDesktopClipEntry().apply {
        plainText = text?.takeIf { it.isNotEmpty() }
        imagePngBytes = imagePng
        this.files = files
    }
}

private fun writeClipEntryToNativeClipboard(
    clipboard: NativeDesktopClipboard,
    clipEntry: ClipEntry?,
) {
    if (clipEntry == null) {
        clipboard.clear()
        return
    }
    clipboard.setRichContent(
        text = clipEntry.plainText,
        imagePngBytes = clipEntry.imagePngBytes,
        files = clipEntry.files,
    )
}

@Suppress("DEPRECATION")
internal actual fun createPlatformClipboardManager(): ClipboardManager =
    NativeDesktopClipboardManager(getPlatformNativeClipboard())

internal actual fun createPlatformClipboard(): Clipboard =
    NativeDesktopPlatformClipboard(getPlatformNativeClipboard())

class NativeDesktopClipEntry internal constructor() {
    val clipMetadata: ClipMetadata
        get() {
            val mimeTypes = linkedSetOf<String>()
            val descriptions = mutableListOf<String>()
            if (plainText != null) {
                mimeTypes.add("text/plain")
                descriptions.add("Plain text")
            }
            if (imagePngBytes != null && imagePngBytes!!.isNotEmpty()) {
                mimeTypes.add("image/png")
                descriptions.add("PNG image")
            }
            if (!files.isNullOrEmpty()) {
                mimeTypes.add("text/uri-list")
                descriptions.add("Files")
            }
            val desc = customDescription ?: descriptions.joinToString(", ").ifEmpty { null }
            return ClipMetadata(mimeTypes = mimeTypes, contentDescription = desc)
        }

    internal var plainText: String? = null
    internal var imagePngBytes: ByteArray? = null
    internal var files: List<String>? = null
    internal var customDescription: String? = null

    @ExperimentalComposeUiApi
    fun getPlainText(): String? = plainText

    @ExperimentalComposeUiApi
    fun hasPlainText(): Boolean = plainText != null

    @ExperimentalComposeUiApi
    fun getImagePngBytes(): ByteArray? = imagePngBytes?.copyOf()

    @ExperimentalComposeUiApi
    fun getImageBitmap(): ImageBitmap? {
        val bytes = imagePngBytes ?: return null
        return decodePngBytesToImageBitmap(bytes)
    }

    @ExperimentalComposeUiApi
    fun hasImage(): Boolean = imagePngBytes?.isNotEmpty() == true

    @ExperimentalComposeUiApi
    fun getFiles(): List<String> = files?.toList() ?: emptyList()

    @ExperimentalComposeUiApi
    fun hasFiles(): Boolean = !files.isNullOrEmpty()

    companion object {
        @ExperimentalComposeUiApi
        fun withPlainText(text: String): NativeDesktopClipEntry = NativeDesktopClipEntry().apply {
            plainText = text
        }

        @ExperimentalComposeUiApi
        fun withImagePng(bytes: ByteArray): NativeDesktopClipEntry = NativeDesktopClipEntry().apply {
            imagePngBytes = bytes.copyOf()
        }

        @ExperimentalComposeUiApi
        fun withImageBitmap(bitmap: ImageBitmap): NativeDesktopClipEntry = NativeDesktopClipEntry().apply {
            imagePngBytes = encodeImageBitmapToPngBytes(bitmap)
        }

        @ExperimentalComposeUiApi
        fun withFiles(paths: List<String>): NativeDesktopClipEntry = NativeDesktopClipEntry().apply {
            files = paths.toList()
        }
    }
}

actual typealias ClipEntry = NativeDesktopClipEntry

internal fun encodeImageBitmapToPngBytes(bitmap: ImageBitmap): ByteArray? {
    return try {
        val skiaBitmap = bitmap.asSkiaBitmap()
        val image = Image.makeFromBitmap(skiaBitmap)
        try {
            val data = image.encodeToData(EncodedImageFormat.PNG) ?: return null
            try {
                data.bytes
            } finally {
                data.close()
            }
        } finally {
            image.close()
        }
    } catch (_: Throwable) {
        null
    }
}

internal fun decodePngBytesToImageBitmap(bytes: ByteArray): ImageBitmap? {
    if (bytes.isEmpty()) return null
    return try {
        val image = Image.makeFromEncoded(bytes)
        try {
            image.toComposeImageBitmap()
        } finally {
            image.close()
        }
    } catch (_: Throwable) {
        null
    }
}
