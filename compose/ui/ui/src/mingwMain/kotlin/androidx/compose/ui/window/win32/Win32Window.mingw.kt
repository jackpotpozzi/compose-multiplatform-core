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
import androidx.compose.ui.input.pointer.areAnyPressed
import androidx.compose.ui.input.pointer.copy
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.NativeDesktopPlatform
import androidx.compose.ui.window.NativeWindowBackend
import androidx.compose.ui.window.NativeWindowCallbacks
import androidx.compose.ui.window.WindowPlacement
import kotlin.math.roundToInt
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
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
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Surface
import platform.posix.memcpy
import platform.windows.AdjustWindowRectEx
import platform.windows.BI_RGB
import platform.windows.BITMAPINFO
import platform.windows.BITMAPINFOHEADER
import platform.windows.BeginPaint
import platform.windows.CANDIDATEFORM
import platform.windows.CFS_EXCLUDE
import platform.windows.CFS_POINT
import platform.windows.COMPOSITIONFORM
import platform.windows.CPS_COMPLETE
import platform.windows.CS_HREDRAW
import platform.windows.CS_OWNDC
import platform.windows.CS_VREDRAW
import platform.windows.CW_USEDEFAULT
import platform.windows.CreateBitmap
import platform.windows.CreateDIBSection
import platform.windows.CreateIconIndirect
import platform.windows.CreateWindowExW
import platform.windows.DEVMODEW
import platform.windows.DIB_RGB_COLORS
import platform.windows.DefWindowProcW
import platform.windows.DeleteObject
import platform.windows.DestroyIcon
import platform.windows.DestroyWindow
import platform.windows.DragAcceptFiles
import platform.windows.DragFinish
import platform.windows.DragQueryFileW
import platform.windows.DragQueryPoint
import platform.windows.ENUM_CURRENT_SETTINGS
import platform.windows.EnableWindow
import platform.windows.EndPaint
import platform.windows.EnumDisplaySettingsW
import platform.windows.GCS_COMPSTR
import platform.windows.GCS_CURSORPOS
import platform.windows.GCS_RESULTSTR
import platform.windows.GWLP_HWNDPARENT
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
import platform.windows.HICON
import platform.windows.HIMC
import platform.windows.HMODULE
import platform.windows.HMONITOR
import platform.windows.HTCAPTION
import platform.windows.HTCLIENT
import platform.windows.HWND
import platform.windows.HWND_NOTOPMOST
import platform.windows.HWND_TOP
import platform.windows.HWND_TOPMOST
import platform.windows.ICONINFO
import platform.windows.ICON_BIG
import platform.windows.ICON_SMALL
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
import platform.windows.MONITORINFOEXW
import platform.windows.MONITOR_DEFAULTTONEAREST
import platform.windows.MessageBoxW
import platform.windows.MonitorFromWindow
import platform.windows.NI_COMPOSITIONSTR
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
import platform.windows.SetWindowLongPtrW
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
import platform.windows.ValidateRect
import platform.windows.WCHARVar
import platform.windows.WHEEL_DELTA
import platform.windows.WM_CHAR
import platform.windows.WM_CLOSE
import platform.windows.WM_DISPLAYCHANGE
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
import platform.windows.WM_SETICON
import platform.windows.WM_SIZE
import platform.windows.WM_SIZING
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
internal const val DEFAULT_REFRESH_RATE_HZ: Int = 60
internal const val MIN_REFRESH_RATE_HZ: Int = 30
internal const val MAX_REFRESH_RATE_HZ: Int = 240

private typealias SetProcessDpiAwarenessContextFn = CPointer<CFunction<(Long) -> Int>>
private typealias GetDpiForWindowFn = CPointer<CFunction<(HWND?) -> UInt>>
private typealias AdjustWindowRectExForDpiFn = CPointer<CFunction<(CPointer<RECT>?, UInt, Int, UInt, UInt) -> Int>>
private typealias DwmSetWindowAttributeFn = CPointer<CFunction<(HWND?, UInt, COpaquePointer?, UInt) -> Int>>
private typealias ImmGetContextFn = CPointer<CFunction<(HWND?) -> HIMC?>>
private typealias ImmReleaseContextFn = CPointer<CFunction<(HWND?, HIMC?) -> Int>>
private typealias ImmGetCompositionStringWFn = CPointer<CFunction<(HIMC?, UInt, COpaquePointer?, UInt) -> Int>>
private typealias ImmSetCompositionWindowFn = CPointer<CFunction<(HIMC?, CPointer<COMPOSITIONFORM>?) -> Int>>
private typealias ImmSetCandidateWindowFn = CPointer<CFunction<(HIMC?, CPointer<CANDIDATEFORM>?) -> Int>>
private typealias ImmNotifyIMEFn = CPointer<CFunction<(HIMC?, UInt, UInt, UInt) -> Int>>
private typealias TimePeriodFn = CPointer<CFunction<(UInt) -> UInt>>

internal object Win32DynamicApis {
    private var initialized = false
    var getDpiForWindow: GetDpiForWindowFn? = null
    var adjustWindowRectExForDpi: AdjustWindowRectExForDpiFn? = null
    var dwmSetWindowAttribute: DwmSetWindowAttributeFn? = null
    var immGetContext: ImmGetContextFn? = null
    var immReleaseContext: ImmReleaseContextFn? = null
    var immGetCompositionStringW: ImmGetCompositionStringWFn? = null
    var immSetCompositionWindow: ImmSetCompositionWindowFn? = null
    var immSetCandidateWindow: ImmSetCandidateWindowFn? = null
    var immNotifyIME: ImmNotifyIMEFn? = null
    var timeBeginPeriod: TimePeriodFn? = null
    var timeEndPeriod: TimePeriodFn? = null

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
                adjustWindowRectExForDpi = GetProcAddress(user32, "AdjustWindowRectExForDpi".cstr.ptr)
                    ?.reinterpret<CFunction<(CPointer<RECT>?, UInt, Int, UInt, UInt) -> Int>>()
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
                immSetCandidateWindow = GetProcAddress(imm32, "ImmSetCandidateWindow".cstr.ptr)
                    ?.reinterpret<CFunction<(HIMC?, CPointer<CANDIDATEFORM>?) -> Int>>()
                immNotifyIME = GetProcAddress(imm32, "ImmNotifyIME".cstr.ptr)
                    ?.reinterpret<CFunction<(HIMC?, UInt, UInt, UInt) -> Int>>()
            }

            val winmm: HMODULE? = LoadLibraryW("winmm.dll".wcstr.ptr)
            if (winmm != null) {
                timeBeginPeriod = GetProcAddress(winmm, "timeBeginPeriod".cstr.ptr)
                    ?.reinterpret<CFunction<(UInt) -> UInt>>()
                timeEndPeriod = GetProcAddress(winmm, "timeEndPeriod".cstr.ptr)
                    ?.reinterpret<CFunction<(UInt) -> UInt>>()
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

internal fun queryMonitorRefreshRateHz(hwnd: HWND): Int = memScoped {
    val monitor = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST.toUInt())
    if (monitor != null) {
        val mi = alloc<MONITORINFOEXW>()
        mi.cbSize = sizeOf<MONITORINFOEXW>().toUInt()
        if (GetMonitorInfoW(monitor, mi.ptr.reinterpret()) != 0) {
            val dm = alloc<DEVMODEW>()
            dm.dmSize = sizeOf<DEVMODEW>().toUShort()
            if (EnumDisplaySettingsW(mi.szDevice, ENUM_CURRENT_SETTINGS, dm.ptr) != 0) {
                val freq = dm.dmDisplayFrequency.toInt()
                if (freq > 1) {
                    return freq.coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ)
                }
            }
        }
    }
    val dm = alloc<DEVMODEW>()
    dm.dmSize = sizeOf<DEVMODEW>().toUShort()
    if (EnumDisplaySettingsW(null, ENUM_CURRENT_SETTINGS, dm.ptr) != 0) {
        val freq = dm.dmDisplayFrequency.toInt()
        if (freq > 1) {
            return freq.coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ)
        }
    }
    DEFAULT_REFRESH_RATE_HZ
}

private object Win32CursorCache {
    private val cache = mutableMapOf<NativeDesktopCursorType, HCURSOR?>()

    fun get(type: NativeDesktopCursorType): HCURSOR? {
        val canonicalType = if (type == NativeDesktopCursorType.Custom) {
            NativeDesktopCursorType.Default
        } else {
            type
        }
        return cache.getOrPut(canonicalType) {
            val resId = when (canonicalType) {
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
            LoadCursorW(null, resId)
        }
    }
}

internal object Win32WindowRegistry {
    private val windows = mutableMapOf<Long, Win32Window>()
    var onModalLoopTick: (() -> Unit)? = null
    var deferMouseMoveCoalescing: Boolean = false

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

    fun findByHandle(handle: Long): Win32Window? = windows[handle]

    fun allWindows(): List<Win32Window> = windows.values.toList()

    fun hasPendingFrames(): Boolean = windows.values.any { it.needsFrame && !it.isDisposed }

    fun activeRefreshRateHz(): Int {
        var maxHz = 0
        for (w in windows.values) {
            if (!w.isDisposed && w.needsFrame) {
                if (w.refreshRateHz > maxHz) maxHz = w.refreshRateHz
            }
        }
        if (maxHz > 0) return maxHz.coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ)
        for (w in windows.values) {
            if (!w.isDisposed) {
                if (w.refreshRateHz > maxHz) maxHz = w.refreshRateHz
            }
        }
        return if (maxHz > 0) {
            maxHz.coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ)
        } else {
            DEFAULT_REFRESH_RATE_HZ
        }
    }

    fun activeFrameIntervalNanos(): Long =
        1_000_000_000L / activeRefreshRateHz().coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ)

    fun renderDirtyWindows(frameTimeNanos: Long): Boolean {
        val dirty = windows.values.filter { it.needsFrame && !it.isDisposed }
        if (dirty.isEmpty()) return false
        for (w in dirty) {
            if (!w.isDisposed) {
                w.needsFrame = false
                // Non-blocking presentation: QPC frame pacing in Win32MainDispatcher paces renders
                // at the active monitor refresh rate without blocking the UI thread in Present/SwapBuffers.
                w.nextSwapInterval = 0
                w.triggerNeedRender(frameTimeNanos)
            }
        }
        return true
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
    internal var nextSwapInterval = 0
    private var currentRenderReason = "frame"

    private val hwnd: HWND
    private var renderer: Win32SurfaceRenderer? = null
    private var _refreshRateHz: Int = DEFAULT_REFRESH_RATE_HZ
    private var lastMonitor: HMONITOR? = null
    private var lastRenderedNanos: Long = 0L
    private var lastSizeRenderNanos: Long = 0L
    private var lastRenderedSizePx: IntSize = IntSize.Zero
    private var lastRenderedDensity: Float = 0f
    internal var renderCountForTest: Int = 0

    private var _title = initialTitle
    private var _visible = false
    private var _resizable = resizable
    private var _undecorated = undecorated
    private var _alwaysOnTop = alwaysOnTop
    private var _enabled = true
    private var _focusable = focusable
    private var _darkTitleBar = false
    private var _minimumSizePx: IntSize? = null
    private var _maximumSizePx: IntSize? = null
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
    private var sizeMoveInitialClientSizePx: IntSize? = null
    private var pendingHighSurrogate: Char = '\u0000'
    private var currentCursorType: NativeDesktopCursorType = NativeDesktopCursorType.Default
    private var currentCursor: HCURSOR? = Win32CursorCache.get(NativeDesktopCursorType.Default)
    private var customIcon: HICON? = null

    private var imeCursorX = 0
    private var imeCursorY = 0
    private var imeCursorW = 1
    private var imeCursorH = 1
    private var hasImeCursorRect = false

    private var modalOwnerHandle: Long? = null
    private var isApplicationModal: Boolean = false
    private var modalityActive: Boolean = false
    private val blockedWindows = mutableListOf<Win32Window>()
    private var restoreFocusTarget: Win32Window? = null
    private val modalDisabledBy = mutableSetOf<Win32Window>()

    internal val isInSizeMove: Boolean
        get() = inSizeMove

    internal val isGpuAccelerated: Boolean
        get() = renderer?.isGpuAccelerated == true

    internal val activeRenderer: Win32SurfaceRenderer?
        get() = renderer

    internal val refreshRateHz: Int
        get() = _refreshRateHz

    internal val frameIntervalNanos: Long
        get() = 1_000_000_000L / _refreshRateHz.coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ)

    internal val lastRenderedSizePxForTest: IntSize
        get() = lastRenderedSizePx

    internal val currentCursorHandle: HCURSOR?
        get() = currentCursor

    internal val hasCustomIcon: Boolean
        get() = customIcon != null

    internal fun forceRendererForTest(preferSoftware: Boolean) {
        forceRendererForTest(if (preferSoftware) Win32RenderApi.SOFTWARE else Win32RenderApi.AUTO)
    }

    internal fun forceRendererForTest(api: Win32RenderApi) {
        if (isDisposed) return
        renderer?.dispose()
        renderer = createWin32SurfaceRenderer(
            hwnd = hwnd,
            initialWidth = _contentSizePx.width,
            initialHeight = _contentSizePx.height,
            renderApi = api,
            transparent = transparent,
        )
    }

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
                wc.hCursor = Win32CursorCache.get(NativeDesktopCursorType.Default)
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
        refreshMonitorInfo(force = true)

        val requestedApi = parseWin32RenderApi(NativeDesktopPlatform.getEnv("COMPOSE_RENDER_API"))
        renderer = createWin32SurfaceRenderer(
            hwnd = hwnd,
            initialWidth = _contentSizePx.width,
            initialHeight = _contentSizePx.height,
            renderApi = requestedApi,
            transparent = transparent,
        )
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
                if (value) {
                    if (modalOwnerHandle != null || isApplicationModal) {
                        activateModality()
                    }
                    val cmd = when {
                        _isMinimized -> SW_MINIMIZE
                        _placement == WindowPlacement.Maximized -> SW_MAXIMIZE
                        !_focusable -> SW_SHOWNA
                        else -> SW_SHOW
                    }
                    ShowWindow(hwnd, cmd)
                    if (modalityActive && _focusable) {
                        SetForegroundWindow(hwnd)
                        SetFocus(hwnd)
                    }
                    requestFrame()
                } else {
                    if (modalityActive) {
                        deactivateModality(restoreFocus = true)
                    }
                    ShowWindow(hwnd, SW_HIDE)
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
            updateEffectiveEnabled()
        }

    internal fun isEffectivelyEnabled(): Boolean = _enabled && modalDisabledBy.isEmpty()

    private fun updateEffectiveEnabled() {
        if (!isDisposed) {
            EnableWindow(hwnd, if (isEffectivelyEnabled()) 1 else 0)
        }
    }

    internal fun addModalBlocker(blocker: Win32Window) {
        if (modalDisabledBy.add(blocker)) {
            updateEffectiveEnabled()
        }
    }

    internal fun removeModalBlocker(blocker: Win32Window) {
        if (modalDisabledBy.remove(blocker)) {
            updateEffectiveEnabled()
        }
    }

    override fun setModalConfig(ownerHandle: Long?, applicationModal: Boolean) {
        modalOwnerHandle = ownerHandle?.takeIf { it != 0L && it != nativeHandle }
        isApplicationModal = applicationModal
        if (!isDisposed) {
            val resolvedOwner = modalOwnerHandle
            if (resolvedOwner != null) {
                SetWindowLongPtrW(hwnd, GWLP_HWNDPARENT, resolvedOwner)
            }
            if (_visible && (resolvedOwner != null || applicationModal)) {
                activateModality()
            }
        }
    }

    private fun activateModality() {
        if (modalityActive || isDisposed) return
        modalityActive = true
        blockedWindows.clear()

        val explicitOwner = modalOwnerHandle?.let { Win32WindowRegistry.findByHandle(it) }
            ?.takeIf { !it.isDisposed && it !== this }
        val foregroundWin = Win32WindowRegistry.find(GetForegroundWindow())
            ?.takeIf { !it.isDisposed && it !== this }
        restoreFocusTarget = explicitOwner ?: foregroundWin
            ?: Win32WindowRegistry.allWindows().firstOrNull { !it.isDisposed && it !== this && it._visible }

        val ownerToLink = explicitOwner ?: restoreFocusTarget
        if (ownerToLink != null) {
            SetWindowLongPtrW(hwnd, GWLP_HWNDPARENT, ownerToLink.nativeHandle)
        }

        val targets = if (isApplicationModal) {
            Win32WindowRegistry.allWindows().filter { !it.isDisposed && it !== this }
        } else {
            listOfNotNull(ownerToLink)
        }
        for (target in targets) {
            target.addModalBlocker(this)
            blockedWindows.add(target)
        }
    }

    private fun deactivateModality(restoreFocus: Boolean) {
        if (!modalityActive) return
        modalityActive = false
        for (target in blockedWindows) {
            if (!target.isDisposed) {
                target.removeModalBlocker(this)
            }
        }
        blockedWindows.clear()

        val focusTarget = restoreFocusTarget
        restoreFocusTarget = null
        if (restoreFocus &&
            focusTarget != null &&
            !focusTarget.isDisposed &&
            focusTarget._visible &&
            focusTarget.isEffectivelyEnabled()
        ) {
            SetForegroundWindow(focusTarget.hwnd)
            SetFocus(focusTarget.hwnd)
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
            clampCurrentSizeToLimits()
        }

    override var maximumSizePx: IntSize?
        get() = _maximumSizePx
        set(value) {
            _maximumSizePx = value
            clampCurrentSizeToLimits()
        }

    private fun clampSizeToLimits(width: Int, height: Int): IntSize {
        var w = width.coerceAtLeast(1)
        var h = height.coerceAtLeast(1)
        _minimumSizePx?.let { min ->
            w = w.coerceAtLeast(min.width.coerceAtLeast(1))
            h = h.coerceAtLeast(min.height.coerceAtLeast(1))
        }
        _maximumSizePx?.let { max ->
            val maxW = max.width.coerceAtLeast(_minimumSizePx?.width ?: 1)
            val maxH = max.height.coerceAtLeast(_minimumSizePx?.height ?: 1)
            w = w.coerceAtMost(maxW)
            h = h.coerceAtMost(maxH)
        }
        return IntSize(w, h)
    }

    private fun clampCurrentSizeToLimits() {
        if (isDisposed || _placement != WindowPlacement.Floating) return
        val clamped = clampSizeToLimits(_contentSizePx.width, _contentSizePx.height)
        if (clamped != _contentSizePx) {
            setSizePx(clamped.width, clamped.height)
        }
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
        val clamped = clampSizeToLimits(width, height)
        val safeW = clamped.width
        val safeH = clamped.height
        _contentSizePx = clamped
        if (!isDisposed && _placement == WindowPlacement.Floating) {
            memScoped {
                val rect = alloc<RECT>()
                rect.left = 0
                rect.top = 0
                rect.right = safeW
                rect.bottom = safeH
                val style = GetWindowLongW(hwnd, GWL_STYLE).toUInt()
                val exStyle = GetWindowLongW(hwnd, GWL_EXSTYLE).toUInt()
                adjustClientRectForWindowDpi(rect.ptr, style, exStyle)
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
        val resolvedType = if (cursorType == NativeDesktopCursorType.Custom) {
            NativeDesktopCursorType.Default
        } else {
            cursorType
        }
        if (resolvedType == currentCursorType && currentCursor != null) {
            return
        }
        currentCursorType = resolvedType
        val newCursor = Win32CursorCache.get(resolvedType)
        if (newCursor == currentCursor) {
            return
        }
        currentCursor = newCursor
        if (isPointerInside && newCursor != null) {
            SetCursor(newCursor)
        }
    }

    override fun setImeCursorRect(x: Int, y: Int, width: Int, height: Int) {
        if (isDisposed) return
        imeCursorX = x
        imeCursorY = y
        imeCursorW = width.coerceAtLeast(1)
        imeCursorH = height.coerceAtLeast(1)
        hasImeCursorRect = true
        applyImeCompositionWindow()
    }

    private fun applyImeCompositionWindow() {
        if (isDisposed || !hasImeCursorRect) return
        val getCtx = Win32DynamicApis.immGetContext ?: return
        val setWin = Win32DynamicApis.immSetCompositionWindow ?: return
        val releaseCtx = Win32DynamicApis.immReleaseContext ?: return
        val himc = getCtx(hwnd) ?: return
        try {
            memScoped {
                val form = alloc<COMPOSITIONFORM>()
                form.dwStyle = CFS_POINT.toUInt()
                form.ptCurrentPos.x = imeCursorX
                form.ptCurrentPos.y = imeCursorY + imeCursorH
                setWin(himc, form.ptr)

                val setCand = Win32DynamicApis.immSetCandidateWindow
                if (setCand != null) {
                    val cand = alloc<CANDIDATEFORM>()
                    cand.dwIndex = 0u
                    cand.dwStyle = CFS_EXCLUDE.toUInt()
                    cand.ptCurrentPos.x = imeCursorX
                    cand.ptCurrentPos.y = imeCursorY + imeCursorH
                    cand.rcArea.left = imeCursorX
                    cand.rcArea.top = imeCursorY
                    cand.rcArea.right = imeCursorX + imeCursorW
                    cand.rcArea.bottom = imeCursorY + imeCursorH
                    setCand(himc, cand.ptr)
                }
            }
        } finally {
            releaseCtx(hwnd, himc)
        }
    }

    override fun endComposition() {
        if (isDisposed) return
        val getCtx = Win32DynamicApis.immGetContext ?: return
        val notifyIme = Win32DynamicApis.immNotifyIME ?: return
        val releaseCtx = Win32DynamicApis.immReleaseContext ?: return
        val himc = getCtx(hwnd) ?: return
        try {
            notifyIme(himc, NI_COMPOSITIONSTR.toUInt(), CPS_COMPLETE.toUInt(), 0u)
        } finally {
            releaseCtx(hwnd, himc)
        }
    }

    override fun setIcon(argbPixels: IntArray?, width: Int, height: Int) {
        if (isDisposed) return
        val previousIcon = customIcon
        if (argbPixels == null || width <= 0 || height <= 0 || argbPixels.size < width * height) {
            SendMessageW(hwnd, WM_SETICON.toUInt(), ICON_BIG.toULong(), 0L)
            SendMessageW(hwnd, WM_SETICON.toUInt(), ICON_SMALL.toULong(), 0L)
            customIcon = null
            if (previousIcon != null) {
                DestroyIcon(previousIcon)
            }
            return
        }

        val newIcon = createWin32IconFromArgb(argbPixels, width, height) ?: return
        SendMessageW(hwnd, WM_SETICON.toUInt(), ICON_BIG.toULong(), newIcon.rawValue.toLong())
        SendMessageW(hwnd, WM_SETICON.toUInt(), ICON_SMALL.toULong(), newIcon.rawValue.toLong())
        customIcon = newIcon
        if (previousIcon != null && previousIcon != newIcon) {
            DestroyIcon(previousIcon)
        }
    }

    private fun createWin32IconFromArgb(argbPixels: IntArray, width: Int, height: Int): HICON? = memScoped {
        val hdc = GetDC(null) ?: return null
        try {
            val bmi = alloc<BITMAPINFO>()
            bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
            bmi.bmiHeader.biWidth = width
            bmi.bmiHeader.biHeight = -height // top-down 32bpp DIB
            bmi.bmiHeader.biPlanes = 1u
            bmi.bmiHeader.biBitCount = 32u
            bmi.bmiHeader.biCompression = BI_RGB.toUInt()

            val bitsPtr = alloc<COpaquePointerVar>()
            val colorBitmap = CreateDIBSection(
                hdc,
                bmi.ptr,
                DIB_RGB_COLORS.toUInt(),
                bitsPtr.ptr,
                null,
                0u,
            ) ?: return null

            val maskBitmap = CreateBitmap(width, height, 1u, 1u, null)
            if (maskBitmap == null) {
                DeleteObject(colorBitmap)
                return null
            }

            try {
                val dst = bitsPtr.value
                if (dst == null) return null
                val byteCount = (width * height * 4).toULong()
                argbPixels.usePinned { pinned ->
                    memcpy(dst, pinned.addressOf(0), byteCount)
                }

                val iconInfo = alloc<ICONINFO>()
                iconInfo.fIcon = 1
                iconInfo.xHotspot = 0u
                iconInfo.yHotspot = 0u
                iconInfo.hbmMask = maskBitmap
                iconInfo.hbmColor = colorBitmap
                CreateIconIndirect(iconInfo.ptr)
            } finally {
                DeleteObject(colorBitmap)
                DeleteObject(maskBitmap)
            }
        } finally {
            ReleaseDC(null, hdc)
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
        val swapInterval = nextSwapInterval
        nextSwapInterval = 0
        val width = _contentSizePx.width
        val height = _contentSizePx.height
        var drawFailure: Throwable? = null
        val trackedDraw: (Canvas, Int, Int) -> Unit = { canvas, w, h ->
            try {
                draw(canvas, w, h)
            } catch (t: Throwable) {
                drawFailure = t
                throw t
            }
        }
        val trace = Win32FrameStats.enabled
        val statsStartNs = if (trace) {
            Win32FrameStats.resetPhases()
            Win32Clock.monotonicTimeNanos()
        } else {
            0L
        }
        try {
            currentRenderer.render(
                width = width,
                height = height,
                draw = trackedDraw,
                onSnapshot = onSnapshot,
                swapInterval = swapInterval,
            )
            recordSuccessfulRender()
        } catch (t: Throwable) {
            // Propagate user/Compose exceptions untouched; only recover from GPU/renderer failures.
            drawFailure?.let { throw it }
            fallbackMidSessionAndRender(
                failedRenderer = currentRenderer,
                width = width,
                height = height,
                draw = trackedDraw,
                getDrawFailure = { drawFailure },
                onSnapshot = onSnapshot,
                swapInterval = swapInterval,
                originalFailure = t,
            )
        }
        if (trace) {
            val endNs = Win32Clock.monotonicTimeNanos()
            Win32FrameStats.recordFrame(
                api = renderer?.apiName ?: currentRenderer.apiName,
                reason = currentRenderReason,
                width = width,
                height = height,
                totalNs = endNs - statsStartNs,
                nowNanos = endNs,
            )
        }
    }

    private fun recordSuccessfulRender() {
        lastRenderedNanos = Win32Clock.monotonicTimeNanos()
        lastRenderedSizePx = _contentSizePx
        lastRenderedDensity = _density
        renderCountForTest++
    }

    private fun fallbackMidSessionAndRender(
        failedRenderer: Win32SurfaceRenderer,
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        getDrawFailure: () -> Throwable?,
        onSnapshot: ((Surface) -> Unit)?,
        swapInterval: Int,
        originalFailure: Throwable,
    ) {
        when (failedRenderer) {
            is Win32Direct3DRenderer -> {
                try {
                    failedRenderer.dispose()
                } catch (_: Throwable) {
                }
                val glFallback = tryCreateWin32OpenGLRenderer(hwnd, transparent)
                if (glFallback != null) {
                    renderer = glFallback
                    try {
                        glFallback.render(
                            width = width,
                            height = height,
                            draw = draw,
                            onSnapshot = onSnapshot,
                            swapInterval = swapInterval,
                        )
                        recordSuccessfulRender()
                        return
                    } catch (_: Throwable) {
                        getDrawFailure()?.let { throw it }
                        try {
                            glFallback.dispose()
                        } catch (_: Throwable) {
                        }
                    }
                }
                val swFallback = Win32SoftwareRenderer(hwnd, transparent)
                renderer = swFallback
                swFallback.render(
                    width = width,
                    height = height,
                    draw = draw,
                    onSnapshot = onSnapshot,
                    swapInterval = swapInterval,
                )
                recordSuccessfulRender()
            }
            is Win32OpenGLRenderer -> {
                try {
                    failedRenderer.dispose()
                } catch (_: Throwable) {
                }
                val swFallback = Win32SoftwareRenderer(hwnd, transparent)
                renderer = swFallback
                swFallback.render(
                    width = width,
                    height = height,
                    draw = draw,
                    onSnapshot = onSnapshot,
                    swapInterval = swapInterval,
                )
                recordSuccessfulRender()
            }
            else -> throw originalFailure
        }
    }

    private fun renderSyncNow(
        frameTimeNanos: Long = Win32Clock.monotonicTimeNanos(),
        reason: String = "frame",
    ) {
        if (isDisposed) return
        nextSwapInterval = 0
        needsFrame = false
        val previousReason = currentRenderReason
        currentRenderReason = reason
        try {
            callbacks.onNeedRender(frameTimeNanos)
        } finally {
            currentRenderReason = previousReason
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
        // Re-enable modal owners and restore focus BEFORE destroying the dialog HWND so
        // Windows activates the owner instead of a background OS application.
        deactivateModality(restoreFocus = true)
        isDisposed = true
        needsFrame = false
        renderer?.dispose()
        renderer = null
        val iconToDestroy = customIcon
        customIcon = null
        if (iconToDestroy != null) {
            DestroyIcon(iconToDestroy)
        }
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
                    val now = Win32Clock.monotonicTimeNanos()
                    val recentlyRenderedSameConfig = lastRenderedNanos != 0L &&
                        !needsFrame &&
                        lastRenderedSizePx == _contentSizePx &&
                        lastRenderedDensity == _density &&
                        (now - lastRenderedNanos) < frameIntervalNanos
                    if (!recentlyRenderedSameConfig) {
                        renderSyncNow(now, reason = "paint")
                    }
                }
                return 0L
            }
            WM_ENTERSIZEMOVE -> {
                inSizeMove = true
                lastSizeRenderNanos = 0L
                sizeMoveInitialClientSizePx = queryClientSizePx()
                val timerMs = (1000 / _refreshRateHz.coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ))
                    .coerceIn(4, 16)
                    .toUInt()
                SetTimer(hwnd, RESIZE_TIMER_ID, timerMs, null)
                return 0L
            }
            WM_SIZING -> {
                if (!inSizeMove) {
                    sizeMoveInitialClientSizePx = queryClientSizePx()
                }
                inSizeMove = true
                // Defer rendering until the immediately following WM_SIZE delivers final client dimensions.
                return 1L
            }
            WM_EXITSIZEMOVE -> {
                inSizeMove = false
                lastSizeRenderNanos = 0L
                KillTimer(hwnd, RESIZE_TIMER_ID)
                val prevSize = _contentSizePx
                val initialClientSize = sizeMoveInitialClientSizePx
                sizeMoveInitialClientSizePx = null
                val currentHwndClientSize = queryClientSizePx()
                if (initialClientSize == null || currentHwndClientSize != initialClientSize) {
                    refreshGeometryFromHwnd()
                } else {
                    refreshPositionFromHwnd()
                }
                refreshMonitorInfo(force = false)
                callbacks.onMoved(_positionPx.x, _positionPx.y)
                if (_contentSizePx != prevSize || _contentSizePx != lastRenderedSizePx) {
                    callbacks.onResized(_contentSizePx.width, _contentSizePx.height, _density)
                    renderSyncNow(Win32Clock.monotonicTimeNanos(), reason = "size")
                    ValidateRect(hwnd, null)
                }
                return 0L
            }
            WM_TIMER -> {
                if (inSizeMove && wParam == RESIZE_TIMER_ID) {
                    Win32WindowRegistry.onModalLoopTick?.invoke()
                    val now = Win32Clock.monotonicTimeNanos()
                    if (needsFrame &&
                        (lastRenderedNanos == 0L || (now - lastRenderedNanos) >= frameIntervalNanos)
                    ) {
                        renderSyncNow(now, reason = "timer")
                        lastSizeRenderNanos = Win32Clock.monotonicTimeNanos()
                    }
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
                    val newSize = IntSize(width, height)
                    val sizeChanged = _contentSizePx != newSize
                    _contentSizePx = newSize
                    callbacks.onResized(width, height, _density)
                    val now = Win32Clock.monotonicTimeNanos()
                    val alreadyRenderedSameConfig = !sizeChanged &&
                        lastRenderedNanos != 0L &&
                        lastRenderedSizePx == newSize &&
                        lastRenderedDensity == _density &&
                        (now - lastRenderedNanos) < frameIntervalNanos
                    val deferRapidDragResize = inSizeMove &&
                        sizeChanged &&
                        lastSizeRenderNanos != 0L &&
                        (now - lastSizeRenderNanos) < frameIntervalNanos
                    if (!alreadyRenderedSameConfig && !deferRapidDragResize) {
                        // Single non-blocking synchronous render eliminates live-resize flicker
                        // while ValidateRect suppresses the duplicate trailing WM_PAINT.
                        renderSyncNow(now, reason = "size")
                        lastSizeRenderNanos = Win32Clock.monotonicTimeNanos()
                        ValidateRect(hwnd, null)
                    } else if (deferRapidDragResize) {
                        // Coalesce intermediate drag-resize pixel sizes until WM_TIMER, a later
                        // WM_SIZE past frameIntervalNanos, or WM_EXITSIZEMOVE.
                        needsFrame = true
                        ValidateRect(hwnd, null)
                    } else {
                        needsFrame = false
                    }
                }
                return 0L
            }
            WM_MOVE -> {
                refreshPositionFromHwnd()
                refreshMonitorInfo(force = false)
                callbacks.onMoved(_positionPx.x, _positionPx.y)
                return 0L
            }
            WM_DISPLAYCHANGE -> {
                refreshMonitorInfo(force = true)
                return 0L
            }
            WM_DPICHANGED -> {
                val lowDpi = (wParam.toLong() and 0xFFFFL).toInt()
                val highDpi = ((wParam.toLong() shr 16) and 0xFFFFL).toInt()
                val newDpi = if (lowDpi > 0) lowDpi else highDpi
                if (newDpi > 0) {
                    _density = newDpi / 96f
                }
                refreshMonitorInfo(force = true)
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
                val now = Win32Clock.monotonicTimeNanos()
                val alreadyRenderedForDpi = lastRenderedNanos != 0L &&
                    lastRenderedSizePx == _contentSizePx &&
                    lastRenderedDensity == _density &&
                    (now - lastRenderedNanos) < frameIntervalNanos
                if (!alreadyRenderedForDpi) {
                    renderSyncNow(now, reason = "dpi")
                    ValidateRect(hwnd, null)
                } else {
                    needsFrame = false
                }
                return 0L
            }
            WM_GETMINMAXINFO -> {
                val minSize = _minimumSizePx
                val maxSize = _maximumSizePx
                if ((minSize != null || maxSize != null) && lParam != 0L) {
                    val mmi = kotlinx.cinterop.interpretCPointer<MINMAXINFO>(
                        kotlinx.cinterop.nativeNullPtr + lParam
                    )
                    if (mmi != null) {
                        memScoped {
                            val style = GetWindowLongW(hwnd, GWL_STYLE).toUInt()
                            val exStyle = GetWindowLongW(hwnd, GWL_EXSTYLE).toUInt()
                            if (minSize != null) {
                                val rect = alloc<RECT>()
                                rect.left = 0
                                rect.top = 0
                                rect.right = minSize.width.coerceAtLeast(1)
                                rect.bottom = minSize.height.coerceAtLeast(1)
                                adjustClientRectForWindowDpi(rect.ptr, style, exStyle)
                                mmi.pointed.ptMinTrackSize.x = rect.right - rect.left
                                mmi.pointed.ptMinTrackSize.y = rect.bottom - rect.top
                            }
                            if (maxSize != null) {
                                val rect = alloc<RECT>()
                                rect.left = 0
                                rect.top = 0
                                rect.right = maxSize.width.coerceAtLeast(minSize?.width ?: 1)
                                rect.bottom = maxSize.height.coerceAtLeast(minSize?.height ?: 1)
                                adjustClientRectForWindowDpi(rect.ptr, style, exStyle)
                                mmi.pointed.ptMaxTrackSize.x = rect.right - rect.left
                                mmi.pointed.ptMaxTrackSize.y = rect.bottom - rect.top
                            }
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
                pendingHighSurrogate = '\u0000'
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
                val buttons = dispatchMouseButton(PointerEventType.Release, PointerButton.Primary, wParam, lParam)
                if (!buttons.areAnyPressed) ReleaseCapture()
                return 0L
            }
            WM_RBUTTONDOWN -> {
                SetCapture(hwnd)
                dispatchMouseButton(PointerEventType.Press, PointerButton.Secondary, wParam, lParam)
                return 0L
            }
            WM_RBUTTONUP -> {
                val buttons = dispatchMouseButton(PointerEventType.Release, PointerButton.Secondary, wParam, lParam)
                if (!buttons.areAnyPressed) ReleaseCapture()
                return 0L
            }
            WM_MBUTTONDOWN -> {
                SetCapture(hwnd)
                dispatchMouseButton(PointerEventType.Press, PointerButton.Tertiary, wParam, lParam)
                return 0L
            }
            WM_MBUTTONUP -> {
                val buttons = dispatchMouseButton(PointerEventType.Release, PointerButton.Tertiary, wParam, lParam)
                if (!buttons.areAnyPressed) ReleaseCapture()
                return 0L
            }
            WM_XBUTTONDOWN -> {
                val xBtn = ((wParam.toLong() shr 16) and 0xFFFFL).toInt()
                val button = when (xBtn) {
                    XBUTTON1 -> PointerButton.Back
                    XBUTTON2 -> PointerButton.Forward
                    else -> return 0L
                }
                SetCapture(hwnd)
                dispatchMouseButton(PointerEventType.Press, button, wParam, lParam)
                return 1L
            }
            WM_XBUTTONUP -> {
                val xBtn = ((wParam.toLong() shr 16) and 0xFFFFL).toInt()
                val button = when (xBtn) {
                    XBUTTON1 -> PointerButton.Back
                    XBUTTON2 -> PointerButton.Forward
                    else -> return 0L
                }
                val buttons = dispatchMouseButton(PointerEventType.Release, button, wParam, lParam)
                if (!buttons.areAnyPressed) ReleaseCapture()
                return 1L
            }
            WM_MOUSEWHEEL -> {
                val rawDelta = ((wParam.toLong() shr 16) and 0xFFFFL).toShort().toFloat()
                val delta = rawDelta / WHEEL_DELTA.toFloat()
                val pos = screenToClientMousePos(lParam)
                val mods = currentWin32KeyboardModifiers()
                val scrollDelta = if (mods.isShiftPressed) {
                    Offset(x = -delta, y = 0f)
                } else {
                    Offset(x = 0f, y = -delta)
                }
                callbacks.onPointerEvent(
                    eventType = PointerEventType.Scroll,
                    positionPx = pos,
                    scrollDelta = scrollDelta,
                    buttons = extractPointerButtons(wParam),
                    modifiers = mods,
                )
                return 0L
            }
            WM_MOUSEHWHEEL -> {
                val rawDelta = ((wParam.toLong() shr 16) and 0xFFFFL).toShort().toFloat()
                val delta = rawDelta / WHEEL_DELTA.toFloat()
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
                    val code = unit.code
                    if (code >= 0x20 && code != 0x7F) {
                        callbacks.onKeyEvent(
                            createWin32KeyEvent(Key.Unknown, KeyEventType.KeyDown, codePoint = code)
                        )
                    }
                }
                return 0L
            }
            WM_UNICHAR -> {
                if (wParam.toUInt() == UNICODE_NOCHAR) {
                    return 1L
                }
                val cp = wParam.toInt()
                if (cp >= 0x20 && cp != 0x7F) {
                    callbacks.onKeyEvent(
                        createWin32KeyEvent(Key.Unknown, KeyEventType.KeyDown, codePoint = cp)
                    )
                }
                return 0L
            }
            WM_IME_STARTCOMPOSITION -> {
                applyImeCompositionWindow()
                return 0L
            }
            WM_IME_COMPOSITION -> {
                applyImeCompositionWindow()
                val flags = lParam.toInt()
                if (flags == 0) {
                    callbacks.onImeCancelComposition()
                    return 0L
                }
                var handled = false
                if ((flags and GCS_RESULTSTR) != 0) {
                    val committed = readImeString(GCS_RESULTSTR.toUInt())
                    if (!committed.isNullOrEmpty()) {
                        callbacks.onImeCommitText(committed)
                    }
                    handled = true
                }
                if ((flags and GCS_COMPSTR) != 0) {
                    val composing = readImeString(GCS_COMPSTR.toUInt()) ?: ""
                    val cursorPos = if ((flags and GCS_CURSORPOS) != 0) {
                        readImeCursorPos(composing.length)
                    } else {
                        composing.length
                    }
                    callbacks.onImePreeditText(composing, cursorPos)
                    handled = true
                }
                if (handled) return 0L
            }
            WM_IME_ENDCOMPOSITION -> {
                callbacks.onImeCancelComposition()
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

    private fun readImeCursorPos(fallback: Int): Int {
        val getCtx = Win32DynamicApis.immGetContext ?: return fallback
        val getStr = Win32DynamicApis.immGetCompositionStringW ?: return fallback
        val releaseCtx = Win32DynamicApis.immReleaseContext ?: return fallback
        val himc = getCtx(hwnd) ?: return fallback
        return try {
            val pos = getStr(himc, GCS_CURSORPOS.toUInt(), null, 0u)
            if (pos >= 0) pos.coerceIn(0, fallback) else fallback
        } finally {
            releaseCtx(hwnd, himc)
        }
    }

    private fun adjustClientRectForWindowDpi(
        rect: CPointer<RECT>,
        style: UInt,
        exStyle: UInt,
    ) {
        val adjustForDpi = Win32DynamicApis.adjustWindowRectExForDpi
        if (adjustForDpi != null) {
            val dpi = (_density * 96f).roundToInt().coerceAtLeast(48).toUInt()
            if (adjustForDpi(rect, style, 0, exStyle, dpi) != 0) {
                return
            }
        }
        AdjustWindowRectEx(rect, style, 0, exStyle)
    }

    private fun dispatchMouseButton(
        eventType: PointerEventType,
        button: PointerButton,
        wParam: WPARAM,
        lParam: LPARAM,
    ): PointerButtons {
        val pressed = eventType == PointerEventType.Press
        val raw = extractPointerButtons(wParam)
        val buttons = when (button) {
            PointerButton.Primary -> raw.copy(isPrimaryPressed = pressed)
            PointerButton.Secondary -> raw.copy(isSecondaryPressed = pressed)
            PointerButton.Tertiary -> raw.copy(isTertiaryPressed = pressed)
            PointerButton.Back -> raw.copy(isBackPressed = pressed)
            PointerButton.Forward -> raw.copy(isForwardPressed = pressed)
            else -> raw
        }
        callbacks.onPointerEvent(
            eventType = eventType,
            positionPx = extractMousePos(lParam),
            button = button,
            buttons = buttons,
            modifiers = currentWin32KeyboardModifiers(),
        )
        return buttons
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

    private fun queryClientSizePx(): IntSize? = memScoped {
        val client = alloc<RECT>()
        if (GetClientRect(hwnd, client.ptr) == 0) return null
        IntSize(
            (client.right - client.left).coerceAtLeast(1),
            (client.bottom - client.top).coerceAtLeast(1),
        )
    }

    private fun refreshGeometryFromHwnd() {
        queryClientSizePx()?.let { _contentSizePx = it }
        refreshPositionFromHwnd()
    }

    private fun refreshPositionFromHwnd() = memScoped {
        val rect = alloc<RECT>()
        if (GetWindowRect(hwnd, rect.ptr) != 0) {
            _positionPx = IntOffset(rect.left, rect.top)
        }
    }

    private fun refreshMonitorInfo(force: Boolean) {
        if (isDisposed) return
        val monitor = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST.toUInt())
        if (force || monitor != lastMonitor) {
            lastMonitor = monitor
            _refreshRateHz = queryMonitorRefreshRateHz(hwnd)
        }
    }
}
