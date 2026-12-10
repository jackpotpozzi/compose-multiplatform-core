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

package androidx.compose.ui.input.pointer

enum class NativeDesktopCursorType {
    Default,
    Crosshair,
    Text,
    Hand,
    ResizeHorizontal,
    ResizeVertical,
    Move,
    Wait,
    NotAllowed,
    Custom,
}

data class NativeDesktopCursor(
    val type: NativeDesktopCursorType,
    val customId: Int = 0,
) : PointerIcon

fun PointerIcon(cursorId: Int): PointerIcon =
    NativeDesktopCursor(NativeDesktopCursorType.Custom, customId = cursorId)

internal actual val pointerIconDefault: PointerIcon =
    NativeDesktopCursor(NativeDesktopCursorType.Default)
internal actual val pointerIconCrosshair: PointerIcon =
    NativeDesktopCursor(NativeDesktopCursorType.Crosshair)
internal actual val pointerIconText: PointerIcon =
    NativeDesktopCursor(NativeDesktopCursorType.Text)
internal actual val pointerIconHand: PointerIcon =
    NativeDesktopCursor(NativeDesktopCursorType.Hand)
