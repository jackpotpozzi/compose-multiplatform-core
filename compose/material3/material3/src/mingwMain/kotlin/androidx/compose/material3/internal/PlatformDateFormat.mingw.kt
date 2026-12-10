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

package androidx.compose.material3.internal

import androidx.compose.material3.CalendarLocale
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.toKStringFromUtf16
import platform.windows.GetLocaleInfoEx
import platform.windows.LOCALE_STIMEFORMAT
import platform.windows.WCHARVar

internal actual fun querySystemIs24HourFormat(locale: CalendarLocale): Boolean? = memScoped {
    val buffer = allocArray<WCHARVar>(64)
    val localeName: String? = null // LOCALE_NAME_USER_DEFAULT
    val len = GetLocaleInfoEx(
        localeName,
        LOCALE_STIMEFORMAT.toUInt(),
        buffer,
        64,
    )
    if (len > 1) {
        val format = buffer.toKStringFromUtf16()
        if (format.contains('H')) return true
        if (format.contains('h') || format.contains('t')) return false
    }
    null
}
