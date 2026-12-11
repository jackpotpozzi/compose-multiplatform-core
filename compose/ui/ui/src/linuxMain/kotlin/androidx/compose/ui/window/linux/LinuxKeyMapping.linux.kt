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

package androidx.compose.ui.window.linux

import androidx.compose.ui.input.key.InternalKeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import platform.posix.RTLD_LAZY
import platform.posix.RTLD_LOCAL
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.getenv

internal fun mapXkbKeysymToComposeKey(keysym: UInt): Key {
    val sym = keysym.toInt()
    return when (sym) {
        // ASCII letters (case-insensitive)
        in 'a'.code..'z'.code -> mapAsciiLetter(sym - 'a'.code)
        in 'A'.code..'Z'.code -> mapAsciiLetter(sym - 'A'.code)
        '0'.code -> Key.Zero
        '1'.code -> Key.One
        '2'.code -> Key.Two
        '3'.code -> Key.Three
        '4'.code -> Key.Four
        '5'.code -> Key.Five
        '6'.code -> Key.Six
        '7'.code -> Key.Seven
        '8'.code -> Key.Eight
        '9'.code -> Key.Nine
        ' '.code -> Key.Spacebar
        ','.code -> Key.Comma
        '.'.code -> Key.Period
        '-'.code -> Key.Minus
        '='.code -> Key.Equals
        '+'.code -> Key.Plus
        '/'.code -> Key.Slash
        '\\'.code -> Key.Backslash
        ';'.code -> Key.Semicolon
        '\''.code -> Key.Apostrophe
        '`'.code -> Key.Grave
        '['.code -> Key.LeftBracket
        ']'.code -> Key.RightBracket
        '*'.code -> Key.Multiply
        '#'.code -> Key.Pound
        '@'.code -> Key.At

        // Standard XKB / X11 function & navigation keysyms
        0xFF08 -> Key.Backspace
        0xFF09, 0xFE20 -> Key.Tab
        0xFF0B -> Key.Clear
        0xFF0D -> Key.Enter
        0xFF13 -> Key.Break
        0xFF14 -> Key.ScrollLock
        0xFF1B -> Key.Escape
        0xFFFF -> Key.Delete
        0xFF50 -> Key.MoveHome
        0xFF51 -> Key.DirectionLeft
        0xFF52 -> Key.DirectionUp
        0xFF53 -> Key.DirectionRight
        0xFF54 -> Key.DirectionDown
        0xFF55 -> Key.PageUp
        0xFF56 -> Key.PageDown
        0xFF57 -> Key.MoveEnd
        0xFF61 -> Key.PrintScreen
        0xFF63 -> Key.Insert
        0xFF67 -> Key.Menu
        0xFF6A -> Key.Help
        0xFF7F -> Key.NumLock

        // Keypad
        0xFF8D -> Key.NumPadEnter
        0xFF95 -> Key.NumPadMoveHome
        0xFF96 -> Key.NumPadDirectionLeft
        0xFF97 -> Key.NumPadDirectionUp
        0xFF98 -> Key.NumPadDirectionRight
        0xFF99 -> Key.NumPadDirectionDown
        0xFF9A -> Key.NumPadPageUp
        0xFF9B -> Key.NumPadPageDown
        0xFF9C -> Key.NumPadMoveEnd
        0xFF9E -> Key.NumPadInsert
        0xFF9F -> Key.NumPadDelete
        0xFFAA -> Key.NumPadMultiply
        0xFFAB -> Key.NumPadAdd
        0xFFAC -> Key.NumPadComma
        0xFFAD -> Key.NumPadSubtract
        0xFFAE -> Key.NumPadDot
        0xFFAF -> Key.NumPadDivide
        0xFFB0 -> Key.NumPad0
        0xFFB1 -> Key.NumPad1
        0xFFB2 -> Key.NumPad2
        0xFFB3 -> Key.NumPad3
        0xFFB4 -> Key.NumPad4
        0xFFB5 -> Key.NumPad5
        0xFFB6 -> Key.NumPad6
        0xFFB7 -> Key.NumPad7
        0xFFB8 -> Key.NumPad8
        0xFFB9 -> Key.NumPad9
        0xFFBD -> Key.NumPadEquals

        // Function keys
        0xFFBE -> Key.F1
        0xFFBF -> Key.F2
        0xFFC0 -> Key.F3
        0xFFC1 -> Key.F4
        0xFFC2 -> Key.F5
        0xFFC3 -> Key.F6
        0xFFC4 -> Key.F7
        0xFFC5 -> Key.F8
        0xFFC6 -> Key.F9
        0xFFC7 -> Key.F10
        0xFFC8 -> Key.F11
        0xFFC9 -> Key.F12

        // Modifiers
        0xFFE1 -> Key.ShiftLeft
        0xFFE2 -> Key.ShiftRight
        0xFFE3 -> Key.CtrlLeft
        0xFFE4 -> Key.CtrlRight
        0xFFE5 -> Key.CapsLock
        0xFFE7, 0xFFEB -> Key.MetaLeft
        0xFFE8, 0xFFEC -> Key.MetaRight
        0xFFE9 -> Key.AltLeft
        0xFFEA, 0xFE03 -> Key.AltRight

        // XF86 media / browser keys
        0x1008FF11 -> Key.VolumeDown
        0x1008FF12 -> Key.VolumeMute
        0x1008FF13 -> Key.VolumeUp
        0x1008FF14 -> Key.MediaPlayPause
        0x1008FF15 -> Key.MediaStop
        0x1008FF16 -> Key.MediaPrevious
        0x1008FF17 -> Key.MediaNext
        0x1008FF26 -> Key.Back
        0x1008FF27 -> Key.Forward
        0x1008FF57 -> Key.Copy
        0x1008FF58 -> Key.Cut
        0x1008FF6D -> Key.Paste

        else -> Key.Unknown
    }
}

private fun mapAsciiLetter(offset: Int): Key = when (offset) {
    0 -> Key.A; 1 -> Key.B; 2 -> Key.C; 3 -> Key.D; 4 -> Key.E
    5 -> Key.F; 6 -> Key.G; 7 -> Key.H; 8 -> Key.I; 9 -> Key.J
    10 -> Key.K; 11 -> Key.L; 12 -> Key.M; 13 -> Key.N; 14 -> Key.O
    15 -> Key.P; 16 -> Key.Q; 17 -> Key.R; 18 -> Key.S; 19 -> Key.T
    20 -> Key.U; 21 -> Key.V; 22 -> Key.W; 23 -> Key.X; 24 -> Key.Y
    25 -> Key.Z
    else -> Key.Unknown
}

/**
 * Fallback Linux evdev keycode mapping (used if libxkbcommon.so.0 is unavailable).
 */
internal fun mapEvdevKeycodeToComposeKey(evdevCode: Int): Key = when (evdevCode) {
    1 -> Key.Escape
    2 -> Key.One; 3 -> Key.Two; 4 -> Key.Three; 5 -> Key.Four; 6 -> Key.Five
    7 -> Key.Six; 8 -> Key.Seven; 9 -> Key.Eight; 10 -> Key.Nine; 11 -> Key.Zero
    12 -> Key.Minus; 13 -> Key.Equals; 14 -> Key.Backspace; 15 -> Key.Tab
    16 -> Key.Q; 17 -> Key.W; 18 -> Key.E; 19 -> Key.R; 20 -> Key.T
    21 -> Key.Y; 22 -> Key.U; 23 -> Key.I; 24 -> Key.O; 25 -> Key.P
    26 -> Key.LeftBracket; 27 -> Key.RightBracket; 28 -> Key.Enter; 29 -> Key.CtrlLeft
    30 -> Key.A; 31 -> Key.S; 32 -> Key.D; 33 -> Key.F; 34 -> Key.G
    35 -> Key.H; 36 -> Key.J; 37 -> Key.K; 38 -> Key.L; 39 -> Key.Semicolon
    40 -> Key.Apostrophe; 41 -> Key.Grave; 42 -> Key.ShiftLeft; 43 -> Key.Backslash
    44 -> Key.Z; 45 -> Key.X; 46 -> Key.C; 47 -> Key.V; 48 -> Key.B
    49 -> Key.N; 50 -> Key.M; 51 -> Key.Comma; 52 -> Key.Period; 53 -> Key.Slash
    54 -> Key.ShiftRight; 55 -> Key.NumPadMultiply; 56 -> Key.AltLeft; 57 -> Key.Spacebar
    58 -> Key.CapsLock
    59 -> Key.F1; 60 -> Key.F2; 61 -> Key.F3; 62 -> Key.F4; 63 -> Key.F5; 64 -> Key.F6
    65 -> Key.F7; 66 -> Key.F8; 67 -> Key.F9; 68 -> Key.F10
    69 -> Key.NumLock; 70 -> Key.ScrollLock
    87 -> Key.F11; 88 -> Key.F12
    96 -> Key.NumPadEnter; 97 -> Key.CtrlRight; 100 -> Key.AltRight
    102 -> Key.MoveHome; 103 -> Key.DirectionUp; 104 -> Key.PageUp
    105 -> Key.DirectionLeft; 106 -> Key.DirectionRight; 107 -> Key.MoveEnd
    108 -> Key.DirectionDown; 109 -> Key.PageDown; 110 -> Key.Insert; 111 -> Key.Delete
    125 -> Key.MetaLeft; 126 -> Key.MetaRight
    else -> Key.Unknown
}

internal fun createLinuxKeyEvent(
    key: Key,
    type: KeyEventType,
    codePoint: Int,
    modifiers: PointerKeyboardModifiers,
): KeyEvent = KeyEvent(
    nativeKeyEvent = InternalKeyEvent(
        key = key,
        type = type,
        codePoint = codePoint,
        modifiers = modifiers,
        nativeEvent = null,
    )
)

internal sealed class XkbComposeResult {
    data object Nothing : XkbComposeResult()
    data object Composing : XkbComposeResult()
    data object Cancelled : XkbComposeResult()
    data class Composed(val keysym: UInt, val text: String) : XkbComposeResult()
}

internal class XkbComposeStateHolder(
    private val api: XkbCommonApi,
    private val table: COpaquePointer,
    private val state: COpaquePointer,
) {
    fun feed(keysym: UInt): XkbComposeResult {
        val feedFn = api.xkbComposeStateFeed ?: return XkbComposeResult.Nothing
        val statusFn = api.xkbComposeStateGetStatus ?: return XkbComposeResult.Nothing
        val resetFn = api.xkbComposeStateReset
        val feedResult = feedFn(state, keysym)
        if (feedResult == XkbCommonApi.XKB_COMPOSE_FEED_IGNORED) {
            return XkbComposeResult.Nothing
        }
        return when (statusFn(state)) {
            XkbCommonApi.XKB_COMPOSE_COMPOSING -> XkbComposeResult.Composing
            XkbCommonApi.XKB_COMPOSE_CANCELLED -> {
                resetFn?.invoke(state)
                XkbComposeResult.Cancelled
            }
            XkbCommonApi.XKB_COMPOSE_COMPOSED -> {
                val composedSym = api.xkbComposeStateGetOneSym?.invoke(state) ?: 0u
                val text = readComposedUtf8()
                resetFn?.invoke(state)
                XkbComposeResult.Composed(composedSym, text)
            }
            else -> XkbComposeResult.Nothing
        }
    }

    private fun readComposedUtf8(): String {
        val utf8Fn = api.xkbComposeStateGetUtf8 ?: return ""
        return memScoped {
            val buf = allocArray<ByteVar>(64)
            val len = utf8Fn(state, buf, 64uL)
            if (len <= 0) {
                ""
            } else if (len < 64) {
                val bytes = ByteArray(len) { idx -> buf[idx] }
                bytes.decodeToString()
            } else {
                val bigSize = len + 1
                val big = allocArray<ByteVar>(bigSize)
                val actual = utf8Fn(state, big, bigSize.toULong()).coerceIn(0, len)
                val bytes = ByteArray(actual) { idx -> big[idx] }
                bytes.decodeToString()
            }
        }
    }

    fun reset() {
        api.xkbComposeStateReset?.invoke(state)
    }

    fun dispose() {
        api.xkbComposeStateUnref?.invoke(state)
        api.xkbComposeTableUnref?.invoke(table)
    }
}

internal class XkbCommonApi private constructor(
    val xkbContextNew: CPointer<CFunction<(Int) -> COpaquePointer?>>,
    val xkbContextUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val xkbKeymapNewFromNames: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, Int) -> COpaquePointer?>>,
    val xkbKeymapNewFromString: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, Int, Int) -> COpaquePointer?>>,
    val xkbKeymapUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val xkbStateNew: CPointer<CFunction<(COpaquePointer?) -> COpaquePointer?>>,
    val xkbStateUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val xkbStateUpdateMask: CPointer<CFunction<(COpaquePointer?, UInt, UInt, UInt, UInt, UInt, UInt) -> Int>>,
    val xkbStateUpdateKey: CPointer<CFunction<(COpaquePointer?, UInt, Int) -> Int>>,
    val xkbStateKeyGetOneSym: CPointer<CFunction<(COpaquePointer?, UInt) -> UInt>>,
    val xkbStateKeyGetUtf32: CPointer<CFunction<(COpaquePointer?, UInt) -> UInt>>,
    val xkbStateModNameIsActive: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, Int) -> Int>>,
    val xkbKeysymToUtf32: CPointer<CFunction<(UInt) -> UInt>>?,
    val xkbComposeTableNewFromLocale: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, Int) -> COpaquePointer?>>?,
    val xkbComposeTableUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>?,
    val xkbComposeStateNew: CPointer<CFunction<(COpaquePointer?, Int) -> COpaquePointer?>>?,
    val xkbComposeStateUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>?,
    val xkbComposeStateFeed: CPointer<CFunction<(COpaquePointer?, UInt) -> Int>>?,
    val xkbComposeStateReset: CPointer<CFunction<(COpaquePointer?) -> Unit>>?,
    val xkbComposeStateGetStatus: CPointer<CFunction<(COpaquePointer?) -> Int>>?,
    val xkbComposeStateGetUtf8: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, ULong) -> Int>>?,
    val xkbComposeStateGetOneSym: CPointer<CFunction<(COpaquePointer?,) -> UInt>>?,
) {
    companion object {
        const val XKB_KEYMAP_FORMAT_TEXT_V1 = 1
        const val XKB_STATE_MODS_EFFECTIVE = 1 shl 3
        const val XKB_COMPOSE_NOTHING = 0
        const val XKB_COMPOSE_COMPOSING = 1
        const val XKB_COMPOSE_COMPOSED = 2
        const val XKB_COMPOSE_CANCELLED = 3
        const val XKB_COMPOSE_FEED_IGNORED = 0
        const val XKB_COMPOSE_FEED_ACCEPTED = 1

        fun loadOrNull(): XkbCommonApi? {
            val lib = dlopen("libxkbcommon.so.0", RTLD_LAZY or RTLD_LOCAL)
                ?: dlopen("libxkbcommon.so", RTLD_LAZY or RTLD_LOCAL)
                ?: return null
            val ctxNew = dlsym(lib, "xkb_context_new")?.reinterpret<CFunction<(Int) -> COpaquePointer?>>() ?: return null
            val ctxUnref = dlsym(lib, "xkb_context_unref")?.reinterpret<CFunction<(COpaquePointer?) -> Unit>>() ?: return null
            val kmNames = dlsym(lib, "xkb_keymap_new_from_names")?.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, Int) -> COpaquePointer?>>() ?: return null
            val kmStr = dlsym(lib, "xkb_keymap_new_from_string")?.reinterpret<CFunction<(COpaquePointer?, CPointer<ByteVar>?, Int, Int) -> COpaquePointer?>>() ?: return null
            val kmUnref = dlsym(lib, "xkb_keymap_unref")?.reinterpret<CFunction<(COpaquePointer?) -> Unit>>() ?: return null
            val stNew = dlsym(lib, "xkb_state_new")?.reinterpret<CFunction<(COpaquePointer?) -> COpaquePointer?>>() ?: return null
            val stUnref = dlsym(lib, "xkb_state_unref")?.reinterpret<CFunction<(COpaquePointer?) -> Unit>>() ?: return null
            val stMask = dlsym(lib, "xkb_state_update_mask")?.reinterpret<CFunction<(COpaquePointer?, UInt, UInt, UInt, UInt, UInt, UInt) -> Int>>() ?: return null
            val stKey = dlsym(lib, "xkb_state_update_key")?.reinterpret<CFunction<(COpaquePointer?, UInt, Int) -> Int>>() ?: return null
            val stSym = dlsym(lib, "xkb_state_key_get_one_sym")?.reinterpret<CFunction<(COpaquePointer?, UInt) -> UInt>>() ?: return null
            val stUtf32 = dlsym(lib, "xkb_state_key_get_utf32")?.reinterpret<CFunction<(COpaquePointer?, UInt) -> UInt>>() ?: return null
            val stMod = dlsym(lib, "xkb_state_mod_name_is_active")?.reinterpret<CFunction<(COpaquePointer?, CPointer<ByteVar>?, Int) -> Int>>() ?: return null
            return XkbCommonApi(
                xkbContextNew = ctxNew,
                xkbContextUnref = ctxUnref,
                xkbKeymapNewFromNames = kmNames,
                xkbKeymapNewFromString = kmStr,
                xkbKeymapUnref = kmUnref,
                xkbStateNew = stNew,
                xkbStateUnref = stUnref,
                xkbStateUpdateMask = stMask,
                xkbStateUpdateKey = stKey,
                xkbStateKeyGetOneSym = stSym,
                xkbStateKeyGetUtf32 = stUtf32,
                xkbStateModNameIsActive = stMod,
                xkbKeysymToUtf32 = dlsym(lib, "xkb_keysym_to_utf32")?.reinterpret(),
                xkbComposeTableNewFromLocale = dlsym(lib, "xkb_compose_table_new_from_locale")?.reinterpret(),
                xkbComposeTableUnref = dlsym(lib, "xkb_compose_table_unref")?.reinterpret(),
                xkbComposeStateNew = dlsym(lib, "xkb_compose_state_new")?.reinterpret(),
                xkbComposeStateUnref = dlsym(lib, "xkb_compose_state_unref")?.reinterpret(),
                xkbComposeStateFeed = dlsym(lib, "xkb_compose_state_feed")?.reinterpret(),
                xkbComposeStateReset = dlsym(lib, "xkb_compose_state_reset")?.reinterpret(),
                xkbComposeStateGetStatus = dlsym(lib, "xkb_compose_state_get_status")?.reinterpret(),
                xkbComposeStateGetUtf8 = dlsym(lib, "xkb_compose_state_get_utf8")?.reinterpret(),
                xkbComposeStateGetOneSym = dlsym(lib, "xkb_compose_state_get_one_sym")?.reinterpret(),
            )
        }
    }

    fun createComposeState(context: COpaquePointer, preferredLocale: String? = null): XkbComposeStateHolder? {
        val newTable = xkbComposeTableNewFromLocale ?: return null
        val newState = xkbComposeStateNew ?: return null
        val locales = buildList {
            preferredLocale?.takeIf { it.isNotBlank() }?.let { add(it) }
            getenv("LC_ALL")?.toKString()?.takeIf { it.isNotBlank() }?.let { add(it) }
            getenv("LC_CTYPE")?.toKString()?.takeIf { it.isNotBlank() }?.let { add(it) }
            getenv("LANG")?.toKString()?.takeIf { it.isNotBlank() }?.let { add(it) }
            add("en_US.UTF-8")
            add("C.UTF-8")
            add("C")
        }.distinct()
        val table = memScoped {
            var found: COpaquePointer? = null
            for (loc in locales) {
                found = newTable(context, loc.cstr.ptr, 0)
                if (found != null) break
            }
            found
        } ?: return null
        val state = newState(table, 0)
        if (state == null) {
            xkbComposeTableUnref?.invoke(table)
            return null
        }
        return XkbComposeStateHolder(this, table, state)
    }

    fun readModifiers(state: COpaquePointer): PointerKeyboardModifiers = memScoped {
        fun active(name: String): Boolean =
            xkbStateModNameIsActive(state, name.cstr.ptr, XKB_STATE_MODS_EFFECTIVE) > 0
        PointerKeyboardModifiers(
            isCtrlPressed = active("Control"),
            isShiftPressed = active("Shift"),
            isAltPressed = active("Mod1"),
            isMetaPressed = active("Mod4"),
            isCapsLockOn = active("Lock"),
            isNumLockOn = active("Mod2"),
        )
    }
}

internal fun firstUnicodeCodePoint(text: String): Int {
    if (text.isEmpty()) return 0
    val first = text[0]
    if (first.isHighSurrogate() && text.length >= 2 && text[1].isLowSurrogate()) {
        val high = first.code - 0xD800
        val low = text[1].code - 0xDC00
        return 0x10000 + (high shl 10) + low
    }
    return first.code
}

internal fun hasSingleUnicodeCodePoint(text: String): Boolean {
    if (text.isEmpty()) return false
    if (text.length == 1) return !text[0].isSurrogate()
    if (text.length == 2) return text[0].isHighSurrogate() && text[1].isLowSurrogate()
    return false
}
