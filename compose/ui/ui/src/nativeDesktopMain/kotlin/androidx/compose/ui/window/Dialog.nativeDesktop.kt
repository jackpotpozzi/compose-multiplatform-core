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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposableOpenTarget
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import kotlin.math.roundToInt

@ExperimentalComposeUiApi
class DialogModalityType private constructor(val name: String) {
    override fun toString() = name

    companion object {
        val Modeless = DialogModalityType("Modeless")
        val DocumentModal = DialogModalityType("Document")
        val ApplicationModal = DialogModalityType("Application")
    }
}

@ExperimentalComposeUiApi
@Composable
@ComposableOpenTarget(-1)
fun DialogWindow(
    onCloseRequest: () -> Unit,
    state: DialogState = rememberDialogState(),
    visible: Boolean = true,
    title: String = "Untitled",
    icon: Painter? = null,
    decoration: WindowDecoration,
    transparent: Boolean = false,
    resizable: Boolean = true,
    enabled: Boolean = true,
    focusable: Boolean = true,
    alwaysOnTop: Boolean = false,
    modalityType: DialogModalityType = DialogModalityType.DocumentModal,
    onPreviewKeyEvent: ((KeyEvent) -> Boolean) = { false },
    onKeyEvent: ((KeyEvent) -> Boolean) = { false },
    content: @Composable DialogWindowScope.() -> Unit,
) {
    val undecorated = decoration is UndecoratedWindowDecoration
    val currentOnCloseRequest by rememberUpdatedState(onCloseRequest)
    val currentOnPreviewKeyEvent by rememberUpdatedState(onPreviewKeyEvent)
    val currentOnKeyEvent by rememberUpdatedState(onKeyEvent)
    val currentContent by rememberUpdatedState(content)
    val exceptionHandlerFactory = LocalWindowExceptionHandlerFactory.current
    val ownerWindow = LocalComposeWindow.current
    val compositionLocalContext by rememberUpdatedState(currentCompositionLocalContext)
    val coroutineContext = rememberCoroutineScope().coroutineContext

    val dialog = remember {
        val defaultDensity = NativeDesktopPlatform.defaultDensity.coerceAtLeast(0.5f)
        val initialWidthPx = if (state.size.width.isSpecified) {
            (state.size.width.value * defaultDensity).roundToInt().coerceAtLeast(1)
        } else {
            (400f * defaultDensity).roundToInt()
        }
        val initialHeightPx = if (state.size.height.isSpecified) {
            (state.size.height.value * defaultDensity).roundToInt().coerceAtLeast(1)
        } else {
            (300f * defaultDensity).roundToInt()
        }
        val initialXPx = if (state.position.isSpecified) {
            (state.position.x.value * defaultDensity).roundToInt()
        } else {
            null
        }
        val initialYPx = if (state.position.isSpecified) {
            (state.position.y.value * defaultDensity).roundToInt()
        } else {
            null
        }

        ComposeDialog(
            initialTitle = title,
            initialWidthPx = initialWidthPx,
            initialHeightPx = initialHeightPx,
            initialXPx = initialXPx,
            initialYPx = initialYPx,
            undecorated = undecorated,
            transparent = transparent,
            resizable = resizable,
            alwaysOnTop = alwaysOnTop,
            focusable = focusable,
            ownerWindow = ownerWindow,
            modalityType = modalityType,
            coroutineContext = coroutineContext,
            onCloseRequestCallback = { currentOnCloseRequest() },
            onPreviewKeyEventCallback = { currentOnPreviewKeyEvent(it) },
            onKeyEventCallback = { currentOnKeyEvent(it) },
            onStateSyncFromPlatform = { sizePx, posPx, _, _, density ->
                val d = density.coerceAtLeast(0.5f)
                val newDpSize = DpSize((sizePx.width / d).dp, (sizePx.height / d).dp)
                if (state.size != newDpSize) {
                    state.size = newDpSize
                }
                val newPos = WindowPosition((posPx.x / d).dp, (posPx.y / d).dp)
                if (state.position != newPos) {
                    state.position = newPos
                }
            },
        )
    }

    val scope = remember(dialog) {
        object : DialogWindowScope {
            override val window: ComposeDialog = dialog
        }
    }

    SideEffect {
        dialog.onCloseRequestCallback = { currentOnCloseRequest() }
        dialog.onPreviewKeyEventCallback = { currentOnPreviewKeyEvent(it) }
        dialog.onKeyEventCallback = { currentOnKeyEvent(it) }
        dialog.compositionLocalContext = compositionLocalContext
        dialog.exceptionHandler = exceptionHandlerFactory.exceptionHandler(dialog)
        if (dialog.title != title) dialog.title = title
        if (dialog.icon !== icon) dialog.icon = icon
        if (dialog.resizable != resizable) dialog.resizable = resizable
        if (dialog.enabled != enabled) dialog.enabled = enabled
        if (dialog.focusable != focusable) dialog.focusable = focusable
        if (dialog.backend.undecorated != undecorated) dialog.backend.undecorated = undecorated
        if (dialog.visible != visible) dialog.visible = visible
    }

    LaunchedEffect(state.size) {
        if (state.size.width.isSpecified && state.size.height.isSpecified) {
            val d = dialog.backend.density.coerceAtLeast(0.5f)
            val targetW = (state.size.width.value * d).roundToInt().coerceAtLeast(1)
            val targetH = (state.size.height.value * d).roundToInt().coerceAtLeast(1)
            val current = dialog.backend.contentSizePx
            if (current.width != targetW || current.height != targetH) {
                dialog.backend.setSizePx(targetW, targetH)
            }
        }
    }

    LaunchedEffect(state.position) {
        if (state.position.isSpecified) {
            val d = dialog.backend.density.coerceAtLeast(0.5f)
            val targetPos = IntOffset(
                (state.position.x.value * d).roundToInt(),
                (state.position.y.value * d).roundToInt(),
            )
            if (dialog.backend.positionPx != targetPos) {
                dialog.backend.positionPx = targetPos
            }
        }
    }

    DisposableEffect(dialog) {
        dialog.compositionLocalContext = compositionLocalContext
        if (dialog.icon !== icon) dialog.icon = icon
        dialog.visible = visible
        dialog.setContent {
            scope.currentContent()
        }
        onDispose {
            dialog.dispose()
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
@ComposableOpenTarget(-1)
fun DialogWindow(
    onCloseRequest: () -> Unit,
    state: DialogState = rememberDialogState(),
    visible: Boolean = true,
    title: String = "Untitled",
    icon: Painter? = null,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    enabled: Boolean = true,
    focusable: Boolean = true,
    alwaysOnTop: Boolean = false,
    modalityType: DialogModalityType = DialogModalityType.DocumentModal,
    onPreviewKeyEvent: ((KeyEvent) -> Boolean) = { false },
    onKeyEvent: ((KeyEvent) -> Boolean) = { false },
    content: @Composable DialogWindowScope.() -> Unit,
) {
    DialogWindow(
        onCloseRequest = onCloseRequest,
        state = state,
        visible = visible,
        title = title,
        icon = icon,
        decoration = windowDecorationFromFlag(undecorated),
        transparent = transparent,
        resizable = resizable,
        enabled = enabled,
        focusable = focusable,
        alwaysOnTop = alwaysOnTop,
        modalityType = modalityType,
        onPreviewKeyEvent = onPreviewKeyEvent,
        onKeyEvent = onKeyEvent,
        content = content,
    )
}

@OptIn(ExperimentalComposeUiApi::class)
@Deprecated(
    message = "Replaced by DialogWindow",
    replaceWith = ReplaceWith(
        "DialogWindow(onCloseRequest, state, visible, title, icon, undecorated, transparent, resizable, enabled, focusable, onPreviewKeyEvent, onKeyEvent, content)"
    )
)
@Composable
@ComposableOpenTarget(-1)
fun Dialog(
    onCloseRequest: () -> Unit,
    state: DialogState = rememberDialogState(),
    visible: Boolean = true,
    title: String = "Untitled",
    icon: Painter? = null,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    enabled: Boolean = true,
    focusable: Boolean = true,
    onPreviewKeyEvent: ((KeyEvent) -> Boolean) = { false },
    onKeyEvent: ((KeyEvent) -> Boolean) = { false },
    content: @Composable DialogWindowScope.() -> Unit,
) = DialogWindow(
    onCloseRequest = onCloseRequest,
    state = state,
    visible = visible,
    title = title,
    icon = icon,
    decoration = windowDecorationFromFlag(undecorated),
    transparent = transparent,
    resizable = resizable,
    enabled = enabled,
    focusable = focusable,
    alwaysOnTop = false,
    modalityType = DialogModalityType.DocumentModal,
    onPreviewKeyEvent = onPreviewKeyEvent,
    onKeyEvent = onKeyEvent,
    content = content,
)
