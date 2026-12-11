/*
 * Copyright 2020 The Android Open Source Project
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

/**
 * Describes metadata (MIME types and optional human-readable content description)
 * for a [ClipEntry] on Skiko platforms.
 */
actual class ClipMetadata internal constructor(
    val mimeTypes: Set<String> = emptySet(),
    val contentDescription: String? = null,
) {
    /**
     * Returns true if this clipboard entry advertises [mimeType], supporting wildcard subtype
     * patterns (e.g. matching any subtype under `text` or `image`).
     */
    fun hasMimeType(mimeType: String): Boolean {
        if (mimeType in mimeTypes) return true
        if (mimeType.endsWith("/*")) {
            val prefix = mimeType.removeSuffix("*")
            return mimeTypes.any { it.startsWith(prefix) }
        }
        return false
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ClipMetadata) return false
        return mimeTypes == other.mimeTypes && contentDescription == other.contentDescription
    }

    override fun hashCode(): Int {
        var result = mimeTypes.hashCode()
        result = 31 * result + (contentDescription?.hashCode() ?: 0)
        return result
    }

    override fun toString(): String =
        "ClipMetadata(mimeTypes=$mimeTypes, contentDescription=$contentDescription)"
}

@Suppress("DEPRECATION")
internal expect fun createPlatformClipboardManager(): ClipboardManager

internal expect fun createPlatformClipboard(): Clipboard
