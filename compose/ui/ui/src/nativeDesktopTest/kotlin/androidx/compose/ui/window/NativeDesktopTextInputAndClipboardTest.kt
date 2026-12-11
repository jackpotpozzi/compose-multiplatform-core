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

@file:OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)

package androidx.compose.ui.window

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.createPlatformClipboard
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.CommitTextCommand
import androidx.compose.ui.text.input.EditCommand
import androidx.compose.ui.text.input.FinishComposingTextCommand
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.ImeOptions
import androidx.compose.ui.text.input.SetComposingTextCommand
import androidx.compose.ui.text.input.TextEditingScope
import androidx.compose.ui.text.input.TextEditorState
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

private fun pumpMainDispatcherAndRender(
    window: ComposeWindow? = null,
    turns: Int = 4,
) {
    repeat(turns) {
        if (window != null) {
            window.windowCallbacks.onNeedRender(NativeDesktopPlatform.monotonicTimeNanos())
        }
        var flushed = false
        NativeDesktopPlatform.mainDispatcher.dispatch(
            EmptyCoroutineContext,
            Runnable { flushed = true },
        )
        NativeDesktopPlatform.runEventLoop { !flushed }
    }
}

class NativeDesktopTextInputAndClipboardTest {

    @Test
    fun btf2TypingSelectionAndClipboardShortcuts() = runBlocking {
        val clipboard = createPlatformClipboard()
        val window = ComposeWindow(
            initialTitle = "BTF2ShortcutsTest",
            initialWidthPx = 400,
            initialHeightPx = 120,
            undecorated = true,
        )
        val state = TextFieldState()
        try {
            clipboard.setClipEntry(null)
            window.setContent {
                val focusRequester = remember { FocusRequester() }
                Box(Modifier.fillMaxSize()) {
                    BasicTextField(
                        state = state,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(focusRequester),
                    )
                }
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            }

            pumpMainDispatcherAndRender(window, turns = 6)
            assertTrue(
                window.inputMethodService2.isActive,
                "Expected NativeDesktopTextInputService2 session to start when BTF2 gains focus",
            )

            // Type "Hello"
            for (ch in "Hello") {
                val consumed = window.windowCallbacks.onKeyEvent(
                    KeyEvent(
                        key = Key.Unknown,
                        type = KeyEventType.KeyDown,
                        codePoint = ch.code,
                    )
                )
                assertTrue(consumed, "Expected typed char '$ch' to be consumed by BasicTextField")
            }
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("Hello", state.text.toString())
            assertEquals(TextRange(5), state.selection)

            // Shift+Left twice to select "lo"
            repeat(2) {
                window.windowCallbacks.onKeyEvent(
                    KeyEvent(
                        key = Key.DirectionLeft,
                        type = KeyEventType.KeyDown,
                        isShiftPressed = true,
                    )
                )
            }
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals(3, state.selection.min)
            assertEquals(5, state.selection.max)

            // Ctrl+A selects all
            window.windowCallbacks.onKeyEvent(
                KeyEvent(key = Key.A, type = KeyEventType.KeyDown, isCtrlPressed = true)
            )
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals(TextRange(0, 5), state.selection)

            // Ctrl+C copies "Hello" to platform clipboard
            window.windowCallbacks.onKeyEvent(
                KeyEvent(key = Key.C, type = KeyEventType.KeyDown, isCtrlPressed = true)
            )
            pumpMainDispatcherAndRender(window, turns = 4)
            assertEquals("Hello", clipboard.getClipEntry()?.getPlainText())

            // Ctrl+X cuts "Hello"
            window.windowCallbacks.onKeyEvent(
                KeyEvent(key = Key.X, type = KeyEventType.KeyDown, isCtrlPressed = true)
            )
            pumpMainDispatcherAndRender(window, turns = 4)
            assertEquals("", state.text.toString())
            assertEquals("Hello", clipboard.getClipEntry()?.getPlainText())

            // Ctrl+V twice pastes "HelloHello"
            window.windowCallbacks.onKeyEvent(
                KeyEvent(key = Key.V, type = KeyEventType.KeyDown, isCtrlPressed = true)
            )
            pumpMainDispatcherAndRender(window, turns = 4)
            window.windowCallbacks.onKeyEvent(
                KeyEvent(key = Key.V, type = KeyEventType.KeyDown, isCtrlPressed = true)
            )
            pumpMainDispatcherAndRender(window, turns = 4)
            assertEquals("HelloHello", state.text.toString())
        } finally {
            clipboard.setClipEntry(null)
            window.dispose()
        }
    }

    @Test
    fun btf2ImePreeditCommitCancelAndCursorMoveAutoFinish() {
        val window = ComposeWindow(
            initialTitle = "BTF2ImeTest",
            initialWidthPx = 400,
            initialHeightPx = 120,
            undecorated = true,
        )
        val state = TextFieldState()
        try {
            window.setContent {
                val focusRequester = remember { FocusRequester() }
                Box(Modifier.fillMaxSize()) {
                    BasicTextField(
                        state = state,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(focusRequester),
                    )
                }
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            }

            pumpMainDispatcherAndRender(window, turns = 6)
            assertTrue(window.inputMethodService2.isActive)

            // 1. Preedit at end
            window.windowCallbacks.onImePreeditText("nihao", 5)
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("nihao", state.text.toString())
            assertEquals(TextRange(0, 5), state.composition)
            assertEquals(TextRange(5), state.selection)

            // 2. Preedit update with mid-composition cursor
            window.windowCallbacks.onImePreeditText("nihaoma", 4)
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("nihaoma", state.text.toString())
            assertEquals(TextRange(0, 7), state.composition)
            assertEquals(TextRange(4), state.selection)

            // 3. Commit replaces active composition
            window.windowCallbacks.onImeCommitText("你好")
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("你好", state.text.toString())
            assertNull(state.composition)
            assertEquals(TextRange(2), state.selection)

            // 4. Preedit + explicit cancel clears uncommitted preedit
            window.windowCallbacks.onImePreeditText("temp", 4)
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("你好temp", state.text.toString())
            assertEquals(TextRange(2, 6), state.composition)

            window.windowCallbacks.onImeCancelComposition()
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("你好", state.text.toString())
            assertNull(state.composition)

            // 5. Empty preedit string also cancels uncommitted preedit
            window.windowCallbacks.onImePreeditText("wip", 3)
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("你好wip", state.text.toString())
            window.windowCallbacks.onImePreeditText("", 0)
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("你好", state.text.toString())
            assertNull(state.composition)

            // 6. Moving selection away during composition auto-finishes composition
            window.windowCallbacks.onImePreeditText("abc", 3)
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("你好abc", state.text.toString())
            assertEquals(TextRange(2, 5), state.composition)

            state.edit { selection = TextRange(0) }
            Snapshot.sendApplyNotifications()
            pumpMainDispatcherAndRender(window, turns = 4)
            assertEquals("你好abc", state.text.toString())
            assertNull(state.composition, "Moving cursor must auto-finish active composition")
        } finally {
            window.dispose()
        }
    }

    @Test
    fun btf2EmojiSupplementaryCodePointsAndImeAction() {
        val window = ComposeWindow(
            initialTitle = "BTF2EmojiImeActionTest",
            initialWidthPx = 400,
            initialHeightPx = 120,
            undecorated = true,
        )
        val state = TextFieldState()
        var keyboardActionInvocations = 0
        try {
            window.setContent {
                val focusRequester = remember { FocusRequester() }
                Box(Modifier.fillMaxSize()) {
                    BasicTextField(
                        state = state,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        onKeyboardAction = { keyboardActionInvocations++ },
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(focusRequester),
                    )
                }
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            }

            pumpMainDispatcherAndRender(window, turns = 6)
            assertTrue(window.inputMethodService2.isActive)
            assertEquals(ImeAction.Search, window.inputMethodService2.currentImeOptions?.imeAction)

            // Supplementary Unicode code points via KeyEvent (😀 U+1F600 and 🚀 U+1F680)
            window.windowCallbacks.onKeyEvent(
                KeyEvent(key = Key.Unknown, type = KeyEventType.KeyDown, codePoint = 0x1F600)
            )
            window.windowCallbacks.onKeyEvent(
                KeyEvent(key = Key.Unknown, type = KeyEventType.KeyDown, codePoint = 0x1F680)
            )
            // And emoji via IME commit
            window.windowCallbacks.onImeCommitText("🎉✨")
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals("😀🚀🎉✨", state.text.toString())

            // Direct ImeAction dispatch via NativeDesktopTextInputService2
            assertTrue(window.inputMethodService2.performImeAction())
            assertEquals(1, keyboardActionInvocations)

            // Enter key on single-line BTF2 also dispatches onKeyboardAction
            window.windowCallbacks.onKeyEvent(
                KeyEvent(key = Key.Enter, type = KeyEventType.KeyDown)
            )
            pumpMainDispatcherAndRender(window, turns = 2)
            assertEquals(2, keyboardActionInvocations)
        } finally {
            window.dispose()
        }
    }

    @Test
    fun textInputService2FocusedRectAndEndCompositionSuppression() {
        val rects = mutableListOf<List<Int>>()
        var endCompositionCalls = 0
        var enabledStates = mutableListOf<Boolean>()
        lateinit var service: NativeDesktopTextInputService2

        var textState by mutableStateOf("hi")
        var selectionState by mutableStateOf(TextRange(2))
        var compositionState by mutableStateOf<TextRange?>(null)
        var focusedRectState by mutableStateOf(Rect(10f, 20f, 12f, 44f))
        val dispatchedActions = mutableListOf<ImeAction>()

        service = NativeDesktopTextInputService2(
            onFocusedRectChanged = { x, y, w, h -> rects.add(listOf(x, y, w, h)) },
            onEndComposition = {
                endCompositionCalls++
                // Simulate Win32 ImmNotifyIME(CPS_COMPLETE) synchronously re-delivering
                // GCS_RESULTSTR for the just-finished composition: MUST NOT double-insert!
                service.commitText("comp")
            },
            onInputEnabledChanged = { enabledStates.add(it) },
        )

        val editorState = object : TextEditorState {
            override val selection: TextRange get() = selectionState
            override val composition: TextRange? get() = compositionState
            override val text: String get() = textState
            override val length: Int get() = textState.length
            override fun get(index: Int): Char = textState[index]
            override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
                textState.subSequence(startIndex, endIndex)
        }

        val request = object : PlatformTextInputMethodRequest {
            override val value: () -> TextFieldValue = {
                TextFieldValue(textState, selectionState, compositionState)
            }
            override val state: TextEditorState = editorState
            override val imeOptions: ImeOptions = ImeOptions(imeAction = ImeAction.Done)
            override val onEditCommand: (List<EditCommand>) -> Unit = {}
            override val onImeAction: ((ImeAction) -> Unit) = { dispatchedActions.add(it) }
            override val textLayoutResult: () -> TextLayoutResult? = { null }
            override val focusedRectInRoot: () -> Rect = { focusedRectState }
            override val textFieldRectInRoot: () -> Rect = { Rect(0f, 0f, 200f, 50f) }
            override val textClippingRectInRoot: () -> Rect? = { null }
            override val unclippedTextOffsetInRoot: () -> Offset? = { null }
            override val editText: (TextEditingScope.() -> Unit) -> Unit = { block ->
                val scope = object : TextEditingScope {
                    override fun deleteSurroundingTextInCodePoints(
                        lengthBeforeCursor: Int,
                        lengthAfterCursor: Int,
                    ) = Unit

                    override fun setSelection(start: Int, end: Int) {
                        selectionState = TextRange(
                            start.coerceIn(0, textState.length),
                            end.coerceIn(0, textState.length),
                        )
                    }

                    override fun commitText(text: CharSequence, newCursorPosition: Int) {
                        val range = compositionState ?: selectionState
                        textState = textState.replaceRange(range.min, range.max, text)
                        val cursor = (range.min + text.length).coerceIn(0, textState.length)
                        selectionState = TextRange(cursor)
                        compositionState = null
                    }

                    override fun setComposingRegion(start: Int, end: Int) {
                        compositionState = TextRange(start, end)
                    }

                    override fun setComposingText(text: CharSequence, newCursorPosition: Int) {
                        val range = compositionState ?: selectionState
                        textState = textState.replaceRange(range.min, range.max, text)
                        compositionState = if (text.isEmpty()) {
                            null
                        } else {
                            TextRange(range.min, range.min + text.length)
                        }
                        val cursor = (range.min + text.length).coerceIn(0, textState.length)
                        selectionState = TextRange(cursor)
                    }

                    override fun finishComposingText() {
                        compositionState = null
                    }
                }
                scope.block()
                Snapshot.sendApplyNotifications()
            }
        }

        val scope = CoroutineScope(NativeDesktopPlatform.mainDispatcher + SupervisorJob())
        val job = scope.launch {
            service.startInputMethod(request)
        }
        try {
            pumpMainDispatcherAndRender(turns = 3)
            assertTrue(service.isActive)
            assertEquals(listOf(true), enabledStates)
            assertTrue(rects.contains(listOf(10, 20, 2, 24)), "Expected initial IME cursor rect, got $rects")

            // Update focused rect and verify snapshotFlow delivers it
            focusedRectState = Rect(45f, 30f, 47f, 54f)
            Snapshot.sendApplyNotifications()
            pumpMainDispatcherAndRender(turns = 3)
            assertTrue(rects.contains(listOf(45, 30, 2, 24)), "Expected updated IME cursor rect, got $rects")

            // Start composing "comp", then move selection to 0 -> auto-finishes composition,
            // calls onEndComposition(), and suppresses the re-entrant commitText("comp").
            service.setComposingText("comp", 4)
            pumpMainDispatcherAndRender(turns = 3)
            assertEquals("hicomp", textState)
            assertEquals(TextRange(2, 6), compositionState)

            selectionState = TextRange(0)
            Snapshot.sendApplyNotifications()
            pumpMainDispatcherAndRender(turns = 4)
            assertNull(compositionState)
            assertEquals(1, endCompositionCalls)
            assertEquals("hicomp", textState, "Re-entrant commit during endComposition must not double-insert")

            // ImeAction dispatch
            assertTrue(service.performImeAction())
            assertEquals(listOf(ImeAction.Done), dispatchedActions)
        } finally {
            job.cancel()
            pumpMainDispatcherAndRender(turns = 2)
            scope.cancel()
        }
        assertFalse(service.isActive)
        assertEquals(listOf(true, false), enabledStates)
    }

    @Test
    fun richClipboardTextImagePngFilesAndClipMetadataRoundTrip() = runBlocking {
        registerSkikoComposeImplementation()
        val clipboard = createPlatformClipboard()
        try {
            // 1. Plain text + ClipMetadata
            val textEntry = ClipEntry.withPlainText("Compose Native Clipboard 🚀")
            assertEquals("Compose Native Clipboard 🚀", textEntry.getPlainText())
            assertTrue(textEntry.hasPlainText())
            assertFalse(textEntry.hasImage())
            assertFalse(textEntry.hasFiles())
            assertTrue(textEntry.clipMetadata.hasMimeType("text/plain"))
            assertTrue(textEntry.clipMetadata.hasMimeType("text/*"))
            assertFalse(textEntry.clipMetadata.hasMimeType("image/png"))
            assertNotNull(textEntry.clipMetadata.contentDescription)

            clipboard.setClipEntry(textEntry)
            val readTextEntry = clipboard.getClipEntry()
            assertNotNull(readTextEntry)
            assertEquals("Compose Native Clipboard 🚀", readTextEntry.getPlainText())
            assertTrue(readTextEntry.clipMetadata.hasMimeType("text/plain"))

            // 2. ImageBitmap / PNG round-trip + pixel verification
            val srcBitmap = ImageBitmap(16, 16, ImageBitmapConfig.Argb8888, hasAlpha = true)
            val canvas = Canvas(srcBitmap)
            canvas.drawRect(0f, 0f, 8f, 16f, Paint().apply { color = Color(0xFFFF0000) })
            canvas.drawRect(8f, 0f, 16f, 16f, Paint().apply { color = Color(0xFF00CC44) })

            val imgEntry = ClipEntry.withImageBitmap(srcBitmap)
            assertTrue(imgEntry.hasImage())
            assertTrue(imgEntry.clipMetadata.hasMimeType("image/png"))
            assertTrue(imgEntry.clipMetadata.hasMimeType("image/*"))
            assertNotNull(imgEntry.clipMetadata.contentDescription)
            val pngBytes = imgEntry.getImagePngBytes()
            assertNotNull(pngBytes)
            assertTrue(pngBytes.size > 32)
            assertEquals(0x89.toByte(), pngBytes[0])
            assertEquals(0x50.toByte(), pngBytes[1])

            clipboard.setClipEntry(ClipEntry.withImagePng(pngBytes))
            val readImgEntry = clipboard.getClipEntry()
            assertNotNull(readImgEntry, "Expected image ClipEntry from platform clipboard")
            assertTrue(readImgEntry.hasImage())
            assertTrue(readImgEntry.clipMetadata.hasMimeType("image/png"))
            val decoded = readImgEntry.getImageBitmap()
            assertNotNull(decoded)
            assertEquals(16, decoded.width)
            assertEquals(16, decoded.height)
            val pixels = IntArray(16 * 16)
            decoded.readPixels(pixels)
            assertEquals(0xFFFF0000.toInt(), pixels[4 * 16 + 2])
            assertEquals(0xFF00CC44.toInt(), pixels[4 * 16 + 12])

            // 3. Files list round-trip
            val sampleFiles = listOf("C:\\temp\\sample_a.txt", "C:\\temp\\sample_b.png")
            val filesEntry = ClipEntry.withFiles(sampleFiles)
            assertTrue(filesEntry.hasFiles())
            assertTrue(filesEntry.clipMetadata.hasMimeType("text/uri-list"))
            assertEquals(sampleFiles, filesEntry.getFiles())

            clipboard.setClipEntry(filesEntry)
            val readFilesEntry = clipboard.getClipEntry()
            assertNotNull(readFilesEntry)
            assertTrue(readFilesEntry.hasFiles())
            assertTrue(readFilesEntry.clipMetadata.hasMimeType("text/uri-list"))
            assertEquals(sampleFiles, readFilesEntry.getFiles())

            // 4. Clearing clipboard
            clipboard.setClipEntry(null)
            assertNull(clipboard.getClipEntry())
        } finally {
            clipboard.setClipEntry(null)
        }
    }

    @Test
    fun legacyTextInputServiceFallbackWhenBtf2Inactive() {
        val window = ComposeWindow(
            initialTitle = "LegacyImeFallbackTest",
            initialWidthPx = 200,
            initialHeightPx = 100,
            undecorated = true,
        )
        try {
            assertFalse(window.inputMethodService2.isActive)
            val receivedCommands = mutableListOf<EditCommand>()
            val receivedActions = mutableListOf<ImeAction>()
            window.legacyTextInputService.startInput(
                value = TextFieldValue("hi", TextRange(2)),
                imeOptions = ImeOptions(imeAction = ImeAction.Send),
                onEditCommand = { receivedCommands.addAll(it) },
                onImeActionPerformed = { receivedActions.add(it) },
            )
            assertTrue(window.legacyTextInputService.isActive)

            window.windowCallbacks.onImePreeditText("abc", 3)
            val setCmd = receivedCommands.last() as? SetComposingTextCommand
            assertNotNull(setCmd)
            assertEquals("abc", setCmd.text)
            assertEquals(1, setCmd.newCursorPosition)

            window.windowCallbacks.onImeCommitText("XYZ")
            val commitCmd = receivedCommands.last() as? CommitTextCommand
            assertNotNull(commitCmd)
            assertEquals("XYZ", commitCmd.text)

            window.legacyTextInputService.finishComposingText()
            assertTrue(receivedCommands.last() is FinishComposingTextCommand)

            assertTrue(window.legacyTextInputService.performImeAction())
            assertEquals(listOf(ImeAction.Send), receivedActions)
            window.legacyTextInputService.stopInput()
            assertFalse(window.legacyTextInputService.isActive)
        } finally {
            window.dispose()
        }
    }
}
