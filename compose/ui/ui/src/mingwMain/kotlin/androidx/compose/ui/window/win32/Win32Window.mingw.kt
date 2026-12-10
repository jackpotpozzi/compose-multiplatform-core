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

@file:OptIn(ExperimentalForeignApi::class)

package androidx.compose.ui.window.win32

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.NativeDesktopCursor
import androidx.compose.ui.input.pointer.NativeDesktopCursorType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.NativeDesktopPlatform
import androidx.compose.ui.window.NativeWindowBackend
import androidx.compose.ui.window.NativeWindowCallbacks
import androidx.compose.ui.window.WindowPlacement
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeNullPtr
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.toLong
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Surface
import platform.windows.AdjustWindowRectEx
import platform.windows.BeginPaint
import platform.windows.CFS_POINT
import platform.windows.COMPOSITIONFORM
import platform.windows.CS_HREDRAW
import platform.windows.CS_OWNDC
import platform.windows.CS_VREDRAW
import platform.windows.CW_USEDEFAULT
import platform.windows.CreateWindowExW
import platform.windows.DefWindowProcW
import platform.windows.DestroyWindow
import platform.windows.DragAcceptFiles
import platform.windows.DragFinish
import platform.windows.DragQueryFileW
import platform.windows.DragQueryPoint
import platform.windows.EnableWindow
import platform.windows.EndPaint
import platform.windows.GCS_COMPSTR
import platform.windows.GCS_RESULTSTR
import platform.windows.GWL_EXSTYLE
import platform.windows.GWL_STYLE
import platform.windows.GetClientRect
import platform.windows.GetDC
import platform.windows.GetDeviceCaps
import platform.windows.GetForegroundWindow
import platform.windows.GetModuleHandleW
import platform.windows.GetMonitorInfoW
import platform.windows.GetProcAddress
import platform.windows.GetWindowLongW
import platform.windows.GetWindowRect
import platform.windows.HCURSOR
import platform.windows.HDROP
import platform.windows.HIMC
import platform.windows.HMODULE
import platform.windows.HTCAPTION
import platform.windows.HTCLIENT
import platform.windows.HWND
import platform.windows.HWND_NOTOPMOST
import platform.windows.HWND_TOP
import platform.windows.HWND_TOPMOST
import platform.windows.IDC_ARROW
import platform.windows.IDC_CROSS
import platform.windows.IDC_HAND
import platform.windows.IDC_IBEAM
import platform.windows.IDC_NO
import platform.windows.IDC_SIZEALL
import platform.windows.IDC_SIZENS
import platform.windows.IDC_SIZEWE
import platform.windows.IDC_WAIT
import platform.windows.KillTimer
import platform.windows.LOGPIXELSX
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.LoadCursorW
import platform.windows.LoadLibraryW
import platform.windows.MB_ICONERROR
import platform.windows.MB_OK
import platform.windows.MINMAXINFO
import platform.windows.MK_LBUTTON
import platform.windows.MK_MBUTTON
import platform.windows.MK_RBUTTON
import platform.windows.MK_XBUTTON1
import platform.windows.MK_XBUTTON2
import platform.windows.MONITORINFO
import platform.windows.MONITOR_DEFAULTTONEAREST
import platform.windows.MessageBoxW
import platform.windows.MonitorFromWindow
import platform.windows.PAINTSTRUCT
import platform.windows.POINT
import platform.windows.RECT
import platform.windows.RegisterClassExW
import platform.windows.ReleaseCapture
import platform.windows.ReleaseDC
import platform.windows.SWP_FRAMECHANGED
import platform.windows.SWP_NOACTIVATE
import platform.windows.SWP_NOMOVE
import platform.windows.SWP_NOSIZE
import platform.windows.SWP_NOZORDER
import platform.windows.SW_HIDE
import platform.windows.SW_MAXIMIZE
import platform.windows.SW_MINIMIZE
import platform.windows.SW_RESTORE
import platform.windows.SW_SHOW
import platform.windows.SW_SHOWNA
import platform.windows.SendMessageW
import platform.windows.SetCapture
import platform.windows.SetCursor
import platform.windows.SetFocus
import platform.windows.SetForegroundWindow
import platform.windows.SetTimer
import platform.windows.SetWindowLongW
import platform.windows.SetWindowPos
import platform.windows.SetWindowTextW
import platform.windows.ShowWindow
import platform.windows.SIZE_MAXIMIZED
import platform.windows.SIZE_MINIMIZED
import platform.windows.SIZE_RESTORED
import platform.windows.TME_LEAVE
import platform.windows.TRACKMOUSEEVENT
import platform.windows.TrackMouseEvent
import platform.windows.UINT
import platform.windows.WCHARVar
import platform.windows.WHEEL_DELTA
import platform.windows.WM_CHAR
import platform.windows.WM_CLOSE
import platform.windows.WM_DPICHANGED
import platform.windows.WM_DROPFILES
import platform.windows.WM_ENTERSIZEMOVE
import platform.windows.WM_ERASEBKGND
import platform.windows.WM_EXITSIZEMOVE
import platform.windows.WM_GETMINMAXINFO
import platform.windows.WM_IME_COMPOSITION
import platform.windows.WM_IME_ENDCOMPOSITION
import platform.windows.WM_IME_STARTCOMPOSITION
import platform.windows.WM_KEYDOWN
import platform.windows.WM_KEYUP
import platform.windows.WM_KILLFOCUS
import platform.windows.WM_LBUTTONDOWN
import platform.windows.WM_LBUTTONUP
import platform.windows.WM_MBUTTONDOWN
import platform.windows.WM_MBUTTONUP
import platform.windows.WM_MOUSEHWHEEL
import platform.windows.WM_MOUSELEAVE
import platform.windows.WM_MOUSEMOVE
import platform.windows.WM_MOUSEWHEEL
import platform.windows.WM_MOVE
import platform.windows.WM_NCLBUTTONDOWN
import platform.windows.WM_PAINT
import platform.windows.WM_RBUTTONDOWN
import platform.windows.WM_RBUTTONUP
import platform.windows.WM_SETCURSOR
import platform.windows.WM_SETFOCUS
import platform.windows.WM_SIZE
import platform.windows.WM_SYSKEYDOWN
import platform.windows.WM_SYSKEYUP
import platform.windows.WM_TIMER
import platform.windows.WM_UNICHAR
import platform.windows.WM_XBUTTONDOWN
import platform.windows.WM_XBUTTONUP
import platform.windows.WNDCLASSEXW
import platform.windows.WPARAM
import platform.windows.WS_CAPTION
import platform.windows.WS_EX_APPWINDOW
import platform.windows.WS_EX_DLGMODALFRAME
import platform.windows.WS_EX_NOACTIVATE
import platform.windows.WS_EX_TOPMOST
import platform.windows.WS_MAXIMIZEBOX
import platform.windows.WS_MINIMIZEBOX
import platform.windows.WS_OVERLAPPEDWINDOW
import platform.windows.WS_POPUP
import platform.windows.WS_SYSMENU
import platform.windows.WS_THICKFRAME
import platform.windows.XBUTTON1
import platform.windows.XBUTTON2

private const val RESIZE_TIMER_ID: ULong = 1uL
private const val UNICODE_NOCHAR: UInt = 0xFFFFu
private const val DWMWA_USE_IMMERSIVE_DARK_MODE: UInt = 20u

private typealias SetProcessDpiAwarenessContextFn = CPointer<CFunction<(Long) -> Int>>
private typealias GetDpiForWindowFn = CPointer<CFunction<(HWND?) -> UInt>>
private typealias DwmSetWindowAttributeFn = CPointer<CFunction<(HWND?, UInt, COpaquePointer?, UInt) -> Int>>
private typealias ImmGetContextFn = CPointer<CFunction<(HWND?) -> HIMC?>>
private typealias ImmReleaseContextFn = CPointer<CFunction<(HWND?, HIMC?) -> Int>>
private typealias ImmGetCompositionStringWFn = CPointer<CFunction<(HIMC?, UInt, COpaquePointer?, UInt) -> Int>>
private typealias ImmSetCompositionWindowFn = CPointer<CFunction<(HIMC?, CPointer<COMPOSITIONFORM>?) -> Int>>

internal object Win32DynamicApis {
    private var initialized = false
    var getDpiForWindow: GetDpiForWindowFn? = null
    var dwmSetWindowAttribute: DwmSetWindowAttributeFn? = null
    var immGetContext: ImmGetContextFn? = null
    var immReleaseContext: ImmReleaseContextFn? = null
    var immGetCompositionStringW: ImmGetCompositionStringWFn? = null
    var immSetCompositionWindow: ImmSetCompositionWindowFn? = null

    fun ensureInitialized() {
        if (initialized) return
        initialized = true
        memScoped {
            val user32 = GetModuleHandleW("user32.dll".wcstr.ptr)
                ?: LoadLibraryW("user32.dll".wcstr.ptr)
            if (user32 != null) {
                val setDpiCtx = GetProcAddress(user32, "SetProcessDpiAwarenessContext".cstr.ptr)
                    ?.reinterpret<CFunction<(Long) -> Int>>()
                // DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 = -4
                setDpiCtx?.invoke(-4L)
                getDpiForWindow = GetProcAddress(user32, "GetDpiForWindow".cstr.ptr)
                    ?.reinterpret<CFunction<(HWND?) -> UInt>>()
            }

            val dwmapi: HMODULE? = LoadLibraryW("dwmapi.dll".wcstr.ptr)
            if (dwmapi != null) {
                dwmSetWindowAttribute = GetProcAddress(dwmapi, "DwmSetWindowAttribute".cstr.ptr)
                    ?.reinterpret<CFunction<(HWND?, UInt, COpaquePointer?, UInt) -> Int>>()
            }

            val imm32: HMODULE? = LoadLibraryW("imm32.dll".wcstr.ptr)
            if (imm32 != null) {
                immGetContext = GetProcAddress(imm32, "ImmGetContext".cstr.ptr)
                    ?.reinterpret<CFunction<(HWND?) -> HIMC?>>()
                immReleaseContext = GetProcAddress(imm32, "ImmReleaseContext".cstr.ptr)
                    ?.reinterpret<CFunction<(HWND?, HIMC?) -> Int>>()
                immGetCompositionStringW = GetProcAddress(imm32, "ImmGetCompositionStringW".cstr.ptr)
                    ?.reinterpret<CFunction<(HIMC?, UInt, COpaquePointer?, UInt) -> Int>>()
                immSetCompositionWindow = GetProcAddress(imm32, "ImmSetCompositionWindow".cstr.ptr)
                    ?.reinterpret<CFunction<(HIMC?, CPointer<COMPOSITIONFORM>?) -> Int>>()
            }
        }
    }

    fun systemDefaultDensity(): Float {
        ensureInitialized()
        val dc = GetDC(null) ?: return 1f
        return try {
            val dpi = GetDeviceCaps(dc, LOGPIXELSX)
            if (dpi > 0) dpi / 96f else 1f
        } finally {
            ReleaseDC(null, dc)
        }
    }

    fun windowDensity(hwnd: HWND): Float {
        ensureInitialized()
        val fn = getDpiForWindow
        if (fn != null) {
            val dpi = fn(hwnd).toInt()
            if (dpi > 0) return dpi / 96f
        }
        val dc = GetDC(hwnd) ?: return systemDefaultDensity()
        return try {
            val dpi = GetDeviceCaps(dc, LOGPIXELSX)
            if (dpi > 0) dpi / 96f else 1f
        } finally {
            ReleaseDC(hwnd, dc)
        }
    }
}

internal object Win32WindowRegistry {
    private val windows = mutableMapOf<Long, Win32Window>()

    fun register(hwnd: HWND, window: Win32Window) {
        windows[hwnd.rawValue.toLong()] = window
    }

    fun unregister(hwnd: HWND) {
        windows.remove(hwnd.rawValue.toLong())
    }

    fun find(hwnd: HWND?): Win32Window? {
        val key = hwnd?.rawValue?.toLong() ?: return null
        return windows[key]
    }

    fun hasPendingFrames(): Boolean = windows.values.any { it.needsFrame }

    fun renderDirtyWindows(frameTimeNanos: Long) {
        val snapshot = windows.values.toList()
        for (w in snapshot) {
            if (w.needsFrame && !w.isDisposed) {
                w.needsFrame = false
                w.triggerNeedRender(frameTimeNanos)
            }
        }
    }
}

private var win32WindowClassRegistered = false
private const val WIN32_WINDOW_CLASS_NAME = "ComposeNativeWin32Window"

private fun win32WndProc(
    hwnd: HWND?,
    msg: UINT,
    wParam: WPARAM,
    lParam: LPARAM,
): LRESULT {
    val window = Win32WindowRegistry.find(hwnd)
    if (window != null) {
        return window.handleMessage(msg, wParam, lParam)
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam)
}

internal class Win32Window(
    initialTitle: String,
    initialWidthPx: Int,
    initialHeightPx: Int,
    initialXPx: Int?,
    initialYPx: Int?,
    undecorated: Boolean,
    private val transparent: Boolean,
    resizable: Boolean,
    alwaysOnTop: Boolean,
    focusable: Boolean,
    private val isDialog: Boolean,
    private val callbacks: NativeWindowCallbacks,
    private val onWakeUp: () -> Unit,
) : NativeWindowBackend {

    internal var isDisposed = false
    internal var needsFrame = false

    private val hwnd: HWND
    private var renderer: Win32SurfaceRenderer? = null

    private var _title = initialTitle
    private var _visible = false
    private var _resizable = resizable
    private var _undecorated = undecorated
    private var _alwaysOnTop = alwaysOnTop
    private var _enabled = true
    private var _focusable = focusable
    private var _darkTitleBar = false
    private var _minimumSizePx: IntSize? = null
    private var _placement = WindowPlacement.Floating
    private var _isMinimized = false
    private var _contentSizePx = IntSize(initialWidthPx.coerceAtLeast(1), initialHeightPx.coerceAtLeast(1))
    private var _positionPx = IntOffset(initialXPx ?: 100, initialYPx ?: 100)
    private var _density = 1f

    private var savedStyleBeforeFullscreen: Int = 0
    private var savedExStyleBeforeFullscreen: Int = 0
    private var savedRectBeforeFullscreen: IntArray? = null

    private var isPointerInside = false
    private var inSizeMove = false
    private var pendingHighSurrogate: Char = '\u0000'
    private var currentCursor: HCURSOR? = LoadCursorW(null, IDC_ARROW)

    init {
        Win32DynamicApis.ensureInitialized()
        val hInstance = GetModuleHandleW(null)
        memScoped {
            if (!win32WindowClassRegistered) {
                val wc = alloc<WNDCLASSEXW>()
                wc.cbSize = sizeOf<WNDCLASSEXW>().toUInt()
                wc.style = (CS_HREDRAW or CS_VREDRAW or CS_OWNDC).toUInt()
                wc.lpfnWndProc = staticCFunction(::win32WndProc)
                wc.hInstance = hInstance
                wc.hCursor = LoadCursorW(null, IDC_ARROW)
                wc.lpszClassName = WIN32_WINDOW_CLASS_NAME.wcstr.ptr
                RegisterClassExW(wc.ptr)
                win32WindowClassRegistered = true
            }

            val style = computeStyle(_undecorated, _resizable, isDialog)
            val exStyle = computeExStyle(_alwaysOnTop, _focusable, isDialog)

            val rect = alloc<RECT>()
            rect.left = 0
            rect.top = 0
            rect.right = _contentSizePx.width
            rect.bottom = _contentSizePx.height
            AdjustWindowRectEx(rect.ptr, style, 0, exStyle)

            val outerW = (rect.right - rect.left).coerceAtLeast(1)
            val outerH = (rect.bottom - rect.top).coerceAtLeast(1)
            val x = initialXPx ?: CW_USEDEFAULT
            val y = initialYPx ?: CW_USEDEFAULT

            hwnd = CreateWindowExW(
                exStyle,
                WIN32_WINDOW_CLASS_NAME.wcstr.ptr,
                initialTitle.wcstr.ptr,
                style,
                x, y, outerW, outerH,
                null,
                null,
                hInstance,
                null,
            ) ?: error("Win32 CreateWindowExW failed")
        }

        Win32WindowRegistry.register(hwnd, this)
        DragAcceptFiles(hwnd, 1)
        _density = Win32DynamicApis.windowDensity(hwnd)
        refreshGeometryFromHwnd()

        val preferSoftware = NativeDesktopPlatform.getEnv("COMPOSE_RENDER_API")
            ?.equals("SOFTWARE", ignoreCase = true) == true
        renderer = createWin32SurfaceRenderer(hwnd, preferSoftware, transparent)
    }

    override val nativeHandle: Long
        get() = hwnd.rawValue.toLong()

    override var title: String
        get() = _title
        set(value) {
            _title = value
            if (!isDisposed) {
                memScoped {
                    SetWindowTextW(hwnd, value.wcstr.ptr)
                }
            }
        }

    override var visible: Boolean
        get() = _visible
        set(value) {
            _visible = value
            if (!isDisposed) {
                val cmd = when {
                    !value -> SW_HIDE
                    _isMinimized -> SW_MINIMIZE
                    _placement == WindowPlacement.Maximized -> SW_MAXIMIZE
                    !_focusable -> SW_SHOWNA
                    else -> SW_SHOW
                }
                ShowWindow(hwnd, cmd)
                if (value) {
                    requestFrame()
                }
            }
        }

    override var resizable: Boolean
        get() = _resizable
        set(value) {
            if (_resizable == value) return
            _resizable = value
            if (!isDisposed && _placement != WindowPlacement.Fullscreen) {
                applyWindowStyles()
            }
        }

    override var undecorated: Boolean
        get() = _undecorated
        set(value) {
            if (_undecorated == value) return
            _undecorated = value
            if (!isDisposed && _placement != WindowPlacement.Fullscreen) {
                applyWindowStyles()
            }
        }

    override var alwaysOnTop: Boolean
        get() = _alwaysOnTop
        set(value) {
            if (_alwaysOnTop == value) return
            _alwaysOnTop = value
            if (!isDisposed) {
                SetWindowPos(
                    hwnd,
                    if (value) HWND_TOPMOST else HWND_NOTOPMOST,
                    0, 0, 0, 0,
                    (SWP_NOMOVE or SWP_NOSIZE or SWP_NOACTIVATE).toUInt(),
                )
            }
        }

    override var enabled: Boolean
        get() = _enabled
        set(value) {
            _enabled = value
            if (!isDisposed) {
                EnableWindow(hwnd, if (value) 1 else 0)
            }
        }

    override var focusable: Boolean
        get() = _focusable
        set(value) {
            if (_focusable == value) return
            _focusable = value
            if (!isDisposed) {
                applyWindowStyles()
            }
        }

    override var darkTitleBar: Boolean
        get() = _darkTitleBar
        set(value) {
            _darkTitleBar = value
            if (!isDisposed) {
                val fn = Win32DynamicApis.dwmSetWindowAttribute ?: return
                memScoped {
                    val enabledFlag = alloc<IntVar>()
                    enabledFlag.value = if (value) 1 else 0
                    fn(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, enabledFlag.ptr, sizeOf<IntVar>().toUInt())
                }
            }
        }

    override var minimumSizePx: IntSize?
        get() = _minimumSizePx
        set(value) {
            _minimumSizePx = value
        }

    override val isFocused: Boolean
        get() = !isDisposed && GetForegroundWindow() == hwnd

    override var placement: WindowPlacement
        get() = _placement
        set(value) {
            if (_placement == value || isDisposed) return
            val old = _placement
            _placement = value
            if (old == WindowPlacement.Fullscreen && value != WindowPlacement.Fullscreen) {
                exitFullscreen()
            }
            when (value) {
                WindowPlacement.Floating -> ShowWindow(hwnd, SW_RESTORE)
                WindowPlacement.Maximized -> ShowWindow(hwnd, SW_MAXIMIZE)
                WindowPlacement.Fullscreen -> enterFullscreen()
            }
            requestFrame()
        }

    override var isMinimized: Boolean
        get() = _isMinimized
        set(value) {
            if (_isMinimized == value || isDisposed) return
            _isMinimized = value
            ShowWindow(hwnd, if (value) SW_MINIMIZE else SW_RESTORE)
        }

    override val contentSizePx: IntSize
        get() = _contentSizePx

    override val density: Float
        get() = _density

    override var positionPx: IntOffset
        get() = _positionPx
        set(value) {
            _positionPx = value
            if (!isDisposed && _placement == WindowPlacement.Floating) {
                SetWindowPos(
                    hwnd,
                    null,
                    value.x,
                    value.y,
                    0,
                    0,
                    (SWP_NOSIZE or SWP_NOZORDER or SWP_NOACTIVATE).toUInt(),
                )
            }
        }

    override fun setSizePx(width: Int, height: Int) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        _contentSizePx = IntSize(safeW, safeH)
        if (!isDisposed && _placement == WindowPlacement.Floating) {
            memScoped {
                val rect = alloc<RECT>()
                rect.left = 0
                rect.top = 0
                rect.right = safeW
                rect.bottom = safeH
                val style = GetWindowLongW(hwnd, GWL_STYLE).toUInt()
                val exStyle = GetWindowLongW(hwnd, GWL_EXSTYLE).toUInt()
                AdjustWindowRectEx(rect.ptr, style, 0, exStyle)
                SetWindowPos(
                    hwnd,
                    null,
                    0,
                    0,
                    rect.right - rect.left,
                    rect.bottom - rect.top,
                    (SWP_NOMOVE or SWP_NOZORDER or SWP_NOACTIVATE).toUInt(),
                )
            }
        }
    }

    override fun requestFocus() {
        if (!isDisposed) {
            SetForegroundWindow(hwnd)
            SetFocus(hwnd)
        }
    }

    override fun toFront() {
        if (!isDisposed) {
            SetWindowPos(
                hwnd,
                HWND_TOP,
                0, 0, 0, 0,
                (SWP_NOMOVE or SWP_NOSIZE).toUInt(),
            )
            SetForegroundWindow(hwnd)
        }
    }

    override fun startDragMove() {
        if (!isDisposed) {
            ReleaseCapture()
            SendMessageW(hwnd, WM_NCLBUTTONDOWN.toUInt(), HTCAPTION.toULong(), 0L)
        }
    }

    override fun setPointerIcon(pointerIcon: PointerIcon) {
        val cursorType = (pointerIcon as? NativeDesktopCursor)?.type ?: NativeDesktopCursorType.Default
        val resId = when (cursorType) {
            NativeDesktopCursorType.Default -> IDC_ARROW
            NativeDesktopCursorType.Crosshair -> IDC_CROSS
            NativeDesktopCursorType.Text -> IDC_IBEAM
            NativeDesktopCursorType.Hand -> IDC_HAND
            NativeDesktopCursorType.ResizeHorizontal -> IDC_SIZEWE
            NativeDesktopCursorType.ResizeVertical -> IDC_SIZENS
            NativeDesktopCursorType.Move -> IDC_SIZEALL
            NativeDesktopCursorType.Wait -> IDC_WAIT
            NativeDesktopCursorType.NotAllowed -> IDC_NO
            NativeDesktopCursorType.Custom -> IDC_ARROW
        }
        currentCursor = LoadCursorW(null, resId)
        if (isPointerInside && currentCursor != null) {
            SetCursor(currentCursor)
        }
    }

    override fun setImeCursorRect(x: Int, y: Int, width: Int, height: Int) {
        if (isDisposed) return
        val getCtx = Win32DynamicApis.immGetContext ?: return
        val setWin = Win32DynamicApis.immSetCompositionWindow ?: return
        val releaseCtx = Win32DynamicApis.immReleaseContext ?: return
        val himc = getCtx(hwnd) ?: return
        try {
            memScoped {
                val form = alloc<COMPOSITIONFORM>()
                form.dwStyle = CFS_POINT.toUInt()
                form.ptCurrentPos.x = x
                form.ptCurrentPos.y = y + height
                setWin(himc, form.ptr)
            }
        } finally {
            releaseCtx(hwnd, himc)
        }
    }

    override fun requestFrame() {
        if (isDisposed) return
        needsFrame = true
        onWakeUp()
    }

    override fun renderNow(
        frameTimeNanos: Long,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
    ) {
        if (isDisposed) return
        val currentRenderer = renderer ?: return
        try {
            currentRenderer.render(_contentSizePx.width, _contentSizePx.height, draw, onSnapshot)
        } catch (_: Throwable) {
            // If GPU rendering fails mid-session, automatically fall back to software rendering.
            if (currentRenderer is Win32OpenGLRenderer) {
                try {
                    currentRenderer.dispose()
                } catch (_: Throwable) {}
                val fallback = Win32SoftwareRenderer(hwnd, transparent)
                renderer = fallback
                fallback.render(_contentSizePx.width, _contentSizePx.height, draw, onSnapshot)
            }
        }
    }

    override fun showErrorDialog(title: String, message: String) {
        memScoped {
            MessageBoxW(
                if (isDisposed) null else hwnd,
                message.wcstr.ptr,
                title.wcstr.ptr,
                (MB_OK or MB_ICONERROR).toUInt(),
            )
        }
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        needsFrame = false
        renderer?.dispose()
        renderer = null
        Win32WindowRegistry.unregister(hwnd)
        DestroyWindow(hwnd)
    }

    internal fun triggerNeedRender(frameTimeNanos: Long) {
        if (!isDisposed) {
            callbacks.onNeedRender(frameTimeNanos)
        }
    }

    internal fun handleMessage(msg: UINT, wParam: WPARAM, lParam: LPARAM): LRESULT {
        when (msg.toInt()) {
            WM_CLOSE -> {
                callbacks.onCloseRequested()
                return 0L
            }
            WM_ERASEBKGND -> {
                return 1L
            }
            WM_PAINT -> {
                memScoped {
                    val ps = alloc<PAINTSTRUCT>()
                    BeginPaint(hwnd, ps.ptr)
                    EndPaint(hwnd, ps.ptr)
                }
                if (!isDisposed) {
                    needsFrame = false
                    callbacks.onNeedRender(Win32Clock.monotonicTimeNanos())
                }
                return 0L
            }
            WM_ENTERSIZEMOVE -> {
                inSizeMove = true
                SetTimer(hwnd, RESIZE_TIMER_ID, 16u, null)
                return 0L
            }
            WM_EXITSIZEMOVE -> {
                inSizeMove = false
                KillTimer(hwnd, RESIZE_TIMER_ID)
                requestFrame()
                return 0L
            }
            WM_TIMER -> {
                if (inSizeMove && wParam == RESIZE_TIMER_ID) {
                    needsFrame = false
                    callbacks.onNeedRender(Win32Clock.monotonicTimeNanos())
                    return 0L
                }
            }
            WM_SIZE -> {
                val width = (lParam and 0xFFFFL).toInt()
                val height = ((lParam shr 16) and 0xFFFFL).toInt()
                val sizeType = wParam.toInt()
                val newMinimized = sizeType == SIZE_MINIMIZED
                val newPlacement = when {
                    _placement == WindowPlacement.Fullscreen -> WindowPlacement.Fullscreen
                    sizeType == SIZE_MAXIMIZED -> WindowPlacement.Maximized
                    sizeType == SIZE_RESTORED -> WindowPlacement.Floating
                    else -> _placement
                }
                if (newMinimized != _isMinimized || newPlacement != _placement) {
                    _isMinimized = newMinimized
                    _placement = newPlacement
                    callbacks.onPlacementChanged(newPlacement, newMinimized)
                }
                if (width > 0 && height > 0) {
                    _contentSizePx = IntSize(width, height)
                    callbacks.onResized(width, height, _density)
                    // Synchronous repaint during live resize eliminates flicker/black edges
                    needsFrame = false
                    callbacks.onNeedRender(Win32Clock.monotonicTimeNanos())
                }
                return 0L
            }
            WM_MOVE -> {
                refreshPositionFromHwnd()
                callbacks.onMoved(_positionPx.x, _positionPx.y)
                return 0L
            }
            WM_DPICHANGED -> {
                val newDpi = ((wParam.toLong() shr 16) and 0xFFFFL).toInt()
                if (newDpi > 0) {
                    _density = newDpi / 96f
                }
                if (lParam != 0L) {
                    val suggested = kotlinx.cinterop.interpretCPointer<RECT>(
                        kotlinx.cinterop.nativeNullPtr + lParam
                    )
                    if (suggested != null) {
                        val r = suggested.pointed
                        SetWindowPos(
                            hwnd,
                            null,
                            r.left,
                            r.top,
                            r.right - r.left,
                            r.bottom - r.top,
                            (SWP_NOZORDER or SWP_NOACTIVATE).toUInt(),
                        )
                    }
                }
                refreshGeometryFromHwnd()
                callbacks.onResized(_contentSizePx.width, _contentSizePx.height, _density)
                return 0L
            }
            WM_GETMINMAXINFO -> {
                val minSize = _minimumSizePx
                if (minSize != null && lParam != 0L) {
                    val mmi = kotlinx.cinterop.interpretCPointer<MINMAXINFO>(
                        kotlinx.cinterop.nativeNullPtr + lParam
                    )
                    if (mmi != null) {
                        memScoped {
                            val rect = alloc<RECT>()
                            rect.left = 0
                            rect.top = 0
                            rect.right = minSize.width
                            rect.bottom = minSize.height
                            val style = GetWindowLongW(hwnd, GWL_STYLE).toUInt()
                            val exStyle = GetWindowLongW(hwnd, GWL_EXSTYLE).toUInt()
                            AdjustWindowRectEx(rect.ptr, style, 0, exStyle)
                            mmi.pointed.ptMinTrackSize.x = rect.right - rect.left
                            mmi.pointed.ptMinTrackSize.y = rect.bottom - rect.top
                        }
                        return 0L
                    }
                }
            }
            WM_SETFOCUS -> {
                callbacks.onFocusChanged(true)
                return 0L
            }
            WM_KILLFOCUS -> {
                callbacks.onFocusChanged(false)
                return 0L
            }
            WM_SETCURSOR -> {
                val hitTest = (lParam and 0xFFFFL).toInt()
                if (hitTest == HTCLIENT && currentCursor != null) {
                    SetCursor(currentCursor)
                    return 1L
                }
            }
            WM_MOUSEMOVE -> {
                val pos = extractMousePos(lParam)
                val buttons = extractPointerButtons(wParam)
                val mods = currentWin32KeyboardModifiers()
                if (!isPointerInside) {
                    isPointerInside = true
                    memScoped {
                        val tme = alloc<TRACKMOUSEEVENT>()
                        tme.cbSize = sizeOf<TRACKMOUSEEVENT>().toUInt()
                        tme.dwFlags = TME_LEAVE.toUInt()
                        tme.hwndTrack = hwnd
                        TrackMouseEvent(tme.ptr)
                    }
                    callbacks.onPointerEvent(
                        eventType = PointerEventType.Enter,
                        positionPx = pos,
                        buttons = buttons,
                        modifiers = mods,
                    )
                }
                callbacks.onPointerEvent(
                    eventType = PointerEventType.Move,
                    positionPx = pos,
                    buttons = buttons,
                    modifiers = mods,
                )
                return 0L
            }
            WM_MOUSELEAVE -> {
                isPointerInside = false
                callbacks.onPointerEvent(
                    eventType = PointerEventType.Exit,
                    positionPx = Offset.Zero,
                    buttons = PointerButtons(),
                    modifiers = currentWin32KeyboardModifiers(),
                )
                return 0L
            }
            WM_LBUTTONDOWN -> {
                SetCapture(hwnd)
                dispatchMouseButton(PointerEventType.Press, PointerButton.Primary, wParam, lParam)
                return 0L
            }
            WM_LBUTTONUP -> {
                ReleaseCapture()
                dispatchMouseButton(PointerEventType.Release, PointerButton.Primary, wParam, lParam)
                return 0L
            }
            WM_RBUTTONDOWN -> {
                SetCapture(hwnd)
                dispatchMouseButton(PointerEventType.Press, PointerButton.Secondary, wParam, lParam)
                return 0L
            }
            WM_RBUTTONUP -> {
                ReleaseCapture()
                dispatchMouseButton(PointerEventType.Release, PointerButton.Secondary, wParam, lParam)
                return 0L
            }
            WM_MBUTTONDOWN -> {
                SetCapture(hwnd)
                dispatchMouseButton(PointerEventType.Press, PointerButton.Tertiary, wParam, lParam)
                return 0L
            }
            WM_MBUTTONUP -> {
                ReleaseCapture()
                dispatchMouseButton(PointerEventType.Release, PointerButton.Tertiary, wParam, lParam)
                return 0L
            }
            WM_XBUTTONDOWN -> {
                SetCapture(hwnd)
                val xBtn = ((wParam.toLong() shr 16) and 0xFFFFL).toInt()
                val button = if (xBtn == XBUTTON1) PointerButton.Back else PointerButton.Forward
                dispatchMouseButton(PointerEventType.Press, button, wParam, lParam)
                return 1L
            }
            WM_XBUTTONUP -> {
                ReleaseCapture()
                val xBtn = ((wParam.toLong() shr 16) and 0xFFFFL).toInt()
                val button = if (xBtn == XBUTTON1) PointerButton.Back else PointerButton.Forward
                dispatchMouseButton(PointerEventType.Release, button, wParam, lParam)
                return 1L
            }
            WM_MOUSEWHEEL -> {
                val delta = ((wParam.toLong() shr 16) and 0xFFFFL).toShort().toFloat() / WHEEL_DELTA.toFloat()
                val pos = screenToClientMousePos(lParam)
                callbacks.onPointerEvent(
                    eventType = PointerEventType.Scroll,
                    positionPx = pos,
                    scrollDelta = Offset(x = 0f, y = -delta),
                    buttons = extractPointerButtons(wParam),
                    modifiers = currentWin32KeyboardModifiers(),
                )
                return 0L
            }
            WM_MOUSEHWHEEL -> {
                val delta = ((wParam.toLong() shr 16) and 0xFFFFL).toShort().toFloat() / WHEEL_DELTA.toFloat()
                val pos = screenToClientMousePos(lParam)
                callbacks.onPointerEvent(
                    eventType = PointerEventType.Scroll,
                    positionPx = pos,
                    scrollDelta = Offset(x = delta, y = 0f),
                    buttons = extractPointerButtons(wParam),
                    modifiers = currentWin32KeyboardModifiers(),
                )
                return 0L
            }
            WM_KEYDOWN, WM_SYSKEYDOWN -> {
                val key = mapWin32VirtualKey(wParam.toInt(), lParam)
                val event = createWin32KeyEvent(key = key, type = KeyEventType.KeyDown, codePoint = 0)
                val consumed = callbacks.onKeyEvent(event)
                if (consumed && msg.toInt() == WM_KEYDOWN) return 0L
            }
            WM_KEYUP, WM_SYSKEYUP -> {
                val key = mapWin32VirtualKey(wParam.toInt(), lParam)
                val event = createWin32KeyEvent(key = key, type = KeyEventType.KeyUp, codePoint = 0)
                if (callbacks.onKeyEvent(event)) return 0L
            }
            WM_CHAR -> {
                val unit = (wParam.toInt() and 0xFFFF).toChar()
                if (unit in '\uD800'..'\uDBFF') {
                    pendingHighSurrogate = unit
                } else if (unit in '\uDC00'..'\uDFFF') {
                    val high = pendingHighSurrogate
                    pendingHighSurrogate = '\u0000'
                    if (high in '\uD800'..'\uDBFF') {
                        val cp = 0x10000 + ((high.code - 0xD800) shl 10) + (unit.code - 0xDC00)
                        callbacks.onKeyEvent(
                            createWin32KeyEvent(Key.Unknown, KeyEventType.KeyDown, codePoint = cp)
                        )
                    }
                } else {
                    pendingHighSurrogate = '\u0000'
                    callbacks.onKeyEvent(
                        createWin32KeyEvent(Key.Unknown, KeyEventType.KeyDown, codePoint = unit.code)
                    )
                }
                return 0L
            }
            WM_UNICHAR -> {
                if (wParam.toUInt() == UNICODE_NOCHAR) {
                    return 1L
                }
                val cp = wParam.toInt()
                if (cp > 0) {
                    callbacks.onKeyEvent(
                        createWin32KeyEvent(Key.Unknown, KeyEventType.KeyDown, codePoint = cp)
                    )
                }
                return 0L
            }
            WM_IME_STARTCOMPOSITION -> {
                return 0L
            }
            WM_IME_COMPOSITION -> {
                val flags = lParam.toInt()
                if ((flags and GCS_RESULTSTR) != 0) {
                    val committed = readImeString(GCS_RESULTSTR.toUInt())
                    if (!committed.isNullOrEmpty()) {
                        callbacks.onImeCommitText(committed)
                    }
                }
                if ((flags and GCS_COMPSTR) != 0) {
                    val composing = readImeString(GCS_COMPSTR.toUInt()) ?: ""
                    callbacks.onImePreeditText(composing, composing.length)
                }
                return 0L
            }
            WM_IME_ENDCOMPOSITION -> {
                callbacks.onImePreeditText("", 0)
                return 0L
            }
            WM_DROPFILES -> {
                val hDrop = kotlinx.cinterop.interpretCPointer<platform.windows.HDROP__>(
                    kotlinx.cinterop.nativeNullPtr + wParam.toLong()
                )
                if (hDrop != null) {
                    handleDropFiles(hDrop)
                }
                return 0L
            }
        }
        return DefWindowProcW(hwnd, msg, wParam, lParam)
    }

    private fun handleDropFiles(hDrop: HDROP) = memScoped {
        try {
            val pt = alloc<POINT>()
            DragQueryPoint(hDrop, pt.ptr)
            val count = DragQueryFileW(hDrop, 0xFFFFFFFFu, null, 0u).toInt()
            val files = mutableListOf<String>()
            for (i in 0 until count) {
                val len = DragQueryFileW(hDrop, i.toUInt(), null, 0u).toInt()
                if (len > 0) {
                    val buf = allocArray<WCHARVar>(len + 1)
                    DragQueryFileW(hDrop, i.toUInt(), buf, (len + 1).toUInt())
                    files.add(buf.toKStringFromUtf16())
                }
            }
            if (files.isNotEmpty()) {
                callbacks.onFilesDropped(files, Offset(pt.x.toFloat(), pt.y.toFloat()))
            }
        } finally {
            DragFinish(hDrop)
        }
    }

    private fun readImeString(index: UInt): String? {
        val getCtx = Win32DynamicApis.immGetContext ?: return null
        val getStr = Win32DynamicApis.immGetCompositionStringW ?: return null
        val releaseCtx = Win32DynamicApis.immReleaseContext ?: return null
        val himc = getCtx(hwnd) ?: return null
        return try {
            val byteLen = getStr(himc, index, null, 0u)
            if (byteLen <= 0) return ""
            memScoped {
                val charCount = byteLen / 2
                val buf = allocArray<WCHARVar>(charCount + 1)
                getStr(himc, index, buf, byteLen.toUInt())
                buf[charCount] = 0u
                buf.toKStringFromUtf16()
            }
        } finally {
            releaseCtx(hwnd, himc)
        }
    }

    private fun dispatchMouseButton(
        eventType: PointerEventType,
        button: PointerButton,
        wParam: WPARAM,
        lParam: LPARAM,
    ) {
        callbacks.onPointerEvent(
            eventType = eventType,
            positionPx = extractMousePos(lParam),
            button = button,
            buttons = extractPointerButtons(wParam),
            modifiers = currentWin32KeyboardModifiers(),
        )
    }

    private fun extractMousePos(lParam: LPARAM): Offset {
        val x = (lParam and 0xFFFFL).toShort().toFloat()
        val y = ((lParam shr 16) and 0xFFFFL).toShort().toFloat()
        return Offset(x, y)
    }

    private fun screenToClientMousePos(lParam: LPARAM): Offset = memScoped {
        val pt = alloc<POINT>()
        pt.x = (lParam and 0xFFFFL).toShort().toInt()
        pt.y = ((lParam shr 16) and 0xFFFFL).toShort().toInt()
        platform.windows.ScreenToClient(hwnd, pt.ptr)
        Offset(pt.x.toFloat(), pt.y.toFloat())
    }

    private fun extractPointerButtons(wParam: WPARAM): PointerButtons {
        val flags = (wParam.toLong() and 0xFFFFL).toInt()
        return PointerButtons(
            isPrimaryPressed = (flags and MK_LBUTTON) != 0,
            isSecondaryPressed = (flags and MK_RBUTTON) != 0,
            isTertiaryPressed = (flags and MK_MBUTTON) != 0,
            isBackPressed = (flags and MK_XBUTTON1) != 0,
            isForwardPressed = (flags and MK_XBUTTON2) != 0,
        )
    }

    private fun computeStyle(undecorated: Boolean, resizable: Boolean, isDialog: Boolean): UInt {
        if (undecorated) return WS_POPUP.toUInt()
        var style = WS_CAPTION or WS_SYSMENU
        if (!isDialog) {
            style = style or WS_MINIMIZEBOX
        }
        if (resizable) {
            style = style or WS_THICKFRAME or WS_MAXIMIZEBOX
        }
        return style.toUInt()
    }

    private fun computeExStyle(alwaysOnTop: Boolean, focusable: Boolean, isDialog: Boolean): UInt {
        var exStyle = if (isDialog) WS_EX_DLGMODALFRAME else WS_EX_APPWINDOW
        if (alwaysOnTop) exStyle = exStyle or WS_EX_TOPMOST
        if (!focusable) exStyle = exStyle or WS_EX_NOACTIVATE
        return exStyle.toUInt()
    }

    private fun applyWindowStyles() {
        val style = computeStyle(_undecorated, _resizable, isDialog)
        val exStyle = computeExStyle(_alwaysOnTop, _focusable, isDialog)
        SetWindowLongW(hwnd, GWL_STYLE, style.toInt())
        SetWindowLongW(hwnd, GWL_EXSTYLE, exStyle.toInt())
        SetWindowPos(
            hwnd,
            null,
            0, 0, 0, 0,
            (SWP_NOMOVE or SWP_NOSIZE or SWP_NOZORDER or SWP_FRAMECHANGED or SWP_NOACTIVATE).toUInt(),
        )
    }

    private fun enterFullscreen() = memScoped {
        savedStyleBeforeFullscreen = GetWindowLongW(hwnd, GWL_STYLE)
        savedExStyleBeforeFullscreen = GetWindowLongW(hwnd, GWL_EXSTYLE)
        val rect = alloc<RECT>()
        GetWindowRect(hwnd, rect.ptr)
        savedRectBeforeFullscreen = intArrayOf(rect.left, rect.top, rect.right, rect.bottom)

        val monitor = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST.toUInt())
        val mi = alloc<MONITORINFO>()
        mi.cbSize = sizeOf<MONITORINFO>().toUInt()
        if (GetMonitorInfoW(monitor, mi.ptr) != 0) {
            SetWindowLongW(hwnd, GWL_STYLE, (savedStyleBeforeFullscreen and WS_OVERLAPPEDWINDOW.inv()) or WS_POPUP.toInt())
            SetWindowPos(
                hwnd,
                HWND_TOP,
                mi.rcMonitor.left,
                mi.rcMonitor.top,
                mi.rcMonitor.right - mi.rcMonitor.left,
                mi.rcMonitor.bottom - mi.rcMonitor.top,
                SWP_FRAMECHANGED.toUInt(),
            )
        }
    }

    private fun exitFullscreen() {
        if (savedStyleBeforeFullscreen != 0) {
            SetWindowLongW(hwnd, GWL_STYLE, savedStyleBeforeFullscreen)
            SetWindowLongW(hwnd, GWL_EXSTYLE, savedExStyleBeforeFullscreen)
            val saved = savedRectBeforeFullscreen
            if (saved != null) {
                SetWindowPos(
                    hwnd,
                    null,
                    saved[0],
                    saved[1],
                    saved[2] - saved[0],
                    saved[3] - saved[1],
                    (SWP_NOZORDER or SWP_FRAMECHANGED).toUInt(),
                )
            }
            savedRectBeforeFullscreen = null
        }
    }

    private fun refreshGeometryFromHwnd() = memScoped {
        val client = alloc<RECT>()
        if (GetClientRect(hwnd, client.ptr) != 0) {
            val w = (client.right - client.left).coerceAtLeast(1)
            val h = (client.bottom - client.top).coerceAtLeast(1)
            _contentSizePx = IntSize(w, h)
        }
        refreshPositionFromHwnd()
    }

    private fun refreshPositionFromHwnd() = memScoped {
        val rect = alloc<RECT>()
        if (GetWindowRect(hwnd, rect.ptr) != 0) {
            _positionPx = IntOffset(rect.left, rect.top)
        }
    }
}
