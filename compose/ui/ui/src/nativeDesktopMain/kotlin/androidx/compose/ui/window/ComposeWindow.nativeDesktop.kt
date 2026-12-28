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
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.currentTimeMillis
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.SkiaCanvasHolder
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.DefaultArchitectureComponentsOwner
import androidx.compose.ui.platform.FrameRecomposer
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.TaskDispatchers
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.platform.WindowInfoImpl
import androidx.compose.ui.platform.createPlatformClipboard
import androidx.compose.ui.platform.createPlatformUriHandler
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.SingleComposeSceneRenderingScope
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.toDpSize
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.enableSavedStateHandles
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface

@Stable
interface WindowScope {
    val window: ComposeWindow
}

@Stable
interface FrameWindowScope : WindowScope {
    override val window: ComposeWindow
}

@Stable
interface DialogWindowScope : WindowScope {
    override val window: ComposeDialog
}

@Stable
interface SingleWindowApplicationScope : ApplicationScope, FrameWindowScope

@Composable
internal fun SingleWindowApplicationScope(
    applicationScope: ApplicationScope,
    windowScope: FrameWindowScope,
): SingleWindowApplicationScope = remember(applicationScope, windowScope) {
    object : SingleWindowApplicationScope,
        ApplicationScope by applicationScope,
        FrameWindowScope by windowScope {}
}

internal val LocalComposeWindow = compositionLocalOf<ComposeWindow?> { null }

open class ComposeWindow internal constructor(
    initialTitle: String = "ComposeWindow",
    initialWidthPx: Int = 800,
    initialHeightPx: Int = 600,
    initialXPx: Int? = null,
    initialYPx: Int? = null,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    alwaysOnTop: Boolean = false,
    focusable: Boolean = true,
    isDialog: Boolean = false,
    coroutineContext: CoroutineContext = EmptyCoroutineContext,
    internal var onCloseRequestCallback: () -> Unit = {},
    internal var onPreviewKeyEventCallback: (KeyEvent) -> Boolean = { false },
    internal var onKeyEventCallback: (KeyEvent) -> Boolean = { false },
    internal var onStateSyncFromPlatform: ((IntSize, IntOffset, WindowPlacement, Boolean, Float) -> Unit)? = null,
) {
    private var isDisposed = false
    private var isRendering = false
    private var renderedFrameCount = 0
    private var screenshotCaptured = false
    private var pendingScreenshotPath: String? = null
    private var pendingSnapshotCallback: ((Surface) -> Unit)? = null
    private var lastScreenshotResult: Boolean = false
    private var lastPointerButtons: PointerButtons = PointerButtons()
    @OptIn(ExperimentalAtomicApi::class)
    private val semanticsOwnersLock = AtomicInt(0)
    private val trackedSemanticsOwners = LinkedHashSet<SemanticsOwner>()

    @OptIn(ExperimentalComposeUiApi::class)
    internal var exceptionHandler: WindowExceptionHandler? = null

    var onFilesDropped: ((List<String>) -> Unit)? = null

    private val _windowInfo = WindowInfoImpl().apply {
        isWindowFocused = true
    }
    private val archComponentsOwner = DefaultArchitectureComponentsOwner()
    private val clipboardInstance: Clipboard = createPlatformClipboard()
    private val uriHandlerInstance: UriHandler = createPlatformUriHandler()
    private val textInputService = NativeDesktopTextInputService { x, y, w, h ->
        if (!isDisposed) {
            backend.setImeCursorRect(x, y, w, h)
        }
    }
    private val textInputService2 = NativeDesktopTextInputService2(
        onFocusedRectChanged = { x, y, w, h ->
            if (!isDisposed) {
                backend.setImeCursorRect(x, y, w, h)
            }
        },
        onEndComposition = {
            if (!isDisposed) {
                backend.endComposition()
            }
        },
    )

    internal val inputMethodService2: NativeDesktopTextInputService2
        get() = textInputService2

    internal val legacyTextInputService: NativeDesktopTextInputService
        get() = textInputService

    private var _minimumSizeDp: DpSize? = null
    private var _maximumSizeDp: DpSize? = null
    private var _iconPainter: Painter? = null

    private val windowCoroutineExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        val handler = exceptionHandler
        if (handler != null) {
            handler.onException(throwable)
        } else {
            throw throwable
        }
    }

    private val frameRecomposer = FrameRecomposer(
        coroutineContext.minusKey(MonotonicFrameClock) +
            NativeDesktopPlatform.mainDispatcher +
            windowCoroutineExceptionHandler
    ) {
        if (!isDisposed) {
            backend.requestFrame()
        }
    }

    private val sceneRenderingScope = SingleComposeSceneRenderingScope {
        if (!isDisposed) {
            backend.requestFrame()
        }
    }

    private val platformContext: PlatformContext =
        object : PlatformContext by PlatformContext.Empty(),
            PlatformContext.SemanticsOwnerListener {
            override fun onSemanticsOwnerAppended(semanticsOwner: SemanticsOwner) {
                withSemanticsOwnersLock { trackedSemanticsOwners.add(semanticsOwner) }
            }

            override fun onSemanticsOwnerRemoved(semanticsOwner: SemanticsOwner) {
                withSemanticsOwnersLock { trackedSemanticsOwners.remove(semanticsOwner) }
            }

            override fun onSemanticsChange(semanticsOwner: SemanticsOwner) = Unit

            override fun onLayoutChange(semanticsOwner: SemanticsOwner, semanticsNodeId: Int) = Unit

            override val semanticsOwnerListener: PlatformContext.SemanticsOwnerListener
                get() = this

            override val windowInfo get() = _windowInfo
            override val clipboard: Clipboard get() = clipboardInstance
            override val uriHandler: UriHandler get() = uriHandlerInstance
            override val textInputService get() = this@ComposeWindow.textInputService
            override suspend fun startInputMethod(request: PlatformTextInputMethodRequest): Nothing {
                textInputService2.startInputMethod(request)
            }
            override val architectureComponentsOwner get() = archComponentsOwner
            override val taskDispatchers: TaskDispatchers = object : TaskDispatchers {
                override val Default = Dispatchers.Default
                override val IO = Dispatchers.IO
            }
            override fun setPointerIcon(pointerIcon: PointerIcon) {
                if (!isDisposed) {
                    backend.setPointerIcon(pointerIcon)
                }
            }
        }

    private val canvasHolder = SkiaCanvasHolder()

    private val callbacks = object : NativeWindowCallbacks {
        override fun onCloseRequested() {
            if (!isDisposed) {
                onCloseRequestCallback()
            }
        }

        override fun onResized(widthPx: Int, heightPx: Int, density: Float) {
            if (isDisposed || widthPx <= 0 || heightPx <= 0) return
            val safeDensity = density.coerceAtLeast(0.5f)
            val densityChanged = abs(scene.density.density - safeDensity) > 0.0001f
            val newSize = IntSize(widthPx, heightPx)
            scene.density = Density(safeDensity)
            scene.size = newSize
            _windowInfo.containerSize = newSize
            _windowInfo.containerDpSize = newSize.toSize().toDpSize(scene.density)
            if (densityChanged) {
                syncMinMaxSizePxForDensity(safeDensity)
            }
            onStateSyncFromPlatform?.invoke(
                newSize,
                backend.positionPx,
                backend.placement,
                backend.isMinimized,
                safeDensity,
            )
            backend.requestFrame()
        }

        override fun onMoved(xPx: Int, yPx: Int) {
            if (isDisposed) return
            onStateSyncFromPlatform?.invoke(
                backend.contentSizePx,
                IntOffset(xPx, yPx),
                backend.placement,
                backend.isMinimized,
                backend.density,
            )
        }

        override fun onFocusChanged(focused: Boolean) {
            if (isDisposed) return
            _windowInfo.isWindowFocused = focused
        }

        override fun onPlacementChanged(placement: WindowPlacement, minimized: Boolean) {
            if (isDisposed) return
            onStateSyncFromPlatform?.invoke(
                backend.contentSizePx,
                backend.positionPx,
                placement,
                minimized,
                backend.density,
            )
        }

        override fun onPointerEvent(
            eventType: PointerEventType,
            positionPx: Offset,
            scrollDelta: Offset,
            button: PointerButton?,
            buttons: PointerButtons,
            modifiers: PointerKeyboardModifiers,
            timeMillis: Long,
            type: PointerType,
        ) {
            if (isDisposed) return
            runCatchingWithHandler {
                lastPointerButtons = buttons
                _windowInfo.keyboardModifiers = modifiers
                scene.sendPointerEvent(
                    eventType = eventType,
                    position = positionPx,
                    scrollDelta = scrollDelta,
                    timeMillis = timeMillis,
                    type = type,
                    buttons = buttons,
                    keyboardModifiers = modifiers,
                    button = button,
                )
            }
        }

        override fun onKeyEvent(event: KeyEvent): Boolean {
            if (isDisposed) return false
            var consumed = false
            runCatchingWithHandler {
                if (onPreviewKeyEventCallback(event)) {
                    consumed = true
                } else if (scene.sendKeyEvent(event)) {
                    consumed = true
                } else if (onKeyEventCallback(event)) {
                    consumed = true
                }
            }
            return consumed
        }

        override fun onImeCommitText(text: String) {
            if (isDisposed) return
            runCatchingWithHandler {
                if (textInputService2.isActive) {
                    textInputService2.commitText(text)
                } else {
                    textInputService.commitText(text)
                }
            }
        }

        override fun onImePreeditText(text: String, cursorPos: Int) {
            if (isDisposed) return
            runCatchingWithHandler {
                if (textInputService2.isActive) {
                    if (text.isEmpty()) {
                        textInputService2.cancelComposition()
                    } else {
                        textInputService2.setComposingText(text, cursorPos)
                    }
                } else {
                    if (text.isEmpty()) {
                        textInputService.cancelComposition()
                    } else {
                        textInputService.setComposingText(text, cursorPos)
                    }
                }
            }
        }

        override fun onImeCancelComposition() {
            if (isDisposed) return
            runCatchingWithHandler {
                if (textInputService2.isActive) {
                    textInputService2.cancelComposition()
                } else {
                    textInputService.cancelComposition()
                }
            }
        }

        override fun onFilesDropped(files: List<String>, positionPx: Offset) {
            if (isDisposed) return
            runCatchingWithHandler {
                onFilesDropped?.invoke(files)
            }
        }

        override fun onNeedRender(frameTimeNanos: Long) {
            if (isDisposed) return
            renderFrame(frameTimeNanos)
        }
    }

    init {
        registerSkikoComposeImplementation()
        ensureMainDispatcherInjected()
    }

    internal val backend: NativeWindowBackend = NativeDesktopPlatform.createWindow(
        title = initialTitle,
        widthPx = initialWidthPx.coerceAtLeast(1),
        heightPx = initialHeightPx.coerceAtLeast(1),
        xPx = initialXPx,
        yPx = initialYPx,
        undecorated = undecorated,
        transparent = transparent,
        resizable = resizable,
        alwaysOnTop = alwaysOnTop,
        focusable = focusable,
        isDialog = isDialog,
        callbacks = callbacks,
    )

    private val scene = CanvasLayersComposeScene(
        density = Density(backend.density.coerceAtLeast(0.5f)),
        size = backend.contentSizePx,
        frameRecomposer = frameRecomposer,
        platformContext = platformContext,
        invalidateLayout = sceneRenderingScope::onSceneInvalidation,
        invalidateDraw = sceneRenderingScope::onSceneInvalidation,
    )

    init {
        val initialSize = backend.contentSizePx
        _windowInfo.containerSize = initialSize
        _windowInfo.containerDpSize = initialSize.toSize().toDpSize(scene.density)
        archComponentsOwner.enableSavedStateHandles()
        archComponentsOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        archComponentsOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_START)
        archComponentsOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    internal val windowCallbacks: NativeWindowCallbacks
        get() = callbacks

    val nativeHandle: Long
        get() = backend.nativeHandle

    var title: String
        get() = backend.title
        set(value) {
            if (!isDisposed) backend.title = value
        }

    var minimumSize: DpSize?
        get() = _minimumSizeDp ?: backend.minimumSizePx?.let {
            val d = backend.density.coerceAtLeast(0.5f)
            DpSize((it.width / d).dp, (it.height / d).dp)
        }
        set(value) {
            if (isDisposed) return
            if (value == null || !value.isSpecified) {
                _minimumSizeDp = null
                backend.minimumSizePx = null
            } else {
                _minimumSizeDp = value
                val d = backend.density.coerceAtLeast(0.5f)
                backend.minimumSizePx = IntSize(
                    (value.width.value * d).roundToInt().coerceAtLeast(1),
                    (value.height.value * d).roundToInt().coerceAtLeast(1),
                )
            }
        }

    var maximumSize: DpSize?
        get() = _maximumSizeDp ?: backend.maximumSizePx?.let {
            val d = backend.density.coerceAtLeast(0.5f)
            DpSize((it.width / d).dp, (it.height / d).dp)
        }
        set(value) {
            if (isDisposed) return
            if (value == null || !value.isSpecified) {
                _maximumSizeDp = null
                backend.maximumSizePx = null
            } else {
                _maximumSizeDp = value
                val d = backend.density.coerceAtLeast(0.5f)
                backend.maximumSizePx = IntSize(
                    (value.width.value * d).roundToInt().coerceAtLeast(1),
                    (value.height.value * d).roundToInt().coerceAtLeast(1),
                )
            }
        }

    var icon: Painter?
        get() = _iconPainter
        set(value) {
            _iconPainter = value
            if (isDisposed) return
            if (value == null) {
                backend.setIcon(null, 0, 0)
            } else {
                val rendered = rasterizePainterToArgb(value)
                if (rendered != null) {
                    val (pixels, w, h) = rendered
                    backend.setIcon(pixels, w, h)
                }
            }
        }

    fun setIcon(argbPixels: IntArray?, width: Int, height: Int) {
        _iconPainter = null
        if (!isDisposed) {
            backend.setIcon(argbPixels, width, height)
        }
    }

    fun setIcon(bitmap: ImageBitmap?) {
        _iconPainter = null
        if (isDisposed) return
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) {
            backend.setIcon(null, 0, 0)
            return
        }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        backend.setIcon(pixels, bitmap.width, bitmap.height)
    }

    private fun syncMinMaxSizePxForDensity(density: Float) {
        _minimumSizeDp?.let { minDp ->
            if (minDp.isSpecified) {
                backend.minimumSizePx = IntSize(
                    (minDp.width.value * density).roundToInt().coerceAtLeast(1),
                    (minDp.height.value * density).roundToInt().coerceAtLeast(1),
                )
            }
        }
        _maximumSizeDp?.let { maxDp ->
            if (maxDp.isSpecified) {
                backend.maximumSizePx = IntSize(
                    (maxDp.width.value * density).roundToInt().coerceAtLeast(1),
                    (maxDp.height.value * density).roundToInt().coerceAtLeast(1),
                )
            }
        }
    }

    val isFocused: Boolean
        get() = if (isDisposed) false else backend.isFocused

    var darkTitleBar: Boolean
        get() = if (isDisposed) false else backend.darkTitleBar
        set(value) {
            if (!isDisposed) backend.darkTitleBar = value
        }

    var visible: Boolean
        get() = if (isDisposed) false else backend.visible
        set(value) {
            if (!isDisposed) backend.visible = value
        }

    var resizable: Boolean
        get() = if (isDisposed) false else backend.resizable
        set(value) {
            if (!isDisposed) backend.resizable = value
        }

    var alwaysOnTop: Boolean
        get() = if (isDisposed) false else backend.alwaysOnTop
        set(value) {
            if (!isDisposed) backend.alwaysOnTop = value
        }

    var enabled: Boolean
        get() = if (isDisposed) false else backend.enabled
        set(value) {
            if (!isDisposed) backend.enabled = value
        }

    var focusable: Boolean
        get() = if (isDisposed) false else backend.focusable
        set(value) {
            if (!isDisposed) backend.focusable = value
        }

    val density: Density
        get() = scene.density

    val semanticsOwners: Collection<SemanticsOwner>
        get() = withSemanticsOwnersLock { trackedSemanticsOwners.toList() }

    val renderedFrames: Long
        get() = renderedFrameCount.toLong()

    val contentSizePx: IntSize
        get() = if (isDisposed) IntSize.Zero else backend.contentSizePx

    var compositionLocalContext: CompositionLocalContext?
        get() = if (isDisposed) null else scene.compositionLocalContext
        set(value) {
            if (!isDisposed) {
                scene.compositionLocalContext = value
            }
        }

    fun requestFocus() {
        if (!isDisposed) backend.requestFocus()
    }

    fun toFront() {
        if (!isDisposed) backend.toFront()
    }

    fun startDragMove() {
        if (!isDisposed) backend.startDragMove()
    }

    fun captureScreenshotToFile(path: String): Boolean {
        if (isDisposed || isRendering) return false
        pendingScreenshotPath = path
        lastScreenshotResult = false
        try {
            renderFrame(NativeDesktopPlatform.monotonicTimeNanos())
        } finally {
            if (pendingScreenshotPath == path) {
                pendingScreenshotPath = null
            }
        }
        return lastScreenshotResult
    }

    fun captureScreenshotBytes(): ByteArray? {
        if (isDisposed || isRendering) return null
        var captured: ByteArray? = null
        val previous = pendingSnapshotCallback
        pendingSnapshotCallback = { surface ->
            captured = encodeSurfaceAsPngBytes(surface)
        }
        try {
            renderFrame(NativeDesktopPlatform.monotonicTimeNanos(), isAdHocCapture = true)
        } finally {
            pendingSnapshotCallback = previous
        }
        return captured
    }

    fun captureRegionBytes(xPx: Int, yPx: Int, widthPx: Int, heightPx: Int): ByteArray? {
        if (isDisposed || isRendering || widthPx <= 0 || heightPx <= 0) return null
        var captured: ByteArray? = null
        val previous = pendingSnapshotCallback
        pendingSnapshotCallback = { surface ->
            captured = encodeSurfaceRegionAsPngBytes(surface, xPx, yPx, widthPx, heightPx)
        }
        try {
            renderFrame(NativeDesktopPlatform.monotonicTimeNanos(), isAdHocCapture = true)
        } finally {
            pendingSnapshotCallback = previous
        }
        return captured
    }

    fun captureRegionToFile(path: String, xPx: Int, yPx: Int, widthPx: Int, heightPx: Int): Boolean {
        val bytes = captureRegionBytes(xPx, yPx, widthPx, heightPx) ?: return false
        return try {
            NativeDesktopPlatform.writeBytesToFile(path, bytes)
        } catch (_: Throwable) {
            false
        }
    }

    fun resizeContentPx(width: Int, height: Int) {
        if (!isDisposed) {
            backend.setSizePx(width.coerceAtLeast(1), height.coerceAtLeast(1))
        }
    }

    fun injectPointerEvent(
        eventType: PointerEventType,
        positionPx: Offset,
        scrollDelta: Offset = Offset.Zero,
        button: PointerButton? = null,
        buttons: PointerButtons? = null,
        modifiers: PointerKeyboardModifiers? = null,
        timeMillis: Long = currentTimeMillis(),
        type: PointerType = PointerType.Mouse,
    ) {
        if (!isDisposed) {
            callbacks.onPointerEvent(
                eventType = eventType,
                positionPx = positionPx,
                scrollDelta = scrollDelta,
                button = button,
                buttons = buttons ?: lastPointerButtons,
                modifiers = modifiers ?: _windowInfo.keyboardModifiers,
                timeMillis = timeMillis,
                type = type,
            )
        }
    }

    fun injectKeyEvent(event: KeyEvent): Boolean {
        return if (isDisposed) false else callbacks.onKeyEvent(event)
    }

    fun injectImeCommitText(text: String) {
        if (!isDisposed) {
            callbacks.onImeCommitText(text)
        }
    }

    fun setContent(
        parentComposition: CompositionContext? = null,
        content: @Composable () -> Unit,
    ) {
        if (isDisposed) return
        scene.setContent(parentCompositionContext = parentComposition) {
            CompositionLocalProvider(LocalComposeWindow provides this@ComposeWindow) {
                content()
            }
        }
        backend.requestFrame()
    }

    internal fun showErrorDialog(title: String, message: String) {
        if (!isDisposed) {
            backend.showErrorDialog(title, message)
        }
    }

    fun dispose() {
        if (isDisposed) return
        isDisposed = true
        runQuietly { archComponentsOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE) }
        runQuietly { archComponentsOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_STOP) }
        runQuietly { archComponentsOwner.lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY) }
        runQuietly { archComponentsOwner.viewModelStore.clear() }
        runQuietly { scene.close() }
        withSemanticsOwnersLock { trackedSemanticsOwners.clear() }
        runQuietly { frameRecomposer.close() }
        runQuietly { backend.dispose() }
    }

    private fun renderFrame(frameTimeNanos: Long, isAdHocCapture: Boolean = false) {
        if (isDisposed) return
        if (isRendering) {
            backend.requestFrame()
            return
        }
        isRendering = true
        try {
        val configuredScreenshot = NativeDesktopRuntimeConfig.screenshotPath
        val exitAfterFrames = NativeDesktopRuntimeConfig.exitAfterFrames
        val nextFrameIndex = renderedFrameCount + 1
        val targetScreenshotFrame = if (exitAfterFrames > 0) exitAfterFrames else 2
        val autoScreenshotPath =
            if (!isAdHocCapture && !screenshotCaptured && configuredScreenshot != null && nextFrameIndex >= targetScreenshotFrame) {
                configuredScreenshot
            } else {
                null
            }
        val activeScreenshotPath = if (isAdHocCapture) null else (pendingScreenshotPath ?: autoScreenshotPath)
        val extraSnapshotCallback = pendingSnapshotCallback

        val snapshotCallback: ((Surface) -> Unit)? =
            if (activeScreenshotPath != null || extraSnapshotCallback != null) {
                { surface: Surface ->
                    if (activeScreenshotPath != null) {
                        val ok = saveSurfaceAsPng(surface, activeScreenshotPath)
                        if (activeScreenshotPath == pendingScreenshotPath) {
                            lastScreenshotResult = ok
                            pendingScreenshotPath = null
                        }
                        if (activeScreenshotPath == configuredScreenshot && ok) {
                            screenshotCaptured = true
                        }
                    }
                    extraSnapshotCallback?.invoke(surface)
                }
            } else {
                null
            }

        runCatchingWithHandler {
            backend.renderNow(
                frameTimeNanos = frameTimeNanos,
                draw = { skiaCanvas, width, height ->
                    val sizeInPx = IntSize(width.coerceAtLeast(1), height.coerceAtLeast(1))
                    if (_windowInfo.containerSize != sizeInPx) {
                        _windowInfo.containerSize = sizeInPx
                        _windowInfo.containerDpSize = sizeInPx.toSize().toDpSize(scene.density)
                    }
                    if (scene.size != sizeInPx) {
                        scene.size = sizeInPx
                    }
                    with(sceneRenderingScope) {
                        canvasHolder.drawInto(skiaCanvas) {
                            if (NativeDesktopPlatform.isFrameStatsEnabled) {
                                scene.renderTimed(
                                    frameRecomposer = frameRecomposer,
                                    canvas = this@drawInto,
                                    nanoTime = frameTimeNanos,
                                    nowNanos = NativeDesktopPlatform::monotonicTimeNanos,
                                    onPhases = NativeDesktopPlatform::recordComposePhases,
                                )
                            } else {
                                scene.render(frameRecomposer, this@drawInto, frameTimeNanos)
                            }
                        }
                    }
                },
                onSnapshot = snapshotCallback,
            )
            if (!isAdHocCapture) {
                renderedFrameCount = nextFrameIndex
                if (exitAfterFrames > 0) {
                    if (renderedFrameCount >= exitAfterFrames) {
                        onCloseRequestCallback()
                    } else {
                        backend.requestFrame()
                    }
                } else if (!screenshotCaptured && configuredScreenshot != null && renderedFrameCount < targetScreenshotFrame) {
                    backend.requestFrame()
                }
            }
        }
        } finally {
            isRendering = false
        }
    }

    @OptIn(ExperimentalAtomicApi::class)
    private inline fun <T> withSemanticsOwnersLock(block: () -> T): T {
        while (!semanticsOwnersLock.compareAndSet(0, 1)) {
            // Short spin around LinkedHashSet mutation or snapshot copy.
        }
        try {
            return block()
        } finally {
            semanticsOwnersLock.store(0)
        }
    }

    private inline fun runQuietly(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
        }
    }

    private fun saveSurfaceAsPng(surface: Surface, path: String): Boolean {
        return saveSurfaceAsPngFile(surface, path)
    }

    @OptIn(ExperimentalComposeUiApi::class)
    private inline fun runCatchingWithHandler(block: () -> Unit) {
        try {
            block()
        } catch (t: Throwable) {
            val handler = exceptionHandler
            if (handler != null) {
                handler.onException(t)
            } else {
                throw t
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
class ComposeDialog internal constructor(
    initialTitle: String = "Untitled",
    initialWidthPx: Int = 400,
    initialHeightPx: Int = 300,
    initialXPx: Int? = null,
    initialYPx: Int? = null,
    undecorated: Boolean = false,
    transparent: Boolean = false,
    resizable: Boolean = true,
    alwaysOnTop: Boolean = false,
    focusable: Boolean = true,
    ownerWindow: ComposeWindow? = null,
    modalityType: DialogModalityType = DialogModalityType.DocumentModal,
    coroutineContext: CoroutineContext = EmptyCoroutineContext,
    onCloseRequestCallback: () -> Unit = {},
    onPreviewKeyEventCallback: (KeyEvent) -> Boolean = { false },
    onKeyEventCallback: (KeyEvent) -> Boolean = { false },
    onStateSyncFromPlatform: ((IntSize, IntOffset, WindowPlacement, Boolean, Float) -> Unit)? = null,
) : ComposeWindow(
    initialTitle = initialTitle,
    initialWidthPx = initialWidthPx,
    initialHeightPx = initialHeightPx,
    initialXPx = initialXPx,
    initialYPx = initialYPx,
    undecorated = undecorated,
    transparent = transparent,
    resizable = resizable,
    alwaysOnTop = alwaysOnTop,
    focusable = focusable,
    isDialog = true,
    coroutineContext = coroutineContext,
    onCloseRequestCallback = onCloseRequestCallback,
    onPreviewKeyEventCallback = onPreviewKeyEventCallback,
    onKeyEventCallback = onKeyEventCallback,
    onStateSyncFromPlatform = onStateSyncFromPlatform,
) {
    init {
        if (modalityType != DialogModalityType.Modeless) {
            backend.setModalConfig(
                ownerHandle = ownerWindow?.nativeHandle,
                applicationModal = modalityType == DialogModalityType.ApplicationModal,
            )
        }
    }
}

internal fun rasterizePainterToArgb(
    painter: Painter,
    defaultSizePx: Int = 64,
): Triple<IntArray, Int, Int>? {
    return try {
        val intrinsic = painter.intrinsicSize
        val width = if (intrinsic.isSpecified && intrinsic.width.isFinite() && intrinsic.width > 0f) {
            intrinsic.width.roundToInt().coerceIn(1, 256)
        } else {
            defaultSizePx
        }
        val height = if (intrinsic.isSpecified && intrinsic.height.isFinite() && intrinsic.height > 0f) {
            intrinsic.height.roundToInt().coerceIn(1, 256)
        } else {
            defaultSizePx
        }
        val imageBitmap = ImageBitmap(width, height, ImageBitmapConfig.Argb8888, hasAlpha = true)
        val canvas = Canvas(imageBitmap)
        val drawScope = CanvasDrawScope()
        drawScope.draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = canvas,
            size = Size(width.toFloat(), height.toFloat()),
        ) {
            with(painter) {
                draw(size = this@draw.size)
            }
        }
        val pixels = IntArray(width * height)
        imageBitmap.readPixels(pixels)
        Triple(pixels, width, height)
    } catch (_: Throwable) {
        null
    }
}

internal fun encodeSurfaceAsPngViaReadPixels(surface: Surface): ByteArray? {
    val width = surface.width
    val height = surface.height
    if (width <= 0 || height <= 0) return null

    val gpuContext = surface.recordingContext
    if (gpuContext != null) {
        gpuContext.flushAndSubmit(surface, syncCpu = true)
    } else {
        surface.flushAndSubmit(syncCpu = true)
    }

    val rasterBitmap = Bitmap()
    return try {
        val info = ImageInfo.makeN32Premul(width, height, ColorSpace.sRGB)
        if (!rasterBitmap.allocPixels(info)) return null
        if (!surface.readPixels(rasterBitmap, 0, 0)) return null
        val rasterImage = Image.makeFromBitmap(rasterBitmap)
        try {
            val data = rasterImage.encodeToData(EncodedImageFormat.PNG) ?: return null
            try {
                data.bytes
            } finally {
                data.close()
            }
        } finally {
            rasterImage.close()
        }
    } catch (_: Throwable) {
        null
    } finally {
        rasterBitmap.close()
    }
}

internal fun encodeSurfaceAsPngBytes(surface: Surface): ByteArray? {
    val width = surface.width
    val height = surface.height
    if (width <= 0 || height <= 0) return null

    // Skiko native Image.encodeToData(PNG) returns null for GPU texture-backed SkImages,
    // so GPU surfaces (WGL OpenGL / X11 GLX / Wayland EGL) must read back into a CPU raster
    // Bitmap first. Skia readPixels automatically handles BOTTOM_LEFT framebuffer flipping.
    if (surface.recordingContext != null) {
        return encodeSurfaceAsPngViaReadPixels(surface)
    }

    return try {
        val image = surface.makeImageSnapshot()
        try {
            val data = image.encodeToData(EncodedImageFormat.PNG)
            if (data != null) {
                try {
                    return data.bytes
                } finally {
                    data.close()
                }
            }
        } finally {
            image.close()
        }
        encodeSurfaceAsPngViaReadPixels(surface)
    } catch (_: Throwable) {
        encodeSurfaceAsPngViaReadPixels(surface)
    }
}

internal fun encodeSurfaceRegionAsPngBytes(
    surface: Surface,
    xPx: Int,
    yPx: Int,
    widthPx: Int,
    heightPx: Int,
): ByteArray? {
    val surfaceWidth = surface.width
    val surfaceHeight = surface.height
    if (surfaceWidth <= 0 || surfaceHeight <= 0 || widthPx <= 0 || heightPx <= 0) return null

    val left = xPx.coerceIn(0, surfaceWidth)
    val top = yPx.coerceIn(0, surfaceHeight)
    val right = (xPx.toLong() + widthPx.toLong()).coerceIn(0L, surfaceWidth.toLong()).toInt()
    val bottom = (yPx.toLong() + heightPx.toLong()).coerceIn(0L, surfaceHeight.toLong()).toInt()
    val clampedWidth = right - left
    val clampedHeight = bottom - top
    if (clampedWidth <= 0 || clampedHeight <= 0) return null

    val gpuContext = surface.recordingContext
    if (gpuContext != null) {
        gpuContext.flushAndSubmit(surface, syncCpu = true)
    } else {
        surface.flushAndSubmit(syncCpu = true)
    }

    val rasterBitmap = Bitmap()
    return try {
        val info = ImageInfo.makeN32Premul(clampedWidth, clampedHeight, ColorSpace.sRGB)
        if (!rasterBitmap.allocPixels(info)) return null
        if (!surface.readPixels(rasterBitmap, left, top)) return null
        val rasterImage = Image.makeFromBitmap(rasterBitmap)
        try {
            val data = rasterImage.encodeToData(EncodedImageFormat.PNG) ?: return null
            try {
                data.bytes
            } finally {
                data.close()
            }
        } finally {
            rasterImage.close()
        }
    } catch (_: Throwable) {
        null
    } finally {
        rasterBitmap.close()
    }
}

internal fun saveSurfaceAsPngFile(surface: Surface, path: String): Boolean {
    val bytes = encodeSurfaceAsPngBytes(surface) ?: return false
    return try {
        NativeDesktopPlatform.writeBytesToFile(path, bytes)
    } catch (_: Throwable) {
        false
    }
}
