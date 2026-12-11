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

package androidx.compose.ui.window.linux

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.NativeDesktopCursor
import androidx.compose.ui.input.pointer.NativeDesktopCursorType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.platform.LinuxClipboardBackend
import androidx.compose.ui.platform.LinuxClipboardHook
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
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeNullPtr
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.PixelGeometry
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.jetbrains.skia.SurfaceProps
import platform.posix.RTLD_LAZY
import platform.posix.RTLD_LOCAL
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.malloc
import platform.posix.memcpy
import platform.posix.memset

private const val GR_GL_RGBA8: Int = 0x8058

// X11 Event types
private const val X11_KEY_PRESS = 2
private const val X11_KEY_RELEASE = 3
private const val X11_BUTTON_PRESS = 4
private const val X11_BUTTON_RELEASE = 5
private const val X11_MOTION_NOTIFY = 6
private const val X11_ENTER_NOTIFY = 7
private const val X11_LEAVE_NOTIFY = 8
private const val X11_FOCUS_IN = 9
private const val X11_FOCUS_OUT = 10
private const val X11_EXPOSE = 12
private const val X11_CONFIGURE_NOTIFY = 22
private const val X11_SELECTION_CLEAR = 29
private const val X11_SELECTION_REQUEST = 30
private const val X11_SELECTION_NOTIFY = 31
private const val X11_CLIENT_MESSAGE = 33

// X11 Event masks
private const val X11_EVENT_MASK: Long =
    (1L shl 0) or // KeyPressMask
    (1L shl 1) or // KeyReleaseMask
    (1L shl 2) or // ButtonPressMask
    (1L shl 3) or // ButtonReleaseMask
    (1L shl 4) or // EnterWindowMask
    (1L shl 5) or // LeaveWindowMask
    (1L shl 6) or // PointerMotionMask
    (1L shl 15) or // ExposureMask
    (1L shl 17) or // StructureNotifyMask
    (1L shl 21) // FocusChangeMask

// X11 modifier masks
private const val X11_SHIFT_MASK = 1 shl 0
private const val X11_LOCK_MASK = 1 shl 1
private const val X11_CONTROL_MASK = 1 shl 2
private const val X11_MOD1_MASK = 1 shl 3
private const val X11_MOD2_MASK = 1 shl 4
private const val X11_MOD4_MASK = 1 shl 6
private const val X11_BUTTON1_MASK = 1 shl 8
private const val X11_BUTTON2_MASK = 1 shl 9
private const val X11_BUTTON3_MASK = 1 shl 10

// X11 attribute masks & constants
private const val CW_BACK_PIXEL: ULong = 2uL
private const val CW_BORDER_PIXEL: ULong = 8uL
private const val CW_EVENT_MASK: ULong = 2048uL
private const val CW_COLORMAP: ULong = 8192uL
private const val INPUT_OUTPUT = 1u
private const val PROP_MODE_REPLACE = 0
private const val Z_PIXMAP = 2

// GLX constants
private const val GLX_X_RENDERABLE = 0x8012
private const val GLX_DRAWABLE_TYPE = 0x8010
private const val GLX_RENDER_TYPE = 0x8011
private const val GLX_X_VISUAL_TYPE = 0x22
private const val GLX_RED_SIZE = 8
private const val GLX_GREEN_SIZE = 9
private const val GLX_BLUE_SIZE = 10
private const val GLX_ALPHA_SIZE = 11
private const val GLX_DEPTH_SIZE = 12
private const val GLX_STENCIL_SIZE = 13
private const val GLX_DOUBLEBUFFER = 5
private const val GLX_WINDOW_BIT = 0x00000001
private const val GLX_RGBA_BIT = 0x00000001
private const val GLX_TRUE_COLOR = 0x8002
private const val GLX_RGBA_TYPE = 0x8014
private const val GLX_CONTEXT_MAJOR_VERSION_ARB = 0x2091
private const val GLX_CONTEXT_MINOR_VERSION_ARB = 0x2092
private const val GLX_CONTEXT_PROFILE_MASK_ARB = 0x9126
private const val GLX_CONTEXT_CORE_PROFILE_BIT_ARB = 0x00000001

internal class X11Lib private constructor(
    val xOpenDisplay: CPointer<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>,
    val xCloseDisplay: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val xDefaultScreen: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val xRootWindow: CPointer<CFunction<(COpaquePointer?, Int) -> ULong>>,
    val xDefaultVisual: CPointer<CFunction<(COpaquePointer?, Int) -> COpaquePointer?>>,
    val xDefaultDepth: CPointer<CFunction<(COpaquePointer?, Int) -> Int>>,
    val xDefaultGC: CPointer<CFunction<(COpaquePointer?, Int) -> COpaquePointer?>>,
    val xConnectionNumber: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val xCreateColormap: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?, Int) -> ULong>>,
    val xFreeColormap: CPointer<CFunction<(COpaquePointer?, ULong) -> Int>>,
    val xCreateWindow: CPointer<CFunction<(COpaquePointer?, ULong, Int, Int, UInt, UInt, UInt, Int, UInt, COpaquePointer?, ULong, COpaquePointer?) -> ULong>>,
    val xDestroyWindow: CPointer<CFunction<(COpaquePointer?, ULong) -> Int>>,
    val xMapWindow: CPointer<CFunction<(COpaquePointer?, ULong) -> Int>>,
    val xUnmapWindow: CPointer<CFunction<(COpaquePointer?, ULong) -> Int>>,
    val xMoveWindow: CPointer<CFunction<(COpaquePointer?, ULong, Int, Int) -> Int>>,
    val xResizeWindow: CPointer<CFunction<(COpaquePointer?, ULong, UInt, UInt) -> Int>>,
    val xRaiseWindow: CPointer<CFunction<(COpaquePointer?, ULong) -> Int>>,
    val xSetInputFocus: CPointer<CFunction<(COpaquePointer?, ULong, Int, ULong) -> Int>>,
    val xStoreName: CPointer<CFunction<(COpaquePointer?, ULong, CPointer<ByteVar>?) -> Int>>,
    val xInternAtom: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, Int) -> ULong>>,
    val xSetWMProtocols: CPointer<CFunction<(COpaquePointer?, ULong, CPointer<ULongVar>?, Int) -> Int>>,
    val xChangeProperty: CPointer<CFunction<(COpaquePointer?, ULong, ULong, ULong, Int, Int, COpaquePointer?, Int) -> Int>>,
    val xGetWindowProperty: CPointer<CFunction<(COpaquePointer?, ULong, ULong, Long, Long, Int, ULong, CPointer<ULongVar>?, CPointer<IntVar>?, CPointer<ULongVar>?, CPointer<ULongVar>?, CPointer<CPointerVar<ByteVar>>?) -> Int>>,
    val xSendEvent: CPointer<CFunction<(COpaquePointer?, ULong, Int, Long, COpaquePointer?) -> Int>>,
    val xPending: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val xNextEvent: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>,
    val xFlush: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val xFree: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val xLookupString: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, Int, CPointer<ULongVar>?, COpaquePointer?) -> Int>>,
    val xCreateFontCursor: CPointer<CFunction<(COpaquePointer?, UInt) -> ULong>>,
    val xDefineCursor: CPointer<CFunction<(COpaquePointer?, ULong, ULong) -> Int>>,
    val xFreeCursor: CPointer<CFunction<(COpaquePointer?, ULong) -> Int>>,
    val xSetSelectionOwner: CPointer<CFunction<(COpaquePointer?, ULong, ULong, ULong) -> Int>>,
    val xGetSelectionOwner: CPointer<CFunction<(COpaquePointer?, ULong) -> ULong>>,
    val xConvertSelection: CPointer<CFunction<(COpaquePointer?, ULong, ULong, ULong, ULong, ULong) -> Int>>,
    val xCreateImage: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, UInt, Int, Int, CPointer<ByteVar>?, UInt, UInt, Int, Int) -> COpaquePointer?>>,
    val xPutImage: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?, COpaquePointer?, Int, Int, Int, Int, UInt, UInt) -> Int>>,
    val xResourceManagerString: CPointer<CFunction<(COpaquePointer?) -> CPointer<ByteVar>?>>?,
    val xSetWMNormalHints: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Unit>>?,
    val xUngrabPointer: CPointer<CFunction<(COpaquePointer?, ULong) -> Int>>?,
    val xIconifyWindow: CPointer<CFunction<(COpaquePointer?, ULong, Int) -> Int>>?,
    val xcursorLibraryLoadCursor: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> ULong>>?,
) {
    companion object {
        fun loadOrNull(): X11Lib? {
            val lib = dlopen("libX11.so.6", RTLD_LAZY or RTLD_LOCAL)
                ?: dlopen("libX11.so", RTLD_LAZY or RTLD_LOCAL)
                ?: return null
            val xcursor = dlopen("libXcursor.so.1", RTLD_LAZY or RTLD_LOCAL)

            fun sym(name: String): COpaquePointer? = dlsym(lib, name)

            return X11Lib(
                xOpenDisplay = sym("XOpenDisplay")?.reinterpret() ?: return null,
                xCloseDisplay = sym("XCloseDisplay")?.reinterpret() ?: return null,
                xDefaultScreen = sym("XDefaultScreen")?.reinterpret() ?: return null,
                xRootWindow = sym("XRootWindow")?.reinterpret() ?: return null,
                xDefaultVisual = sym("XDefaultVisual")?.reinterpret() ?: return null,
                xDefaultDepth = sym("XDefaultDepth")?.reinterpret() ?: return null,
                xDefaultGC = sym("XDefaultGC")?.reinterpret() ?: return null,
                xConnectionNumber = sym("XConnectionNumber")?.reinterpret() ?: return null,
                xCreateColormap = sym("XCreateColormap")?.reinterpret() ?: return null,
                xFreeColormap = sym("XFreeColormap")?.reinterpret() ?: return null,
                xCreateWindow = sym("XCreateWindow")?.reinterpret() ?: return null,
                xDestroyWindow = sym("XDestroyWindow")?.reinterpret() ?: return null,
                xMapWindow = sym("XMapWindow")?.reinterpret() ?: return null,
                xUnmapWindow = sym("XUnmapWindow")?.reinterpret() ?: return null,
                xMoveWindow = sym("XMoveWindow")?.reinterpret() ?: return null,
                xResizeWindow = sym("XResizeWindow")?.reinterpret() ?: return null,
                xRaiseWindow = sym("XRaiseWindow")?.reinterpret() ?: return null,
                xSetInputFocus = sym("XSetInputFocus")?.reinterpret() ?: return null,
                xStoreName = sym("XStoreName")?.reinterpret() ?: return null,
                xInternAtom = sym("XInternAtom")?.reinterpret() ?: return null,
                xSetWMProtocols = sym("XSetWMProtocols")?.reinterpret() ?: return null,
                xChangeProperty = sym("XChangeProperty")?.reinterpret() ?: return null,
                xGetWindowProperty = sym("XGetWindowProperty")?.reinterpret() ?: return null,
                xSendEvent = sym("XSendEvent")?.reinterpret() ?: return null,
                xPending = sym("XPending")?.reinterpret() ?: return null,
                xNextEvent = sym("XNextEvent")?.reinterpret() ?: return null,
                xFlush = sym("XFlush")?.reinterpret() ?: return null,
                xFree = sym("XFree")?.reinterpret() ?: return null,
                xLookupString = sym("XLookupString")?.reinterpret() ?: return null,
                xCreateFontCursor = sym("XCreateFontCursor")?.reinterpret() ?: return null,
                xDefineCursor = sym("XDefineCursor")?.reinterpret() ?: return null,
                xFreeCursor = sym("XFreeCursor")?.reinterpret() ?: return null,
                xSetSelectionOwner = sym("XSetSelectionOwner")?.reinterpret() ?: return null,
                xGetSelectionOwner = sym("XGetSelectionOwner")?.reinterpret() ?: return null,
                xConvertSelection = sym("XConvertSelection")?.reinterpret() ?: return null,
                xCreateImage = sym("XCreateImage")?.reinterpret() ?: return null,
                xPutImage = sym("XPutImage")?.reinterpret() ?: return null,
                xResourceManagerString = sym("XResourceManagerString")?.reinterpret(),
                xSetWMNormalHints = sym("XSetWMNormalHints")?.reinterpret(),
                xUngrabPointer = sym("XUngrabPointer")?.reinterpret(),
                xIconifyWindow = sym("XIconifyWindow")?.reinterpret(),
                xcursorLibraryLoadCursor = xcursor?.let { dlsym(it, "XcursorLibraryLoadCursor")?.reinterpret() },
            )
        }
    }
}

internal class GlxLib private constructor(
    val glXChooseFBConfig: CPointer<CFunction<(COpaquePointer?, Int, CPointer<IntVar>?, CPointer<IntVar>?) -> CPointer<CPointerVar<ByteVar>>?>>,
    val glXGetVisualFromFBConfig: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> COpaquePointer?>>,
    val glXCreateNewContext: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, Int, COpaquePointer?, Int) -> COpaquePointer?>>,
    val glXGetProcAddressARB: CPointer<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>?,
    val glXMakeCurrent: CPointer<CFunction<(COpaquePointer?, ULong, COpaquePointer?) -> Int>>,
    val glXDestroyContext: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Unit>>,
    val glXSwapBuffers: CPointer<CFunction<(COpaquePointer?, ULong) -> Unit>>,
) {
    companion object {
        fun loadOrNull(): GlxLib? {
            val lib = dlopen("libGL.so.1", RTLD_LAZY or RTLD_LOCAL)
                ?: dlopen("libGL.so", RTLD_LAZY or RTLD_LOCAL)
                ?: return null
            return GlxLib(
                glXChooseFBConfig = dlsym(lib, "glXChooseFBConfig")?.reinterpret() ?: return null,
                glXGetVisualFromFBConfig = dlsym(lib, "glXGetVisualFromFBConfig")?.reinterpret() ?: return null,
                glXCreateNewContext = dlsym(lib, "glXCreateNewContext")?.reinterpret() ?: return null,
                glXGetProcAddressARB = (dlsym(lib, "glXGetProcAddressARB") ?: dlsym(lib, "glXGetProcAddress"))?.reinterpret(),
                glXMakeCurrent = dlsym(lib, "glXMakeCurrent")?.reinterpret() ?: return null,
                glXDestroyContext = dlsym(lib, "glXDestroyContext")?.reinterpret() ?: return null,
                glXSwapBuffers = dlsym(lib, "glXSwapBuffers")?.reinterpret() ?: return null,
            )
        }
    }
}

internal class LinuxX11Connection private constructor(
    private val x11: X11Lib,
    private val glx: GlxLib?,
    val display: COpaquePointer,
    val screen: Int,
    val rootWindow: ULong,
    private val dispatcher: LinuxMainDispatcher,
) : LinuxDisplayEventSource {

    override val displayFd: Int = x11.xConnectionNumber(display)
    private val windows = mutableMapOf<ULong, LinuxX11Window>()
    private var clipboardText: String? = null
    private var clipboardOwnerWindow: ULong = 0uL

    val wmProtocolsAtom: ULong = internAtom("WM_PROTOCOLS")
    val wmDeleteWindowAtom: ULong = internAtom("WM_DELETE_WINDOW")
    val netWmNameAtom: ULong = internAtom("_NET_WM_NAME")
    val utf8StringAtom: ULong = internAtom("UTF8_STRING")
    val stringAtom: ULong = internAtom("STRING")
    val netWmStateAtom: ULong = internAtom("_NET_WM_STATE")
    val netWmStateFullscreenAtom: ULong = internAtom("_NET_WM_STATE_FULLSCREEN")
    val netWmStateMaxVertAtom: ULong = internAtom("_NET_WM_STATE_MAXIMIZED_VERT")
    val netWmStateMaxHorzAtom: ULong = internAtom("_NET_WM_STATE_MAXIMIZED_HORZ")
    val netWmStateAboveAtom: ULong = internAtom("_NET_WM_STATE_ABOVE")
    val motifWmHintsAtom: ULong = internAtom("_MOTIF_WM_HINTS")
    val netWmMoveResizeAtom: ULong = internAtom("_NET_WM_MOVERESIZE")
    val clipboardAtom: ULong = internAtom("CLIPBOARD")
    val targetsAtom: ULong = internAtom("TARGETS")
    val composeClipPropAtom: ULong = internAtom("COMPOSE_NATIVE_CLIP")

    val detectedDensity: Float = detectDensity()

    init {
        dispatcher.registerDisplaySource(this)
        LinuxClipboardHook.registerBackend(object : LinuxClipboardBackend {
            override fun getPlainText(): String? = readClipboard()
            override fun setPlainText(text: String?) = writeClipboard(text)
            override fun hasPlainText(): Boolean = !readClipboard().isNullOrEmpty()
        })
    }

    private fun internAtom(name: String): ULong = memScoped {
        x11.xInternAtom(display, name.cstr.ptr, 0)
    }

    private fun detectDensity(): Float {
        NativeDesktopPlatform.getEnv("GDK_SCALE")?.toFloatOrNull()?.takeIf { it > 0.25f }?.let { return it }
        NativeDesktopPlatform.getEnv("QT_SCALE_FACTOR")?.toFloatOrNull()?.takeIf { it > 0.25f }?.let { return it }
        val resPtr = x11.xResourceManagerString?.invoke(display)
        if (resPtr != null) {
            val res = resPtr.toKString()
            for (line in res.lineSequence()) {
                if (line.startsWith("Xft.dpi:")) {
                    val dpi = line.substringAfter(':').trim().toFloatOrNull()
                    if (dpi != null && dpi > 48f) {
                        return dpi / 96f
                    }
                }
            }
        }
        return 1f
    }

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
        callbacks: NativeWindowCallbacks,
    ): LinuxX11Window {
        val win = LinuxX11Window(
            conn = this,
            x11 = x11,
            glx = glx,
            initialTitle = title,
            initialWidthPx = widthPx,
            initialHeightPx = heightPx,
            initialXPx = xPx,
            initialYPx = yPx,
            undecorated = undecorated,
            transparent = transparent,
            resizable = resizable,
            alwaysOnTop = alwaysOnTop,
            focusable = focusable,
            callbacks = callbacks,
            onWakeUp = { dispatcher.wakeUp() },
        )
        windows[win.xWindow] = win
        if (clipboardOwnerWindow == 0uL) {
            clipboardOwnerWindow = win.xWindow
        }
        return win
    }

    internal fun unregisterWindow(xWindow: ULong) {
        windows.remove(xWindow)
        if (clipboardOwnerWindow == xWindow) {
            clipboardOwnerWindow = windows.keys.firstOrNull() ?: 0uL
        }
    }

    private fun writeClipboard(text: String?) {
        clipboardText = text
        val owner = clipboardOwnerWindow
        if (owner != 0uL) {
            x11.xSetSelectionOwner(display, clipboardAtom, if (text != null) owner else 0uL, 0uL)
            x11.xFlush(display)
        }
    }

    private fun readClipboard(): String? {
        val owner = x11.xGetSelectionOwner(display, clipboardAtom)
        if (owner == 0uL) return clipboardText
        if (owner == clipboardOwnerWindow) return clipboardText
        val targetWin = clipboardOwnerWindow
        if (targetWin == 0uL) return clipboardText

        x11.xConvertSelection(display, clipboardAtom, utf8StringAtom, composeClipPropAtom, targetWin, 0uL)
        x11.xFlush(display)

        // Pump briefly for SelectionNotify (up to ~150ms)
        val deadline = LinuxClock.monotonicTimeMillis() + 150L
        memScoped {
            val evBuf = allocArray<ByteVar>(192)
            while (LinuxClock.monotonicTimeMillis() < deadline) {
                while (x11.xPending(display) > 0) {
                    x11.xNextEvent(display, evBuf)
                    val evType = readInt(evBuf, 0)
                    if (evType == X11_SELECTION_NOTIFY) {
                        val prop = readULong(evBuf, 56)
                        if (prop != 0uL) {
                            return readWindowStringProperty(targetWin, prop)
                        }
                        return clipboardText
                    }
                    dispatchEvent(evBuf)
                }
            }
        }
        return clipboardText
    }

    private fun readWindowStringProperty(window: ULong, property: ULong): String? = memScoped {
        val actualType = alloc<ULongVar>()
        val actualFormat = alloc<IntVar>()
        val nItems = alloc<ULongVar>()
        val bytesAfter = alloc<ULongVar>()
        val dataPtr = alloc<CPointerVar<ByteVar>>()
        val status = x11.xGetWindowProperty(
            display,
            window,
            property,
            0L,
            65536L,
            1, // delete after read
            0uL, // AnyPropertyType
            actualType.ptr,
            actualFormat.ptr,
            nItems.ptr,
            bytesAfter.ptr,
            dataPtr.ptr,
        )
        val ptr = dataPtr.value
        if (status == 0 && ptr != null && nItems.value > 0uL) {
            try {
                val len = nItems.value.toInt()
                val bytes = ByteArray(len)
                bytes.usePinned { pinned ->
                    memcpy(pinned.addressOf(0), ptr, len.toULong())
                }
                return bytes.decodeToString()
            } finally {
                x11.xFree(ptr)
            }
        }
        null
    }

    override fun flushBeforePoll() {
        x11.xFlush(display)
    }

    override fun processPendingEvents() {
        memScoped {
            val evBuf = allocArray<ByteVar>(192)
            while (x11.xPending(display) > 0) {
                x11.xNextEvent(display, evBuf)
                dispatchEvent(evBuf)
            }
        }
    }

    override fun hasPendingFrames(): Boolean = windows.values.any { it.needsFrame }

    override fun renderDirtyWindows(frameTimeNanos: Long) {
        val snapshot = windows.values.toList()
        for (w in snapshot) {
            if (w.needsFrame && !w.isDisposed) {
                w.needsFrame = false
                w.triggerNeedRender(frameTimeNanos)
            }
        }
    }

    private fun dispatchEvent(evBuf: CPointer<ByteVar>) {
        val type = readInt(evBuf, 0)
        // On 64-bit LP64 Linux, `window` is at byte offset 32 for XAnyEvent / XKeyEvent / XButtonEvent /
        // XMotionEvent / XCrossingEvent / XFocusChangeEvent / XExposeEvent / XConfigureEvent / XClientMessageEvent.
        val targetWin = readULong(evBuf, 32)

        when (type) {
            X11_SELECTION_REQUEST -> {
                handleSelectionRequest(evBuf)
                return
            }
            X11_SELECTION_CLEAR -> {
                clipboardText = null
                return
            }
        }

        val win = windows[targetWin] ?: return
        win.handleXEvent(type, evBuf)
    }

    private fun handleSelectionRequest(evBuf: CPointer<ByteVar>) = memScoped {
        // XSelectionRequestEvent (LP64 offsets):
        // 32: owner, 40: requestor, 48: selection, 56: target, 64: property, 72: time
        val requestor = readULong(evBuf, 40)
        val selection = readULong(evBuf, 48)
        val target = readULong(evBuf, 56)
        val property = readULong(evBuf, 64)
        val time = readULong(evBuf, 72)

        val reply = allocArray<ByteVar>(192)
        memset(reply, 0, 192uL)
        writeInt(reply, 0, X11_SELECTION_NOTIFY)
        writeULong(reply, 32, requestor)
        writeULong(reply, 40, selection)
        writeULong(reply, 48, target)
        writeULong(reply, 64, time)

        val text = clipboardText
        if (property != 0uL && text != null) {
            when (target) {
                targetsAtom -> {
                    val atoms = allocArray<ULongVar>(2)
                    atoms[0] = utf8StringAtom
                    atoms[1] = stringAtom
                    x11.xChangeProperty(display, requestor, property, 4uL /* XA_ATOM */, 32, PROP_MODE_REPLACE, atoms, 2)
                    writeULong(reply, 56, property)
                }
                utf8StringAtom, stringAtom -> {
                    val bytes = text.encodeToByteArray()
                    bytes.usePinned { pinned ->
                        x11.xChangeProperty(
                            display,
                            requestor,
                            property,
                            target,
                            8,
                            PROP_MODE_REPLACE,
                            if (bytes.isEmpty()) null else pinned.addressOf(0),
                            bytes.size,
                        )
                    }
                    writeULong(reply, 56, property)
                }
            }
        }
        x11.xSendEvent(display, requestor, 0, 0L, reply)
        x11.xFlush(display)
    }

    companion object {
        fun tryCreate(dispatcher: LinuxMainDispatcher): LinuxX11Connection? {
            val x11 = X11Lib.loadOrNull() ?: return null
            val display = x11.xOpenDisplay(null) ?: return null
            val screen = x11.xDefaultScreen(display)
            val root = x11.xRootWindow(display, screen)
            val glx = GlxLib.loadOrNull()
            return LinuxX11Connection(x11, glx, display, screen, root, dispatcher)
        }
    }
}

internal class LinuxX11Window(
    private val conn: LinuxX11Connection,
    private val x11: X11Lib,
    private val glx: GlxLib?,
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
    private val callbacks: NativeWindowCallbacks,
    private val onWakeUp: () -> Unit,
) : NativeWindowBackend {

    internal var isDisposed = false
    internal var needsFrame = false
    private val clearColorArgb: Int = if (transparent) 0x00000000 else 0xFF000000.toInt()

    val xWindow: ULong
    private val colormap: ULong
    private val visual: COpaquePointer
    private val depth: Int

    private var glxContext: COpaquePointer? = null
    private var directContext: DirectContext? = null
    private var renderTarget: BackendRenderTarget? = null
    private var gpuSurface: Surface? = null
    private var softwareSurface: Surface? = null
    private var softwareBitmap: Bitmap? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    private var _title = initialTitle
    private var _visible = false
    private var _resizable = resizable
    private var _undecorated = undecorated
    private var _alwaysOnTop = alwaysOnTop
    private var _enabled = true
    private var _focusable = focusable
    private var _darkTitleBar = false
    private var _minimumSizePx: IntSize? = null
    private var _isFocused = true
    private var _placement = WindowPlacement.Floating
    private var _isMinimized = false
    private var _contentSizePx = IntSize(initialWidthPx.coerceAtLeast(1), initialHeightPx.coerceAtLeast(1))
    private var _positionPx = IntOffset(initialXPx ?: 100, initialYPx ?: 100)
    private var _density = conn.detectedDensity
    private var activeCursor: ULong = 0uL

    init {
        val preferSoftware = NativeDesktopPlatform.getEnv("COMPOSE_RENDER_API")
            ?.equals("SOFTWARE", ignoreCase = true) == true

        var chosenVisual: COpaquePointer? = null
        var chosenDepth = 0
        var chosenFbConfig: COpaquePointer? = null

        if (!preferSoftware && glx != null) {
            memScoped {
                val attribs = allocArray<IntVar>(23)
                attribs[0] = GLX_X_RENDERABLE; attribs[1] = 1
                attribs[2] = GLX_DRAWABLE_TYPE; attribs[3] = GLX_WINDOW_BIT
                attribs[4] = GLX_RENDER_TYPE; attribs[5] = GLX_RGBA_BIT
                attribs[6] = GLX_X_VISUAL_TYPE; attribs[7] = GLX_TRUE_COLOR
                attribs[8] = GLX_RED_SIZE; attribs[9] = 8
                attribs[10] = GLX_GREEN_SIZE; attribs[11] = 8
                attribs[12] = GLX_BLUE_SIZE; attribs[13] = 8
                attribs[14] = GLX_ALPHA_SIZE; attribs[15] = 8
                attribs[16] = GLX_DEPTH_SIZE; attribs[17] = 0
                attribs[18] = GLX_STENCIL_SIZE; attribs[19] = 8
                attribs[20] = GLX_DOUBLEBUFFER; attribs[21] = 1
                attribs[22] = 0

                val count = alloc<IntVar>()
                val configs = glx.glXChooseFBConfig(conn.display, conn.screen, attribs, count.ptr)
                if (configs != null && count.value > 0) {
                    chosenFbConfig = configs[0]
                    val vi = glx.glXGetVisualFromFBConfig(conn.display, chosenFbConfig)
                    if (vi != null) {
                        // XVisualInfo on LP64: offset 0 = Visual* (8 bytes), offset 16 = depth (int)
                        val viPtr = vi.reinterpret<ByteVar>()
                        chosenVisual = viPtr.reinterpret<CPointerVar<ByteVar>>()[0]
                        chosenDepth = readInt(viPtr, 20)
                        if (chosenDepth <= 0) chosenDepth = 24
                        x11.xFree(vi)
                    }
                    x11.xFree(configs)
                }
            }
        }

        visual = chosenVisual ?: x11.xDefaultVisual(conn.display, conn.screen)
            ?: error("X11 XDefaultVisual returned null")
        depth = if (chosenDepth > 0) chosenDepth else x11.xDefaultDepth(conn.display, conn.screen)
        colormap = x11.xCreateColormap(conn.display, conn.rootWindow, visual, 0)

        xWindow = memScoped {
            // XSetWindowAttributes is 112 bytes on LP64:
            // offset 8: background_pixel (ULong)
            // offset 24: border_pixel (ULong)
            // offset 72: event_mask (Long)
            // offset 96: colormap (ULong)
            val swa = allocArray<ByteVar>(112)
            memset(swa, 0, 112uL)
            writeULong(swa, 8, 0uL)
            writeULong(swa, 24, 0uL)
            writeLong(swa, 72, X11_EVENT_MASK)
            writeULong(swa, 96, colormap)

            x11.xCreateWindow(
                conn.display,
                conn.rootWindow,
                _positionPx.x,
                _positionPx.y,
                _contentSizePx.width.toUInt(),
                _contentSizePx.height.toUInt(),
                0u,
                depth,
                INPUT_OUTPUT,
                visual,
                CW_BACK_PIXEL or CW_BORDER_PIXEL or CW_EVENT_MASK or CW_COLORMAP,
                swa,
            )
        }

        // Register WM_DELETE_WINDOW
        memScoped {
            val proto = alloc<ULongVar>()
            proto.value = conn.wmDeleteWindowAtom
            x11.xSetWMProtocols(conn.display, xWindow, proto.ptr, 1)
        }

        applyTitle(initialTitle)
        if (_undecorated) applyDecorations(false)
        if (_alwaysOnTop) sendNetWmState(1L, conn.netWmStateAboveAtom, 0uL)
        if (!_resizable) applySizeHints()

        // Try GLX + Skia DirectContext.makeGL()
        if (!preferSoftware && glx != null && chosenFbConfig != null) {
            tryInitGlx(glx, chosenFbConfig!!)
        }

        x11.xFlush(conn.display)
    }

    private fun tryInitGlx(glx: GlxLib, fbConfig: COpaquePointer) {
        try {
            var ctx: COpaquePointer? = null
            val createArbPtr = memScoped {
                glx.glXGetProcAddressARB?.invoke("glXCreateContextAttribsARB".cstr.ptr)
            }
            if (createArbPtr != null) {
                val createArb = createArbPtr.reinterpret<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, Int, CPointer<IntVar>?) -> COpaquePointer?>>()
                memScoped {
                    val attrs = allocArray<IntVar>(7)
                    attrs[0] = GLX_CONTEXT_MAJOR_VERSION_ARB; attrs[1] = 3
                    attrs[2] = GLX_CONTEXT_MINOR_VERSION_ARB; attrs[3] = 3
                    attrs[4] = GLX_CONTEXT_PROFILE_MASK_ARB; attrs[5] = GLX_CONTEXT_CORE_PROFILE_BIT_ARB
                    attrs[6] = 0
                    ctx = createArb(conn.display, fbConfig, null, 1, attrs)
                }
            }
            if (ctx == null) {
                ctx = glx.glXCreateNewContext(conn.display, fbConfig, GLX_RGBA_TYPE, null, 1)
            }
            if (ctx != null && glx.glXMakeCurrent(conn.display, xWindow, ctx) != 0) {
                val skiaCtx = DirectContext.makeGL()
                glxContext = ctx
                directContext = skiaCtx
            } else if (ctx != null) {
                glx.glXDestroyContext(conn.display, ctx)
            }
        } catch (_: Throwable) {
            glxContext?.let { glx.glXDestroyContext(conn.display, it) }
            glxContext = null
            directContext?.close()
            directContext = null
        }
    }

    override val nativeHandle: Long get() = xWindow.toLong()

    override var title: String
        get() = _title
        set(value) {
            _title = value
            if (!isDisposed) applyTitle(value)
        }

    override var visible: Boolean
        get() = _visible
        set(value) {
            _visible = value
            if (!isDisposed) {
                if (value) {
                    x11.xMapWindow(conn.display, xWindow)
                    requestFrame()
                } else {
                    x11.xUnmapWindow(conn.display, xWindow)
                }
                x11.xFlush(conn.display)
            }
        }

    override var resizable: Boolean
        get() = _resizable
        set(value) {
            _resizable = value
            if (!isDisposed) applySizeHints()
        }

    override var undecorated: Boolean
        get() = _undecorated
        set(value) {
            _undecorated = value
            if (!isDisposed) applyDecorations(!value)
        }

    override var alwaysOnTop: Boolean
        get() = _alwaysOnTop
        set(value) {
            _alwaysOnTop = value
            if (!isDisposed) sendNetWmState(if (value) 1L else 0L, conn.netWmStateAboveAtom, 0uL)
        }

    override var enabled: Boolean
        get() = _enabled
        set(value) {
            _enabled = value
        }

    override var focusable: Boolean
        get() = _focusable
        set(value) {
            _focusable = value
        }

    override var darkTitleBar: Boolean
        get() = _darkTitleBar
        set(value) {
            _darkTitleBar = value
        }

    override var minimumSizePx: IntSize?
        get() = _minimumSizePx
        set(value) {
            _minimumSizePx = value
            if (!isDisposed) applySizeHints()
        }

    override var maximumSizePx: IntSize? = null

    override val isFocused: Boolean get() = _isFocused

    override var placement: WindowPlacement
        get() = _placement
        set(value) {
            if (_placement == value || isDisposed) return
            val old = _placement
            _placement = value
            if (old == WindowPlacement.Fullscreen) {
                sendNetWmState(0L, conn.netWmStateFullscreenAtom, 0uL)
            } else if (old == WindowPlacement.Maximized) {
                sendNetWmState(0L, conn.netWmStateMaxVertAtom, conn.netWmStateMaxHorzAtom)
            }
            when (value) {
                WindowPlacement.Fullscreen -> sendNetWmState(1L, conn.netWmStateFullscreenAtom, 0uL)
                WindowPlacement.Maximized -> sendNetWmState(1L, conn.netWmStateMaxVertAtom, conn.netWmStateMaxHorzAtom)
                WindowPlacement.Floating -> Unit
            }
            x11.xFlush(conn.display)
        }

    override var isMinimized: Boolean
        get() = _isMinimized
        set(value) {
            _isMinimized = value
            if (!isDisposed) {
                if (value) {
                    x11.xIconifyWindow?.invoke(conn.display, xWindow, conn.screen)
                } else {
                    x11.xMapWindow(conn.display, xWindow)
                }
                x11.xFlush(conn.display)
            }
        }

    override val contentSizePx: IntSize get() = _contentSizePx
    override val density: Float get() = _density

    override var positionPx: IntOffset
        get() = _positionPx
        set(value) {
            _positionPx = value
            if (!isDisposed) {
                x11.xMoveWindow(conn.display, xWindow, value.x, value.y)
                x11.xFlush(conn.display)
            }
        }

    override fun setSizePx(width: Int, height: Int) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        _contentSizePx = IntSize(safeW, safeH)
        if (!isDisposed) {
            x11.xResizeWindow(conn.display, xWindow, safeW.toUInt(), safeH.toUInt())
            if (!_resizable) applySizeHints()
            x11.xFlush(conn.display)
        }
    }

    override fun requestFocus() {
        if (!isDisposed) {
            x11.xSetInputFocus(conn.display, xWindow, 1 /* RevertToParent */, 0uL)
            x11.xFlush(conn.display)
        }
    }

    override fun toFront() {
        if (!isDisposed) {
            x11.xRaiseWindow(conn.display, xWindow)
            x11.xFlush(conn.display)
        }
    }

    override fun startDragMove() {
        if (isDisposed) return
        x11.xUngrabPointer?.invoke(conn.display, 0uL)
        memScoped {
            val ev = allocArray<ByteVar>(192)
            memset(ev, 0, 192uL)
            writeInt(ev, 0, X11_CLIENT_MESSAGE)
            writeULong(ev, 32, xWindow)
            writeULong(ev, 40, conn.netWmMoveResizeAtom)
            writeInt(ev, 48, 32)
            // data.l[0] = x_root, data.l[1] = y_root, data.l[2] = _NET_WM_MOVERESIZE_MOVE (8), data.l[3] = button 1
            writeLong(ev, 56, 0L)
            writeLong(ev, 64, 0L)
            writeLong(ev, 72, 8L)
            writeLong(ev, 80, 1L)
            x11.xSendEvent(conn.display, conn.rootWindow, 0, (1L shl 19) or (1L shl 20), ev)
            x11.xFlush(conn.display)
        }
    }

    override fun setPointerIcon(pointerIcon: PointerIcon) {
        if (isDisposed) return
        val type = (pointerIcon as? NativeDesktopCursor)?.type ?: NativeDesktopCursorType.Default
        val (xcursorName, fontShape) = when (type) {
            NativeDesktopCursorType.Default -> "default" to 68u
            NativeDesktopCursorType.Crosshair -> "crosshair" to 34u
            NativeDesktopCursorType.Text -> "xterm" to 152u
            NativeDesktopCursorType.Hand -> "pointer" to 60u
            NativeDesktopCursorType.ResizeHorizontal -> "ew-resize" to 108u
            NativeDesktopCursorType.ResizeVertical -> "ns-resize" to 116u
            NativeDesktopCursorType.Move -> "move" to 52u
            NativeDesktopCursorType.Wait -> "wait" to 150u
            NativeDesktopCursorType.NotAllowed -> "not-allowed" to 0u
            NativeDesktopCursorType.Custom -> "default" to 68u
        }
        val newCursor = memScoped {
            x11.xcursorLibraryLoadCursor?.invoke(conn.display, xcursorName.cstr.ptr)
                ?.takeIf { it != 0uL }
                ?: x11.xCreateFontCursor(conn.display, fontShape)
        }
        if (newCursor != 0uL) {
            x11.xDefineCursor(conn.display, xWindow, newCursor)
            if (activeCursor != 0uL) {
                x11.xFreeCursor(conn.display, activeCursor)
            }
            activeCursor = newCursor
            x11.xFlush(conn.display)
        }
    }

    override fun setImeCursorRect(x: Int, y: Int, width: Int, height: Int) = Unit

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
        val safeW = _contentSizePx.width.coerceAtLeast(1)
        val safeH = _contentSizePx.height.coerceAtLeast(1)
        val ctx = directContext
        val g = glx
        val gCtx = glxContext
        if (ctx != null && g != null && gCtx != null) {
            try {
                renderGpu(ctx, g, gCtx, safeW, safeH, draw, onSnapshot)
                return
            } catch (_: Throwable) {
                cleanupGpu()
            }
        }
        renderSoftware(safeW, safeH, draw, onSnapshot)
    }

    private fun renderGpu(
        ctx: DirectContext,
        g: GlxLib,
        gCtx: COpaquePointer,
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
    ) {
        if (g.glXMakeCurrent(conn.display, xWindow, gCtx) == 0) return
        if (gpuSurface == null || surfaceWidth != width || surfaceHeight != height) {
            gpuSurface?.close()
            renderTarget?.close()
            gpuSurface = null
            renderTarget = null

            val target = BackendRenderTarget.makeGL(width, height, 0, 8, 0, GR_GL_RGBA8)
            val surf = Surface.makeFromBackendRenderTarget(
                context = ctx,
                rt = target,
                origin = SurfaceOrigin.BOTTOM_LEFT,
                colorFormat = SurfaceColorFormat.RGBA_8888,
                colorSpace = ColorSpace.sRGB,
                surfaceProps = SurfaceProps(pixelGeometry = PixelGeometry.UNKNOWN),
            )
            if (surf == null) {
                target.close()
                return
            }
            renderTarget = target
            gpuSurface = surf
            surfaceWidth = width
            surfaceHeight = height
        }
        val surf = gpuSurface ?: return
        // Clear through Skia's Canvas instead of raw glClearColor/glClear/glViewport so Ganesh's
        // GL state cache stays synchronized for offscreen saveLayer / BlurEffect FBO clears.
        val canvas = surf.canvas
        val saveCount = canvas.save()
        try {
            canvas.clear(clearColorArgb)
            draw(canvas, width, height)
        } finally {
            canvas.restoreToCount(saveCount)
        }
        ctx.flushAndSubmit(surf, syncCpu = onSnapshot != null)
        onSnapshot?.invoke(surf)
        g.glXSwapBuffers(conn.display, xWindow)
    }

    private fun renderSoftware(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
    ) {
        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB)
        if (softwareSurface == null || surfaceWidth != width || surfaceHeight != height) {
            softwareSurface?.close()
            softwareBitmap?.close()
            softwareSurface = Surface.makeRaster(info)
            softwareBitmap = Bitmap().apply { allocPixels(info) }
            surfaceWidth = width
            surfaceHeight = height
        }
        val surf = softwareSurface ?: return
        val bmp = softwareBitmap ?: return
        val canvas = surf.canvas
        val saveCount = canvas.save()
        try {
            canvas.clear(clearColorArgb)
            draw(canvas, width, height)
        } finally {
            canvas.restoreToCount(saveCount)
        }
        surf.flush()
        onSnapshot?.invoke(surf)

        if (!surf.readPixels(bmp, 0, 0)) return
        val pixels = bmp.readPixels(info, width * 4, 0, 0) ?: return

        val byteCount = pixels.size.toULong()
        val nativeBuf = malloc(byteCount) ?: return
        pixels.usePinned { pinned ->
            memcpy(nativeBuf, pinned.addressOf(0), byteCount)
        }
        val xImage = x11.xCreateImage(
            conn.display,
            visual,
            depth.toUInt(),
            Z_PIXMAP,
            0,
            nativeBuf.reinterpret(),
            width.toUInt(),
            height.toUInt(),
            32,
            width * 4,
        )
        if (xImage != null) {
            val gc = x11.xDefaultGC(conn.display, conn.screen)
            x11.xPutImage(conn.display, xWindow, gc, xImage, 0, 0, 0, 0, width.toUInt(), height.toUInt())
            // XDestroyImage frees nativeBuf; call destroy_image fn pointer or free manually:
            // XImage::f.destroy_image is at offset 88 on 64-bit LP64, or simply free(nativeBuf) + xFree(xImage)
            x11.xFree(xImage)
            platform.posix.free(nativeBuf)
            x11.xFlush(conn.display)
        } else {
            platform.posix.free(nativeBuf)
        }
    }

    override fun showErrorDialog(title: String, message: String) {
        println("[$title] $message")
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        needsFrame = false
        cleanupGpu()
        softwareSurface?.close()
        softwareSurface = null
        softwareBitmap?.close()
        softwareBitmap = null
        if (activeCursor != 0uL) {
            x11.xFreeCursor(conn.display, activeCursor)
            activeCursor = 0uL
        }
        conn.unregisterWindow(xWindow)
        x11.xDestroyWindow(conn.display, xWindow)
        x11.xFreeColormap(conn.display, colormap)
        x11.xFlush(conn.display)
    }

    private fun cleanupGpu() {
        gpuSurface?.close()
        gpuSurface = null
        renderTarget?.close()
        renderTarget = null
        directContext?.abandon()
        directContext?.close()
        directContext = null
        val g = glx
        val gCtx = glxContext
        if (g != null && gCtx != null) {
            g.glXMakeCurrent(conn.display, 0uL, null)
            g.glXDestroyContext(conn.display, gCtx)
        }
        glxContext = null
    }

    internal fun triggerNeedRender(frameTimeNanos: Long) {
        if (!isDisposed) {
            callbacks.onNeedRender(frameTimeNanos)
        }
    }

    internal fun handleXEvent(type: Int, evBuf: CPointer<ByteVar>) {
        when (type) {
            X11_CLIENT_MESSAGE -> {
                val msgType = readULong(evBuf, 40)
                val data0 = readULong(evBuf, 56)
                if (msgType == conn.wmProtocolsAtom && data0 == conn.wmDeleteWindowAtom) {
                    callbacks.onCloseRequested()
                }
            }
            X11_EXPOSE -> {
                requestFrame()
            }
            X11_CONFIGURE_NOTIFY -> {
                // XConfigureEvent (LP64): 48: x, 52: y, 56: width, 60: height
                val x = readInt(evBuf, 48)
                val y = readInt(evBuf, 52)
                val w = readInt(evBuf, 56).coerceAtLeast(1)
                val h = readInt(evBuf, 60).coerceAtLeast(1)
                if (x != _positionPx.x || y != _positionPx.y) {
                    _positionPx = IntOffset(x, y)
                    callbacks.onMoved(x, y)
                }
                if (w != _contentSizePx.width || h != _contentSizePx.height) {
                    _contentSizePx = IntSize(w, h)
                    callbacks.onResized(w, h, _density)
                }
            }
            X11_FOCUS_IN -> {
                _isFocused = true
                callbacks.onFocusChanged(true)
            }
            X11_FOCUS_OUT -> {
                _isFocused = false
                callbacks.onFocusChanged(false)
            }
            X11_MOTION_NOTIFY -> {
                // XMotionEvent (LP64): 64: x, 68: y, 80: state
                val x = readInt(evBuf, 64).toFloat()
                val y = readInt(evBuf, 68).toFloat()
                val state = readInt(evBuf, 80)
                callbacks.onPointerEvent(
                    eventType = PointerEventType.Move,
                    positionPx = Offset(x, y),
                    buttons = x11StateToButtons(state),
                    modifiers = x11StateToModifiers(state),
                )
            }
            X11_ENTER_NOTIFY -> {
                val x = readInt(evBuf, 64).toFloat()
                val y = readInt(evBuf, 68).toFloat()
                val state = readInt(evBuf, 96)
                callbacks.onPointerEvent(
                    eventType = PointerEventType.Enter,
                    positionPx = Offset(x, y),
                    buttons = x11StateToButtons(state),
                    modifiers = x11StateToModifiers(state),
                )
            }
            X11_LEAVE_NOTIFY -> {
                val x = readInt(evBuf, 64).toFloat()
                val y = readInt(evBuf, 68).toFloat()
                callbacks.onPointerEvent(
                    eventType = PointerEventType.Exit,
                    positionPx = Offset(x, y),
                )
            }
            X11_BUTTON_PRESS, X11_BUTTON_RELEASE -> {
                // XButtonEvent (LP64): 64: x, 68: y, 80: state, 84: button
                val x = readInt(evBuf, 64).toFloat()
                val y = readInt(evBuf, 68).toFloat()
                val state = readInt(evBuf, 80)
                val btn = readInt(evBuf, 84)
                val mods = x11StateToModifiers(state)
                val buttons = x11StateToButtons(state)

                if (type == X11_BUTTON_PRESS && btn in 4..7) {
                    val delta = when (btn) {
                        4 -> Offset(0f, -1f)
                        5 -> Offset(0f, 1f)
                        6 -> Offset(-1f, 0f)
                        7 -> Offset(1f, 0f)
                        else -> Offset.Zero
                    }
                    callbacks.onPointerEvent(
                        eventType = PointerEventType.Scroll,
                        positionPx = Offset(x, y),
                        scrollDelta = delta,
                        buttons = buttons,
                        modifiers = mods,
                    )
                    return
                }
                val composeButton = when (btn) {
                    1 -> PointerButton.Primary
                    2 -> PointerButton.Tertiary
                    3 -> PointerButton.Secondary
                    8 -> PointerButton.Back
                    9 -> PointerButton.Forward
                    else -> null
                } ?: return
                callbacks.onPointerEvent(
                    eventType = if (type == X11_BUTTON_PRESS) PointerEventType.Press else PointerEventType.Release,
                    positionPx = Offset(x, y),
                    button = composeButton,
                    buttons = buttons,
                    modifiers = mods,
                )
            }
            X11_KEY_PRESS, X11_KEY_RELEASE -> {
                // XKeyEvent (LP64): 80: state, 84: keycode
                val state = readInt(evBuf, 80)
                val mods = x11StateToModifiers(state)
                memScoped {
                    val textBuf = allocArray<ByteVar>(16)
                    val keysymVar = alloc<ULongVar>()
                    val len = x11.xLookupString(evBuf, textBuf, 16, keysymVar.ptr, null)
                    val composeKey = mapXkbKeysymToComposeKey(keysymVar.value.toUInt())
                    val codePoint = if (type == X11_KEY_PRESS && len > 0) {
                        val bytes = ByteArray(len) { idx -> textBuf[idx] }
                        val str = bytes.decodeToString()
                        str.firstOrNull()?.code ?: 0
                    } else {
                        0
                    }
                    callbacks.onKeyEvent(
                        createLinuxKeyEvent(
                            key = composeKey,
                            type = if (type == X11_KEY_PRESS) KeyEventType.KeyDown else KeyEventType.KeyUp,
                            codePoint = codePoint,
                            modifiers = mods,
                        )
                    )
                }
            }
        }
    }

    private fun applyTitle(newTitle: String) = memScoped {
        x11.xStoreName(conn.display, xWindow, newTitle.cstr.ptr)
        val bytes = newTitle.encodeToByteArray()
        bytes.usePinned { pinned ->
            x11.xChangeProperty(
                conn.display,
                xWindow,
                conn.netWmNameAtom,
                conn.utf8StringAtom,
                8,
                PROP_MODE_REPLACE,
                if (bytes.isEmpty()) null else pinned.addressOf(0),
                bytes.size,
            )
        }
        x11.xFlush(conn.display)
    }

    private fun applyDecorations(decorated: Boolean) = memScoped {
        // MotifWmHints: 5 longs { flags=2 (MWM_HINTS_DECORATIONS), functions=0, decorations=1/0, inputMode=0, status=0 }
        val hints = allocArray<LongVar>(5)
        hints[0] = 2L
        hints[1] = 0L
        hints[2] = if (decorated) 1L else 0L
        hints[3] = 0L
        hints[4] = 0L
        x11.xChangeProperty(
            conn.display,
            xWindow,
            conn.motifWmHintsAtom,
            conn.motifWmHintsAtom,
            32,
            PROP_MODE_REPLACE,
            hints,
            5,
        )
        x11.xFlush(conn.display)
    }

    private fun applySizeHints() {
        val setHints = x11.xSetWMNormalHints ?: return
        memScoped {
            // XSizeHints (LP64): offset 0 = flags (Long), 24 = min_width (Int), 28 = min_height (Int),
            // 32 = max_width (Int), 36 = max_height (Int). Total struct size = 80 bytes.
            val hints = allocArray<ByteVar>(80)
            memset(hints, 0, 80uL)
            var flags = 0L
            val minSize = _minimumSizePx
            if (!_resizable) {
                flags = flags or (1L shl 4) or (1L shl 5) // PMinSize | PMaxSize
                writeInt(hints, 24, _contentSizePx.width)
                writeInt(hints, 28, _contentSizePx.height)
                writeInt(hints, 32, _contentSizePx.width)
                writeInt(hints, 36, _contentSizePx.height)
            } else if (minSize != null) {
                flags = flags or (1L shl 4) // PMinSize
                writeInt(hints, 24, minSize.width)
                writeInt(hints, 28, minSize.height)
            }
            writeLong(hints, 0, flags)
            setHints(conn.display, xWindow, hints)
            x11.xFlush(conn.display)
        }
    }

    private fun sendNetWmState(action: Long, prop1: ULong, prop2: ULong) = memScoped {
        val ev = allocArray<ByteVar>(192)
        memset(ev, 0, 192uL)
        writeInt(ev, 0, X11_CLIENT_MESSAGE)
        writeULong(ev, 32, xWindow)
        writeULong(ev, 40, conn.netWmStateAtom)
        writeInt(ev, 48, 32)
        writeLong(ev, 56, action)
        writeLong(ev, 64, prop1.toLong())
        writeLong(ev, 72, prop2.toLong())
        writeLong(ev, 80, 1L)
        x11.xSendEvent(conn.display, conn.rootWindow, 0, (1L shl 19) or (1L shl 20), ev)
    }

    private fun x11StateToModifiers(state: Int): PointerKeyboardModifiers = PointerKeyboardModifiers(
        isCtrlPressed = (state and X11_CONTROL_MASK) != 0,
        isShiftPressed = (state and X11_SHIFT_MASK) != 0,
        isAltPressed = (state and X11_MOD1_MASK) != 0,
        isMetaPressed = (state and X11_MOD4_MASK) != 0,
        isCapsLockOn = (state and X11_LOCK_MASK) != 0,
        isNumLockOn = (state and X11_MOD2_MASK) != 0,
    )

    private fun x11StateToButtons(state: Int): PointerButtons = PointerButtons(
        isPrimaryPressed = (state and X11_BUTTON1_MASK) != 0,
        isTertiaryPressed = (state and X11_BUTTON2_MASK) != 0,
        isSecondaryPressed = (state and X11_BUTTON3_MASK) != 0,
    )
}

private fun readInt(base: CPointer<ByteVar>, offset: Int): Int =
    (base + offset)!!.reinterpret<IntVar>().pointed.value

private fun readULong(base: CPointer<ByteVar>, offset: Int): ULong =
    (base + offset)!!.reinterpret<ULongVar>().pointed.value

private fun writeInt(base: CPointer<ByteVar>, offset: Int, value: Int) {
    (base + offset)!!.reinterpret<IntVar>().pointed.value = value
}

private fun writeLong(base: CPointer<ByteVar>, offset: Int, value: Long) {
    (base + offset)!!.reinterpret<LongVar>().pointed.value = value
}

private fun writeULong(base: CPointer<ByteVar>, offset: Int, value: ULong) {
    (base + offset)!!.reinterpret<ULongVar>().pointed.value = value
}
