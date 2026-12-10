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

@file:OptIn(ExperimentalTime::class)

package androidx.compose.material3.internal

import androidx.compose.material3.CalendarLocale
import androidx.compose.ui.util.fastFlatMap
import androidx.compose.ui.util.fastMap
import kotlin.time.ExperimentalTime
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.format
import kotlinx.datetime.format.FormatStringsInDatetimeFormats
import kotlinx.datetime.format.byUnicodePattern
import kotlinx.datetime.number
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

internal expect fun querySystemIs24HourFormat(locale: CalendarLocale): Boolean?

internal actual class PlatformDateFormat actual constructor(private val locale: CalendarLocale) {

    actual val firstDayOfWeek: Int
        get() = firstDaysOfWeekByRegionCode[locale.region.uppercase()] ?: 1

    actual val weekdayNames: List<Pair<String, String>> = listOf(
        "Monday" to "M",
        "Tuesday" to "T",
        "Wednesday" to "W",
        "Thursday" to "T",
        "Friday" to "F",
        "Saturday" to "S",
        "Sunday" to "S",
    )

    @OptIn(FormatStringsInDatetimeFormats::class)
    actual fun formatWithPattern(
        utcTimeMillis: Long,
        pattern: String,
        cache: MutableMap<String, Any>
    ): String {
        val dateTime = Instant
            .fromEpochMilliseconds(utcTimeMillis)
            .toLocalDateTime(TimeZone.UTC)
        return formatLocalDateTime(dateTime, pattern)
    }

    actual fun formatWithSkeleton(
        utcTimeMillis: Long,
        skeleton: String,
        cache: MutableMap<String, Any>
    ): String {
        val dateTime = Instant
            .fromEpochMilliseconds(utcTimeMillis)
            .toLocalDateTime(TimeZone.UTC)
        val pattern = skeletonToPattern(skeleton, locale)
        return formatLocalDateTime(dateTime, pattern)
    }

    @OptIn(FormatStringsInDatetimeFormats::class)
    actual fun parse(
        date: String,
        pattern: String,
        locale: CalendarLocale,
        cache: MutableMap<String, Any>
    ): CalendarDate? {
        return try {
            LocalDate.parse(
                input = date,
                format = LocalDate.Format {
                    byUnicodePattern(pattern)
                }
            ).atTime(Midnight)
                .toInstant(TimeZone.UTC)
                .toCalendarDate(TimeZone.UTC)
        } catch (_: Throwable) {
            null
        }
    }

    actual fun getDateInputFormat(): DateInputFormat {
        val region = locale.region.uppercase()
        val pattern = when (region) {
            "US", "PH" -> "MM/dd/yyyy"
            "JP", "CN", "KR", "TW", "HU", "LT", "SE" -> "yyyy/MM/dd"
            else -> "dd/MM/yyyy"
        }
        return datePatternAsInputFormat(pattern)
    }

    actual fun is24HourFormat(): Boolean {
        querySystemIs24HourFormat(locale)?.let { return it }
        val region = locale.region.uppercase()
        if (region.isEmpty()) return true
        return region !in regionsWith12HourFormat
    }

    @OptIn(FormatStringsInDatetimeFormats::class)
    private fun formatLocalDateTime(dateTime: LocalDateTime, pattern: String): String {
        val monthIdx = (dateTime.month.number - 1).coerceIn(0, 11)
        val dayOfWeekIdx = dateTime.dayOfWeek.ordinal.coerceIn(0, 6)
        val monthLong = MONTH_NAMES_LONG[monthIdx]
        val monthShort = MONTH_NAMES_SHORT[monthIdx]
        val wdLong = WEEKDAY_NAMES_LONG[dayOfWeekIdx]
        val wdShort = WEEKDAY_NAMES_SHORT[dayOfWeekIdx]

        // Quote literal text tokens not supported directly by kotlinx-datetime's byUnicodePattern
        // (such as MMMM, MMM, EEEE, EEE) via sentinel placeholders, format the rest, then restore.
        val normalized = pattern
            .replace("MMMM", "'__MONTH_LONG__'")
            .replace("MMM", "'__MONTH_SHORT__'")
            .replace("EEEE", "'__WD_LONG__'")
            .replace("EEE", "'__WD_SHORT__'")
            .replace("eeee", "'__WD_LONG__'")
            .replace("eee", "'__WD_SHORT__'")

        val formatted = try {
            dateTime.format(LocalDateTime.Format { byUnicodePattern(normalized) })
        } catch (_: Throwable) {
            // Fallback formatter for any exotic unicode pattern
            "${dateTime.year}-${dateTime.month.number.pad2()}-${dateTime.day.pad2()}"
        }

        return formatted
            .replace("__MONTH_LONG__", monthLong)
            .replace("__MONTH_SHORT__", monthShort)
            .replace("__WD_LONG__", wdLong)
            .replace("__WD_SHORT__", wdShort)
    }

    private fun skeletonToPattern(skeleton: String, locale: CalendarLocale): String {
        val hasYear = skeleton.contains('y', ignoreCase = true)
        val hasMonthLong = skeleton.contains("MMMM")
        val hasMonthShort = !hasMonthLong && skeleton.contains("MMM")
        val hasMonthNum = !hasMonthLong && !hasMonthShort && skeleton.contains('M')
        val hasDay = skeleton.contains('d')
        val hasWeekdayLong = skeleton.contains("EEEE") || skeleton.contains("eeee")
        val hasWeekdayShort = !hasWeekdayLong && (skeleton.contains("EEE") || skeleton.contains("eee"))

        val isUs = locale.region.equals("US", ignoreCase = true)
        val parts = mutableListOf<String>()

        if (hasWeekdayLong) parts.add("EEEE,")
        else if (hasWeekdayShort) parts.add("EEE,")

        val monthToken = when {
            hasMonthLong -> "MMMM"
            hasMonthShort -> "MMM"
            hasMonthNum -> "MM"
            else -> null
        }

        if (isUs) {
            if (monthToken != null && hasDay) {
                parts.add("$monthToken d" + if (hasYear) "," else "")
            } else if (monthToken != null) {
                parts.add(monthToken)
            } else if (hasDay) {
                parts.add("d")
            }
            if (hasYear) parts.add("yyyy")
        } else {
            if (hasDay && monthToken != null) {
                parts.add("d $monthToken")
            } else if (monthToken != null) {
                parts.add(monthToken)
            } else if (hasDay) {
                parts.add("d")
            }
            if (hasYear) parts.add("yyyy")
        }

        return if (parts.isEmpty()) "yyyy-MM-dd" else parts.joinToString(" ")
    }

    companion object {
        private val MONTH_NAMES_LONG = listOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December",
        )
        private val MONTH_NAMES_SHORT = listOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
        )
        private val WEEKDAY_NAMES_LONG = listOf(
            "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday",
        )
        private val WEEKDAY_NAMES_SHORT = listOf(
            "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun",
        )

        private val firstDaysOfWeekByRegionCode: Map<String, Int> by lazy {
            listOf(
                7 to listOf(
                    "TH", "ET", "SG", "JM", "BT", "IN", "US", "MO", "KE", "DO", "AU", "IL", "AS",
                    "TW", "MZ", "MM", "CN", "PR", "PK", "BD", "NP", "HN", "BR", "HK", "TT", "ZA",
                    "VE", "MT", "PH", "PE", "ID", "DM", "WS", "ZW", "UM", "LA", "BZ", "JP", "SV",
                    "SA", "CO", "GT", "BW", "KR", "PA", "YE", "BS", "MX", "MH", "GU", "PY", "AG",
                    "CA", "KH", "PT", "VI", "NI",
                ),
                6 to listOf(
                    "EG", "AF", "SY", "IR", "OM", "IQ", "DZ", "DJ", "AE", "SD", "KW", "JO", "BH",
                    "QA", "LY",
                ),
            ).fastFlatMap { (day, tags) -> tags.fastMap { it to day } }.toMap()
        }

        private val regionsWith12HourFormat: Set<String> by lazy {
            setOf(
                "AE", "AG", "AL", "AS", "AU", "BB", "BD", "BH", "BM", "BN", "BS", "BT", "CA", "CN",
                "CO", "CY", "DJ", "DM", "DO", "DZ", "EG", "EH", "ER", "ET", "FJ", "FM", "GD", "GH",
                "GM", "GR", "GU", "GY", "HK", "IN", "IQ", "JM", "JO", "KH", "KI", "KN", "KP", "KR",
                "KW", "KY", "LB", "LC", "LR", "LS", "LY", "MH", "MO", "MP", "MR", "MW", "MY", "NA",
                "NZ", "OM", "PA", "PG", "PH", "PK", "PR", "PS", "PW", "QA", "SA", "SB", "SD", "SG",
                "SL", "SO", "SS", "SY", "SZ", "TC", "TD", "TN", "TO", "TT", "TW", "UM", "US", "VC",
                "VE", "VG", "VI", "VU", "WS", "YE", "ZM",
            )
        }
    }
}

private fun Int.pad2(): String = if (this >= 10) toString() else "0$this"
