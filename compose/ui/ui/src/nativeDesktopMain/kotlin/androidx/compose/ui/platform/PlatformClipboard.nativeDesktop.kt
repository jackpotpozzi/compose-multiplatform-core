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
import androidx.compose.ui.text.AnnotatedString

/**
 * Native desktop clipboard abstraction backing [Clipboard] and [ClipboardManager]
 * on Windows (`mingwMain`) and Linux (`linuxMain`).
 */
class NativeDesktopClipboard internal constructor(
    private val readTextImpl: () -> String?,
    private val writeTextImpl: (String?) -> Unit,
    private val hasTextImpl: () -> Boolean,
) {
    fun getPlainText(): String? = readTextImpl()

    fun setPlainText(text: String?) = writeTextImpl(text)

    fun hasPlainText(): Boolean = hasTextImpl()

    fun clear() = writeTextImpl(null)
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

    override fun getClip(): ClipEntry? {
        val text = clipboard.getPlainText() ?: return null
        return ClipEntry.withPlainText(text)
    }

    @Suppress("GetterSetterNames")
    override fun setClip(clipEntry: ClipEntry?) {
        clipboard.setPlainText(clipEntry?.plainText)
    }

    override val nativeClipboard: NativeClipboard
        get() = clipboard
}

internal class NativeDesktopPlatformClipboard(
    private val clipboard: NativeDesktopClipboard,
) : Clipboard {
    override suspend fun getClipEntry(): ClipEntry? {
        val text = clipboard.getPlainText()
        if (text.isNullOrEmpty()) return null
        return ClipEntry.withPlainText(text)
    }

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val text = clipEntry?.plainText
        if (text == null) {
            clipboard.clear()
        } else {
            clipboard.setPlainText(text)
        }
    }

    @Suppress("DEPRECATION")
    override val nativeClipboard: NativeClipboard
        get() = clipboard
}

@Suppress("DEPRECATION")
internal actual fun createPlatformClipboardManager(): ClipboardManager =
    NativeDesktopClipboardManager(getPlatformNativeClipboard())

internal actual fun createPlatformClipboard(): Clipboard =
    NativeDesktopPlatformClipboard(getPlatformNativeClipboard())

class NativeDesktopClipEntry internal constructor() {
    val clipMetadata: ClipMetadata
        get() = TODO("ClipMetadata is not implemented. Consider using nativeClipboard")

    internal var plainText: String? = null

    @ExperimentalComposeUiApi
    fun getPlainText(): String? = plainText

    companion object {
        @ExperimentalComposeUiApi
        fun withPlainText(text: String): NativeDesktopClipEntry = NativeDesktopClipEntry().apply {
            plainText = text
        }
    }
}

actual typealias ClipEntry = NativeDesktopClipEntry
