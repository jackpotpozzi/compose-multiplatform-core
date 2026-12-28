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
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.concurrent.Volatile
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
        type: PointerType = PointerType.Mouse,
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
    internal data class ResolvedPlatformConfig(
        val screenshotPath: String?,
        val exitAfterFrames: Int,
        val inspectSocketPath: String?,
    )

    @Volatile
    private var explicitScreenshotPath: String? = null
    @Volatile
    private var explicitExitAfterFrames: Int? = null
    @Volatile
    private var explicitInspectSocketPath: String? = null
    @Volatile
    private var cachedPlatformConfig: ResolvedPlatformConfig? = null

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
                    arg.removePrefix("--exit-after-frames=").trim().toIntOrNull()?.let {
                        explicitExitAfterFrames = it
                    }
                }
                arg == "--exit-after-frames" && i + 1 < args.size -> {
                    args[++i].trim().toIntOrNull()?.let {
                        explicitExitAfterFrames = it
                    }
                }
                arg.startsWith("--inspect-socket=") -> {
                    explicitInspectSocketPath = arg.removePrefix("--inspect-socket=").trim().ifEmpty { null }
                }
                arg == "--inspect-socket" && i + 1 < args.size -> {
                    explicitInspectSocketPath = args[++i].trim().ifEmpty { null }
                }
            }
            i++
        }
    }

    internal fun resetForTest() {
        explicitScreenshotPath = null
        explicitExitAfterFrames = null
        explicitInspectSocketPath = null
        cachedPlatformConfig = null
    }

    internal fun parsePlatformConfig(
        envScreenshotRaw: String?,
        envExitAfterRaw: String?,
        envInspectSocketRaw: String?,
        cmdArgs: List<String>,
    ): ResolvedPlatformConfig {
        val envScreenshot = envScreenshotRaw?.trim()?.takeIf { it.isNotEmpty() }
        val envExitAfter = envExitAfterRaw?.trim()?.toIntOrNull()
        val envInspectSocket = envInspectSocketRaw?.trim()?.takeIf { it.isNotEmpty() }

        var argScreenshot: String? = null
        var argExitAfter: Int? = null
        var argInspectSocket: String? = null
        if (envScreenshot == null || envExitAfter == null || envInspectSocket == null) {
            var i = 0
            while (i < cmdArgs.size) {
                val arg = cmdArgs[i]
                when {
                    arg.startsWith("--screenshot=") -> {
                        if (argScreenshot == null) {
                            argScreenshot = arg.removePrefix("--screenshot=").trim().ifEmpty { null }
                        }
                    }
                    arg == "--screenshot" && i + 1 < cmdArgs.size -> {
                        val value = cmdArgs[++i].trim().ifEmpty { null }
                        if (argScreenshot == null) {
                            argScreenshot = value
                        }
                    }
                    arg.startsWith("--exit-after-frames=") -> {
                        if (argExitAfter == null) {
                            argExitAfter = arg.removePrefix("--exit-after-frames=").trim().toIntOrNull()
                        }
                    }
                    arg == "--exit-after-frames" && i + 1 < cmdArgs.size -> {
                        val value = cmdArgs[++i].trim().toIntOrNull()
                        if (argExitAfter == null) {
                            argExitAfter = value
                        }
                    }
                    arg.startsWith("--inspect-socket=") -> {
                        if (argInspectSocket == null) {
                            argInspectSocket = arg.removePrefix("--inspect-socket=").trim().ifEmpty { null }
                        }
                    }
                    arg == "--inspect-socket" && i + 1 < cmdArgs.size -> {
                        val value = cmdArgs[++i].trim().ifEmpty { null }
                        if (argInspectSocket == null) {
                            argInspectSocket = value
                        }
                    }
                }
                i++
            }
        }

        return ResolvedPlatformConfig(
            screenshotPath = envScreenshot ?: argScreenshot,
            exitAfterFrames = envExitAfter ?: argExitAfter ?: 0,
            inspectSocketPath = envInspectSocket ?: argInspectSocket,
        )
    }

    private fun resolvePlatformConfig(): ResolvedPlatformConfig {
        cachedPlatformConfig?.let { return it }

        val envScreenshot = NativeDesktopPlatform.getEnv("COMPOSE_SCREENSHOT_PATH")
        val envExitAfter = NativeDesktopPlatform.getEnv("COMPOSE_EXIT_AFTER_FRAMES")
        val envInspectSocket = NativeDesktopPlatform.getEnv("COMPOSE_INSPECT_SOCKET")
        val needsArgs = envScreenshot.isNullOrBlank() ||
            envExitAfter?.trim()?.toIntOrNull() == null ||
            envInspectSocket.isNullOrBlank()

        return parsePlatformConfig(
            envScreenshotRaw = envScreenshot,
            envExitAfterRaw = envExitAfter,
            envInspectSocketRaw = envInspectSocket,
            cmdArgs = if (needsArgs) NativeDesktopPlatform.getProcessArgs() else emptyList(),
        ).also { cachedPlatformConfig = it }
    }

    val screenshotPath: String?
        get() = explicitScreenshotPath ?: resolvePlatformConfig().screenshotPath

    val exitAfterFrames: Int
        get() = explicitExitAfterFrames ?: resolvePlatformConfig().exitAfterFrames

    val inspectSocketPath: String?
        get() = explicitInspectSocketPath ?: resolvePlatformConfig().inspectSocketPath
}

internal fun resetNativeDesktopRuntimeConfigForTest() {
    NativeDesktopRuntimeConfig.resetForTest()
}

internal expect object NativeDesktopPlatform {
    val mainDispatcher: MainCoroutineDispatcher
    val defaultDensity: Float
    val isTraySupported: Boolean
    val isFrameStatsEnabled: Boolean
    fun getEnv(name: String): String?
    fun getProcessArgs(): List<String>
    fun writeBytesToFile(path: String, bytes: ByteArray): Boolean
    fun monotonicTimeNanos(): Long
    fun recordComposePhases(recomposeNs: Long, layoutNs: Long, drawRecNs: Long)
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
