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

package androidx.compose.ui.text.platform

import androidx.compose.ui.text.PlatformStringDelegate
import androidx.compose.ui.text.intl.Locale

internal class NativeDesktopStringDelegate : PlatformStringDelegate {
    override fun toUpperCase(string: String, locale: Locale): String {
        if (locale.language.equals("tr", ignoreCase = true) ||
            locale.language.equals("az", ignoreCase = true)
        ) {
            return buildString(string.length) {
                for (ch in string) {
                    when (ch) {
                        'i' -> append('\u0130')
                        else -> append(ch.uppercase())
                    }
                }
            }
        }
        return string.uppercase()
    }

    override fun toLowerCase(string: String, locale: Locale): String {
        if (locale.language.equals("tr", ignoreCase = true) ||
            locale.language.equals("az", ignoreCase = true)
        ) {
            return buildString(string.length) {
                for (ch in string) {
                    when (ch) {
                        'I' -> append('\u0131')
                        '\u0130' -> append('i')
                        else -> append(ch.lowercase())
                    }
                }
            }
        }
        return string.lowercase()
    }

    override fun capitalize(string: String, locale: Locale): String =
        string.replaceFirstChar { ch ->
            if (ch.isLowerCase()) toUpperCase(ch.toString(), locale) else ch.toString()
        }

    override fun decapitalize(string: String, locale: Locale): String =
        string.replaceFirstChar { ch ->
            if (ch.isUpperCase()) toLowerCase(ch.toString(), locale) else ch.toString()
        }
}

internal actual fun ActualStringDelegate(): PlatformStringDelegate = NativeDesktopStringDelegate()
