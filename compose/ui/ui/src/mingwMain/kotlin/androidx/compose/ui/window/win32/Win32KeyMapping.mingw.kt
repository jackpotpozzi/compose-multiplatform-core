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

package androidx.compose.ui.window.win32

import androidx.compose.ui.input.key.InternalKeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import platform.windows.GetKeyState
import platform.windows.MAPVK_VSC_TO_VK_EX
import platform.windows.MapVirtualKeyW
import platform.windows.VK_ADD
import platform.windows.VK_APPS
import platform.windows.VK_BACK
import platform.windows.VK_BROWSER_BACK
import platform.windows.VK_BROWSER_FORWARD
import platform.windows.VK_BROWSER_SEARCH
import platform.windows.VK_CAPITAL
import platform.windows.VK_CLEAR
import platform.windows.VK_CONTROL
import platform.windows.VK_DECIMAL
import platform.windows.VK_DELETE
import platform.windows.VK_DIVIDE
import platform.windows.VK_DOWN
import platform.windows.VK_END
import platform.windows.VK_ESCAPE
import platform.windows.VK_F1
import platform.windows.VK_F10
import platform.windows.VK_F11
import platform.windows.VK_F12
import platform.windows.VK_F2
import platform.windows.VK_F3
import platform.windows.VK_F4
import platform.windows.VK_F5
import platform.windows.VK_F6
import platform.windows.VK_F7
import platform.windows.VK_F8
import platform.windows.VK_F9
import platform.windows.VK_HELP
import platform.windows.VK_HOME
import platform.windows.VK_INSERT
import platform.windows.VK_LCONTROL
import platform.windows.VK_LEFT
import platform.windows.VK_LMENU
import platform.windows.VK_LSHIFT
import platform.windows.VK_LWIN
import platform.windows.VK_MEDIA_NEXT_TRACK
import platform.windows.VK_MEDIA_PLAY_PAUSE
import platform.windows.VK_MEDIA_PREV_TRACK
import platform.windows.VK_MEDIA_STOP
import platform.windows.VK_MENU
import platform.windows.VK_MULTIPLY
import platform.windows.VK_NEXT
import platform.windows.VK_NUMLOCK
import platform.windows.VK_NUMPAD0
import platform.windows.VK_NUMPAD1
import platform.windows.VK_NUMPAD2
import platform.windows.VK_NUMPAD3
import platform.windows.VK_NUMPAD4
import platform.windows.VK_NUMPAD5
import platform.windows.VK_NUMPAD6
import platform.windows.VK_NUMPAD7
import platform.windows.VK_NUMPAD8
import platform.windows.VK_NUMPAD9
import platform.windows.VK_OEM_1
import platform.windows.VK_OEM_2
import platform.windows.VK_OEM_3
import platform.windows.VK_OEM_4
import platform.windows.VK_OEM_5
import platform.windows.VK_OEM_6
import platform.windows.VK_OEM_7
import platform.windows.VK_OEM_COMMA
import platform.windows.VK_OEM_MINUS
import platform.windows.VK_OEM_PERIOD
import platform.windows.VK_OEM_PLUS
import platform.windows.VK_PAUSE
import platform.windows.VK_PRIOR
import platform.windows.VK_RCONTROL
import platform.windows.VK_RETURN
import platform.windows.VK_RIGHT
import platform.windows.VK_RMENU
import platform.windows.VK_RSHIFT
import platform.windows.VK_RWIN
import platform.windows.VK_SCROLL
import platform.windows.VK_SHIFT
import platform.windows.VK_SNAPSHOT
import platform.windows.VK_SPACE
import platform.windows.VK_SUBTRACT
import platform.windows.VK_TAB
import platform.windows.VK_UP
import platform.windows.VK_VOLUME_DOWN
import platform.windows.VK_VOLUME_MUTE
import platform.windows.VK_VOLUME_UP

internal fun currentWin32KeyboardModifiers(): PointerKeyboardModifiers {
    fun isDown(vk: Int): Boolean = (GetKeyState(vk).toInt() and 0x8000) != 0
    fun isToggled(vk: Int): Boolean = (GetKeyState(vk).toInt() and 0x0001) != 0
    return PointerKeyboardModifiers(
        isCtrlPressed = isDown(VK_CONTROL),
        isMetaPressed = isDown(VK_LWIN) || isDown(VK_RWIN),
        isAltPressed = isDown(VK_MENU),
        isShiftPressed = isDown(VK_SHIFT),
        isCapsLockOn = isToggled(VK_CAPITAL),
        isNumLockOn = isToggled(VK_NUMLOCK),
        isScrollLockOn = isToggled(VK_SCROLL),
    )
}

internal fun mapWin32VirtualKey(vk: Int, lParam: Long): Key {
    val isExtended = ((lParam shr 24) and 1L) != 0L
    val scanCode = ((lParam shr 16) and 0xFFL).toUInt()
    val resolvedVk = when (vk) {
        VK_SHIFT -> MapVirtualKeyW(scanCode, MAPVK_VSC_TO_VK_EX.toUInt()).toInt().takeIf { it != 0 } ?: VK_LSHIFT
        VK_CONTROL -> if (isExtended) VK_RCONTROL else VK_LCONTROL
        VK_MENU -> if (isExtended) VK_RMENU else VK_LMENU
        else -> vk
    }

    return when (resolvedVk) {
        0x30 -> Key.Zero
        0x31 -> Key.One
        0x32 -> Key.Two
        0x33 -> Key.Three
        0x34 -> Key.Four
        0x35 -> Key.Five
        0x36 -> Key.Six
        0x37 -> Key.Seven
        0x38 -> Key.Eight
        0x39 -> Key.Nine
        0x41 -> Key.A
        0x42 -> Key.B
        0x43 -> Key.C
        0x44 -> Key.D
        0x45 -> Key.E
        0x46 -> Key.F
        0x47 -> Key.G
        0x48 -> Key.H
        0x49 -> Key.I
        0x4A -> Key.J
        0x4B -> Key.K
        0x4C -> Key.L
        0x4D -> Key.M
        0x4E -> Key.N
        0x4F -> Key.O
        0x50 -> Key.P
        0x51 -> Key.Q
        0x52 -> Key.R
        0x53 -> Key.S
        0x54 -> Key.T
        0x55 -> Key.U
        0x56 -> Key.V
        0x57 -> Key.W
        0x58 -> Key.X
        0x59 -> Key.Y
        0x5A -> Key.Z

        VK_BACK -> Key.Backspace
        VK_TAB -> Key.Tab
        VK_CLEAR -> Key.Clear
        VK_RETURN -> if (isExtended) Key.NumPadEnter else Key.Enter
        VK_LSHIFT -> Key.ShiftLeft
        VK_RSHIFT -> Key.ShiftRight
        VK_LCONTROL -> Key.CtrlLeft
        VK_RCONTROL -> Key.CtrlRight
        VK_LMENU -> Key.AltLeft
        VK_RMENU -> Key.AltRight
        VK_LWIN -> Key.MetaLeft
        VK_RWIN -> Key.MetaRight
        VK_PAUSE -> Key.Break
        VK_CAPITAL -> Key.CapsLock
        VK_ESCAPE -> Key.Escape
        VK_SPACE -> Key.Spacebar
        VK_PRIOR -> if (isExtended) Key.PageUp else Key.NumPadPageUp
        VK_NEXT -> if (isExtended) Key.PageDown else Key.NumPadPageDown
        VK_END -> if (isExtended) Key.MoveEnd else Key.NumPadMoveEnd
        VK_HOME -> if (isExtended) Key.MoveHome else Key.NumPadMoveHome
        VK_LEFT -> if (isExtended) Key.DirectionLeft else Key.NumPadDirectionLeft
        VK_UP -> if (isExtended) Key.DirectionUp else Key.NumPadDirectionUp
        VK_RIGHT -> if (isExtended) Key.DirectionRight else Key.NumPadDirectionRight
        VK_DOWN -> if (isExtended) Key.DirectionDown else Key.NumPadDirectionDown
        VK_SNAPSHOT -> Key.PrintScreen
        VK_INSERT -> if (isExtended) Key.Insert else Key.NumPadInsert
        VK_DELETE -> if (isExtended) Key.Delete else Key.NumPadDelete
        VK_HELP -> Key.Help
        VK_APPS -> Key.Menu
        VK_NUMLOCK -> Key.NumLock
        VK_SCROLL -> Key.ScrollLock

        VK_NUMPAD0 -> Key.NumPad0
        VK_NUMPAD1 -> Key.NumPad1
        VK_NUMPAD2 -> Key.NumPad2
        VK_NUMPAD3 -> Key.NumPad3
        VK_NUMPAD4 -> Key.NumPad4
        VK_NUMPAD5 -> Key.NumPad5
        VK_NUMPAD6 -> Key.NumPad6
        VK_NUMPAD7 -> Key.NumPad7
        VK_NUMPAD8 -> Key.NumPad8
        VK_NUMPAD9 -> Key.NumPad9
        VK_MULTIPLY -> Key.NumPadMultiply
        VK_ADD -> Key.NumPadAdd
        VK_SUBTRACT -> Key.NumPadSubtract
        VK_DECIMAL -> Key.NumPadDot
        VK_DIVIDE -> Key.NumPadDivide

        VK_F1 -> Key.F1
        VK_F2 -> Key.F2
        VK_F3 -> Key.F3
        VK_F4 -> Key.F4
        VK_F5 -> Key.F5
        VK_F6 -> Key.F6
        VK_F7 -> Key.F7
        VK_F8 -> Key.F8
        VK_F9 -> Key.F9
        VK_F10 -> Key.F10
        VK_F11 -> Key.F11
        VK_F12 -> Key.F12

        VK_OEM_1 -> Key.Semicolon
        VK_OEM_PLUS -> Key.Equals
        VK_OEM_COMMA -> Key.Comma
        VK_OEM_MINUS -> Key.Minus
        VK_OEM_PERIOD -> Key.Period
        VK_OEM_2 -> Key.Slash
        VK_OEM_3 -> Key.Grave
        VK_OEM_4 -> Key.LeftBracket
        VK_OEM_5 -> Key.Backslash
        VK_OEM_6 -> Key.RightBracket
        VK_OEM_7 -> Key.Apostrophe

        VK_BROWSER_BACK -> Key.Back
        VK_BROWSER_FORWARD -> Key.Forward
        VK_BROWSER_SEARCH -> Key.Search
        VK_VOLUME_MUTE -> Key.VolumeMute
        VK_VOLUME_DOWN -> Key.VolumeDown
        VK_VOLUME_UP -> Key.VolumeUp
        VK_MEDIA_NEXT_TRACK -> Key.MediaNext
        VK_MEDIA_PREV_TRACK -> Key.MediaPrevious
        VK_MEDIA_STOP -> Key.MediaStop
        VK_MEDIA_PLAY_PAUSE -> Key.MediaPlayPause

        else -> Key.Unknown
    }
}

internal fun createWin32KeyEvent(
    key: Key,
    type: KeyEventType,
    codePoint: Int = 0,
    modifiers: PointerKeyboardModifiers = currentWin32KeyboardModifiers(),
): KeyEvent = KeyEvent(
    nativeKeyEvent = InternalKeyEvent(
        key = key,
        type = type,
        codePoint = codePoint,
        modifiers = modifiers,
        nativeEvent = null,
    )
)
