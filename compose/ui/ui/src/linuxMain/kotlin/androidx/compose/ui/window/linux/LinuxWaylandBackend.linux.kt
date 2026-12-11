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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.platform.LinuxClipboardBackend
import androidx.compose.ui.platform.LinuxClipboardHook
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.NativeDesktopPlatform
import androidx.compose.ui.window.NativeWindowBackend
import androidx.compose.ui.window.NativeWindowCallbacks
import androidx.compose.ui.window.WindowPlacement
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.GLAssembledInterface
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.PixelGeometry
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import org.jetbrains.skia.SurfaceProps
import platform.posix.EAGAIN
import platform.posix.EINTR
import platform.posix.EWOULDBLOCK
import platform.posix.F_GETFL
import platform.posix.F_SETFL
import platform.posix.MAP_FAILED
import platform.posix.MAP_PRIVATE
import platform.posix.MAP_SHARED
import platform.posix.O_CREAT
import platform.posix.O_EXCL
import platform.posix.O_NONBLOCK
import platform.posix.O_RDWR
import platform.posix.POLLIN
import platform.posix.PROT_READ
import platform.posix.PROT_WRITE
import platform.posix.RTLD_LAZY
import platform.posix.RTLD_LOCAL
import platform.posix.SIGPIPE
import platform.posix.SIG_IGN
import platform.posix.close
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.errno
import platform.posix.fcntl
import platform.posix.ftruncate
import platform.posix.getpid
import platform.posix.memcpy
import platform.posix.memset
import platform.posix.mmap
import platform.posix.munmap
import platform.posix.open
import platform.posix.pipe
import platform.posix.poll
import platform.posix.pollfd
import platform.posix.read
import platform.posix.signal
import platform.posix.unlink
import platform.posix.write

private const val GR_GL_RGBA8: Int = 0x8058
private const val WL_MARSHAL_FLAG_DESTROY: UInt = 1u
private const val WL_SHM_FORMAT_ARGB8888: UInt = 0u

// xdg_toplevel::state enum values
private const val XDG_TOPLEVEL_STATE_MAXIMIZED: UInt = 1u
private const val XDG_TOPLEVEL_STATE_FULLSCREEN: UInt = 2u
private const val XDG_TOPLEVEL_STATE_ACTIVATED: UInt = 4u

// wl_data_device_manager::dnd_action bitmask
private const val WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY: UInt = 1u

// EGL constants
private const val EGL_PLATFORM_WAYLAND_KHR: UInt = 0x31D8u
private const val EGL_SURFACE_TYPE = 0x3033
private const val EGL_WINDOW_BIT = 0x0004
private const val EGL_RED_SIZE = 0x3024
private const val EGL_GREEN_SIZE = 0x3023
private const val EGL_BLUE_SIZE = 0x3022
private const val EGL_ALPHA_SIZE = 0x3021
private const val EGL_STENCIL_SIZE = 0x3026
private const val EGL_RENDERABLE_TYPE = 0x3040
private const val EGL_OPENGL_BIT = 0x0008
private const val EGL_OPENGL_ES2_BIT = 0x0004
private const val EGL_NONE = 0x3038
private const val EGL_OPENGL_API: UInt = 0x30A2u
private const val EGL_OPENGL_ES_API: UInt = 0x30A0u
private const val EGL_CONTEXT_MAJOR_VERSION = 0x3098
private const val EGL_CONTEXT_MINOR_VERSION = 0x309A

private const val MIME_TEXT_PLAIN_UTF8 = "text/plain;charset=utf-8"
private const val MIME_TEXT_PLAIN = "text/plain"
private const val MIME_UTF8_STRING = "UTF8_STRING"
private const val MIME_STRING = "STRING"
private const val MIME_IMAGE_PNG = "image/png"
private const val MIME_TEXT_URI_LIST = "text/uri-list"

internal class WaylandLib private constructor(
    val displayConnect: CPointer<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>,
    val displayDisconnect: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val displayGetFd: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val displayDispatchPending: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val displayPrepareRead: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val displayReadEvents: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val displayCancelRead: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val displayFlush: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val displayRoundtrip: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val proxyAddListener: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?) -> Int>>,
    val proxyDestroy: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val proxyGetVersion: CPointer<CFunction<(COpaquePointer?) -> UInt>>,
    val proxyMarshalArrayFlags: CPointer<CFunction<(COpaquePointer?, UInt, COpaquePointer?, UInt, UInt, COpaquePointer?) -> COpaquePointer?>>?,
    val proxyMarshalArrayConstructorVersioned: CPointer<CFunction<(COpaquePointer?, UInt, COpaquePointer?, COpaquePointer?, UInt) -> COpaquePointer?>>?,
    val proxyMarshalArray: CPointer<CFunction<(COpaquePointer?, UInt, COpaquePointer?) -> Unit>>,
    val wlRegistryInterface: COpaquePointer,
    val wlCallbackInterface: COpaquePointer,
    val wlCompositorInterface: COpaquePointer,
    val wlShmInterface: COpaquePointer,
    val wlShmPoolInterface: COpaquePointer,
    val wlBufferInterface: COpaquePointer,
    val wlSurfaceInterface: COpaquePointer,
    val wlSeatInterface: COpaquePointer,
    val wlPointerInterface: COpaquePointer,
    val wlKeyboardInterface: COpaquePointer,
    val wlOutputInterface: COpaquePointer,
    val wlDataDeviceManagerInterface: COpaquePointer,
    val wlDataDeviceInterface: COpaquePointer,
    val wlDataSourceInterface: COpaquePointer,
    val wlDataOfferInterface: COpaquePointer,
) {
    fun marshalNoReturn(proxy: COpaquePointer, opcode: UInt, args: COpaquePointer?, destroy: Boolean = false) {
        val fn = proxyMarshalArrayFlags
        if (fn != null) {
            val flags = if (destroy) WL_MARSHAL_FLAG_DESTROY else 0u
            fn(proxy, opcode, null, proxyGetVersion(proxy), flags, args)
        } else {
            proxyMarshalArray(proxy, opcode, args)
            if (destroy) proxyDestroy(proxy)
        }
    }

    fun marshalNewObject(
        proxy: COpaquePointer,
        opcode: UInt,
        iface: COpaquePointer,
        version: UInt,
        args: COpaquePointer?,
    ): COpaquePointer? {
        val fn = proxyMarshalArrayFlags
        if (fn != null) {
            return fn(proxy, opcode, iface, version, 0u, args)
        }
        val legacy = proxyMarshalArrayConstructorVersioned
        if (legacy != null) {
            return legacy(proxy, opcode, args, iface, version)
        }
        return null
    }

    companion object {
        fun loadOrNull(): WaylandLib? {
            val lib = dlopen("libwayland-client.so.0", RTLD_LAZY or RTLD_LOCAL)
                ?: dlopen("libwayland-client.so", RTLD_LAZY or RTLD_LOCAL)
                ?: return null
            fun sym(name: String): COpaquePointer? = dlsym(lib, name)
            return WaylandLib(
                displayConnect = sym("wl_display_connect")?.reinterpret() ?: return null,
                displayDisconnect = sym("wl_display_disconnect")?.reinterpret() ?: return null,
                displayGetFd = sym("wl_display_get_fd")?.reinterpret() ?: return null,
                displayDispatchPending = sym("wl_display_dispatch_pending")?.reinterpret() ?: return null,
                displayPrepareRead = sym("wl_display_prepare_read")?.reinterpret() ?: return null,
                displayReadEvents = sym("wl_display_read_events")?.reinterpret() ?: return null,
                displayCancelRead = sym("wl_display_cancel_read")?.reinterpret() ?: return null,
                displayFlush = sym("wl_display_flush")?.reinterpret() ?: return null,
                displayRoundtrip = sym("wl_display_roundtrip")?.reinterpret() ?: return null,
                proxyAddListener = sym("wl_proxy_add_listener")?.reinterpret() ?: return null,
                proxyDestroy = sym("wl_proxy_destroy")?.reinterpret() ?: return null,
                proxyGetVersion = sym("wl_proxy_get_version")?.reinterpret() ?: return null,
                proxyMarshalArrayFlags = sym("wl_proxy_marshal_array_flags")?.reinterpret(),
                proxyMarshalArrayConstructorVersioned = sym("wl_proxy_marshal_array_constructor_versioned")?.reinterpret(),
                proxyMarshalArray = sym("wl_proxy_marshal_array")?.reinterpret() ?: return null,
                wlRegistryInterface = sym("wl_registry_interface") ?: return null,
                wlCallbackInterface = sym("wl_callback_interface") ?: return null,
                wlCompositorInterface = sym("wl_compositor_interface") ?: return null,
                wlShmInterface = sym("wl_shm_interface") ?: return null,
                wlShmPoolInterface = sym("wl_shm_pool_interface") ?: return null,
                wlBufferInterface = sym("wl_buffer_interface") ?: return null,
                wlSurfaceInterface = sym("wl_surface_interface") ?: return null,
                wlSeatInterface = sym("wl_seat_interface") ?: return null,
                wlPointerInterface = sym("wl_pointer_interface") ?: return null,
                wlKeyboardInterface = sym("wl_keyboard_interface") ?: return null,
                wlOutputInterface = sym("wl_output_interface") ?: return null,
                wlDataDeviceManagerInterface = sym("wl_data_device_manager_interface") ?: return null,
                wlDataDeviceInterface = sym("wl_data_device_interface") ?: return null,
                wlDataSourceInterface = sym("wl_data_source_interface") ?: return null,
                wlDataOfferInterface = sym("wl_data_offer_interface") ?: return null,
            )
        }
    }
}

internal class WaylandCursorLib private constructor(
    val themeLoad: CPointer<CFunction<(CPointer<ByteVar>?, Int, COpaquePointer?) -> COpaquePointer?>>,
    val themeDestroy: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val themeGetCursor: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> COpaquePointer?>>,
    val imageGetBuffer: CPointer<CFunction<(COpaquePointer?) -> COpaquePointer?>>,
) {
    companion object {
        fun loadOrNull(): WaylandCursorLib? {
            val lib = dlopen("libwayland-cursor.so.0", RTLD_LAZY or RTLD_LOCAL)
                ?: dlopen("libwayland-cursor.so", RTLD_LAZY or RTLD_LOCAL)
                ?: return null
            return WaylandCursorLib(
                themeLoad = dlsym(lib, "wl_cursor_theme_load")?.reinterpret() ?: return null,
                themeDestroy = dlsym(lib, "wl_cursor_theme_destroy")?.reinterpret() ?: return null,
                themeGetCursor = dlsym(lib, "wl_cursor_theme_get_cursor")?.reinterpret() ?: return null,
                imageGetBuffer = dlsym(lib, "wl_cursor_image_get_buffer")?.reinterpret() ?: return null,
            )
        }
    }
}

internal class WaylandEglLib private constructor(
    val eglWindowCreate: CPointer<CFunction<(COpaquePointer?, Int, Int) -> COpaquePointer?>>,
    val eglWindowDestroy: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val eglWindowResize: CPointer<CFunction<(COpaquePointer?, Int, Int, Int, Int) -> Unit>>,
    val eglGetDisplay: CPointer<CFunction<(COpaquePointer?) -> COpaquePointer?>>,
    val eglGetPlatformDisplay: CPointer<CFunction<(UInt, COpaquePointer?, CPointer<LongVar>?) -> COpaquePointer?>>?,
    val eglInitialize: CPointer<CFunction<(COpaquePointer?, CPointer<IntVar>?, CPointer<IntVar>?) -> Int>>,
    val eglTerminate: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val eglBindAPI: CPointer<CFunction<(UInt) -> Int>>,
    val eglChooseConfig: CPointer<CFunction<(COpaquePointer?, CPointer<IntVar>?, CPointer<CPointerVar<ByteVar>>?, Int, CPointer<IntVar>?) -> Int>>,
    val eglCreateContext: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<IntVar>?) -> COpaquePointer?>>,
    val eglDestroyContext: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>,
    val eglCreateWindowSurface: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, CPointer<IntVar>?) -> COpaquePointer?>>,
    val eglDestroySurface: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>,
    val eglMakeCurrent: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, COpaquePointer?, COpaquePointer?) -> Int>>,
    val eglSwapBuffers: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>,
    val eglSwapInterval: CPointer<CFunction<(COpaquePointer?, Int) -> Int>>?,
    val eglGetProcAddress: CPointer<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>?,
) {
    companion object {
        fun loadOrNull(): WaylandEglLib? {
            val wlEgl = dlopen("libwayland-egl.so.1", RTLD_LAZY or RTLD_LOCAL) ?: return null
            val egl = dlopen("libEGL.so.1", RTLD_LAZY or RTLD_LOCAL) ?: return null
            return WaylandEglLib(
                eglWindowCreate = dlsym(wlEgl, "wl_egl_window_create")?.reinterpret() ?: return null,
                eglWindowDestroy = dlsym(wlEgl, "wl_egl_window_destroy")?.reinterpret() ?: return null,
                eglWindowResize = dlsym(wlEgl, "wl_egl_window_resize")?.reinterpret() ?: return null,
                eglGetDisplay = dlsym(egl, "eglGetDisplay")?.reinterpret() ?: return null,
                eglGetPlatformDisplay = dlsym(egl, "eglGetPlatformDisplay")?.reinterpret(),
                eglInitialize = dlsym(egl, "eglInitialize")?.reinterpret() ?: return null,
                eglTerminate = dlsym(egl, "eglTerminate")?.reinterpret() ?: return null,
                eglBindAPI = dlsym(egl, "eglBindAPI")?.reinterpret() ?: return null,
                eglChooseConfig = dlsym(egl, "eglChooseConfig")?.reinterpret() ?: return null,
                eglCreateContext = dlsym(egl, "eglCreateContext")?.reinterpret() ?: return null,
                eglDestroyContext = dlsym(egl, "eglDestroyContext")?.reinterpret() ?: return null,
                eglCreateWindowSurface = dlsym(egl, "eglCreateWindowSurface")?.reinterpret() ?: return null,
                eglDestroySurface = dlsym(egl, "eglDestroySurface")?.reinterpret() ?: return null,
                eglMakeCurrent = dlsym(egl, "eglMakeCurrent")?.reinterpret() ?: return null,
                eglSwapBuffers = dlsym(egl, "eglSwapBuffers")?.reinterpret() ?: return null,
                eglSwapInterval = dlsym(egl, "eglSwapInterval")?.reinterpret(),
                eglGetProcAddress = dlsym(egl, "eglGetProcAddress")?.reinterpret(),
            )
        }
    }
}

private fun eglGetProcTrampoline(
    ctx: COpaquePointer?,
    name: CPointer<ByteVar>?,
): COpaquePointer? {
    if (ctx == null || name == null) return null
    val getProc = ctx.reinterpret<CFunction<(CPointer<ByteVar>?) -> COpaquePointer?>>()
    return getProc(name)
}

/**
 * Self-contained Wayland wire-protocol definitions for xdg-shell, xdg-decoration-unstable-v1,
 * cursor-shape-v1, fractional-scale-v1, viewporter, and text-input-unstable-v3.
 * Avoids any build-time `wayland-scanner` or system header dependency while remaining ABI-exact
 * on 64-bit Linux (LP64: `wl_interface` = 40 bytes, `wl_message` = 24 bytes).
 */
private object XdgProtocolInterfaces {
    private var initialized = false
    lateinit var xdgWmBaseInterface: COpaquePointer
    lateinit var xdgSurfaceInterface: COpaquePointer
    lateinit var xdgToplevelInterface: COpaquePointer
    lateinit var zxdgDecorationManagerInterface: COpaquePointer
    lateinit var zxdgToplevelDecorationInterface: COpaquePointer
    lateinit var wpCursorShapeManagerInterface: COpaquePointer
    lateinit var wpCursorShapeDeviceInterface: COpaquePointer
    lateinit var wpFractionalScaleManagerInterface: COpaquePointer
    lateinit var wpFractionalScaleInterface: COpaquePointer
    lateinit var wpViewporterInterface: COpaquePointer
    lateinit var wpViewportInterface: COpaquePointer
    lateinit var zwpTextInputManagerInterface: COpaquePointer
    lateinit var zwpTextInputInterface: COpaquePointer

    fun ensureInitialized(wl: WaylandLib) {
        if (initialized) return
        initialized = true

        // Allocate wl_interface structs (40 bytes each on LP64):
        // 0: name (const char*), 8: version (int), 12: method_count (int),
        // 16: methods (const wl_message*), 24: event_count (int), 32: events (const wl_message*)
        val wmBase = allocZero(40)
        val xdgSurf = allocZero(40)
        val xdgTop = allocZero(40)
        val decMgr = allocZero(40)
        val topDec = allocZero(40)
        val cursorShapeMgr = allocZero(40)
        val cursorShapeDev = allocZero(40)
        val fracScaleMgr = allocZero(40)
        val fracScale = allocZero(40)
        val viewporter = allocZero(40)
        val viewport = allocZero(40)
        val textInputMgr = allocZero(40)
        val textInput = allocZero(40)

        xdgWmBaseInterface = wmBase
        xdgSurfaceInterface = xdgSurf
        xdgToplevelInterface = xdgTop
        zxdgDecorationManagerInterface = decMgr
        zxdgToplevelDecorationInterface = topDec
        wpCursorShapeManagerInterface = cursorShapeMgr
        wpCursorShapeDeviceInterface = cursorShapeDev
        wpFractionalScaleManagerInterface = fracScaleMgr
        wpFractionalScaleInterface = fracScale
        wpViewporterInterface = viewporter
        wpViewportInterface = viewport
        zwpTextInputManagerInterface = textInputMgr
        zwpTextInputInterface = textInput

        val nullTypes = allocPtrArray(null, null, null, null, null)
        val getXdgSurfTypes = allocPtrArray(xdgSurf, wl.wlSurfaceInterface)
        val getTopTypes = allocPtrArray(xdgTop)
        val setParentTypes = allocPtrArray(xdgTop)
        val moveTypes = allocPtrArray(wl.wlSeatInterface, null)
        val setFullscreenTypes = allocPtrArray(wl.wlOutputInterface)
        val getDecTypes = allocPtrArray(topDec, xdgTop)
        val getCursorPointerTypes = allocPtrArray(cursorShapeDev, wl.wlPointerInterface)
        val getCursorTabletTypes = allocPtrArray(cursorShapeDev, null)
        val getFracScaleTypes = allocPtrArray(fracScale, wl.wlSurfaceInterface)
        val getViewportTypes = allocPtrArray(viewport, wl.wlSurfaceInterface)
        val getTextInputTypes = allocPtrArray(textInput, wl.wlSeatInterface)
        val wlSurfaceType = allocPtrArray(wl.wlSurfaceInterface)

        // xdg_wm_base (v2)
        val wmBaseReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("create_positioner", "n", nullTypes),
            Triple("get_xdg_surface", "no", getXdgSurfTypes),
            Triple("pong", "u", nullTypes),
        )
        val wmBaseEvs = allocMessages(
            Triple("ping", "u", nullTypes),
        )
        fillInterface(wmBase, "xdg_wm_base", 2, 4, wmBaseReqs, 1, wmBaseEvs)

        // xdg_surface (v2)
        val xdgSurfReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("get_toplevel", "n", getTopTypes),
            Triple("get_popup", "n?oo", nullTypes),
            Triple("set_window_geometry", "iiii", nullTypes),
            Triple("ack_configure", "u", nullTypes),
        )
        val xdgSurfEvs = allocMessages(
            Triple("configure", "u", nullTypes),
        )
        fillInterface(xdgSurf, "xdg_surface", 2, 5, xdgSurfReqs, 1, xdgSurfEvs)

        // xdg_toplevel (v2)
        val xdgTopReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("set_parent", "?o", setParentTypes),
            Triple("set_title", "s", nullTypes),
            Triple("set_app_id", "s", nullTypes),
            Triple("show_window_menu", "ouii", nullTypes),
            Triple("move", "ou", moveTypes),
            Triple("resize", "ouu", nullTypes),
            Triple("set_max_size", "ii", nullTypes),
            Triple("set_min_size", "ii", nullTypes),
            Triple("set_maximized", "", nullTypes),
            Triple("unset_maximized", "", nullTypes),
            Triple("set_fullscreen", "?o", setFullscreenTypes),
            Triple("unset_fullscreen", "", nullTypes),
            Triple("set_minimized", "", nullTypes),
        )
        val xdgTopEvs = allocMessages(
            Triple("configure", "iia", nullTypes),
            Triple("close", "", nullTypes),
        )
        fillInterface(xdgTop, "xdg_toplevel", 2, 14, xdgTopReqs, 2, xdgTopEvs)

        // zxdg_decoration_manager_v1 (v1)
        val decMgrReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("get_toplevel_decoration", "no", getDecTypes),
        )
        fillInterface(decMgr, "zxdg_decoration_manager_v1", 1, 2, decMgrReqs, 0, null)

        // zxdg_toplevel_decoration_v1 (v1)
        val topDecReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("unset_mode", "", nullTypes),
            Triple("set_mode", "u", nullTypes),
        )
        val topDecEvs = allocMessages(
            Triple("configure", "u", nullTypes),
        )
        fillInterface(topDec, "zxdg_toplevel_decoration_v1", 1, 3, topDecReqs, 1, topDecEvs)

        // wp_cursor_shape_manager_v1 (v1)
        val cursorShapeMgrReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("get_pointer", "no", getCursorPointerTypes),
            Triple("get_tablet_tool_v2", "no", getCursorTabletTypes),
        )
        fillInterface(cursorShapeMgr, "wp_cursor_shape_manager_v1", 1, 3, cursorShapeMgrReqs, 0, null)

        // wp_cursor_shape_device_v1 (v1)
        val cursorShapeDevReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("set_shape", "uu", nullTypes),
        )
        fillInterface(cursorShapeDev, "wp_cursor_shape_device_v1", 1, 2, cursorShapeDevReqs, 0, null)

        // wp_fractional_scale_manager_v1 (v1)
        val fracScaleMgrReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("get_fractional_scale", "no", getFracScaleTypes),
        )
        fillInterface(fracScaleMgr, "wp_fractional_scale_manager_v1", 1, 2, fracScaleMgrReqs, 0, null)

        // wp_fractional_scale_v1 (v1)
        val fracScaleReqs = allocMessages(
            Triple("destroy", "", nullTypes),
        )
        val fracScaleEvs = allocMessages(
            Triple("preferred_scale", "u", nullTypes),
        )
        fillInterface(fracScale, "wp_fractional_scale_v1", 1, 1, fracScaleReqs, 1, fracScaleEvs)

        // wp_viewporter (v1)
        val viewporterReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("get_viewport", "no", getViewportTypes),
        )
        fillInterface(viewporter, "wp_viewporter", 1, 2, viewporterReqs, 0, null)

        // wp_viewport (v1)
        val viewportReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("set_source", "ffff", nullTypes),
            Triple("set_destination", "ii", nullTypes),
        )
        fillInterface(viewport, "wp_viewport", 1, 3, viewportReqs, 0, null)

        // zwp_text_input_manager_v3 (v1)
        val textInputMgrReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("get_text_input", "no", getTextInputTypes),
        )
        fillInterface(textInputMgr, "zwp_text_input_manager_v3", 1, 2, textInputMgrReqs, 0, null)

        // zwp_text_input_v3 (v1)
        val textInputReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("enable", "", nullTypes),
            Triple("disable", "", nullTypes),
            Triple("set_surrounding_text", "sii", nullTypes),
            Triple("set_text_change_cause", "u", nullTypes),
            Triple("set_content_type", "uu", nullTypes),
            Triple("set_cursor_rectangle", "iiii", nullTypes),
            Triple("commit", "", nullTypes),
        )
        val textInputEvs = allocMessages(
            Triple("enter", "o", wlSurfaceType),
            Triple("leave", "o", wlSurfaceType),
            Triple("preedit_string", "?sii", nullTypes),
            Triple("commit_string", "?s", nullTypes),
            Triple("delete_surrounding_text", "uu", nullTypes),
            Triple("done", "u", nullTypes),
        )
        fillInterface(textInput, "zwp_text_input_v3", 1, 8, textInputReqs, 6, textInputEvs)
    }

    private fun allocZero(size: Int): CPointer<ByteVar> {
        val p = nativeHeap.allocArray<ByteVar>(size)
        memset(p, 0, size.toULong())
        return p
    }

    private fun allocCString(s: String): CPointer<ByteVar> {
        val bytes = s.encodeToByteArray()
        val p = nativeHeap.allocArray<ByteVar>(bytes.size + 1)
        for (i in bytes.indices) p[i] = bytes[i]
        p[bytes.size] = 0
        return p
    }

    private fun allocPtrArray(vararg ptrs: COpaquePointer?): CPointer<CPointerVar<ByteVar>> {
        val arr = nativeHeap.allocArray<CPointerVar<ByteVar>>(ptrs.size)
        for (i in ptrs.indices) {
            arr[i] = ptrs[i]?.reinterpret()
        }
        return arr
    }

    private fun allocMessages(vararg msgs: Triple<String, String, CPointer<CPointerVar<ByteVar>>>): CPointer<ByteVar> {
        val base = allocZero(msgs.size * 24)
        for (i in msgs.indices) {
            val (name, sig, types) = msgs[i]
            val off = i * 24
            (base + off)!!.reinterpret<CPointerVar<ByteVar>>().pointed.value = allocCString(name)
            (base + off + 8)!!.reinterpret<CPointerVar<ByteVar>>().pointed.value = allocCString(sig)
            (base + off + 16)!!.reinterpret<CPointerVar<ByteVar>>().pointed.value = types.reinterpret<ByteVar>()
        }
        return base
    }

    private fun fillInterface(
        iface: CPointer<ByteVar>,
        name: String,
        version: Int,
        methodCount: Int,
        methods: CPointer<ByteVar>?,
        eventCount: Int,
        events: CPointer<ByteVar>?,
    ) {
        iface.reinterpret<CPointerVar<ByteVar>>().pointed.value = allocCString(name)
        (iface + 8)!!.reinterpret<IntVar>().pointed.value = version
        (iface + 12)!!.reinterpret<IntVar>().pointed.value = methodCount
        (iface + 16)!!.reinterpret<CPointerVar<ByteVar>>().pointed.value = methods
        (iface + 24)!!.reinterpret<IntVar>().pointed.value = eventCount
        (iface + 32)!!.reinterpret<CPointerVar<ByteVar>>().pointed.value = events
    }
}

private class WaylandDataOfferState(
    val proxy: COpaquePointer,
    val mimeTypes: MutableList<String> = mutableListOf(),
    var sourceActions: UInt = 0u,
    var selectedAction: UInt = 0u,
)

// Static C callbacks for Wayland listeners
private fun wlRegistryGlobalCb(
    data: COpaquePointer?,
    registry: COpaquePointer?,
    name: UInt,
    ifacePtr: CPointer<ByteVar>?,
    version: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    val iface = ifacePtr?.toKString() ?: return
    conn.onRegistryGlobal(registry ?: return, name, iface, version)
}

private fun wlRegistryGlobalRemoveCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") registry: COpaquePointer?,
    name: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onRegistryGlobalRemove(name)
}

private fun xdgWmBasePingCb(
    data: COpaquePointer?,
    wmBase: COpaquePointer?,
    serial: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.sendPong(wmBase ?: return, serial)
}

private fun wlSeatCapabilitiesCb(
    data: COpaquePointer?,
    seat: COpaquePointer?,
    caps: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onSeatCapabilities(seat ?: return, caps)
}

private fun wlSeatNameCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") seat: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") name: CPointer<ByteVar>?,
) = Unit

private fun wlOutputGeometryCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") output: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") x: Int,
    @Suppress("UNUSED_PARAMETER") y: Int,
    @Suppress("UNUSED_PARAMETER") physW: Int,
    @Suppress("UNUSED_PARAMETER") physH: Int,
    @Suppress("UNUSED_PARAMETER") subpixel: Int,
    @Suppress("UNUSED_PARAMETER") make: CPointer<ByteVar>?,
    @Suppress("UNUSED_PARAMETER") model: CPointer<ByteVar>?,
    @Suppress("UNUSED_PARAMETER") transform: Int,
) = Unit

private fun wlOutputModeCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") output: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") flags: UInt,
    @Suppress("UNUSED_PARAMETER") width: Int,
    @Suppress("UNUSED_PARAMETER") height: Int,
    @Suppress("UNUSED_PARAMETER") refresh: Int,
) = Unit

private fun wlOutputDoneCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") output: COpaquePointer?,
) = Unit

private fun wlOutputScaleCb(
    data: COpaquePointer?,
    output: COpaquePointer?,
    factor: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onOutputScale(output ?: return, factor)
}

private fun wlOutputNameCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") output: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") name: CPointer<ByteVar>?,
) = Unit

private fun wlOutputDescriptionCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") output: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") description: CPointer<ByteVar>?,
) = Unit

private fun wlPointerEnterCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    serial: UInt,
    surface: COpaquePointer?,
    sx: Int,
    sy: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onPointerEnter(serial, surface, sx / 256f, sy / 256f)
}

private fun wlPointerLeaveCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    serial: UInt,
    surface: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onPointerLeave(serial, surface)
}

private fun wlPointerMotionCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    time: UInt,
    sx: Int,
    sy: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onPointerMotion(time, sx / 256f, sy / 256f)
}

private fun wlPointerButtonCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    serial: UInt,
    time: UInt,
    button: UInt,
    state: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onPointerButton(serial, time, button, state)
}

private fun wlPointerAxisCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    time: UInt,
    axis: UInt,
    value: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onPointerAxis(time, axis, value / 256f)
}

private fun wlPointerFrameCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onPointerFrame()
}

private fun wlPointerAxisSourceCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") source: UInt,
) = Unit

private fun wlPointerAxisStopCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") time: UInt,
    @Suppress("UNUSED_PARAMETER") axis: UInt,
) = Unit

private fun wlPointerAxisDiscreteCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    axis: UInt,
    discrete: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onPointerAxisDiscrete(axis, discrete)
}

private fun wlPointerAxisValue120Cb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    axis: UInt,
    value120: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onPointerAxisValue120(axis, value120)
}

private fun wlPointerAxisRelativeDirectionCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") axis: UInt,
    @Suppress("UNUSED_PARAMETER") direction: UInt,
) = Unit

private fun wlKeyboardKeymapCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") keyboard: COpaquePointer?,
    format: UInt,
    fd: Int,
    size: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onKeyboardKeymap(format, fd, size)
}

private fun wlKeyboardEnterCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") keyboard: COpaquePointer?,
    serial: UInt,
    surface: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") keys: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onKeyboardEnter(serial, surface)
}

private fun wlKeyboardLeaveCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") keyboard: COpaquePointer?,
    serial: UInt,
    surface: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onKeyboardLeave(serial, surface)
}

private fun wlKeyboardKeyCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") keyboard: COpaquePointer?,
    serial: UInt,
    time: UInt,
    key: UInt,
    state: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onKeyboardKey(serial, time, key, state)
}

private fun wlKeyboardModifiersCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") keyboard: COpaquePointer?,
    serial: UInt,
    modsDepressed: UInt,
    modsLatched: UInt,
    modsLocked: UInt,
    group: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onKeyboardModifiers(serial, modsDepressed, modsLatched, modsLocked, group)
}

private fun wlKeyboardRepeatInfoCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") keyboard: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") rate: Int,
    @Suppress("UNUSED_PARAMETER") delay: Int,
) = Unit

// wl_data_device callbacks
private fun wlDataDeviceDataOfferCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") dataDevice: COpaquePointer?,
    offer: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataDeviceOffer(offer ?: return)
}

private fun wlDataDeviceEnterCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") dataDevice: COpaquePointer?,
    serial: UInt,
    surface: COpaquePointer?,
    sx: Int,
    sy: Int,
    offer: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataDeviceEnter(serial, surface, sx / 256f, sy / 256f, offer)
}

private fun wlDataDeviceLeaveCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") dataDevice: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataDeviceLeave()
}

private fun wlDataDeviceMotionCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") dataDevice: COpaquePointer?,
    time: UInt,
    sx: Int,
    sy: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataDeviceMotion(time, sx / 256f, sy / 256f)
}

private fun wlDataDeviceDropCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") dataDevice: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataDeviceDrop()
}

private fun wlDataDeviceSelectionCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") dataDevice: COpaquePointer?,
    offer: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataDeviceSelection(offer)
}

// wl_data_offer callbacks
private fun wlDataOfferOfferCb(
    data: COpaquePointer?,
    offer: COpaquePointer?,
    mimePtr: CPointer<ByteVar>?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    val mime = mimePtr?.toKString() ?: return
    conn.onDataOfferMimeType(offer ?: return, mime)
}

private fun wlDataOfferSourceActionsCb(
    data: COpaquePointer?,
    offer: COpaquePointer?,
    sourceActions: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataOfferSourceActions(offer ?: return, sourceActions)
}

private fun wlDataOfferActionCb(
    data: COpaquePointer?,
    offer: COpaquePointer?,
    dndAction: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataOfferAction(offer ?: return, dndAction)
}

// wl_data_source callbacks
private fun wlDataSourceTargetCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") source: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") mimePtr: CPointer<ByteVar>?,
) = Unit

private fun wlDataSourceSendCb(
    data: COpaquePointer?,
    source: COpaquePointer?,
    mimePtr: CPointer<ByteVar>?,
    fd: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get()
    val mime = mimePtr?.toKString()
    if (conn != null && source != null && mime != null) {
        conn.onDataSourceSend(source, mime, fd)
    } else if (fd >= 0) {
        close(fd)
    }
}

private fun wlDataSourceCancelledCb(
    data: COpaquePointer?,
    source: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onDataSourceCancelled(source ?: return)
}

private fun wlDataSourceDndDropPerformedCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") source: COpaquePointer?,
) = Unit

private fun wlDataSourceDndFinishedCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") source: COpaquePointer?,
) = Unit

private fun wlDataSourceActionCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") source: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") action: UInt,
) = Unit

// zwp_text_input_v3 callbacks
private fun zwpTextInputEnterCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") textInput: COpaquePointer?,
    surface: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onTextInputEnter(surface)
}

private fun zwpTextInputLeaveCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") textInput: COpaquePointer?,
    surface: COpaquePointer?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onTextInputLeave(surface)
}

private fun zwpTextInputPreeditStringCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") textInput: COpaquePointer?,
    textPtr: CPointer<ByteVar>?,
    cursorBegin: Int,
    cursorEnd: Int,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onTextInputPreeditString(textPtr?.toKString(), cursorBegin, cursorEnd)
}

private fun zwpTextInputCommitStringCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") textInput: COpaquePointer?,
    textPtr: CPointer<ByteVar>?,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onTextInputCommitString(textPtr?.toKString())
}

private fun zwpTextInputDeleteSurroundingCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") textInput: COpaquePointer?,
    beforeLength: UInt,
    afterLength: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onTextInputDeleteSurrounding(beforeLength, afterLength)
}

private fun zwpTextInputDoneCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") textInput: COpaquePointer?,
    serial: UInt,
) {
    val conn = data?.asStableRef<LinuxWaylandConnection>()?.get() ?: return
    conn.onTextInputDone(serial)
}

// Per-window Wayland callbacks
private fun wlSurfaceEnterCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") surface: COpaquePointer?,
    output: COpaquePointer?,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onSurfaceOutputEnter(output ?: return)
}

private fun wlSurfaceLeaveCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") surface: COpaquePointer?,
    output: COpaquePointer?,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onSurfaceOutputLeave(output ?: return)
}

private fun wlSurfacePreferredBufferScaleCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") surface: COpaquePointer?,
    factor: Int,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onSurfacePreferredBufferScale(factor)
}

private fun wlSurfacePreferredBufferTransformCb(
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") surface: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") transform: UInt,
) = Unit

private fun wpFractionalScalePreferredCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") fractionalScale: COpaquePointer?,
    scale120: UInt,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onFractionalScalePreferred(scale120)
}

private fun xdgSurfaceConfigureCb(
    data: COpaquePointer?,
    xdgSurface: COpaquePointer?,
    serial: UInt,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onXdgSurfaceConfigure(xdgSurface ?: return, serial)
}

private fun xdgToplevelConfigureCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") toplevel: COpaquePointer?,
    width: Int,
    height: Int,
    states: COpaquePointer?,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onXdgToplevelConfigure(width, height, states)
}

private fun xdgToplevelCloseCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") toplevel: COpaquePointer?,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onXdgToplevelClose()
}

private fun wlFrameCallbackDoneCb(
    data: COpaquePointer?,
    callback: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") callbackData: UInt,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onFrameCallbackDone(callback)
}

private fun wlDecorationConfigureCb(
    data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") decoration: COpaquePointer?,
    mode: UInt,
) {
    val win = data?.asStableRef<LinuxWaylandWindow>()?.get() ?: return
    win.onDecorationConfigure(mode)
}

internal class LinuxWaylandConnection private constructor(
    internal val wl: WaylandLib,
    internal val egl: WaylandEglLib?,
    internal val cursorLib: WaylandCursorLib?,
    internal val display: COpaquePointer,
    private val dispatcher: LinuxMainDispatcher,
) : LinuxDisplayEventSource {

    override val displayFd: Int = wl.displayGetFd(display)

    private val selfRef: StableRef<LinuxWaylandConnection> = StableRef.create(this)
    private val windowsBySurface = mutableMapOf<Long, LinuxWaylandWindow>()
    private val xkbApi = XkbCommonApi.loadOrNull()
    private var xkbContext: COpaquePointer? = null
    private var xkbKeymap: COpaquePointer? = null
    private var xkbState: COpaquePointer? = null
    private var xkbCompose: XkbComposeStateHolder? = null

    internal var compositor: COpaquePointer? = null
    internal var compositorVersion: UInt = 1u
    internal var shm: COpaquePointer? = null
    internal var seat: COpaquePointer? = null
    internal var xdgWmBase: COpaquePointer? = null
    internal var decorationManager: COpaquePointer? = null
    internal var dataDeviceManager: COpaquePointer? = null
    internal var cursorShapeManager: COpaquePointer? = null
    internal var fractionalScaleManager: COpaquePointer? = null
    internal var viewporter: COpaquePointer? = null
    internal var textInputManager: COpaquePointer? = null

    private var wlPointer: COpaquePointer? = null
    private var wlPointerVersion: UInt = 1u
    private var wlKeyboard: COpaquePointer? = null
    private var dataDevice: COpaquePointer? = null
    private var cursorShapeDevice: COpaquePointer? = null
    private var textInput: COpaquePointer? = null

    // Output scale tracking (for integer fallback when wp_fractional_scale_manager_v1 unavailable)
    private val outputsByGlobalName = mutableMapOf<UInt, COpaquePointer>()
    private val outputScalesByPtr = mutableMapOf<Long, Int>()

    // Cursor theme fallback state
    private var cursorTheme: COpaquePointer? = null
    private var cursorThemeScale: Int = 0
    private var cursorSurface: COpaquePointer? = null

    // Pointer / keyboard focus & input state
    private var hoveredWindow: LinuxWaylandWindow? = null
    private var focusedWindow: LinuxWaylandWindow? = null
    private var lastPointerPos: Offset = Offset.Zero
    private var lastPointerButtons: PointerButtons = PointerButtons()
    private var lastModifiers: PointerKeyboardModifiers = PointerKeyboardModifiers()
    internal var lastInputSerial: UInt = 0u
    internal var lastPointerEnterSerial: UInt = 0u

    // Smooth scroll accumulators (flushed on wl_pointer.frame)
    private var pendingAxisX: Float = 0f
    private var pendingAxisY: Float = 0f
    private var pendingValue120X: Int = 0
    private var pendingValue120Y: Int = 0
    private var pendingDiscreteX: Int = 0
    private var pendingDiscreteY: Int = 0
    private var hasPendingAxis: Boolean = false

    // Data offers / Clipboard / Drag-and-Drop state
    private val offersByPtr = mutableMapOf<Long, WaylandDataOfferState>()
    private var selectionOffer: WaylandDataOfferState? = null
    private var ownedDataSource: COpaquePointer? = null
    private var ownsClipboard: Boolean = false
    private var localClipboardText: String? = null
    private var localClipboardImagePng: ByteArray? = null
    private var localClipboardFiles: List<String>? = null

    private var dndOffer: WaylandDataOfferState? = null
    private var dndWindow: LinuxWaylandWindow? = null
    private var dndPositionLogical: Offset = Offset.Zero

    // zwp_text_input_v3 state (double-buffered until `done`)
    private var textInputFocusedWindow: LinuxWaylandWindow? = null
    private var textInputEnabled: Boolean = false
    private var pendingPreeditText: String? = null
    private var pendingPreeditCursorBegin: Int = 0
    private var pendingPreeditCursorEnd: Int = 0
    private var hasPendingPreedit: Boolean = false
    private var pendingCommitText: String? = null
    private var hasPendingCommit: Boolean = false
    private var pendingDeleteBefore: UInt = 0u
    private var pendingDeleteAfter: UInt = 0u
    private var activePreeditText: String? = null

    private val registryListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(2)
    private val wmBaseListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)
    private val seatListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(2)
    private val outputListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(6)
    private val pointerListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(11)
    private val keyboardListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(6)
    private val dataDeviceListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(6)
    private val dataOfferListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(3)
    private val dataSourceListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(6)
    private val textInputListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(6)

    internal val clipboardBackend: LinuxClipboardBackend = object : LinuxClipboardBackend {
        override fun getPlainText(): String? = readClipboardPlainText()
        override fun setPlainText(text: String?) = writeClipboardRich(text = text, imagePng = null, files = null)
        override fun hasPlainText(): Boolean = hasClipboardPlainText()
        override fun getImagePngBytes(): ByteArray? = readClipboardImagePng()
        override fun setImagePngBytes(bytes: ByteArray?) = writeClipboardRich(text = null, imagePng = bytes, files = null)
        override fun hasImage(): Boolean = hasClipboardImage()
        override fun getFiles(): List<String> = readClipboardFiles()
        override fun setFiles(paths: List<String>?) = writeClipboardRich(text = null, imagePng = null, files = paths)
        override fun hasFiles(): Boolean = hasClipboardFiles()
        override fun clear() = writeClipboardRich(text = null, imagePng = null, files = null)
        override fun setRichContent(text: String?, imagePngBytes: ByteArray?, files: List<String>?) =
            writeClipboardRich(text = text, imagePng = imagePngBytes, files = files)
    }

    val detectedDensity: Float
        get() {
            val maxOutput = outputScalesByPtr.values.maxOrNull()?.takeIf { it > 0 }
            if (maxOutput != null && maxOutput > 1) return maxOutput.toFloat()
            NativeDesktopPlatform.getEnv("GDK_SCALE")?.toFloatOrNull()?.takeIf { it > 0.25f }?.let { return it }
            NativeDesktopPlatform.getEnv("QT_SCALE_FACTOR")?.toFloatOrNull()?.takeIf { it > 0.25f }?.let { return it }
            return (maxOutput ?: 1).toFloat()
        }

    init {
        // Ignore SIGPIPE so writing clipboard data to a peer pipe that closes early cannot terminate the process.
        signal(SIGPIPE, SIG_IGN)

        XdgProtocolInterfaces.ensureInitialized(wl)
        xkbContext = xkbApi?.xkbContextNew?.invoke(0)
        xkbCompose = xkbContext?.let { xkbApi?.createComposeState(it) }

        registryListener[0] = staticCFunction(::wlRegistryGlobalCb).reinterpret()
        registryListener[1] = staticCFunction(::wlRegistryGlobalRemoveCb).reinterpret()
        wmBaseListener[0] = staticCFunction(::xdgWmBasePingCb).reinterpret()
        seatListener[0] = staticCFunction(::wlSeatCapabilitiesCb).reinterpret()
        seatListener[1] = staticCFunction(::wlSeatNameCb).reinterpret()

        outputListener[0] = staticCFunction(::wlOutputGeometryCb).reinterpret()
        outputListener[1] = staticCFunction(::wlOutputModeCb).reinterpret()
        outputListener[2] = staticCFunction(::wlOutputDoneCb).reinterpret()
        outputListener[3] = staticCFunction(::wlOutputScaleCb).reinterpret()
        outputListener[4] = staticCFunction(::wlOutputNameCb).reinterpret()
        outputListener[5] = staticCFunction(::wlOutputDescriptionCb).reinterpret()

        pointerListener[0] = staticCFunction(::wlPointerEnterCb).reinterpret()
        pointerListener[1] = staticCFunction(::wlPointerLeaveCb).reinterpret()
        pointerListener[2] = staticCFunction(::wlPointerMotionCb).reinterpret()
        pointerListener[3] = staticCFunction(::wlPointerButtonCb).reinterpret()
        pointerListener[4] = staticCFunction(::wlPointerAxisCb).reinterpret()
        pointerListener[5] = staticCFunction(::wlPointerFrameCb).reinterpret()
        pointerListener[6] = staticCFunction(::wlPointerAxisSourceCb).reinterpret()
        pointerListener[7] = staticCFunction(::wlPointerAxisStopCb).reinterpret()
        pointerListener[8] = staticCFunction(::wlPointerAxisDiscreteCb).reinterpret()
        pointerListener[9] = staticCFunction(::wlPointerAxisValue120Cb).reinterpret()
        pointerListener[10] = staticCFunction(::wlPointerAxisRelativeDirectionCb).reinterpret()

        keyboardListener[0] = staticCFunction(::wlKeyboardKeymapCb).reinterpret()
        keyboardListener[1] = staticCFunction(::wlKeyboardEnterCb).reinterpret()
        keyboardListener[2] = staticCFunction(::wlKeyboardLeaveCb).reinterpret()
        keyboardListener[3] = staticCFunction(::wlKeyboardKeyCb).reinterpret()
        keyboardListener[4] = staticCFunction(::wlKeyboardModifiersCb).reinterpret()
        keyboardListener[5] = staticCFunction(::wlKeyboardRepeatInfoCb).reinterpret()

        dataDeviceListener[0] = staticCFunction(::wlDataDeviceDataOfferCb).reinterpret()
        dataDeviceListener[1] = staticCFunction(::wlDataDeviceEnterCb).reinterpret()
        dataDeviceListener[2] = staticCFunction(::wlDataDeviceLeaveCb).reinterpret()
        dataDeviceListener[3] = staticCFunction(::wlDataDeviceMotionCb).reinterpret()
        dataDeviceListener[4] = staticCFunction(::wlDataDeviceDropCb).reinterpret()
        dataDeviceListener[5] = staticCFunction(::wlDataDeviceSelectionCb).reinterpret()

        dataOfferListener[0] = staticCFunction(::wlDataOfferOfferCb).reinterpret()
        dataOfferListener[1] = staticCFunction(::wlDataOfferSourceActionsCb).reinterpret()
        dataOfferListener[2] = staticCFunction(::wlDataOfferActionCb).reinterpret()

        dataSourceListener[0] = staticCFunction(::wlDataSourceTargetCb).reinterpret()
        dataSourceListener[1] = staticCFunction(::wlDataSourceSendCb).reinterpret()
        dataSourceListener[2] = staticCFunction(::wlDataSourceCancelledCb).reinterpret()
        dataSourceListener[3] = staticCFunction(::wlDataSourceDndDropPerformedCb).reinterpret()
        dataSourceListener[4] = staticCFunction(::wlDataSourceDndFinishedCb).reinterpret()
        dataSourceListener[5] = staticCFunction(::wlDataSourceActionCb).reinterpret()

        textInputListener[0] = staticCFunction(::zwpTextInputEnterCb).reinterpret()
        textInputListener[1] = staticCFunction(::zwpTextInputLeaveCb).reinterpret()
        textInputListener[2] = staticCFunction(::zwpTextInputPreeditStringCb).reinterpret()
        textInputListener[3] = staticCFunction(::zwpTextInputCommitStringCb).reinterpret()
        textInputListener[4] = staticCFunction(::zwpTextInputDeleteSurroundingCb).reinterpret()
        textInputListener[5] = staticCFunction(::zwpTextInputDoneCb).reinterpret()

        // wl_display::get_registry (opcode 1, args: [new_id])
        val registry = memScoped {
            val args = allocArray<ULongVar>(1)
            args[0] = 0uL
            wl.marshalNewObject(display, 1u, wl.wlRegistryInterface, 1u, args)
        }
        if (registry != null) {
            wl.proxyAddListener(registry, registryListener, selfRef.asCPointer())
            wl.displayRoundtrip(display)
            ensureDataDevice()
            ensureTextInput()
            ensureCursorShapeDevice()
            wl.displayRoundtrip(display)
        }

        dispatcher.registerDisplaySource(this)
        activateClipboard()
    }

    internal fun activateClipboard() {
        LinuxClipboardHook.registerBackend(clipboardBackend)
    }

    internal fun onRegistryGlobal(registry: COpaquePointer, name: UInt, iface: String, version: UInt) {
        when (iface) {
            "wl_compositor" -> {
                val bindVer = minOf(version, 6u)
                compositor = bindGlobal(registry, name, iface, wl.wlCompositorInterface, bindVer)
                compositorVersion = bindVer
            }
            "wl_shm" -> {
                shm = bindGlobal(registry, name, iface, wl.wlShmInterface, 1u)
            }
            "wl_seat" -> {
                val bound = bindGlobal(registry, name, iface, wl.wlSeatInterface, minOf(version, 9u))
                if (bound != null) {
                    seat = bound
                    wl.proxyAddListener(bound, seatListener, selfRef.asCPointer())
                    ensureDataDevice()
                    ensureTextInput()
                }
            }
            "wl_output" -> {
                val bindVer = minOf(version, 4u)
                val bound = bindGlobal(registry, name, iface, wl.wlOutputInterface, bindVer)
                if (bound != null) {
                    outputsByGlobalName[name] = bound
                    outputScalesByPtr[bound.rawValue.toLong()] = 1
                    wl.proxyAddListener(bound, outputListener, selfRef.asCPointer())
                }
            }
            "wl_data_device_manager" -> {
                val bindVer = minOf(version, 3u)
                dataDeviceManager = bindGlobal(registry, name, iface, wl.wlDataDeviceManagerInterface, bindVer)
                ensureDataDevice()
            }
            "xdg_wm_base" -> {
                val bound = bindGlobal(registry, name, iface, XdgProtocolInterfaces.xdgWmBaseInterface, minOf(version, 2u))
                if (bound != null) {
                    xdgWmBase = bound
                    wl.proxyAddListener(bound, wmBaseListener, selfRef.asCPointer())
                }
            }
            "zxdg_decoration_manager_v1" -> {
                decorationManager = bindGlobal(
                    registry,
                    name,
                    iface,
                    XdgProtocolInterfaces.zxdgDecorationManagerInterface,
                    1u,
                )
            }
            "wp_cursor_shape_manager_v1" -> {
                cursorShapeManager = bindGlobal(
                    registry,
                    name,
                    iface,
                    XdgProtocolInterfaces.wpCursorShapeManagerInterface,
                    1u,
                )
                ensureCursorShapeDevice()
            }
            "wp_fractional_scale_manager_v1" -> {
                fractionalScaleManager = bindGlobal(
                    registry,
                    name,
                    iface,
                    XdgProtocolInterfaces.wpFractionalScaleManagerInterface,
                    1u,
                )
            }
            "wp_viewporter" -> {
                viewporter = bindGlobal(
                    registry,
                    name,
                    iface,
                    XdgProtocolInterfaces.wpViewporterInterface,
                    1u,
                )
            }
            "zwp_text_input_manager_v3" -> {
                textInputManager = bindGlobal(
                    registry,
                    name,
                    iface,
                    XdgProtocolInterfaces.zwpTextInputManagerInterface,
                    1u,
                )
                ensureTextInput()
            }
        }
    }

    internal fun onRegistryGlobalRemove(name: UInt) {
        val output = outputsByGlobalName.remove(name) ?: return
        val ptrKey = output.rawValue.toLong()
        outputScalesByPtr.remove(ptrKey)
        for (win in windowsBySurface.values) {
            win.onOutputRemoved(ptrKey)
        }
        wl.proxyDestroy(output)
    }

    private fun ensureDataDevice() {
        if (dataDevice != null) return
        val mgr = dataDeviceManager ?: return
        val seatProxy = seat ?: return
        val dev = memScoped {
            val args = allocArray<ULongVar>(2)
            args[0] = 0uL
            args[1] = seatProxy.rawValue.toLong().toULong()
            // wl_data_device_manager::get_data_device (opcode 1)
            wl.marshalNewObject(mgr, 1u, wl.wlDataDeviceInterface, wl.proxyGetVersion(mgr), args)
        }
        if (dev != null) {
            dataDevice = dev
            wl.proxyAddListener(dev, dataDeviceListener, selfRef.asCPointer())
        }
    }

    private fun ensureCursorShapeDevice() {
        if (cursorShapeDevice != null) return
        val mgr = cursorShapeManager ?: return
        val ptr = wlPointer ?: return
        val dev = memScoped {
            val args = allocArray<ULongVar>(2)
            args[0] = 0uL
            args[1] = ptr.rawValue.toLong().toULong()
            // wp_cursor_shape_manager_v1::get_pointer (opcode 1)
            wl.marshalNewObject(mgr, 1u, XdgProtocolInterfaces.wpCursorShapeDeviceInterface, 1u, args)
        }
        cursorShapeDevice = dev
    }

    private fun ensureTextInput() {
        if (textInput != null) return
        val mgr = textInputManager ?: return
        val seatProxy = seat ?: return
        val ti = memScoped {
            val args = allocArray<ULongVar>(2)
            args[0] = 0uL
            args[1] = seatProxy.rawValue.toLong().toULong()
            // zwp_text_input_manager_v3::get_text_input (opcode 1)
            wl.marshalNewObject(mgr, 1u, XdgProtocolInterfaces.zwpTextInputInterface, 1u, args)
        }
        if (ti != null) {
            textInput = ti
            wl.proxyAddListener(ti, textInputListener, selfRef.asCPointer())
        }
    }

    private fun bindGlobal(
        registry: COpaquePointer,
        name: UInt,
        ifaceName: String,
        iface: COpaquePointer,
        version: UInt,
    ): COpaquePointer? = memScoped {
        // wl_registry::bind (opcode 0, signature "usun")
        val args = allocArray<ULongVar>(4)
        args[0] = name.toULong()
        args[1] = ifaceName.cstr.ptr.rawValue.toLong().toULong()
        args[2] = version.toULong()
        args[3] = 0uL
        wl.marshalNewObject(registry, 0u, iface, version, args)
    }

    internal fun sendPong(wmBase: COpaquePointer, serial: UInt) = memScoped {
        val args = allocArray<ULongVar>(1)
        args[0] = serial.toULong()
        wl.marshalNoReturn(wmBase, 3u, args)
        wl.displayFlush(display)
    }

    internal fun onOutputScale(output: COpaquePointer, factor: Int) {
        val safeScale = factor.coerceAtLeast(1)
        val ptrKey = output.rawValue.toLong()
        outputScalesByPtr[ptrKey] = safeScale
        for (win in windowsBySurface.values) {
            win.onOutputScaleUpdated()
        }
    }

    internal fun maxOutputScaleFor(outputPtrs: Set<Long>): Int {
        if (outputPtrs.isEmpty()) {
            return outputScalesByPtr.values.maxOrNull()?.coerceAtLeast(1) ?: 1
        }
        var maxScale = 1
        for (ptr in outputPtrs) {
            val s = outputScalesByPtr[ptr] ?: 1
            if (s > maxScale) maxScale = s
        }
        return maxScale
    }

    internal fun onSeatCapabilities(seatProxy: COpaquePointer, caps: UInt) {
        val hasPointer = (caps and 1u) != 0u
        val hasKeyboard = (caps and 2u) != 0u
        if (hasPointer && wlPointer == null) {
            val seatVer = wl.proxyGetVersion(seatProxy)
            val ptr = memScoped {
                val args = allocArray<ULongVar>(1)
                args[0] = 0uL
                wl.marshalNewObject(seatProxy, 0u, wl.wlPointerInterface, seatVer, args)
            }
            if (ptr != null) {
                wlPointer = ptr
                wlPointerVersion = seatVer
                wl.proxyAddListener(ptr, pointerListener, selfRef.asCPointer())
                ensureCursorShapeDevice()
            }
        }
        if (hasKeyboard && wlKeyboard == null) {
            val kb = memScoped {
                val args = allocArray<ULongVar>(1)
                args[0] = 0uL
                wl.marshalNewObject(seatProxy, 1u, wl.wlKeyboardInterface, wl.proxyGetVersion(seatProxy), args)
            }
            if (kb != null) {
                wlKeyboard = kb
                wl.proxyAddListener(kb, keyboardListener, selfRef.asCPointer())
            }
        }
    }

    internal fun setPointerIconForWindow(win: LinuxWaylandWindow, pointerIcon: PointerIcon) {
        if (hoveredWindow != null && hoveredWindow !== win) return
        val ptr = wlPointer ?: return
        val serial = lastPointerEnterSerial
        if (serial == 0u) return

        // Prefer wp_cursor_shape_manager_v1 (protocol-native server cursor shapes)
        val shapeDev = cursorShapeDevice
        if (shapeDev != null) {
            val shape = mapPointerIconToWaylandCursorShape(pointerIcon)
            memScoped {
                val args = allocArray<ULongVar>(2)
                args[0] = serial.toULong()
                args[1] = shape.toULong()
                // wp_cursor_shape_device_v1::set_shape (opcode 1)
                wl.marshalNoReturn(shapeDev, 1u, args)
                wl.displayFlush(display)
            }
            return
        }

        // Fallback: libwayland-cursor.so.0 + wl_pointer::set_cursor
        applyLibWaylandCursor(ptr, serial, pointerIcon, win.density)
    }

    private fun applyLibWaylandCursor(
        pointerProxy: COpaquePointer,
        serial: UInt,
        pointerIcon: PointerIcon,
        density: Float,
    ) {
        val cLib = cursorLib ?: return
        val shmProxy = shm ?: return
        val comp = compositor ?: return
        val scale = density.roundToInt().coerceIn(1, 4)

        if (cursorTheme == null || cursorThemeScale != scale) {
            cursorTheme?.let { cLib.themeDestroy(it) }
            val themeName = NativeDesktopPlatform.getEnv("XCURSOR_THEME")?.takeIf { it.isNotBlank() }
            val baseSize = NativeDesktopPlatform.getEnv("XCURSOR_SIZE")?.toIntOrNull()?.coerceIn(12, 128) ?: 24
            cursorTheme = memScoped {
                cLib.themeLoad(themeName?.cstr?.ptr, baseSize * scale, shmProxy)
                    ?: cLib.themeLoad(null, baseSize * scale, shmProxy)
            }
            cursorThemeScale = scale
        }
        val theme = cursorTheme ?: return

        val cursorPtr = memScoped {
            var found: COpaquePointer? = null
            for (name in mapPointerIconToWaylandCursorNames(pointerIcon)) {
                found = cLib.themeGetCursor(theme, name.cstr.ptr)
                if (found != null) break
            }
            found ?: cLib.themeGetCursor(theme, "left_ptr".cstr.ptr)
        } ?: return

        // struct wl_cursor (LP64): 0 = image_count (uint), 8 = images (wl_cursor_image**)
        val cursorBytes = cursorPtr.reinterpret<ByteVar>()
        val imageCount = cursorBytes.reinterpret<UIntVar>().pointed.value
        if (imageCount == 0u) return
        val imagesArr = (cursorBytes + 8)!!.reinterpret<CPointerVar<CPointerVar<ByteVar>>>().pointed.value ?: return
        val image0 = imagesArr[0] ?: return

        // struct wl_cursor_image: 0 = width, 4 = height, 8 = hotspot_x, 12 = hotspot_y
        val imgWidth = image0.reinterpret<UIntVar>().pointed.value.toInt().coerceAtLeast(1)
        val imgHeight = (image0 + 4)!!.reinterpret<UIntVar>().pointed.value.toInt().coerceAtLeast(1)
        val hotspotX = (image0 + 8)!!.reinterpret<UIntVar>().pointed.value.toInt()
        val hotspotY = (image0 + 12)!!.reinterpret<UIntVar>().pointed.value.toInt()
        val buffer = cLib.imageGetBuffer(image0) ?: return

        if (cursorSurface == null) {
            cursorSurface = memScoped {
                val args = allocArray<ULongVar>(1)
                args[0] = 0uL
                wl.marshalNewObject(comp, 0u, wl.wlSurfaceInterface, wl.proxyGetVersion(comp), args)
            }
        }
        val cSurf = cursorSurface ?: return

        memScoped {
            // wl_pointer::set_cursor (opcode 0: serial, surface, hotspot_x, hotspot_y)
            val setArgs = allocArray<ULongVar>(4)
            setArgs[0] = serial.toULong()
            setArgs[1] = cSurf.rawValue.toLong().toULong()
            setArgs[2] = (hotspotX / scale).toUInt().toULong()
            setArgs[3] = (hotspotY / scale).toUInt().toULong()
            wl.marshalNoReturn(pointerProxy, 0u, setArgs)

            // wl_surface::set_buffer_scale if compositor >= 3
            if (compositorVersion >= 3u) {
                val scaleArgs = allocArray<ULongVar>(1)
                scaleArgs[0] = scale.toUInt().toULong()
                wl.marshalNoReturn(cSurf, 8u, scaleArgs)
            }

            // wl_surface::attach (opcode 1: buffer, x=0, y=0)
            val attachArgs = allocArray<ULongVar>(3)
            attachArgs[0] = buffer.rawValue.toLong().toULong()
            attachArgs[1] = 0uL
            attachArgs[2] = 0uL
            wl.marshalNoReturn(cSurf, 1u, attachArgs)

            // wl_surface::damage (opcode 2) or damage_buffer (opcode 9)
            val dmgArgs = allocArray<ULongVar>(4)
            dmgArgs[0] = 0uL
            dmgArgs[1] = 0uL
            if (compositorVersion >= 4u) {
                dmgArgs[2] = imgWidth.toUInt().toULong()
                dmgArgs[3] = imgHeight.toUInt().toULong()
                wl.marshalNoReturn(cSurf, 9u, dmgArgs)
            } else {
                dmgArgs[2] = (imgWidth / scale).coerceAtLeast(1).toUInt().toULong()
                dmgArgs[3] = (imgHeight / scale).coerceAtLeast(1).toUInt().toULong()
                wl.marshalNoReturn(cSurf, 2u, dmgArgs)
            }

            // wl_surface::commit (opcode 6)
            wl.marshalNoReturn(cSurf, 6u, null)
            wl.displayFlush(display)
        }
    }

    internal fun onPointerEnter(serial: UInt, surface: COpaquePointer?, x: Float, y: Float) {
        lastInputSerial = serial
        lastPointerEnterSerial = serial
        val win = surface?.rawValue?.toLong()?.let { windowsBySurface[it] } ?: return
        hoveredWindow = win
        lastPointerPos = Offset(x * win.density, y * win.density)
        setPointerIconForWindow(win, win.currentPointerIcon)
        win.callbacks.onPointerEvent(
            eventType = PointerEventType.Enter,
            positionPx = lastPointerPos,
            buttons = lastPointerButtons,
            modifiers = lastModifiers,
        )
    }

    internal fun onPointerLeave(serial: UInt, surface: COpaquePointer?) {
        lastInputSerial = serial
        val win = surface?.rawValue?.toLong()?.let { windowsBySurface[it] } ?: hoveredWindow ?: return
        if (hoveredWindow == win) hoveredWindow = null
        win.callbacks.onPointerEvent(
            eventType = PointerEventType.Exit,
            positionPx = lastPointerPos,
            buttons = lastPointerButtons,
            modifiers = lastModifiers,
        )
    }

    internal fun onPointerMotion(@Suppress("UNUSED_PARAMETER") time: UInt, x: Float, y: Float) {
        val win = hoveredWindow ?: return
        lastPointerPos = Offset(x * win.density, y * win.density)
        win.callbacks.onPointerEvent(
            eventType = PointerEventType.Move,
            positionPx = lastPointerPos,
            buttons = lastPointerButtons,
            modifiers = lastModifiers,
        )
    }

    internal fun onPointerButton(serial: UInt, @Suppress("UNUSED_PARAMETER") time: UInt, button: UInt, state: UInt) {
        lastInputSerial = serial
        val win = hoveredWindow ?: return
        val pressed = state != 0u
        val composeBtn = mapWaylandButtonToPointerButton(button) ?: return
        lastPointerButtons = PointerButtons(
            isPrimaryPressed = if (composeBtn == PointerButton.Primary) pressed else lastPointerButtons.isPrimaryPressed,
            isSecondaryPressed = if (composeBtn == PointerButton.Secondary) pressed else lastPointerButtons.isSecondaryPressed,
            isTertiaryPressed = if (composeBtn == PointerButton.Tertiary) pressed else lastPointerButtons.isTertiaryPressed,
            isBackPressed = if (composeBtn == PointerButton.Back) pressed else lastPointerButtons.isBackPressed,
            isForwardPressed = if (composeBtn == PointerButton.Forward) pressed else lastPointerButtons.isForwardPressed,
        )
        win.callbacks.onPointerEvent(
            eventType = if (pressed) PointerEventType.Press else PointerEventType.Release,
            positionPx = lastPointerPos,
            button = composeBtn,
            buttons = lastPointerButtons,
            modifiers = lastModifiers,
        )
    }

    internal fun onPointerAxis(@Suppress("UNUSED_PARAMETER") time: UInt, axis: UInt, value: Float) {
        // Wayland axis: 0 = vertical (positive = down), 1 = horizontal (positive = right).
        if (axis == 0u) {
            pendingAxisY += value
        } else if (axis == 1u) {
            pendingAxisX += value
        } else {
            return
        }
        hasPendingAxis = true
        if (wlPointerVersion < 5u) {
            onPointerFrame()
        }
    }

    internal fun onPointerAxisDiscrete(axis: UInt, discrete: Int) {
        if (axis == 0u) {
            pendingDiscreteY += discrete
        } else if (axis == 1u) {
            pendingDiscreteX += discrete
        } else {
            return
        }
        hasPendingAxis = true
    }

    internal fun onPointerAxisValue120(axis: UInt, value120: Int) {
        if (axis == 0u) {
            pendingValue120Y += value120
        } else if (axis == 1u) {
            pendingValue120X += value120
        } else {
            return
        }
        hasPendingAxis = true
    }

    internal fun onPointerFrame() {
        if (!hasPendingAxis) return
        val dx = when {
            pendingValue120X != 0 -> pendingValue120X / 120f
            pendingDiscreteX != 0 -> pendingDiscreteX.toFloat()
            else -> pendingAxisX / 10f
        }
        val dy = when {
            pendingValue120Y != 0 -> pendingValue120Y / 120f
            pendingDiscreteY != 0 -> pendingDiscreteY.toFloat()
            else -> pendingAxisY / 10f
        }
        pendingAxisX = 0f
        pendingAxisY = 0f
        pendingValue120X = 0
        pendingValue120Y = 0
        pendingDiscreteX = 0
        pendingDiscreteY = 0
        hasPendingAxis = false

        val win = hoveredWindow ?: return
        if (dx == 0f && dy == 0f) return
        win.callbacks.onPointerEvent(
            eventType = PointerEventType.Scroll,
            positionPx = lastPointerPos,
            scrollDelta = Offset(dx, dy),
            buttons = lastPointerButtons,
            modifiers = lastModifiers,
        )
    }

    internal fun onKeyboardKeymap(format: UInt, fd: Int, size: UInt) {
        try {
            val api = xkbApi ?: return
            val ctx = xkbContext ?: return
            if (format == 1u && size > 0u) {
                val mapped = mmap(null, size.toULong(), PROT_READ, MAP_PRIVATE, fd, 0)
                if (mapped != null && mapped != MAP_FAILED) {
                    try {
                        val km = api.xkbKeymapNewFromString(
                            ctx,
                            mapped.reinterpret(),
                            XkbCommonApi.XKB_KEYMAP_FORMAT_TEXT_V1,
                            0,
                        )
                        if (km != null) {
                            xkbState?.let { api.xkbStateUnref(it) }
                            xkbKeymap?.let { api.xkbKeymapUnref(it) }
                            xkbKeymap = km
                            xkbState = api.xkbStateNew(km)
                        }
                    } finally {
                        munmap(mapped, size.toULong())
                    }
                }
            }
        } finally {
            close(fd)
        }
    }

    internal fun onKeyboardEnter(serial: UInt, surface: COpaquePointer?) {
        lastInputSerial = serial
        val win = surface?.rawValue?.toLong()?.let { windowsBySurface[it] } ?: return
        focusedWindow = win
        win.setFocused(true)
    }

    internal fun onKeyboardLeave(serial: UInt, surface: COpaquePointer?) {
        lastInputSerial = serial
        xkbCompose?.reset()
        val win = surface?.rawValue?.toLong()?.let { windowsBySurface[it] } ?: focusedWindow ?: return
        if (focusedWindow == win) focusedWindow = null
        win.setFocused(false)
    }

    internal fun onKeyboardKey(serial: UInt, @Suppress("UNUSED_PARAMETER") time: UInt, evdevKey: UInt, state: UInt) {
        lastInputSerial = serial
        val win = focusedWindow ?: return
        val pressed = state != 0u
        val xkbCode = evdevKey + 8u
        val api = xkbApi
        val st = xkbState
        if (api != null && st != null) {
            val sym = api.xkbStateKeyGetOneSym(st, xkbCode)
            if (pressed) {
                when (val composeRes = xkbCompose?.feed(sym) ?: XkbComposeResult.Nothing) {
                    XkbComposeResult.Composing, XkbComposeResult.Cancelled -> {
                        win.callbacks.onKeyEvent(
                            createLinuxKeyEvent(
                                key = mapXkbKeysymToComposeKey(sym),
                                type = KeyEventType.KeyDown,
                                codePoint = 0,
                                modifiers = lastModifiers,
                            )
                        )
                        return
                    }
                    is XkbComposeResult.Composed -> {
                        val composedKey = mapXkbKeysymToComposeKey(
                            if (composeRes.keysym != 0u) composeRes.keysym else sym
                        )
                        if (composeRes.text.isNotEmpty() && !hasSingleUnicodeCodePoint(composeRes.text)) {
                            win.callbacks.onImeCommitText(composeRes.text)
                            return
                        }
                        val cp = if (composeRes.text.isNotEmpty()) {
                            firstUnicodeCodePoint(composeRes.text)
                        } else {
                            api.xkbStateKeyGetUtf32(st, xkbCode).toInt()
                        }
                        win.callbacks.onKeyEvent(
                            createLinuxKeyEvent(
                                key = composedKey,
                                type = KeyEventType.KeyDown,
                                codePoint = cp,
                                modifiers = lastModifiers,
                            )
                        )
                        return
                    }
                    XkbComposeResult.Nothing -> Unit
                }
            }
            val utf32 = if (pressed) api.xkbStateKeyGetUtf32(st, xkbCode).toInt() else 0
            win.callbacks.onKeyEvent(
                createLinuxKeyEvent(
                    key = mapXkbKeysymToComposeKey(sym),
                    type = if (pressed) KeyEventType.KeyDown else KeyEventType.KeyUp,
                    codePoint = utf32,
                    modifiers = lastModifiers,
                )
            )
            return
        }

        win.callbacks.onKeyEvent(
            createLinuxKeyEvent(
                key = mapEvdevKeycodeToComposeKey(evdevKey.toInt()),
                type = if (pressed) KeyEventType.KeyDown else KeyEventType.KeyUp,
                codePoint = 0,
                modifiers = lastModifiers,
            )
        )
    }

    internal fun onKeyboardModifiers(
        serial: UInt,
        modsDepressed: UInt,
        modsLatched: UInt,
        modsLocked: UInt,
        group: UInt,
    ) {
        lastInputSerial = serial
        val api = xkbApi ?: return
        val st = xkbState ?: return
        api.xkbStateUpdateMask(st, modsDepressed, modsLatched, modsLocked, 0u, 0u, group)
        lastModifiers = api.readModifiers(st)
    }

    // ---- Wayland Data Device: Clipboard + Drag-and-Drop ----

    internal fun onDataDeviceOffer(offer: COpaquePointer) {
        val state = WaylandDataOfferState(offer)
        offersByPtr[offer.rawValue.toLong()] = state
        wl.proxyAddListener(offer, dataOfferListener, selfRef.asCPointer())
    }

    internal fun onDataOfferMimeType(offer: COpaquePointer, mimeType: String) {
        offersByPtr[offer.rawValue.toLong()]?.mimeTypes?.add(mimeType)
    }

    internal fun onDataOfferSourceActions(offer: COpaquePointer, sourceActions: UInt) {
        offersByPtr[offer.rawValue.toLong()]?.sourceActions = sourceActions
    }

    internal fun onDataOfferAction(offer: COpaquePointer, dndAction: UInt) {
        offersByPtr[offer.rawValue.toLong()]?.selectedAction = dndAction
    }

    internal fun onDataDeviceEnter(
        serial: UInt,
        surface: COpaquePointer?,
        xLogical: Float,
        yLogical: Float,
        offer: COpaquePointer?,
    ) {
        lastInputSerial = serial
        destroyOffer(dndOffer)
        dndOffer = null
        dndWindow = surface?.rawValue?.toLong()?.let { windowsBySurface[it] }
        dndPositionLogical = Offset(xLogical, yLogical)

        val offerState = offer?.rawValue?.toLong()?.let { offersByPtr[it] }
        dndOffer = offerState
        if (offerState != null) {
            val acceptsUriList = offerState.mimeTypes.any { it.equals(MIME_TEXT_URI_LIST, ignoreCase = true) }
            memScoped {
                val acceptArgs = allocArray<ULongVar>(2)
                acceptArgs[0] = serial.toULong()
                acceptArgs[1] = if (acceptsUriList) {
                    MIME_TEXT_URI_LIST.cstr.ptr.rawValue.toLong().toULong()
                } else {
                    0uL
                }
                // wl_data_offer::accept (opcode 0)
                wl.marshalNoReturn(offerState.proxy, 0u, acceptArgs)

                if (acceptsUriList && wl.proxyGetVersion(offerState.proxy) >= 3u) {
                    val actArgs = allocArray<ULongVar>(2)
                    actArgs[0] = WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY.toULong()
                    actArgs[1] = WL_DATA_DEVICE_MANAGER_DND_ACTION_COPY.toULong()
                    // wl_data_offer::set_actions (opcode 4)
                    wl.marshalNoReturn(offerState.proxy, 4u, actArgs)
                }
            }
            wl.displayFlush(display)
        }
    }

    internal fun onDataDeviceMotion(@Suppress("UNUSED_PARAMETER") time: UInt, xLogical: Float, yLogical: Float) {
        dndPositionLogical = Offset(xLogical, yLogical)
    }

    internal fun onDataDeviceLeave() {
        destroyOffer(dndOffer)
        dndOffer = null
        dndWindow = null
    }

    internal fun onDataDeviceDrop() {
        val offerState = dndOffer
        val win = dndWindow
        val logicalPos = dndPositionLogical
        dndOffer = null
        dndWindow = null

        if (offerState == null || win == null) {
            destroyOffer(offerState)
            return
        }

        val mime = offerState.mimeTypes.firstOrNull { it.equals(MIME_TEXT_URI_LIST, ignoreCase = true) }
        val bytes = if (mime != null) receiveOfferBytes(offerState.proxy, mime) else null
        if (wl.proxyGetVersion(offerState.proxy) >= 3u) {
            // wl_data_offer::finish (opcode 3)
            wl.marshalNoReturn(offerState.proxy, 3u, null)
            wl.displayFlush(display)
        }
        destroyOffer(offerState)

        if (bytes != null && bytes.isNotEmpty()) {
            val files = parseUriList(bytes.decodeToString())
            if (files.isNotEmpty()) {
                val dropPosPx = Offset(logicalPos.x * win.density, logicalPos.y * win.density)
                win.callbacks.onFilesDropped(files, dropPosPx)
            }
        }
    }

    internal fun onDataDeviceSelection(offer: COpaquePointer?) {
        val prev = selectionOffer
        val next = offer?.rawValue?.toLong()?.let { offersByPtr[it] }
        if (prev != null && prev !== next) {
            destroyOffer(prev)
        }
        selectionOffer = next
        if (next == null && !ownsClipboard) {
            LinuxClipboardHook.onExternalClipboardChanged()
        }
    }

    internal fun onDataSourceSend(source: COpaquePointer, mimeType: String, fd: Int) {
        try {
            if (source != ownedDataSource) return
            val payload: ByteArray? = when (mimeType) {
                MIME_TEXT_PLAIN_UTF8, MIME_TEXT_PLAIN, MIME_UTF8_STRING, MIME_STRING ->
                    localClipboardText?.encodeToByteArray()
                MIME_IMAGE_PNG -> localClipboardImagePng
                MIME_TEXT_URI_LIST ->
                    localClipboardFiles?.takeIf { it.isNotEmpty() }?.let { formatUriList(it).encodeToByteArray() }
                else -> null
            }
            if (payload != null && payload.isNotEmpty()) {
                writeAllToFd(fd, payload)
            }
        } finally {
            if (fd >= 0) close(fd)
        }
    }

    internal fun onDataSourceCancelled(source: COpaquePointer) {
        if (source == ownedDataSource) {
            ownedDataSource = null
            ownsClipboard = false
            localClipboardText = null
            localClipboardImagePng = null
            localClipboardFiles = null
            LinuxClipboardHook.onExternalClipboardChanged()
        }
        // wl_data_source::destroy (opcode 1)
        wl.marshalNoReturn(source, 1u, null, destroy = true)
    }

    private fun destroyOffer(offerState: WaylandDataOfferState?) {
        if (offerState == null) return
        offersByPtr.remove(offerState.proxy.rawValue.toLong())
        // wl_data_offer::destroy (opcode 2)
        wl.marshalNoReturn(offerState.proxy, 2u, null, destroy = true)
    }

    private fun writeClipboardRich(text: String?, imagePng: ByteArray?, files: List<String>?) {
        val cleanImage = imagePng?.takeIf { it.isNotEmpty() }?.copyOf()
        val cleanFiles = files?.filter { it.isNotEmpty() }?.takeIf { it.isNotEmpty() }
        localClipboardText = text
        localClipboardImagePng = cleanImage
        localClipboardFiles = cleanFiles

        ownedDataSource?.let { old ->
            ownedDataSource = null
            wl.marshalNoReturn(old, 1u, null, destroy = true)
        }

        val hasAny = text != null || cleanImage != null || cleanFiles != null
        ownsClipboard = hasAny

        val mgr = dataDeviceManager
        val dev = dataDevice
        if (mgr != null && dev != null) {
            if (!hasAny) {
                memScoped {
                    val args = allocArray<ULongVar>(2)
                    args[0] = 0uL
                    args[1] = lastInputSerial.toULong()
                    // wl_data_device::set_selection (opcode 1)
                    wl.marshalNoReturn(dev, 1u, args)
                }
                wl.displayFlush(display)
                return
            }
            val src = memScoped {
                val args = allocArray<ULongVar>(1)
                args[0] = 0uL
                // wl_data_device_manager::create_data_source (opcode 0)
                wl.marshalNewObject(mgr, 0u, wl.wlDataSourceInterface, wl.proxyGetVersion(mgr), args)
            }
            if (src != null) {
                ownedDataSource = src
                wl.proxyAddListener(src, dataSourceListener, selfRef.asCPointer())
                if (text != null) {
                    offerMime(src, MIME_TEXT_PLAIN_UTF8)
                    offerMime(src, MIME_TEXT_PLAIN)
                    offerMime(src, MIME_UTF8_STRING)
                    offerMime(src, MIME_STRING)
                }
                if (cleanImage != null) {
                    offerMime(src, MIME_IMAGE_PNG)
                }
                if (cleanFiles != null) {
                    offerMime(src, MIME_TEXT_URI_LIST)
                }
                memScoped {
                    val args = allocArray<ULongVar>(2)
                    args[0] = src.rawValue.toLong().toULong()
                    args[1] = lastInputSerial.toULong()
                    // wl_data_device::set_selection (opcode 1)
                    wl.marshalNoReturn(dev, 1u, args)
                }
                wl.displayFlush(display)
            }
        }
    }

    private fun offerMime(source: COpaquePointer, mime: String) = memScoped {
        val args = allocArray<ULongVar>(1)
        args[0] = mime.cstr.ptr.rawValue.toLong().toULong()
        // wl_data_source::offer (opcode 0)
        wl.marshalNoReturn(source, 0u, args)
    }

    private fun pumpClipboardEventsNonBlocking() {
        wl.displayDispatchPending(display)
        if (wl.displayPrepareRead(display) == 0) {
            wl.displayFlush(display)
            memScoped {
                val pfd = alloc<pollfd>()
                pfd.fd = displayFd
                pfd.events = POLLIN.toShort()
                pfd.revents = 0
                if (poll(pfd.ptr, 1uL, 0) > 0) {
                    wl.displayReadEvents(display)
                } else {
                    wl.displayCancelRead(display)
                }
            }
            wl.displayDispatchPending(display)
        }
    }

    private fun hasClipboardPlainText(): Boolean {
        pumpClipboardEventsNonBlocking()
        if (ownsClipboard) return !localClipboardText.isNullOrEmpty()
        val offer = selectionOffer ?: return false
        return findTextMime(offer.mimeTypes) != null
    }

    private fun readClipboardPlainText(): String? {
        pumpClipboardEventsNonBlocking()
        if (ownsClipboard) return localClipboardText
        val offer = selectionOffer ?: return null
        val mime = findTextMime(offer.mimeTypes) ?: return null
        return receiveOfferBytes(offer.proxy, mime)?.decodeToString()
    }

    private fun hasClipboardImage(): Boolean {
        pumpClipboardEventsNonBlocking()
        if (ownsClipboard) return localClipboardImagePng?.isNotEmpty() == true
        val offer = selectionOffer ?: return false
        return offer.mimeTypes.any { it.equals(MIME_IMAGE_PNG, ignoreCase = true) }
    }

    private fun readClipboardImagePng(): ByteArray? {
        pumpClipboardEventsNonBlocking()
        if (ownsClipboard) return localClipboardImagePng?.copyOf()
        val offer = selectionOffer ?: return null
        val mime = offer.mimeTypes.firstOrNull { it.equals(MIME_IMAGE_PNG, ignoreCase = true) } ?: return null
        return receiveOfferBytes(offer.proxy, mime)?.takeIf { it.isNotEmpty() }
    }

    private fun hasClipboardFiles(): Boolean {
        pumpClipboardEventsNonBlocking()
        if (ownsClipboard) return !localClipboardFiles.isNullOrEmpty()
        val offer = selectionOffer ?: return false
        return offer.mimeTypes.any { it.equals(MIME_TEXT_URI_LIST, ignoreCase = true) }
    }

    private fun readClipboardFiles(): List<String> {
        pumpClipboardEventsNonBlocking()
        if (ownsClipboard) return localClipboardFiles?.toList() ?: emptyList()
        val offer = selectionOffer ?: return emptyList()
        val mime = offer.mimeTypes.firstOrNull { it.equals(MIME_TEXT_URI_LIST, ignoreCase = true) } ?: return emptyList()
        val raw = receiveOfferBytes(offer.proxy, mime)?.decodeToString() ?: return emptyList()
        return parseUriList(raw)
    }

    private fun findTextMime(mimes: List<String>): String? {
        val preferred = listOf(MIME_TEXT_PLAIN_UTF8, MIME_UTF8_STRING, MIME_TEXT_PLAIN, MIME_STRING)
        for (p in preferred) {
            mimes.firstOrNull { it.equals(p, ignoreCase = true) }?.let { return it }
        }
        return null
    }

    private fun receiveOfferBytes(offerProxy: COpaquePointer, mimeType: String): ByteArray? = memScoped {
        val fds = allocArray<IntVar>(2)
        if (pipe(fds) != 0) return null
        val readFd = fds[0]
        val writeFd = fds[1]
        try {
            val curFlags = fcntl(readFd, F_GETFL, 0)
            if (curFlags >= 0) {
                fcntl(readFd, F_SETFL, curFlags or O_NONBLOCK)
            }
            val args = allocArray<ULongVar>(2)
            args[0] = mimeType.cstr.ptr.rawValue.toLong().toULong()
            args[1] = writeFd.toUInt().toULong()
            // wl_data_offer::receive (opcode 1)
            wl.marshalNoReturn(offerProxy, 1u, args)
            close(writeFd)
            wl.displayFlush(display)

            val chunks = mutableListOf<ByteArray>()
            var totalBytes = 0
            val buf = allocArray<ByteVar>(8192)
            val pfd = alloc<pollfd>()
            val deadline = LinuxClock.monotonicTimeMillis() + 500L

            while (LinuxClock.monotonicTimeMillis() < deadline) {
                pfd.fd = readFd
                pfd.events = POLLIN.toShort()
                pfd.revents = 0
                val remaining = (deadline - LinuxClock.monotonicTimeMillis()).coerceIn(1L, 50L).toInt()
                val ready = poll(pfd.ptr, 1uL, remaining)
                if (ready < 0) {
                    if (errno == EINTR) continue
                    break
                }
                if (ready == 0) continue

                val n = read(readFd, buf, 8192uL).toInt()
                if (n > 0) {
                    val chunk = ByteArray(n)
                    chunk.usePinned { pinned ->
                        memcpy(pinned.addressOf(0), buf, n.toULong())
                    }
                    chunks.add(chunk)
                    totalBytes += n
                } else if (n == 0) {
                    break
                } else {
                    val err = errno
                    if (err == EINTR || err == EAGAIN || err == EWOULDBLOCK) continue
                    break
                }
            }

            if (totalBytes == 0) return null
            val out = ByteArray(totalBytes)
            var off = 0
            for (c in chunks) {
                c.copyInto(out, destinationOffset = off)
                off += c.size
            }
            out
        } finally {
            close(readFd)
        }
    }

    private fun writeAllToFd(fd: Int, data: ByteArray) {
        if (data.isEmpty()) return
        var offset = 0
        data.usePinned { pinned ->
            while (offset < data.size) {
                val written = write(fd, pinned.addressOf(offset), (data.size - offset).toULong()).toInt()
                if (written > 0) {
                    offset += written
                } else if (written < 0) {
                    val err = errno
                    if (err == EINTR) continue
                    break
                } else {
                    break
                }
            }
        }
    }

    // ---- Wayland IME (zwp_text_input_v3) ----

    internal fun onTextInputEnter(surface: COpaquePointer?) {
        val win = surface?.rawValue?.toLong()?.let { windowsBySurface[it] }
        textInputFocusedWindow = win
        clearPendingTextInputState()
        val ti = textInput ?: return
        if (win != null) {
            wl.marshalNoReturn(ti, 1u, null) // enable
            textInputEnabled = true
            sendTextInputContentType(ti, 0u, 0u)
            win.lastImeRectLogical?.let { rect ->
                sendTextInputCursorRect(ti, rect[0], rect[1], rect[2], rect[3])
            }
            wl.marshalNoReturn(ti, 7u, null) // commit
            wl.displayFlush(display)
        }
    }

    internal fun onTextInputLeave(surface: COpaquePointer?) {
        val win = surface?.rawValue?.toLong()?.let { windowsBySurface[it] } ?: textInputFocusedWindow
        if (activePreeditText != null && win != null) {
            activePreeditText = null
            win.callbacks.onImeCancelComposition()
        }
        clearPendingTextInputState()
        textInputFocusedWindow = null
        val ti = textInput
        if (ti != null && textInputEnabled) {
            textInputEnabled = false
            wl.marshalNoReturn(ti, 2u, null) // disable
            wl.marshalNoReturn(ti, 7u, null) // commit
            wl.displayFlush(display)
        }
    }

    internal fun onTextInputPreeditString(text: String?, cursorBegin: Int, cursorEnd: Int) {
        pendingPreeditText = text
        pendingPreeditCursorBegin = cursorBegin
        pendingPreeditCursorEnd = cursorEnd
        hasPendingPreedit = true
    }

    internal fun onTextInputCommitString(text: String?) {
        pendingCommitText = text
        hasPendingCommit = true
    }

    internal fun onTextInputDeleteSurrounding(beforeLength: UInt, afterLength: UInt) {
        pendingDeleteBefore = beforeLength
        pendingDeleteAfter = afterLength
    }

    internal fun onTextInputDone(@Suppress("UNUSED_PARAMETER") serial: UInt) {
        val targetWin = textInputFocusedWindow ?: focusedWindow
        val commit = if (hasPendingCommit) pendingCommitText else null
        val preeditPresent = hasPendingPreedit
        val preedit = if (hasPendingPreedit) pendingPreeditText else null
        val preeditCursorByte = pendingPreeditCursorBegin
        val delBefore = pendingDeleteBefore
        clearPendingTextInputState()

        if (targetWin == null) return

        // Apply delete_surrounding_text (best-effort Backspace when requested without active preedit)
        if (delBefore > 0u && activePreeditText == null) {
            val count = delBefore.toInt().coerceAtMost(64)
            repeat(count) {
                targetWin.callbacks.onKeyEvent(
                    createLinuxKeyEvent(Key.Backspace, KeyEventType.KeyDown, 0, lastModifiers)
                )
            }
        }

        if (!commit.isNullOrEmpty()) {
            activePreeditText = null
            targetWin.callbacks.onImeCommitText(commit)
        }

        if (preeditPresent && !preedit.isNullOrEmpty()) {
            val charCursor = if (preeditCursorByte >= 0) {
                utf8ByteOffsetToCharIndex(preedit, preeditCursorByte)
            } else {
                preedit.length
            }
            activePreeditText = preedit
            targetWin.callbacks.onImePreeditText(preedit, charCursor)
        } else if (activePreeditText != null && commit.isNullOrEmpty()) {
            activePreeditText = null
            targetWin.callbacks.onImeCancelComposition()
        }
    }

    private fun clearPendingTextInputState() {
        pendingPreeditText = null
        pendingPreeditCursorBegin = 0
        pendingPreeditCursorEnd = 0
        hasPendingPreedit = false
        pendingCommitText = null
        hasPendingCommit = false
        pendingDeleteBefore = 0u
        pendingDeleteAfter = 0u
    }

    internal fun updateImeCursorRect(win: LinuxWaylandWindow, lx: Int, ly: Int, lw: Int, lh: Int) {
        val ti = textInput ?: return
        if (textInputFocusedWindow != null && textInputFocusedWindow !== win) return
        if (!textInputEnabled) {
            wl.marshalNoReturn(ti, 1u, null) // enable
            textInputEnabled = true
        }
        sendTextInputCursorRect(ti, lx, ly, lw, lh)
        wl.marshalNoReturn(ti, 7u, null) // commit
        wl.displayFlush(display)
    }

    internal fun resetImeComposition(win: LinuxWaylandWindow) {
        xkbCompose?.reset()
        activePreeditText = null
        clearPendingTextInputState()
        val ti = textInput ?: return
        if (textInputFocusedWindow != null && textInputFocusedWindow !== win) return
        if (textInputEnabled) {
            wl.marshalNoReturn(ti, 2u, null) // disable
            wl.marshalNoReturn(ti, 7u, null) // commit
            if (textInputFocusedWindow === win || focusedWindow === win) {
                wl.marshalNoReturn(ti, 1u, null) // re-enable clean session
                win.lastImeRectLogical?.let { rect ->
                    sendTextInputCursorRect(ti, rect[0], rect[1], rect[2], rect[3])
                }
                wl.marshalNoReturn(ti, 7u, null) // commit
            } else {
                textInputEnabled = false
            }
            wl.displayFlush(display)
        }
    }

    private fun sendTextInputContentType(ti: COpaquePointer, hint: UInt, purpose: UInt) = memScoped {
        val args = allocArray<ULongVar>(2)
        args[0] = hint.toULong()
        args[1] = purpose.toULong()
        wl.marshalNoReturn(ti, 5u, args) // set_content_type
    }

    private fun sendTextInputCursorRect(ti: COpaquePointer, x: Int, y: Int, w: Int, h: Int) = memScoped {
        val args = allocArray<ULongVar>(4)
        args[0] = x.toUInt().toULong()
        args[1] = y.toUInt().toULong()
        args[2] = w.coerceAtLeast(1).toUInt().toULong()
        args[3] = h.coerceAtLeast(1).toUInt().toULong()
        wl.marshalNoReturn(ti, 6u, args) // set_cursor_rectangle
    }

    fun createWindow(
        title: String,
        widthPx: Int,
        heightPx: Int,
        undecorated: Boolean,
        transparent: Boolean,
        resizable: Boolean,
        callbacks: NativeWindowCallbacks,
    ): LinuxWaylandWindow {
        activateClipboard()
        val win = LinuxWaylandWindow(
            conn = this,
            wl = wl,
            egl = egl,
            initialTitle = title,
            initialWidthPx = widthPx,
            initialHeightPx = heightPx,
            undecorated = undecorated,
            transparent = transparent,
            resizable = resizable,
            callbacks = callbacks,
            onWakeUp = { dispatcher.wakeUp() },
        )
        windowsBySurface[win.wlSurface.rawValue.toLong()] = win
        return win
    }

    internal fun unregisterWindow(surfacePtr: COpaquePointer) {
        windowsBySurface.remove(surfacePtr.rawValue.toLong())
        if (hoveredWindow?.wlSurface == surfacePtr) hoveredWindow = null
        if (focusedWindow?.wlSurface == surfacePtr) focusedWindow = null
        if (textInputFocusedWindow?.wlSurface == surfacePtr) textInputFocusedWindow = null
        if (dndWindow?.wlSurface == surfacePtr) dndWindow = null
    }

    override fun flushBeforePoll() {
        wl.displayFlush(display)
    }

    override fun processPendingEvents() {
        wl.displayDispatchPending(display)
        if (wl.displayPrepareRead(display) == 0) {
            wl.displayFlush(display)
            memScoped {
                val pfd = alloc<pollfd>()
                pfd.fd = displayFd
                pfd.events = POLLIN.toShort()
                pfd.revents = 0
                if (poll(pfd.ptr, 1uL, 0) > 0) {
                    wl.displayReadEvents(display)
                } else {
                    wl.displayCancelRead(display)
                }
            }
            wl.displayDispatchPending(display)
        }
    }

    override fun hasPendingFrames(): Boolean = windowsBySurface.values.any { it.needsFrame && it.configured }

    override fun renderDirtyWindows(frameTimeNanos: Long) {
        val snapshot = windowsBySurface.values.toList()
        for (w in snapshot) {
            if (w.needsFrame && w.configured && !w.isDisposed) {
                w.needsFrame = false
                w.triggerNeedRender(frameTimeNanos)
            }
        }
    }

    companion object {
        fun tryCreate(dispatcher: LinuxMainDispatcher): LinuxWaylandConnection? {
            val wl = WaylandLib.loadOrNull() ?: return null
            val display = wl.displayConnect(null) ?: return null
            val egl = WaylandEglLib.loadOrNull()
            val cursorLib = WaylandCursorLib.loadOrNull()
            val conn = LinuxWaylandConnection(wl, egl, cursorLib, display, dispatcher)
            if (conn.compositor == null || conn.xdgWmBase == null) {
                dispatcher.unregisterDisplaySource(conn)
                wl.displayDisconnect(display)
                return null
            }
            return conn
        }
    }
}

internal class LinuxWaylandWindow(
    internal val conn: LinuxWaylandConnection,
    private val wl: WaylandLib,
    private val egl: WaylandEglLib?,
    initialTitle: String,
    initialWidthPx: Int,
    initialHeightPx: Int,
    undecorated: Boolean,
    private val transparent: Boolean,
    resizable: Boolean,
    internal val callbacks: NativeWindowCallbacks,
    private val onWakeUp: () -> Unit,
) : NativeWindowBackend {

    internal var isDisposed = false
    internal var needsFrame = true
    internal var configured = false
    private val clearColorArgb: Int = if (transparent) 0x00000000 else 0xFF000000.toInt()

    private val selfRef: StableRef<LinuxWaylandWindow> = StableRef.create(this)
    internal val wlSurface: COpaquePointer
    private val xdgSurface: COpaquePointer
    private val xdgToplevel: COpaquePointer
    private var decoration: COpaquePointer? = null
    private var viewport: COpaquePointer? = null
    private var fractionalScale: COpaquePointer? = null
    private var frameCallback: COpaquePointer? = null

    private val wlSurfaceListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(4)
    private val fractionalScaleListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)
    private val xdgSurfaceListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)
    private val xdgToplevelListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(2)
    private val frameCallbackListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)
    private val decorationListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)

    // Output / fractional scale state
    private val enteredOutputs = mutableSetOf<Long>()
    private var preferredBufferScale: Int? = null
    private var fractionalScale120: UInt? = null
    private var viewportDestinationSet = false

    // EGL state
    private var eglDisplay: COpaquePointer? = null
    private var eglContext: COpaquePointer? = null
    private var eglSurface: COpaquePointer? = null
    private var wlEglWindow: COpaquePointer? = null
    private var glInterface: GLAssembledInterface? = null
    private var directContext: DirectContext? = null
    private var renderTarget: BackendRenderTarget? = null
    private var gpuSurface: Surface? = null

    // SHM fallback state
    private var shmSurface: Surface? = null
    private var shmBitmap: Bitmap? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    internal var currentPointerIcon: PointerIcon = PointerIcon.Default
    internal var lastImeRectLogical: IntArray? = null

    private var _title = initialTitle
    private var _visible = true
    private var _resizable = resizable
    private var _undecorated = undecorated
    private var _alwaysOnTop = false
    private var _enabled = true
    private var _focusable = true
    private var _darkTitleBar = false
    private var _minimumSizePx: IntSize? = null
    private var _maximumSizePx: IntSize? = null
    private var _isFocused = true
    private var _placement = WindowPlacement.Floating
    private var _isMinimized = false
    private var _density = conn.detectedDensity.coerceAtLeast(0.25f)
    private var _contentSizePx = IntSize(initialWidthPx.coerceAtLeast(1), initialHeightPx.coerceAtLeast(1))
    private var _logicalSize = IntSize(
        (_contentSizePx.width / _density).roundToInt().coerceAtLeast(1),
        (_contentSizePx.height / _density).roundToInt().coerceAtLeast(1),
    )
    private var _positionPx = IntOffset.Zero
    internal var serverDecorationMode: UInt = 0u

    init {
        val comp = conn.compositor ?: error("Wayland wl_compositor unavailable")
        val wmBase = conn.xdgWmBase ?: error("Wayland xdg_wm_base unavailable")

        wlSurfaceListener[0] = staticCFunction(::wlSurfaceEnterCb).reinterpret()
        wlSurfaceListener[1] = staticCFunction(::wlSurfaceLeaveCb).reinterpret()
        wlSurfaceListener[2] = staticCFunction(::wlSurfacePreferredBufferScaleCb).reinterpret()
        wlSurfaceListener[3] = staticCFunction(::wlSurfacePreferredBufferTransformCb).reinterpret()
        fractionalScaleListener[0] = staticCFunction(::wpFractionalScalePreferredCb).reinterpret()
        xdgSurfaceListener[0] = staticCFunction(::xdgSurfaceConfigureCb).reinterpret()
        xdgToplevelListener[0] = staticCFunction(::xdgToplevelConfigureCb).reinterpret()
        xdgToplevelListener[1] = staticCFunction(::xdgToplevelCloseCb).reinterpret()
        frameCallbackListener[0] = staticCFunction(::wlFrameCallbackDoneCb).reinterpret()
        decorationListener[0] = staticCFunction(::wlDecorationConfigureCb).reinterpret()

        wlSurface = memScoped {
            val args = allocArray<ULongVar>(1)
            args[0] = 0uL
            wl.marshalNewObject(comp, 0u, wl.wlSurfaceInterface, wl.proxyGetVersion(comp), args)
        } ?: error("Wayland wl_compositor.create_surface failed")
        wl.proxyAddListener(wlSurface, wlSurfaceListener, selfRef.asCPointer())

        // Attach wp_viewport and wp_fractional_scale_v1 when compositor supports them
        conn.viewporter?.let { vpMgr ->
            viewport = memScoped {
                val args = allocArray<ULongVar>(2)
                args[0] = 0uL
                args[1] = wlSurface.rawValue.toLong().toULong()
                wl.marshalNewObject(vpMgr, 1u, XdgProtocolInterfaces.wpViewportInterface, 1u, args)
            }
        }
        conn.fractionalScaleManager?.let { fsMgr ->
            val fs = memScoped {
                val args = allocArray<ULongVar>(2)
                args[0] = 0uL
                args[1] = wlSurface.rawValue.toLong().toULong()
                wl.marshalNewObject(fsMgr, 1u, XdgProtocolInterfaces.wpFractionalScaleInterface, 1u, args)
            }
            if (fs != null) {
                fractionalScale = fs
                wl.proxyAddListener(fs, fractionalScaleListener, selfRef.asCPointer())
            }
        }

        xdgSurface = memScoped {
            val args = allocArray<ULongVar>(2)
            args[0] = 0uL
            args[1] = wlSurface.rawValue.toLong().toULong()
            wl.marshalNewObject(wmBase, 2u, XdgProtocolInterfaces.xdgSurfaceInterface, wl.proxyGetVersion(wmBase), args)
        } ?: error("Wayland xdg_wm_base.get_xdg_surface failed")
        wl.proxyAddListener(xdgSurface, xdgSurfaceListener, selfRef.asCPointer())

        xdgToplevel = memScoped {
            val args = allocArray<ULongVar>(1)
            args[0] = 0uL
            wl.marshalNewObject(xdgSurface, 1u, XdgProtocolInterfaces.xdgToplevelInterface, wl.proxyGetVersion(xdgSurface), args)
        } ?: error("Wayland xdg_surface.get_toplevel failed")
        wl.proxyAddListener(xdgToplevel, xdgToplevelListener, selfRef.asCPointer())

        // Request server-side decoration when decorated (client-side/none when undecorated)
        conn.decorationManager?.let { mgr ->
            val dec = memScoped {
                val args = allocArray<ULongVar>(2)
                args[0] = 0uL
                args[1] = xdgToplevel.rawValue.toLong().toULong()
                wl.marshalNewObject(mgr, 1u, XdgProtocolInterfaces.zxdgToplevelDecorationInterface, 1u, args)
            }
            if (dec != null) {
                decoration = dec
                wl.proxyAddListener(dec, decorationListener, selfRef.asCPointer())
                applyDecorationMode(!_undecorated)
            }
        }

        applyTitle(initialTitle)
        if (!_resizable) applySizeLimits()
        commitSurface()
        wl.displayRoundtrip(conn.display)
        if (!configured) {
            wl.displayRoundtrip(conn.display)
        }

        val preferSoftware = NativeDesktopPlatform.getEnv("COMPOSE_RENDER_API")
            ?.equals("SOFTWARE", ignoreCase = true) == true
        if (!preferSoftware && egl != null) {
            tryInitEgl(egl)
        }
    }

    private fun tryInitEgl(eglLib: WaylandEglLib) {
        try {
            val dpy = eglLib.eglGetPlatformDisplay?.invoke(EGL_PLATFORM_WAYLAND_KHR, conn.display, null)
                ?: eglLib.eglGetDisplay(conn.display)
                ?: return
            if (eglLib.eglInitialize(dpy, null, null) == 0) return

            val useDesktopGl = eglLib.eglBindAPI(EGL_OPENGL_API) != 0
            if (!useDesktopGl && eglLib.eglBindAPI(EGL_OPENGL_ES_API) == 0) {
                eglLib.eglTerminate(dpy)
                return
            }

            memScoped {
                val cfgAttribs = allocArray<IntVar>(15)
                cfgAttribs[0] = EGL_SURFACE_TYPE; cfgAttribs[1] = EGL_WINDOW_BIT
                cfgAttribs[2] = EGL_RED_SIZE; cfgAttribs[3] = 8
                cfgAttribs[4] = EGL_GREEN_SIZE; cfgAttribs[5] = 8
                cfgAttribs[6] = EGL_BLUE_SIZE; cfgAttribs[7] = 8
                cfgAttribs[8] = EGL_ALPHA_SIZE; cfgAttribs[9] = 8
                cfgAttribs[10] = EGL_STENCIL_SIZE; cfgAttribs[11] = 8
                cfgAttribs[12] = EGL_RENDERABLE_TYPE
                cfgAttribs[13] = if (useDesktopGl) EGL_OPENGL_BIT else EGL_OPENGL_ES2_BIT
                cfgAttribs[14] = EGL_NONE

                val configs = allocArray<CPointerVar<ByteVar>>(1)
                val numCfg = alloc<IntVar>()
                if (eglLib.eglChooseConfig(dpy, cfgAttribs, configs, 1, numCfg.ptr) == 0 || numCfg.value <= 0) {
                    eglLib.eglTerminate(dpy)
                    return
                }
                val config = configs[0] ?: return

                val ctxAttribs = allocArray<IntVar>(5)
                ctxAttribs[0] = EGL_CONTEXT_MAJOR_VERSION; ctxAttribs[1] = if (useDesktopGl) 3 else 2
                ctxAttribs[2] = EGL_CONTEXT_MINOR_VERSION; ctxAttribs[3] = if (useDesktopGl) 3 else 0
                ctxAttribs[4] = EGL_NONE

                val ctx = eglLib.eglCreateContext(dpy, config, null, ctxAttribs)
                    ?: eglLib.eglCreateContext(dpy, config, null, null)
                    ?: run { eglLib.eglTerminate(dpy); return }

                val eglWin = eglLib.eglWindowCreate(wlSurface, _contentSizePx.width, _contentSizePx.height)
                    ?: run {
                        eglLib.eglDestroyContext(dpy, ctx)
                        eglLib.eglTerminate(dpy)
                        return
                    }
                val surf = eglLib.eglCreateWindowSurface(dpy, config, eglWin, null)
                    ?: run {
                        eglLib.eglWindowDestroy(eglWin)
                        eglLib.eglDestroyContext(dpy, ctx)
                        eglLib.eglTerminate(dpy)
                        return
                    }

                if (eglLib.eglMakeCurrent(dpy, surf, surf, ctx) == 0) {
                    eglLib.eglDestroySurface(dpy, surf)
                    eglLib.eglWindowDestroy(eglWin)
                    eglLib.eglDestroyContext(dpy, ctx)
                    eglLib.eglTerminate(dpy)
                    return
                }

                eglLib.eglSwapInterval?.invoke(dpy, 0)
                val getProc = eglLib.eglGetProcAddress
                var assembled: GLAssembledInterface? = null
                val skiaCtx = if (getProc != null) {
                    try {
                        val iface = GLAssembledInterface.createFromNativePointers(
                            ctxPtr = getProc.rawValue,
                            fPtr = staticCFunction(::eglGetProcTrampoline).rawValue,
                        )
                        assembled = iface
                        DirectContext.makeGLWithInterface(iface)
                    } catch (_: Throwable) {
                        assembled?.close()
                        assembled = null
                        DirectContext.makeGL()
                    }
                } else {
                    DirectContext.makeGL()
                }
                eglDisplay = dpy
                eglContext = ctx
                eglSurface = surf
                wlEglWindow = eglWin
                glInterface = assembled
                directContext = skiaCtx
            }
        } catch (_: Throwable) {
            cleanupEgl()
        }
    }

    internal fun onSurfaceOutputEnter(output: COpaquePointer) {
        enteredOutputs.add(output.rawValue.toLong())
        if (fractionalScale120 == null) {
            recomputeScaleAndResize()
        }
    }

    internal fun onSurfaceOutputLeave(output: COpaquePointer) {
        enteredOutputs.remove(output.rawValue.toLong())
        if (fractionalScale120 == null) {
            recomputeScaleAndResize()
        }
    }

    internal fun onOutputRemoved(outputPtr: Long) {
        if (enteredOutputs.remove(outputPtr) && fractionalScale120 == null) {
            recomputeScaleAndResize()
        }
    }

    internal fun onOutputScaleUpdated() {
        if (fractionalScale120 == null) {
            recomputeScaleAndResize()
        }
    }

    internal fun onSurfacePreferredBufferScale(factor: Int) {
        if (factor <= 0) return
        preferredBufferScale = factor
        if (fractionalScale120 == null) {
            recomputeScaleAndResize()
        }
    }

    internal fun onFractionalScalePreferred(scale120: UInt) {
        if (scale120 == 0u) return
        if (fractionalScale120 == scale120) return
        fractionalScale120 = scale120
        recomputeScaleAndResize()
    }

    private fun recomputeScaleAndResize() {
        val f120 = fractionalScale120
        val newDensity = if (f120 != null) {
            fractionalScale120ToDensity(f120)
        } else {
            val intScale = preferredBufferScale ?: conn.maxOutputScaleFor(enteredOutputs)
            intScale.coerceAtLeast(1).toFloat()
        }

        val newPhysW = if (f120 != null) {
            scaleLogicalToPhysicalPx(_logicalSize.width, f120)
        } else {
            scaleLogicalToPhysicalPx(_logicalSize.width, newDensity)
        }
        val newPhysH = if (f120 != null) {
            scaleLogicalToPhysicalPx(_logicalSize.height, f120)
        } else {
            scaleLogicalToPhysicalPx(_logicalSize.height, newDensity)
        }

        val densityChanged = abs(newDensity - _density) > 0.0001f
        val sizeChanged = newPhysW != _contentSizePx.width || newPhysH != _contentSizePx.height
        _density = newDensity
        _contentSizePx = IntSize(newPhysW, newPhysH)

        if (!isDisposed) {
            applySurfaceScaling()
            wlEglWindow?.let { egl?.eglWindowResize?.invoke(it, newPhysW, newPhysH, 0, 0) }
            if (densityChanged) {
                applySizeLimits()
            }
            if (densityChanged || sizeChanged) {
                callbacks.onResized(newPhysW, newPhysH, _density)
                requestFrame()
            }
        }
    }

    private fun applySurfaceScaling() {
        val vp = viewport
        val f120 = fractionalScale120
        if (vp != null && f120 != null) {
            // Per fractional-scale-v1 spec: buffer scale must remain 1 when wp_viewport destination is used.
            if (conn.compositorVersion >= 3u) {
                memScoped {
                    val args = allocArray<ULongVar>(1)
                    args[0] = 1uL
                    wl.marshalNoReturn(wlSurface, 8u, args) // wl_surface::set_buffer_scale(1)
                }
            }
            memScoped {
                val args = allocArray<ULongVar>(2)
                args[0] = _logicalSize.width.coerceAtLeast(1).toUInt().toULong()
                args[1] = _logicalSize.height.coerceAtLeast(1).toUInt().toULong()
                wl.marshalNoReturn(vp, 2u, args) // wp_viewport::set_destination
            }
            viewportDestinationSet = true
        } else {
            if (vp != null && viewportDestinationSet) {
                memScoped {
                    val args = allocArray<ULongVar>(2)
                    args[0] = (-1).toUInt().toULong()
                    args[1] = (-1).toUInt().toULong()
                    wl.marshalNoReturn(vp, 2u, args) // unset destination
                }
                viewportDestinationSet = false
            }
            if (conn.compositorVersion >= 3u) {
                val intScale = _density.roundToInt().coerceAtLeast(1)
                memScoped {
                    val args = allocArray<ULongVar>(1)
                    args[0] = intScale.toUInt().toULong()
                    wl.marshalNoReturn(wlSurface, 8u, args) // wl_surface::set_buffer_scale
                }
            }
        }
    }

    internal fun onDecorationConfigure(mode: UInt) {
        serverDecorationMode = mode
    }

    internal fun onXdgSurfaceConfigure(surf: COpaquePointer, serial: UInt) {
        memScoped {
            val args = allocArray<ULongVar>(1)
            args[0] = serial.toULong()
            wl.marshalNoReturn(surf, 4u, args) // ack_configure
        }
        configured = true
        applySurfaceScaling()
        requestFrame()
    }

    internal fun onXdgToplevelConfigure(width: Int, height: Int, states: COpaquePointer?) {
        // Parse wl_array of uint32_t xdg_toplevel::state entries
        if (states != null) {
            // struct wl_array (LP64): offset 0 = size (size_t), offset 16 = data (void*)
            val arrPtr = states.reinterpret<ByteVar>()
            val byteSize = arrPtr.reinterpret<ULongVar>().pointed.value.toInt()
            val dataPtr = (arrPtr + 16)!!.reinterpret<CPointerVar<UIntVar>>().pointed.value
            if (byteSize >= 4 && dataPtr != null) {
                var isMaximized = false
                var isFullscreen = false
                var isActivated = false
                val count = byteSize / 4
                for (i in 0 until count) {
                    when (dataPtr[i]) {
                        XDG_TOPLEVEL_STATE_MAXIMIZED -> isMaximized = true
                        XDG_TOPLEVEL_STATE_FULLSCREEN -> isFullscreen = true
                        XDG_TOPLEVEL_STATE_ACTIVATED -> isActivated = true
                    }
                }
                val newPlacement = when {
                    isFullscreen -> WindowPlacement.Fullscreen
                    isMaximized -> WindowPlacement.Maximized
                    else -> WindowPlacement.Floating
                }
                val wasMinimized = _isMinimized
                if (isActivated && _isMinimized) {
                    _isMinimized = false
                }
                if (newPlacement != _placement || wasMinimized != _isMinimized) {
                    _placement = newPlacement
                    callbacks.onPlacementChanged(_placement, _isMinimized)
                }
            }
        }

        if (width > 0 && height > 0) {
            val newLogical = IntSize(width, height)
            val f120 = fractionalScale120
            val physW = if (f120 != null) scaleLogicalToPhysicalPx(width, f120) else scaleLogicalToPhysicalPx(width, _density)
            val physH = if (f120 != null) scaleLogicalToPhysicalPx(height, f120) else scaleLogicalToPhysicalPx(height, _density)
            _logicalSize = newLogical
            if (physW != _contentSizePx.width || physH != _contentSizePx.height) {
                _contentSizePx = IntSize(physW, physH)
                applySurfaceScaling()
                wlEglWindow?.let { egl?.eglWindowResize?.invoke(it, physW, physH, 0, 0) }
                callbacks.onResized(physW, physH, _density)
            }
        }
    }

    internal fun onXdgToplevelClose() {
        callbacks.onCloseRequested()
    }

    internal fun onFrameCallbackDone(cb: COpaquePointer?) {
        if (cb != null && cb == frameCallback) {
            wl.proxyDestroy(cb)
            frameCallback = null
        }
        if (needsFrame) {
            onWakeUp()
        }
    }

    internal fun setFocused(focused: Boolean) {
        _isFocused = focused
        callbacks.onFocusChanged(focused)
    }

    internal fun triggerNeedRender(frameTimeNanos: Long) {
        if (!isDisposed) {
            callbacks.onNeedRender(frameTimeNanos)
        }
    }

    override val nativeHandle: Long get() = wlSurface.rawValue.toLong()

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
            if (!isDisposed && value) {
                requestFrame()
            }
        }

    override var resizable: Boolean
        get() = _resizable
        set(value) {
            _resizable = value
            if (!isDisposed) applySizeLimits()
        }

    override var undecorated: Boolean
        get() = _undecorated
        set(value) {
            _undecorated = value
            if (!isDisposed) applyDecorationMode(!value)
        }

    override var alwaysOnTop: Boolean
        get() = _alwaysOnTop
        set(value) { _alwaysOnTop = value }

    override var enabled: Boolean
        get() = _enabled
        set(value) { _enabled = value }

    override var focusable: Boolean
        get() = _focusable
        set(value) { _focusable = value }

    override var darkTitleBar: Boolean
        get() = _darkTitleBar
        set(value) { _darkTitleBar = value }

    override var minimumSizePx: IntSize?
        get() = _minimumSizePx
        set(value) {
            _minimumSizePx = value
            if (!isDisposed) applySizeLimits()
        }

    override var maximumSizePx: IntSize?
        get() = _maximumSizePx
        set(value) {
            _maximumSizePx = value
            if (!isDisposed) applySizeLimits()
        }

    override val isFocused: Boolean get() = _isFocused

    override var placement: WindowPlacement
        get() = _placement
        set(value) {
            if (_placement == value || isDisposed) return
            val old = _placement
            _placement = value
            if (old == WindowPlacement.Fullscreen) {
                wl.marshalNoReturn(xdgToplevel, 12u, null) // unset_fullscreen
            } else if (old == WindowPlacement.Maximized) {
                wl.marshalNoReturn(xdgToplevel, 10u, null) // unset_maximized
            }
            when (value) {
                WindowPlacement.Fullscreen -> memScoped {
                    val args = allocArray<ULongVar>(1)
                    args[0] = 0uL
                    wl.marshalNoReturn(xdgToplevel, 11u, args) // set_fullscreen(null)
                }
                WindowPlacement.Maximized -> wl.marshalNoReturn(xdgToplevel, 9u, null) // set_maximized
                WindowPlacement.Floating -> Unit
            }
            wl.displayFlush(conn.display)
        }

    override var isMinimized: Boolean
        get() = _isMinimized
        set(value) {
            _isMinimized = value
            if (!isDisposed && value) {
                wl.marshalNoReturn(xdgToplevel, 13u, null) // set_minimized
                wl.displayFlush(conn.display)
            }
        }

    override val contentSizePx: IntSize get() = _contentSizePx
    override val density: Float get() = _density

    override var positionPx: IntOffset
        get() = _positionPx
        set(value) { _positionPx = value }

    override fun setSizePx(width: Int, height: Int) {
        val clamped = clampSizeToLimits(width, height, _minimumSizePx, _maximumSizePx)
        _contentSizePx = clamped
        _logicalSize = IntSize(
            (clamped.width / _density).roundToInt().coerceAtLeast(1),
            (clamped.height / _density).roundToInt().coerceAtLeast(1),
        )
        if (!isDisposed) {
            applySurfaceScaling()
            wlEglWindow?.let { egl?.eglWindowResize?.invoke(it, clamped.width, clamped.height, 0, 0) }
            if (!_resizable) applySizeLimits()
            requestFrame()
        }
    }

    override fun requestFocus() = Unit
    override fun toFront() = Unit

    override fun startDragMove() {
        if (isDisposed) return
        val seat = conn.seat ?: return
        memScoped {
            val args = allocArray<ULongVar>(2)
            args[0] = seat.rawValue.toLong().toULong()
            args[1] = conn.lastInputSerial.toULong()
            wl.marshalNoReturn(xdgToplevel, 5u, args) // xdg_toplevel::move
            wl.displayFlush(conn.display)
        }
    }

    override fun setPointerIcon(pointerIcon: PointerIcon) {
        currentPointerIcon = pointerIcon
        if (!isDisposed) {
            conn.setPointerIconForWindow(this, pointerIcon)
        }
    }

    override fun setImeCursorRect(x: Int, y: Int, width: Int, height: Int) {
        if (isDisposed) return
        val d = _density.coerceAtLeast(0.25f)
        val lx = (x / d).roundToInt()
        val ly = (y / d).roundToInt()
        val lw = (width / d).roundToInt().coerceAtLeast(1)
        val lh = (height / d).roundToInt().coerceAtLeast(1)
        lastImeRectLogical = intArrayOf(lx, ly, lw, lh)
        conn.updateImeCursorRect(this, lx, ly, lw, lh)
    }

    override fun endComposition() {
        if (!isDisposed) {
            conn.resetImeComposition(this)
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
        if (!configured) {
            wl.displayRoundtrip(conn.display)
            if (!configured) return
        }
        val safeW = _contentSizePx.width.coerceAtLeast(1)
        val safeH = _contentSizePx.height.coerceAtLeast(1)

        // Schedule VSync frame callback
        if (frameCallback == null) {
            val cb = memScoped {
                val args = allocArray<ULongVar>(1)
                args[0] = 0uL
                wl.marshalNewObject(wlSurface, 3u, wl.wlCallbackInterface, 1u, args)
            }
            if (cb != null) {
                frameCallback = cb
                wl.proxyAddListener(cb, frameCallbackListener, selfRef.asCPointer())
            }
        }

        val ctx = directContext
        val eglLib = egl
        val dpy = eglDisplay
        val eSurf = eglSurface
        val eCtx = eglContext
        if (ctx != null && eglLib != null && dpy != null && eSurf != null && eCtx != null) {
            try {
                renderEgl(ctx, eglLib, dpy, eSurf, eCtx, safeW, safeH, draw, onSnapshot)
                return
            } catch (_: Throwable) {
                cleanupEgl()
            }
        }
        renderShm(safeW, safeH, draw, onSnapshot)
    }

    private fun renderEgl(
        ctx: DirectContext,
        eglLib: WaylandEglLib,
        dpy: COpaquePointer,
        eSurf: COpaquePointer,
        eCtx: COpaquePointer,
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
    ) {
        if (eglLib.eglMakeCurrent(dpy, eSurf, eSurf, eCtx) == 0) return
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
        applySurfaceScaling()
        eglLib.eglSwapBuffers(dpy, eSurf)
    }

    private fun renderShm(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
    ) {
        val shmProxy = conn.shm ?: return
        val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB)
        if (shmSurface == null || surfaceWidth != width || surfaceHeight != height) {
            shmSurface?.close()
            shmBitmap?.close()
            shmSurface = Surface.makeRaster(info)
            shmBitmap = Bitmap().apply { allocPixels(info) }
            surfaceWidth = width
            surfaceHeight = height
        }
        val surf = shmSurface ?: return
        val bmp = shmBitmap ?: return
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

        val stride = width * 4
        val byteSize = stride * height
        if (!surf.readPixels(bmp, 0, 0)) return
        val pixels = bmp.readPixels(info, stride, 0, 0) ?: return

        val shmPath = "/dev/shm/compose-wl-${getpid()}-${LinuxClock.monotonicTimeNanos()}"
        val fd = open(shmPath, O_RDWR or O_CREAT or O_EXCL, 0x180) // 0600
        if (fd < 0) return
        unlink(shmPath)
        if (ftruncate(fd, byteSize.toLong()) != 0) {
            close(fd)
            return
        }
        val mapped = mmap(null, byteSize.toULong(), PROT_READ or PROT_WRITE, MAP_SHARED, fd, 0)
        if (mapped == null || mapped == MAP_FAILED) {
            close(fd)
            return
        }
        pixels.usePinned { pinned ->
            memcpy(mapped, pinned.addressOf(0), pixels.size.toULong())
        }
        munmap(mapped, byteSize.toULong())

        // wl_shm::create_pool (opcode 0: new_id, fd, size)
        val pool = memScoped {
            val args = allocArray<ULongVar>(3)
            args[0] = 0uL
            args[1] = fd.toUInt().toULong()
            args[2] = byteSize.toULong()
            wl.marshalNewObject(shmProxy, 0u, wl.wlShmPoolInterface, 1u, args)
        }
        close(fd)
        if (pool == null) return

        // wl_shm_pool::create_buffer (opcode 0: new_id, offset, width, height, stride, format)
        val buffer = memScoped {
            val args = allocArray<ULongVar>(6)
            args[0] = 0uL
            args[1] = 0uL
            args[2] = width.toULong()
            args[3] = height.toULong()
            args[4] = stride.toULong()
            args[5] = WL_SHM_FORMAT_ARGB8888.toULong()
            wl.marshalNewObject(pool, 0u, wl.wlBufferInterface, 1u, args)
        }
        // Destroy pool immediately (buffer holds reference)
        wl.marshalNoReturn(pool, 1u, null, destroy = true)
        if (buffer == null) return

        applySurfaceScaling()

        // wl_surface::attach (opcode 1: buffer, x=0, y=0)
        memScoped {
            val attachArgs = allocArray<ULongVar>(3)
            attachArgs[0] = buffer.rawValue.toLong().toULong()
            attachArgs[1] = 0uL
            attachArgs[2] = 0uL
            wl.marshalNoReturn(wlSurface, 1u, attachArgs)

            // Prefer wl_surface::damage_buffer (v4+, opcode 9) over wl_surface::damage (opcode 2)
            val dmgArgs = allocArray<ULongVar>(4)
            dmgArgs[0] = 0uL
            dmgArgs[1] = 0uL
            if (conn.compositorVersion >= 4u) {
                dmgArgs[2] = width.toULong()
                dmgArgs[3] = height.toULong()
                wl.marshalNoReturn(wlSurface, 9u, dmgArgs)
            } else {
                dmgArgs[2] = _logicalSize.width.coerceAtLeast(1).toULong()
                dmgArgs[3] = _logicalSize.height.coerceAtLeast(1).toULong()
                wl.marshalNoReturn(wlSurface, 2u, dmgArgs)
            }
        }
        commitSurface()
        wl.marshalNoReturn(buffer, 0u, null, destroy = true)
        wl.displayFlush(conn.display)
    }

    private fun applyTitle(newTitle: String) = memScoped {
        val args = allocArray<ULongVar>(1)
        args[0] = newTitle.cstr.ptr.rawValue.toLong().toULong()
        wl.marshalNoReturn(xdgToplevel, 2u, args) // set_title
        wl.displayFlush(conn.display)
    }

    private fun applyDecorationMode(serverSide: Boolean) {
        val dec = decoration ?: return
        memScoped {
            val args = allocArray<ULongVar>(1)
            args[0] = if (serverSide) 2uL else 1uL // 2 = server_side, 1 = client_side
            wl.marshalNoReturn(dec, 2u, args) // set_mode
            wl.displayFlush(conn.display)
        }
    }

    private fun applySizeLimits() = memScoped {
        val d = _density.coerceAtLeast(0.25f)
        val minW: Int
        val minH: Int
        val maxW: Int
        val maxH: Int
        if (!_resizable) {
            minW = _logicalSize.width.coerceAtLeast(1)
            minH = _logicalSize.height.coerceAtLeast(1)
            maxW = minW
            maxH = minH
        } else {
            minW = _minimumSizePx?.let { (it.width / d).roundToInt().coerceAtLeast(1) } ?: 0
            minH = _minimumSizePx?.let { (it.height / d).roundToInt().coerceAtLeast(1) } ?: 0
            maxW = _maximumSizePx?.let { (it.width / d).roundToInt().coerceAtLeast(if (minW > 0) minW else 1) } ?: 0
            maxH = _maximumSizePx?.let { (it.height / d).roundToInt().coerceAtLeast(if (minH > 0) minH else 1) } ?: 0
        }

        val minArgs = allocArray<ULongVar>(2)
        minArgs[0] = minW.toUInt().toULong()
        minArgs[1] = minH.toUInt().toULong()
        wl.marshalNoReturn(xdgToplevel, 8u, minArgs) // set_min_size

        val maxArgs = allocArray<ULongVar>(2)
        maxArgs[0] = maxW.toUInt().toULong()
        maxArgs[1] = maxH.toUInt().toULong()
        wl.marshalNoReturn(xdgToplevel, 7u, maxArgs) // set_max_size
        wl.displayFlush(conn.display)
    }

    private fun commitSurface() {
        wl.marshalNoReturn(wlSurface, 6u, null) // wl_surface::commit
    }

    override fun showErrorDialog(title: String, message: String) {
        println("[$title] $message")
    }

    override fun dispose() {
        if (isDisposed) return
        isDisposed = true
        needsFrame = false
        cleanupEgl()
        shmSurface?.close()
        shmSurface = null
        shmBitmap?.close()
        shmBitmap = null
        frameCallback?.let { wl.proxyDestroy(it) }
        frameCallback = null
        fractionalScale?.let { wl.marshalNoReturn(it, 0u, null, destroy = true) }
        fractionalScale = null
        viewport?.let { wl.marshalNoReturn(it, 0u, null, destroy = true) }
        viewport = null
        decoration?.let { wl.marshalNoReturn(it, 0u, null, destroy = true) }
        decoration = null
        conn.unregisterWindow(wlSurface)
        wl.marshalNoReturn(xdgToplevel, 0u, null, destroy = true)
        wl.marshalNoReturn(xdgSurface, 0u, null, destroy = true)
        wl.marshalNoReturn(wlSurface, 0u, null, destroy = true)
        wl.displayFlush(conn.display)
        selfRef.dispose()
    }

    private fun cleanupEgl() {
        gpuSurface?.close()
        gpuSurface = null
        renderTarget?.close()
        renderTarget = null
        directContext?.abandon()
        directContext?.close()
        directContext = null
        glInterface?.close()
        glInterface = null
        val eglLib = egl
        val dpy = eglDisplay
        if (eglLib != null && dpy != null) {
            eglLib.eglMakeCurrent(dpy, null, null, null)
            eglSurface?.let { eglLib.eglDestroySurface(dpy, it) }
            eglContext?.let { eglLib.eglDestroyContext(dpy, it) }
            wlEglWindow?.let { eglLib.eglWindowDestroy(it) }
            eglLib.eglTerminate(dpy)
        }
        eglSurface = null
        eglContext = null
        wlEglWindow = null
        eglDisplay = null
    }
}
