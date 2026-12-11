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

package androidx.compose.ui.window

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.EditCommand
import androidx.compose.ui.text.input.FinishComposingTextCommand
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.ImeOptions
import androidx.compose.ui.text.input.PlatformTextInputService
import androidx.compose.ui.text.input.SetComposingTextCommand
import androidx.compose.ui.text.input.SetSelectionCommand
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.math.roundToInt

@Suppress("DEPRECATION")
internal class NativeDesktopTextInputService(
    private val onFocusedRectChanged: (x: Int, y: Int, width: Int, height: Int) -> Unit,
) : PlatformTextInputService {

    internal data class CurrentInput(
        var value: TextFieldValue,
        val imeOptions: ImeOptions,
        val onEditCommand: (List<EditCommand>) -> Unit,
        val onImeActionPerformed: (ImeAction) -> Unit,
    )

    private var currentInput: CurrentInput? = null

    val isActive: Boolean
        get() = currentInput != null

    override fun startInput(
        value: TextFieldValue,
        imeOptions: ImeOptions,
        onEditCommand: (List<EditCommand>) -> Unit,
        onImeActionPerformed: (ImeAction) -> Unit,
    ) {
        currentInput = CurrentInput(value, imeOptions, onEditCommand, onImeActionPerformed)
    }

    override fun stopInput() {
        currentInput = null
    }

    override fun showSoftwareKeyboard() {
        // Hardware keyboard desktop platform.
    }

    override fun hideSoftwareKeyboard() {
        // Hardware keyboard desktop platform.
    }

    override fun updateState(oldValue: TextFieldValue?, newValue: TextFieldValue) {
        currentInput?.value = newValue
    }

    override fun notifyFocusedRect(rect: Rect) {
        onFocusedRectChanged(
            rect.left.roundToInt(),
            rect.top.roundToInt(),
            rect.width.roundToInt().coerceAtLeast(1),
            rect.height.roundToInt().coerceAtLeast(1),
        )
    }

    fun commitText(text: String) {
        val input = currentInput ?: return
        if (text.isEmpty()) {
            input.onEditCommand(listOf(FinishComposingTextCommand()))
        } else {
            input.onEditCommand(listOf(CommitTextCommand(text, 1)))
        }
    }

    fun setComposingText(text: String, cursorPosition: Int = text.length) {
        val input = currentInput ?: return
        if (text.isEmpty()) {
            cancelComposition()
            return
        }
        val clampedCursor = cursorPosition.coerceIn(0, text.length)
        val commands = mutableListOf<EditCommand>(SetComposingTextCommand(text, 1))
        if (clampedCursor < text.length) {
            val compStart = (input.value.composition ?: input.value.selection).min
            commands.add(SetSelectionCommand(compStart + clampedCursor, compStart + clampedCursor))
        }
        input.onEditCommand(commands)
    }

    fun finishComposingText() {
        val input = currentInput ?: return
        input.onEditCommand(listOf(FinishComposingTextCommand()))
    }

    fun cancelComposition() {
        val input = currentInput ?: return
        if (input.value.composition != null) {
            input.onEditCommand(listOf(SetComposingTextCommand("", 1)))
        }
    }

    fun performImeAction(action: ImeAction? = null): Boolean {
        val input = currentInput ?: return false
        input.onImeActionPerformed(action ?: input.imeOptions.imeAction)
        return true
    }
}
