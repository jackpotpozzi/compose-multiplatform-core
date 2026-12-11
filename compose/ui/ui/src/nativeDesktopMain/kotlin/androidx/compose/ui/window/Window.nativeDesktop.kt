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
import androidx.compose.runtime.rememberCompositionContext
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
@Composable
@ComposableOpenTarget(-1)
fun Window(
    onCloseRequest: () -> Unit,
    state: WindowState = rememberWindowState(),
    visible: Boolean = true,
    title: String = "Untitled",
    icon: Painter? = null,
    decoration: WindowDecoration,
    transparent: Boolean = false,
    resizable: Boolean = true,
    enabled: Boolean = true,
    focusable: Boolean = true,
    alwaysOnTop: Boolean = false,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    onKeyEvent: (KeyEvent) -> Boolean = { false },
    content: @Composable FrameWindowScope.() -> Unit,
) {
    val undecorated = decoration is UndecoratedWindowDecoration
    val currentOnCloseRequest by rememberUpdatedState(onCloseRequest)
    val currentOnPreviewKeyEvent by rememberUpdatedState(onPreviewKeyEvent)
    val currentOnKeyEvent by rememberUpdatedState(onKeyEvent)
    val currentContent by rememberUpdatedState(content)
    val exceptionHandlerFactory = LocalWindowExceptionHandlerFactory.current
    val compositionLocalContext by rememberUpdatedState(currentCompositionLocalContext)
    val coroutineContext = rememberCoroutineScope().coroutineContext

    val window = remember {
        val defaultDensity = NativeDesktopPlatform.defaultDensity.coerceAtLeast(0.5f)
        val initialWidthPx = if (state.size.width.isSpecified) {
            (state.size.width.value * defaultDensity).roundToInt().coerceAtLeast(1)
        } else {
            (800f * defaultDensity).roundToInt()
        }
        val initialHeightPx = if (state.size.height.isSpecified) {
            (state.size.height.value * defaultDensity).roundToInt().coerceAtLeast(1)
        } else {
            (600f * defaultDensity).roundToInt()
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

        ComposeWindow(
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
            isDialog = false,
            coroutineContext = coroutineContext,
            onCloseRequestCallback = { currentOnCloseRequest() },
            onPreviewKeyEventCallback = { currentOnPreviewKeyEvent(it) },
            onKeyEventCallback = { currentOnKeyEvent(it) },
            onStateSyncFromPlatform = { sizePx, posPx, placement, minimized, density ->
                val d = density.coerceAtLeast(0.5f)
                val newDpSize = DpSize((sizePx.width / d).dp, (sizePx.height / d).dp)
                if (state.size != newDpSize) {
                    state.size = newDpSize
                }
                val newPos = WindowPosition((posPx.x / d).dp, (posPx.y / d).dp)
                if (state.position != newPos) {
                    state.position = newPos
                }
                if (state.placement != placement) {
                    state.placement = placement
                }
                if (state.isMinimized != minimized) {
                    state.isMinimized = minimized
                }
            },
        )
    }

    val scope = remember(window) {
        object : FrameWindowScope {
            override val window: ComposeWindow = window
        }
    }

    SideEffect {
        window.onCloseRequestCallback = { currentOnCloseRequest() }
        window.onPreviewKeyEventCallback = { currentOnPreviewKeyEvent(it) }
        window.onKeyEventCallback = { currentOnKeyEvent(it) }
        window.compositionLocalContext = compositionLocalContext
        window.exceptionHandler = exceptionHandlerFactory.exceptionHandler(window)
        if (window.title != title) window.title = title
        if (window.icon !== icon) window.icon = icon
        if (window.resizable != resizable) window.resizable = resizable
        if (window.alwaysOnTop != alwaysOnTop) window.alwaysOnTop = alwaysOnTop
        if (window.enabled != enabled) window.enabled = enabled
        if (window.focusable != focusable) window.focusable = focusable
        if (window.backend.undecorated != undecorated) window.backend.undecorated = undecorated
        if (window.visible != visible) window.visible = visible
    }

    LaunchedEffect(state.placement) {
        if (window.backend.placement != state.placement) {
            window.backend.placement = state.placement
        }
    }

    LaunchedEffect(state.isMinimized) {
        if (window.backend.isMinimized != state.isMinimized) {
            window.backend.isMinimized = state.isMinimized
        }
    }

    LaunchedEffect(state.size) {
        if (state.size.width.isSpecified && state.size.height.isSpecified &&
            state.placement == WindowPlacement.Floating
        ) {
            val d = window.backend.density.coerceAtLeast(0.5f)
            val targetW = (state.size.width.value * d).roundToInt().coerceAtLeast(1)
            val targetH = (state.size.height.value * d).roundToInt().coerceAtLeast(1)
            val current = window.backend.contentSizePx
            if (current.width != targetW || current.height != targetH) {
                window.backend.setSizePx(targetW, targetH)
            }
        }
    }

    LaunchedEffect(state.position) {
        if (state.position.isSpecified && state.placement == WindowPlacement.Floating) {
            val d = window.backend.density.coerceAtLeast(0.5f)
            val targetPos = IntOffset(
                (state.position.x.value * d).roundToInt(),
                (state.position.y.value * d).roundToInt(),
            )
            if (window.backend.positionPx != targetPos) {
                window.backend.positionPx = targetPos
            }
        }
    }

    DisposableEffect(window) {
        window.compositionLocalContext = compositionLocalContext
        if (window.icon !== icon) window.icon = icon
        window.setContent {
            scope.currentContent()
        }
        window.visible = visible
        onDispose {
            window.dispose()
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
@ComposableOpenTarget(-1)
fun Window(
    onCloseRequest: () -> Unit,
    state: WindowState = rememberWindowState(),
    visible: Boolean = true,
    title: String = "Untitled",
    icon: Painter? = null,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    enabled: Boolean = true,
    focusable: Boolean = true,
    alwaysOnTop: Boolean = false,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    onKeyEvent: (KeyEvent) -> Boolean = { false },
    content: @Composable FrameWindowScope.() -> Unit,
) {
    Window(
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
        onPreviewKeyEvent = onPreviewKeyEvent,
        onKeyEvent = onKeyEvent,
        content = content,
    )
}

@ExperimentalComposeUiApi
fun singleWindowApplication(
    state: WindowState = WindowState(),
    visible: Boolean = true,
    title: String = "Untitled",
    icon: Painter? = null,
    decoration: WindowDecoration,
    transparent: Boolean = false,
    resizable: Boolean = true,
    enabled: Boolean = true,
    focusable: Boolean = true,
    alwaysOnTop: Boolean = false,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    onKeyEvent: (KeyEvent) -> Boolean = { false },
    exitProcessOnExit: Boolean = true,
    content: @Composable SingleWindowApplicationScope.() -> Unit,
) = application(exitProcessOnExit = exitProcessOnExit) {
    Window(
        onCloseRequest = ::exitApplication,
        state = state,
        visible = visible,
        title = title,
        icon = icon,
        decoration = decoration,
        transparent = transparent,
        resizable = resizable,
        enabled = enabled,
        focusable = focusable,
        alwaysOnTop = alwaysOnTop,
        onPreviewKeyEvent = onPreviewKeyEvent,
        onKeyEvent = onKeyEvent,
        content = {
            with(SingleWindowApplicationScope(this@application, this@Window)) {
                content()
            }
        },
    )
}

@OptIn(ExperimentalComposeUiApi::class)
fun singleWindowApplication(
    state: WindowState = WindowState(),
    visible: Boolean = true,
    title: String = "Untitled",
    icon: Painter? = null,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    enabled: Boolean = true,
    focusable: Boolean = true,
    alwaysOnTop: Boolean = false,
    onPreviewKeyEvent: (KeyEvent) -> Boolean = { false },
    onKeyEvent: (KeyEvent) -> Boolean = { false },
    exitProcessOnExit: Boolean = true,
    content: @Composable SingleWindowApplicationScope.() -> Unit,
) = singleWindowApplication(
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
    onPreviewKeyEvent = onPreviewKeyEvent,
    onKeyEvent = onKeyEvent,
    exitProcessOnExit = exitProcessOnExit,
    content = content,
)

@Composable
@ComposableOpenTarget(-1)
fun FrameWindowScope.MenuBar(content: @Composable @MenuComposable MenuBarScope.() -> Unit) {
    val parentComposition = rememberCompositionContext()
    val currentContent by rememberUpdatedState(content)

    DisposableEffect(window) {
        val composition = createNativeMenuBarComposition(
            parentComposition = parentComposition,
            onTreeChanged = { /* Menu entries tracked for native menu integration */ },
            content = currentContent,
        )
        onDispose {
            composition.dispose()
        }
    }
}
