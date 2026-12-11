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

import androidx.compose.ui.currentTimeMillis
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.MainCoroutineDispatcher
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Surface

internal sealed class NativeMenuEntry {
    data class Item(
        val text: String,
        val enabled: Boolean,
        val onClick: () -> Unit,
    ) : NativeMenuEntry()

    data class Checkbox(
        val text: String,
        val checked: Boolean,
        val enabled: Boolean,
        val onCheckedChange: (Boolean) -> Unit,
    ) : NativeMenuEntry()

    data class SubMenu(
        val text: String,
        val enabled: Boolean,
        val items: List<NativeMenuEntry>,
    ) : NativeMenuEntry()

    data object Separator : NativeMenuEntry()
}

internal interface NativeWindowBackend {
    val nativeHandle: Long
    var title: String
    var visible: Boolean
    var resizable: Boolean
    var undecorated: Boolean
    var alwaysOnTop: Boolean
    var enabled: Boolean
    var focusable: Boolean
    var darkTitleBar: Boolean
    var minimumSizePx: IntSize?
    var maximumSizePx: IntSize?
    val isFocused: Boolean
    var placement: WindowPlacement
    var isMinimized: Boolean
    val contentSizePx: IntSize
    val density: Float
    var positionPx: IntOffset

    fun setSizePx(width: Int, height: Int)
    fun requestFocus()
    fun toFront()
    fun startDragMove()
    fun setPointerIcon(pointerIcon: PointerIcon)
    fun setImeCursorRect(x: Int, y: Int, width: Int, height: Int)
    fun endComposition() = Unit
    fun setIcon(argbPixels: IntArray?, width: Int, height: Int) = Unit
    fun setModalConfig(ownerHandle: Long?, applicationModal: Boolean) = Unit
    fun requestFrame()
    fun renderNow(
        frameTimeNanos: Long,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)? = null,
    )
    fun showErrorDialog(title: String, message: String)
    fun dispose()
}

internal interface NativeWindowCallbacks {
    fun onCloseRequested()
    fun onResized(widthPx: Int, heightPx: Int, density: Float)
    fun onMoved(xPx: Int, yPx: Int)
    fun onFocusChanged(focused: Boolean)
    fun onPlacementChanged(placement: WindowPlacement, minimized: Boolean)
    fun onPointerEvent(
        eventType: PointerEventType,
        positionPx: Offset,
        scrollDelta: Offset = Offset.Zero,
        button: PointerButton? = null,
        buttons: PointerButtons = PointerButtons(),
        modifiers: PointerKeyboardModifiers = PointerKeyboardModifiers(),
        timeMillis: Long = currentTimeMillis(),
    )
    fun onKeyEvent(event: KeyEvent): Boolean
    fun onImeCommitText(text: String)
    fun onImePreeditText(text: String, cursorPos: Int)
    fun onImeCancelComposition() = Unit
    fun onFilesDropped(files: List<String>, positionPx: Offset)
    fun onNeedRender(frameTimeNanos: Long)
}

internal interface NativeTrayBackend {
    fun setTooltip(tooltip: String?)
    fun setMenuItems(items: List<NativeMenuEntry>)
    fun displayNotification(title: String, message: String, type: Notification.Type)
    fun dispose()
}

internal object NativeDesktopRuntimeConfig {
    private var explicitScreenshotPath: String? = null
    private var explicitExitAfterFrames: Int? = null

    fun configureFromArgs(args: Array<String>) {
        var i = 0
        while (i < args.size) {
            val arg = args[i]
            when {
                arg.startsWith("--screenshot=") -> {
                    explicitScreenshotPath = arg.removePrefix("--screenshot=").trim().ifEmpty { null }
                }
                arg == "--screenshot" && i + 1 < args.size -> {
                    explicitScreenshotPath = args[++i].trim().ifEmpty { null }
                }
                arg.startsWith("--exit-after-frames=") -> {
                    explicitExitAfterFrames = arg.removePrefix("--exit-after-frames=").trim().toIntOrNull()
                }
                arg == "--exit-after-frames" && i + 1 < args.size -> {
                    explicitExitAfterFrames = args[++i].trim().toIntOrNull()
                }
            }
            i++
        }
    }

    val screenshotPath: String?
        get() {
            explicitScreenshotPath?.let { return it }
            NativeDesktopPlatform.getEnv("COMPOSE_SCREENSHOT_PATH")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let { return it }
            val cmdArgs = NativeDesktopPlatform.getProcessArgs()
            for (i in cmdArgs.indices) {
                val arg = cmdArgs[i]
                if (arg.startsWith("--screenshot=")) {
                    return arg.removePrefix("--screenshot=").trim().ifEmpty { null }
                }
                if (arg == "--screenshot" && i + 1 < cmdArgs.size) {
                    return cmdArgs[i + 1].trim().ifEmpty { null }
                }
            }
            return null
        }

    val exitAfterFrames: Int
        get() {
            explicitExitAfterFrames?.let { return it }
            NativeDesktopPlatform.getEnv("COMPOSE_EXIT_AFTER_FRAMES")
                ?.trim()
                ?.toIntOrNull()
                ?.let { return it }
            val cmdArgs = NativeDesktopPlatform.getProcessArgs()
            for (i in cmdArgs.indices) {
                val arg = cmdArgs[i]
                if (arg.startsWith("--exit-after-frames=")) {
                    arg.removePrefix("--exit-after-frames=").trim().toIntOrNull()?.let { return it }
                }
                if (arg == "--exit-after-frames" && i + 1 < cmdArgs.size) {
                    cmdArgs[i + 1].trim().toIntOrNull()?.let { return it }
                }
            }
            return 0
        }
}

internal expect object NativeDesktopPlatform {
    val mainDispatcher: MainCoroutineDispatcher
    val defaultDensity: Float
    val isTraySupported: Boolean
    fun getEnv(name: String): String?
    fun getProcessArgs(): List<String>
    fun writeBytesToFile(path: String, bytes: ByteArray): Boolean
    fun monotonicTimeNanos(): Long
    fun runEventLoop(shouldContinue: () -> Boolean)
    fun wakeUpEventLoop()
    fun createWindow(
        title: String,
        widthPx: Int,
        heightPx: Int,
        xPx: Int?,
        yPx: Int?,
        undecorated: Boolean,
        transparent: Boolean,
        resizable: Boolean,
        alwaysOnTop: Boolean,
        focusable: Boolean,
        isDialog: Boolean,
        callbacks: NativeWindowCallbacks,
    ): NativeWindowBackend
    fun createTray(
        tooltip: String?,
        onAction: () -> Unit,
    ): NativeTrayBackend?
}
