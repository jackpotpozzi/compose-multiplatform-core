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

@file:OptIn(ExperimentalComposeUiApi::class)

package androidx.compose.ui.window

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.ImeOptions
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Modern Compose text input service (`PlatformContext.startInputMethod`) backing
 * `BasicTextField(TextFieldState)` (BTF2) and `LegacyPlatformTextInputServiceAdapter`
 * on native desktop targets (Windows Win32 and Linux Wayland/X11).
 */
internal class NativeDesktopTextInputService2(
    private val onFocusedRectChanged: (x: Int, y: Int, width: Int, height: Int) -> Unit,
    private val onEndComposition: () -> Unit = {},
    private val onInputEnabledChanged: (Boolean) -> Unit = {},
) {
    private class InputMethodSession(
        val request: PlatformTextInputMethodRequest,
    ) {
        var imeComposingText: String = ""
        var expectedCursorOffsetInComposition: Int = 0
        var suppressPlatformEndEvents: Boolean = false
        var receivedEventDuringEnd: Boolean = false
        var pendingIgnoredCommitText: String? = null
        var lastRectX: Int = Int.MIN_VALUE
        var lastRectY: Int = Int.MIN_VALUE
        var lastRectW: Int = Int.MIN_VALUE
        var lastRectH: Int = Int.MIN_VALUE
    }

    private var currentSession: InputMethodSession? = null

    val isActive: Boolean
        get() = currentSession != null

    val currentImeOptions: ImeOptions?
        get() = currentSession?.request?.imeOptions

    val imeComposingText: String
        get() = currentSession?.imeComposingText ?: ""

    suspend fun startInputMethod(request: PlatformTextInputMethodRequest): Nothing {
        val parentContext = currentCoroutineContext()
        val sessionJob = Job(parentContext[Job])
        val sessionScope = CoroutineScope(parentContext + sessionJob)
        val session = InputMethodSession(request)
        try {
            startSession(sessionScope, session)
            suspendCancellableCoroutine<Nothing> { continuation ->
                continuation.invokeOnCancellation {
                    stopSession(session)
                    sessionJob.cancel()
                }
            }
        } finally {
            stopSession(session)
            sessionJob.cancel()
        }
    }

    private fun startSession(
        scope: CoroutineScope,
        session: InputMethodSession,
    ) {
        val previous = currentSession
        currentSession = session
        if (previous == null) {
            onInputEnabledChanged(true)
        }

        val request = session.request
        updateFocusedRect(session, request.focusedRectInRoot() ?: request.textFieldRectInRoot())

        // During composition, if selection moves away from the IME-controlled caret position
        // (e.g., user clicks elsewhere or selects text), finish the active composition.
        scope.launch {
            snapshotFlow { request.state.selection }.collect { selection ->
                val composition = request.state.composition ?: return@collect
                val expectedEnd = (composition.min + session.expectedCursorOffsetInComposition)
                    .coerceIn(composition.min, composition.max)
                if (!selection.collapsed || selection.end != expectedEnd) {
                    request.editText {
                        finishComposingText()
                    }
                }
            }
        }

        // When Compose ends/commits the composition (e.g., via selection change or focus loss),
        // notify the native platform IME to complete its composition as well.
        scope.launch {
            snapshotFlow { request.state.composition }.collect { composition ->
                val composingText = session.imeComposingText
                if (composingText.isNotEmpty() && composition == null) {
                    session.imeComposingText = ""
                    session.expectedCursorOffsetInComposition = 0
                    session.suppressPlatformEndEvents = true
                    session.receivedEventDuringEnd = false
                    session.pendingIgnoredCommitText = composingText
                    try {
                        onEndComposition()
                    } finally {
                        session.suppressPlatformEndEvents = false
                        if (session.receivedEventDuringEnd) {
                            session.pendingIgnoredCommitText = null
                        }
                    }
                }
            }
        }

        // Track cursor/focused rectangle changes so the OS IME composition & candidate popups
        // stay positioned next to the caret.
        scope.launch {
            snapshotFlow {
                // Observe selection & composition so cursor movement triggers rect recomputation.
                request.state.selection
                request.state.composition
                request.focusedRectInRoot() ?: request.textFieldRectInRoot()
            }.collect { rect ->
                updateFocusedRect(session, rect)
            }
        }
    }

    private fun stopSession(session: InputMethodSession) {
        if (currentSession === session) {
            currentSession = null
            if (session.imeComposingText.isNotEmpty()) {
                session.imeComposingText = ""
                onEndComposition()
            }
            onInputEnabledChanged(false)
        }
    }

    private fun updateFocusedRect(session: InputMethodSession, rect: Rect?) {
        if (rect == null || rect == Rect.Zero) return
        val x = rect.left.roundToInt()
        val y = rect.top.roundToInt()
        val w = rect.width.roundToInt().coerceAtLeast(1)
        val h = rect.height.roundToInt().coerceAtLeast(1)
        if (x != session.lastRectX ||
            y != session.lastRectY ||
            w != session.lastRectW ||
            h != session.lastRectH
        ) {
            session.lastRectX = x
            session.lastRectY = y
            session.lastRectW = w
            session.lastRectH = h
            onFocusedRectChanged(x, y, w, h)
        }
    }

    fun commitText(text: String) {
        val session = currentSession ?: return
        if (session.suppressPlatformEndEvents) {
            session.receivedEventDuringEnd = true
            return
        }
        val ignored = session.pendingIgnoredCommitText
        if (ignored != null) {
            session.pendingIgnoredCommitText = null
            if (text == ignored) {
                return
            }
        }

        session.imeComposingText = ""
        session.expectedCursorOffsetInComposition = 0
        session.request.editText {
            if (text.isEmpty()) {
                finishComposingText()
            } else {
                commitText(text, 1)
            }
        }
        updateFocusedRect(
            session,
            session.request.focusedRectInRoot() ?: session.request.textFieldRectInRoot(),
        )
    }

    fun setComposingText(text: String, cursorPos: Int = text.length) {
        val session = currentSession ?: return
        if (session.suppressPlatformEndEvents) {
            session.receivedEventDuringEnd = true
            return
        }
        session.pendingIgnoredCommitText = null

        if (text.isEmpty()) {
            cancelComposition()
            return
        }

        val clampedCursor = cursorPos.coerceIn(0, text.length)
        session.imeComposingText = text
        session.expectedCursorOffsetInComposition = clampedCursor

        val request = session.request
        request.editText {
            val compStart = (request.state.composition ?: request.state.selection).min
            setComposingText(text, 1)
            if (clampedCursor < text.length) {
                setSelection(compStart + clampedCursor, compStart + clampedCursor)
            }
        }
        updateFocusedRect(
            session,
            request.focusedRectInRoot() ?: request.textFieldRectInRoot(),
        )
    }

    fun finishComposingText() {
        val session = currentSession ?: return
        if (session.suppressPlatformEndEvents) {
            session.receivedEventDuringEnd = true
            return
        }
        session.pendingIgnoredCommitText = null
        session.imeComposingText = ""
        session.expectedCursorOffsetInComposition = 0
        if (session.request.state.composition != null) {
            session.request.editText {
                finishComposingText()
            }
        }
    }

    fun cancelComposition() {
        val session = currentSession ?: return
        if (session.suppressPlatformEndEvents) {
            session.receivedEventDuringEnd = true
            return
        }
        session.pendingIgnoredCommitText = null
        session.imeComposingText = ""
        session.expectedCursorOffsetInComposition = 0
        if (session.request.state.composition != null) {
            session.request.editText {
                setComposingText("", 1)
            }
        }
    }

    fun performImeAction(action: ImeAction? = null): Boolean {
        val session = currentSession ?: return false
        val callback = session.request.onImeAction ?: return false
        val resolvedAction = action ?: session.request.imeOptions.imeAction
        callback(resolvedAction)
        return true
    }
}
