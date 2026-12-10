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
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import platform.posix.strftime
import platform.posix.tm

internal actual fun querySystemIs24HourFormat(locale: CalendarLocale): Boolean? = memScoped {
    val timeStruct = alloc<tm>()
    timeStruct.tm_hour = 14
    timeStruct.tm_min = 30
    timeStruct.tm_sec = 0
    val buf = allocArray<ByteVar>(64)
    val written = strftime(buf, 64u, "%X", timeStruct.ptr)
    if (written > 0u) {
        val formatted = buf.toKString()
        if (formatted.contains("14")) return true
        if (formatted.contains("2:") || formatted.contains("02:")) return false
    }
    null
}
