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

package androidx.compose.ui.window.linux

import androidx.compose.ui.input.pointer.NativeDesktopCursor
import androidx.compose.ui.input.pointer.NativeDesktopCursorType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

// Wayland wp_cursor_shape_device_v1::shape values (cursor-shape-v1.xml)
internal const val WP_CURSOR_SHAPE_DEFAULT: UInt = 1u
internal const val WP_CURSOR_SHAPE_POINTER: UInt = 4u
internal const val WP_CURSOR_SHAPE_WAIT: UInt = 6u
internal const val WP_CURSOR_SHAPE_CROSSHAIR: UInt = 8u
internal const val WP_CURSOR_SHAPE_TEXT: UInt = 9u
internal const val WP_CURSOR_SHAPE_MOVE: UInt = 13u
internal const val WP_CURSOR_SHAPE_NOT_ALLOWED: UInt = 15u
internal const val WP_CURSOR_SHAPE_EW_RESIZE: UInt = 26u
internal const val WP_CURSOR_SHAPE_NS_RESIZE: UInt = 27u

// Linux input-event-codes.h pointer buttons
internal const val EVDEV_BTN_LEFT: UInt = 0x110u
internal const val EVDEV_BTN_RIGHT: UInt = 0x111u
internal const val EVDEV_BTN_MIDDLE: UInt = 0x112u
internal const val EVDEV_BTN_SIDE: UInt = 0x113u
internal const val EVDEV_BTN_EXTRA: UInt = 0x114u

// X11 XSizeHints flags
internal const val X11_P_MIN_SIZE: Long = 1L shl 4
internal const val X11_P_MAX_SIZE: Long = 1L shl 5

internal fun mapWaylandButtonToPointerButton(button: UInt): PointerButton? = when (button) {
    EVDEV_BTN_LEFT -> PointerButton.Primary
    EVDEV_BTN_RIGHT -> PointerButton.Secondary
    EVDEV_BTN_MIDDLE -> PointerButton.Tertiary
    EVDEV_BTN_SIDE -> PointerButton.Back
    EVDEV_BTN_EXTRA -> PointerButton.Forward
    else -> null
}

internal fun mapX11ButtonToPointerButton(button: Int): PointerButton? = when (button) {
    1 -> PointerButton.Primary
    2 -> PointerButton.Tertiary
    3 -> PointerButton.Secondary
    8 -> PointerButton.Back
    9 -> PointerButton.Forward
    else -> null
}

internal fun mapPointerIconToWaylandCursorShape(pointerIcon: PointerIcon): UInt {
    val cursor = pointerIcon as? NativeDesktopCursor ?: return WP_CURSOR_SHAPE_DEFAULT
    return when (cursor.type) {
        NativeDesktopCursorType.Default -> WP_CURSOR_SHAPE_DEFAULT
        NativeDesktopCursorType.Crosshair -> WP_CURSOR_SHAPE_CROSSHAIR
        NativeDesktopCursorType.Text -> WP_CURSOR_SHAPE_TEXT
        NativeDesktopCursorType.Hand -> WP_CURSOR_SHAPE_POINTER
        NativeDesktopCursorType.ResizeHorizontal -> WP_CURSOR_SHAPE_EW_RESIZE
        NativeDesktopCursorType.ResizeVertical -> WP_CURSOR_SHAPE_NS_RESIZE
        NativeDesktopCursorType.Move -> WP_CURSOR_SHAPE_MOVE
        NativeDesktopCursorType.Wait -> WP_CURSOR_SHAPE_WAIT
        NativeDesktopCursorType.NotAllowed -> WP_CURSOR_SHAPE_NOT_ALLOWED
        NativeDesktopCursorType.Custom -> {
            if (cursor.customId in 1..34) cursor.customId.toUInt() else WP_CURSOR_SHAPE_DEFAULT
        }
    }
}

internal fun mapPointerIconToWaylandCursorNames(pointerIcon: PointerIcon): List<String> {
    val type = (pointerIcon as? NativeDesktopCursor)?.type ?: NativeDesktopCursorType.Default
    return when (type) {
        NativeDesktopCursorType.Default -> listOf("default", "left_ptr", "arrow")
        NativeDesktopCursorType.Crosshair -> listOf("crosshair", "cross", "tcross")
        NativeDesktopCursorType.Text -> listOf("text", "xterm", "ibeam")
        NativeDesktopCursorType.Hand -> listOf("pointer", "hand2", "hand1", "pointing_hand")
        NativeDesktopCursorType.ResizeHorizontal -> listOf("ew-resize", "sb_h_double_arrow", "h_double_arrow", "col-resize")
        NativeDesktopCursorType.ResizeVertical -> listOf("ns-resize", "sb_v_double_arrow", "v_double_arrow", "row-resize")
        NativeDesktopCursorType.Move -> listOf("move", "fleur", "all-scroll", "grabbing")
        NativeDesktopCursorType.Wait -> listOf("wait", "watch", "left_ptr_watch")
        NativeDesktopCursorType.NotAllowed -> listOf("not-allowed", "no-drop", "crossed_circle")
        NativeDesktopCursorType.Custom -> listOf("default", "left_ptr")
    }
}

/**
 * Converts Wayland `wp_fractional_scale_v1.preferred_scale` (numerator over 120)
 * into a Compose display density factor.
 */
internal fun fractionalScale120ToDensity(scale120: UInt): Float {
    if (scale120 == 0u) return 1f
    return (scale120.toFloat() / 120f).coerceAtLeast(0.25f)
}

/**
 * Computes physical buffer dimension from a logical Wayland surface dimension and
 * `wp_fractional_scale_v1` 120ths numerator, rounding halfway away from zero per spec.
 */
internal fun scaleLogicalToPhysicalPx(logicalPx: Int, scale120: UInt): Int {
    val safeLogical = logicalPx.coerceAtLeast(1)
    if (scale120 == 0u) return safeLogical
    val num = safeLogical.toLong() * scale120.toLong() + 60L
    return (num / 120L).toInt().coerceAtLeast(1)
}

/**
 * Computes physical buffer dimension from logical surface dimension and density factor.
 */
internal fun scaleLogicalToPhysicalPx(logicalPx: Int, density: Float): Int {
    val safeLogical = logicalPx.coerceAtLeast(1)
    val safeDensity = density.coerceAtLeast(0.25f)
    return (safeLogical * safeDensity).roundToInt().coerceAtLeast(1)
}

/**
 * Converts a UTF-8 byte offset (e.g. from `zwp_text_input_v3.preedit_string`) into a
 * UTF-16 [Char] index into [text].
 */
internal fun utf8ByteOffsetToCharIndex(text: String, byteOffset: Int): Int {
    if (byteOffset <= 0 || text.isEmpty()) return 0
    var bytes = 0
    var i = 0
    while (i < text.length && bytes < byteOffset) {
        val ch = text[i]
        if (ch.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
            bytes += 4
            i += 2
        } else {
            val code = ch.code
            bytes += when {
                code < 0x80 -> 1
                code < 0x800 -> 2
                else -> 3
            }
            i += 1
        }
    }
    return i.coerceIn(0, text.length)
}

/**
 * Parses an RFC 2483 `text/uri-list` payload (used by Wayland DND, XDND v5, and Linux clipboards)
 * into decoded local file paths.
 */
internal fun parseUriList(raw: String): List<String> {
    if (raw.isEmpty()) return emptyList()
    val result = mutableListOf<String>()
    for (rawLine in raw.lineSequence()) {
        val line = rawLine.trim()
        if (line.isEmpty() || line.startsWith('#')) continue
        val decoded = parseFileUriToPath(line) ?: continue
        if (decoded.isNotEmpty()) {
            result.add(decoded)
        }
    }
    return result
}

internal fun parseFileUriToPath(uri: String): String? {
    val trimmed = uri.trim()
    if (trimmed.isEmpty()) return null
    val lower = trimmed.lowercase()
    val encodedPath = when {
        lower.startsWith("file://localhost/") -> trimmed.substring("file://localhost".length)
        lower.startsWith("file://") -> {
            val rest = trimmed.substring("file://".length)
            if (rest.startsWith("/")) {
                rest
            } else {
                // file://hostname/path -> extract /path
                val slashIdx = rest.indexOf('/')
                if (slashIdx < 0) return null
                rest.substring(slashIdx)
            }
        }
        lower.startsWith("file:/") -> trimmed.substring("file:".length)
        else -> return null
    }
    val decoded = percentDecodeUtf8(encodedPath)
    // Support RFC 8089 Windows-style drive URI round-trip (e.g. file:///C:/... or file:///C:%5C...)
    return if (decoded.length >= 3 &&
        decoded[0] == '/' &&
        decoded[1].isLetter() &&
        decoded[2] == ':'
    ) {
        decoded.substring(1)
    } else {
        decoded
    }
}

/**
 * Formats local file paths into an RFC 2483 `text/uri-list` string separated by `\r\n`.
 */
internal fun formatUriList(paths: List<String>): String {
    if (paths.isEmpty()) return ""
    return buildString {
        for (path in paths) {
            if (path.isEmpty()) continue
            append(formatPathToFileUri(path))
            append("\r\n")
        }
    }
}

internal fun formatPathToFileUri(path: String): String {
    if (path.startsWith("file://", ignoreCase = true)) return path
    val prefix = if (path.startsWith('/')) "file://" else "file:///"
    return prefix + percentEncodeFilePath(path)
}

internal fun percentDecodeUtf8(encoded: String): String {
    if ('%' !in encoded) return encoded
    val out = ArrayList<Byte>(encoded.length)
    var i = 0
    while (i < encoded.length) {
        val c = encoded[i]
        if (c == '%' && i + 2 < encoded.length) {
            val hi = hexDigitValue(encoded[i + 1])
            val lo = hexDigitValue(encoded[i + 2])
            if (hi >= 0 && lo >= 0) {
                out.add(((hi shl 4) or lo).toByte())
                i += 3
                continue
            }
        }
        // Encode regular characters as UTF-8 bytes so multi-byte sequences stay coherent
        val charBytes = if (c.isHighSurrogate() && i + 1 < encoded.length && encoded[i + 1].isLowSurrogate()) {
            val pair = encoded.substring(i, i + 2)
            i += 2
            pair.encodeToByteArray()
        } else {
            i += 1
            c.toString().encodeToByteArray()
        }
        for (b in charBytes) out.add(b)
    }
    val bytes = ByteArray(out.size) { idx -> out[idx] }
    return bytes.decodeToString()
}

private fun percentEncodeFilePath(path: String): String {
    val utf8 = path.encodeToByteArray()
    val hex = "0123456789ABCDEF"
    return buildString(utf8.size + 16) {
        for (b in utf8) {
            val unsigned = b.toInt() and 0xFF
            val safe = unsigned in 'A'.code..'Z'.code ||
                unsigned in 'a'.code..'z'.code ||
                unsigned in '0'.code..'9'.code ||
                unsigned == '/'.code ||
                unsigned == '-'.code ||
                unsigned == '_'.code ||
                unsigned == '.'.code ||
                unsigned == '~'.code ||
                unsigned == ':'.code
            if (safe) {
                append(unsigned.toChar())
            } else {
                append('%')
                append(hex[(unsigned ushr 4) and 0xF])
                append(hex[unsigned and 0xF])
            }
        }
    }
}

private fun hexDigitValue(c: Char): Int = when (c) {
    in '0'..'9' -> c - '0'
    in 'a'..'f' -> c - 'a' + 10
    in 'A'..'F' -> c - 'A' + 10
    else -> -1
}

/**
 * Packs ARGB pixels into the X11 `_NET_WM_ICON` 32-bit CARDINAL array format:
 * `[width, height, argb0, argb1, ...]`, stored as zero-extended 64-bit longs for LP64 Xlib.
 */
internal fun packNetWmIconData(argbPixels: IntArray?, width: Int, height: Int): LongArray? {
    if (argbPixels == null || width <= 0 || height <= 0) return null
    val pixelCountLong = width.toLong() * height.toLong()
    if (pixelCountLong <= 0L || pixelCountLong > argbPixels.size.toLong()) return null
    val pixelCount = pixelCountLong.toInt()
    val out = LongArray(2 + pixelCount)
    out[0] = width.toLong() and 0xFFFFFFFFL
    out[1] = height.toLong() and 0xFFFFFFFFL
    for (i in 0 until pixelCount) {
        out[2 + i] = argbPixels[i].toLong() and 0xFFFFFFFFL
    }
    return out
}

internal data class X11SizeHintsValues(
    val flags: Long,
    val minWidth: Int,
    val minHeight: Int,
    val maxWidth: Int,
    val maxHeight: Int,
)

internal fun computeX11SizeHints(
    resizable: Boolean,
    contentSizePx: IntSize,
    minimumSizePx: IntSize?,
    maximumSizePx: IntSize?,
): X11SizeHintsValues {
    if (!resizable) {
        val w = contentSizePx.width.coerceAtLeast(1)
        val h = contentSizePx.height.coerceAtLeast(1)
        return X11SizeHintsValues(
            flags = X11_P_MIN_SIZE or X11_P_MAX_SIZE,
            minWidth = w,
            minHeight = h,
            maxWidth = w,
            maxHeight = h,
        )
    }
    var flags = 0L
    var minW = 0
    var minH = 0
    var maxW = 0
    var maxH = 0
    if (minimumSizePx != null) {
        flags = flags or X11_P_MIN_SIZE
        minW = minimumSizePx.width.coerceAtLeast(1)
        minH = minimumSizePx.height.coerceAtLeast(1)
    }
    if (maximumSizePx != null) {
        flags = flags or X11_P_MAX_SIZE
        maxW = maximumSizePx.width.coerceAtLeast(if (minimumSizePx != null) minW else 1)
        maxH = maximumSizePx.height.coerceAtLeast(if (minimumSizePx != null) minH else 1)
    }
    return X11SizeHintsValues(flags, minW, minH, maxW, maxH)
}

internal fun clampSizeToLimits(
    width: Int,
    height: Int,
    minimumSizePx: IntSize?,
    maximumSizePx: IntSize?,
): IntSize {
    var w = width.coerceAtLeast(1)
    var h = height.coerceAtLeast(1)
    if (minimumSizePx != null) {
        w = w.coerceAtLeast(minimumSizePx.width.coerceAtLeast(1))
        h = h.coerceAtLeast(minimumSizePx.height.coerceAtLeast(1))
    }
    if (maximumSizePx != null) {
        val maxW = maximumSizePx.width.coerceAtLeast(minimumSizePx?.width?.coerceAtLeast(1) ?: 1)
        val maxH = maximumSizePx.height.coerceAtLeast(minimumSizePx?.height?.coerceAtLeast(1) ?: 1)
        w = w.coerceAtMost(maxW)
        h = h.coerceAtMost(maxH)
    }
    return IntSize(w, h)
}
