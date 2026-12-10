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

package androidx.compose.ui.text.intl

import androidx.compose.runtime.Immutable
import androidx.compose.ui.InternalComposeUiApi

internal const val FALLBACK_LANGUAGE_TAG = "en-US"

internal expect fun getSystemLocaleTags(): List<String>

internal actual fun createPlatformLocaleDelegate(): PlatformLocaleDelegate =
    object : PlatformLocaleDelegate {
        @Suppress("OVERRIDE_DEPRECATION")
        override val current: LocaleList
            get() {
                val tags = getSystemLocaleTags().filter { it.isNotBlank() }
                val locales = if (tags.isEmpty()) {
                    listOf(Locale(FALLBACK_LANGUAGE_TAG))
                } else {
                    tags.map { Locale(it) }
                }
                return LocaleList(locales)
            }
    }

@Immutable
actual class Locale actual constructor(languageTag: String) {
    private val parsed: ParsedBcp47Tag = parseBcp47Tag(languageTag)

    actual val language: String
        get() = parsed.language

    actual val script: String
        get() = parsed.script

    actual val region: String
        get() = parsed.region

    actual fun toLanguageTag(): String = parsed.canonicalTag

    actual override operator fun equals(other: Any?): Boolean {
        if (other == null) return false
        if (other !is Locale) return false
        if (this === other) return true
        return toLanguageTag() == other.toLanguageTag()
    }

    actual override fun hashCode(): Int = toLanguageTag().hashCode()

    actual override fun toString(): String = toLanguageTag()

    actual companion object {
        @Suppress("DEPRECATION")
        actual val current: Locale
            get() = platformLocaleDelegate.current[0]
    }
}

private data class ParsedBcp47Tag(
    val language: String,
    val script: String,
    val region: String,
    val canonicalTag: String,
)

private fun parseBcp47Tag(rawTag: String): ParsedBcp47Tag {
    // Strip POSIX encoding/modifier suffixes such as `.UTF-8` or `@euro`
    val cleaned = rawTag
        .trim()
        .substringBefore('.')
        .substringBefore('@')
        .replace('_', '-')
        .ifEmpty { FALLBACK_LANGUAGE_TAG }

    if (cleaned.equals("C", ignoreCase = true) || cleaned.equals("POSIX", ignoreCase = true)) {
        return ParsedBcp47Tag("en", "", "US", "en-US")
    }

    val parts = cleaned.split('-').filter { it.isNotEmpty() }
    if (parts.isEmpty()) {
        return ParsedBcp47Tag("en", "", "US", "en-US")
    }

    val rawLanguage = parts[0].lowercase()
    val language = when (rawLanguage) {
        "iw" -> "he"
        "in" -> "id"
        "ji" -> "yi"
        else -> rawLanguage
    }

    var index = 1
    var script = ""
    var region = ""
    val extras = mutableListOf<String>()

    // Optional 3-letter extlang subtag (ignore for script/region detection)
    if (index < parts.size && parts[index].length == 3 && parts[index].all { it.isLetter() }) {
        extras.add(parts[index].lowercase())
        index++
    }

    // Optional 4-letter ISO 15924 script subtag
    if (index < parts.size && parts[index].length == 4 && parts[index].all { it.isLetter() }) {
        val rawScript = parts[index]
        script = rawScript[0].uppercaseChar() + rawScript.substring(1).lowercase()
        index++
    }

    // Optional 2-letter ISO 3166 or 3-digit UN M.49 region subtag
    if (index < parts.size) {
        val sub = parts[index]
        if ((sub.length == 2 && sub.all { it.isLetter() }) ||
            (sub.length == 3 && sub.all { it.isDigit() })
        ) {
            region = sub.uppercase()
            index++
        }
    }

    while (index < parts.size) {
        extras.add(parts[index])
        index++
    }

    val canonical = buildString {
        append(language)
        if (script.isNotEmpty()) {
            append('-')
            append(script)
        }
        if (region.isNotEmpty()) {
            append('-')
            append(region)
        }
        for (extra in extras) {
            append('-')
            append(extra)
        }
    }

    return ParsedBcp47Tag(
        language = language,
        script = script,
        region = region,
        canonicalTag = canonical,
    )
}

private val rtlLanguagesSet = setOf("ar", "dv", "fa", "ha", "he", "iw", "ji", "ps", "sd", "ug", "ur", "yi")
private val rtlScriptsSet = setOf("Arab", "Hebr", "Syrc", "Thaa", "Nkoo", "Adlm")

@InternalComposeUiApi
actual fun Locale.isRtl(): Boolean {
    if (script.isNotEmpty()) {
        return script in rtlScriptsSet
    }
    return language.lowercase() in rtlLanguagesSet
}
