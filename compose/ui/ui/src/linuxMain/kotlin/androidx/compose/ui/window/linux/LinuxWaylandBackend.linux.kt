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
import platform.posix.MAP_FAILED
import platform.posix.MAP_PRIVATE
import platform.posix.MAP_SHARED
import platform.posix.O_CREAT
import platform.posix.O_EXCL
import platform.posix.O_RDWR
import platform.posix.PROT_READ
import platform.posix.PROT_WRITE
import platform.posix.RTLD_LAZY
import platform.posix.RTLD_LOCAL
import platform.posix.close
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.ftruncate
import platform.posix.getpid
import platform.posix.memcpy
import platform.posix.memset
import platform.posix.mmap
import platform.posix.munmap
import platform.posix.open
import platform.posix.unlink

private const val GR_GL_RGBA8: Int = 0x8058
private const val WL_MARSHAL_FLAG_DESTROY: UInt = 1u
private const val WL_SHM_FORMAT_ARGB8888: UInt = 0u
private const val WL_SHM_FORMAT_XRGB8888: UInt = 1u

// Linux input event button codes
private const val BTN_LEFT: UInt = 0x110u
private const val BTN_RIGHT: UInt = 0x111u
private const val BTN_MIDDLE: UInt = 0x112u
private const val BTN_SIDE: UInt = 0x113u
private const val BTN_EXTRA: UInt = 0x114u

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
 * Self-contained Wayland wire-protocol definitions for xdg-shell and xdg-decoration-unstable-v1.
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

        xdgWmBaseInterface = wmBase
        xdgSurfaceInterface = xdgSurf
        xdgToplevelInterface = xdgTop
        zxdgDecorationManagerInterface = decMgr
        zxdgToplevelDecorationInterface = topDec

        val nullTypes = allocPtrArray(null, null, null, null, null)
        val getXdgSurfTypes = allocPtrArray(xdgSurf, wl.wlSurfaceInterface)
        val getTopTypes = allocPtrArray(xdgTop)
        val setParentTypes = allocPtrArray(xdgTop)
        val moveTypes = allocPtrArray(wl.wlSeatInterface, null)
        val getDecTypes = allocPtrArray(topDec, xdgTop)

        // xdg_wm_base requests (4): destroy, create_positioner, get_xdg_surface, pong
        val wmBaseReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("create_positioner", "n", nullTypes),
            Triple("get_xdg_surface", "no", getXdgSurfTypes),
            Triple("pong", "u", nullTypes),
        )
        // xdg_wm_base events (1): ping
        val wmBaseEvs = allocMessages(
            Triple("ping", "u", nullTypes),
        )
        fillInterface(wmBase, "xdg_wm_base", 2, 4, wmBaseReqs, 1, wmBaseEvs)

        // xdg_surface requests (5): destroy, get_toplevel, get_popup, set_window_geometry, ack_configure
        val xdgSurfReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("get_toplevel", "n", getTopTypes),
            Triple("get_popup", "n?oo", nullTypes),
            Triple("set_window_geometry", "iiii", nullTypes),
            Triple("ack_configure", "u", nullTypes),
        )
        // xdg_surface events (1): configure
        val xdgSurfEvs = allocMessages(
            Triple("configure", "u", nullTypes),
        )
        fillInterface(xdgSurf, "xdg_surface", 2, 5, xdgSurfReqs, 1, xdgSurfEvs)

        // xdg_toplevel requests (14)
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
            Triple("set_fullscreen", "?o", nullTypes),
            Triple("unset_fullscreen", "", nullTypes),
            Triple("set_minimized", "", nullTypes),
        )
        // xdg_toplevel events (2): configure, close
        val xdgTopEvs = allocMessages(
            Triple("configure", "iia", nullTypes),
            Triple("close", "", nullTypes),
        )
        fillInterface(xdgTop, "xdg_toplevel", 2, 14, xdgTopReqs, 2, xdgTopEvs)

        // zxdg_decoration_manager_v1
        val decMgrReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("get_toplevel_decoration", "no", getDecTypes),
        )
        fillInterface(decMgr, "zxdg_decoration_manager_v1", 1, 2, decMgrReqs, 0, null)

        // zxdg_toplevel_decoration_v1
        val topDecReqs = allocMessages(
            Triple("destroy", "", nullTypes),
            Triple("unset_mode", "", nullTypes),
            Triple("set_mode", "u", nullTypes),
        )
        val topDecEvs = allocMessages(
            Triple("configure", "u", nullTypes),
        )
        fillInterface(topDec, "zxdg_toplevel_decoration_v1", 1, 3, topDecReqs, 1, topDecEvs)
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
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") registry: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") name: UInt,
) = Unit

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

private fun wlPointerFrameCb(@Suppress("UNUSED_PARAMETER") data: COpaquePointer?, @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?) = Unit
private fun wlPointerAxisSourceCb(@Suppress("UNUSED_PARAMETER") data: COpaquePointer?, @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?, @Suppress("UNUSED_PARAMETER") source: UInt) = Unit
private fun wlPointerAxisStopCb(@Suppress("UNUSED_PARAMETER") data: COpaquePointer?, @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?, @Suppress("UNUSED_PARAMETER") time: UInt, @Suppress("UNUSED_PARAMETER") axis: UInt) = Unit
private fun wlPointerAxisDiscreteCb(@Suppress("UNUSED_PARAMETER") data: COpaquePointer?, @Suppress("UNUSED_PARAMETER") pointer: COpaquePointer?, @Suppress("UNUSED_PARAMETER") axis: UInt, @Suppress("UNUSED_PARAMETER") discrete: Int) = Unit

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
    @Suppress("UNUSED_PARAMETER") data: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") decoration: COpaquePointer?,
    @Suppress("UNUSED_PARAMETER") mode: UInt,
) = Unit

internal class LinuxWaylandConnection private constructor(
    internal val wl: WaylandLib,
    internal val egl: WaylandEglLib?,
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

    internal var compositor: COpaquePointer? = null
    internal var shm: COpaquePointer? = null
    internal var seat: COpaquePointer? = null
    internal var xdgWmBase: COpaquePointer? = null
    internal var decorationManager: COpaquePointer? = null

    private var wlPointer: COpaquePointer? = null
    private var wlKeyboard: COpaquePointer? = null
    private var hoveredWindow: LinuxWaylandWindow? = null
    private var focusedWindow: LinuxWaylandWindow? = null
    private var lastPointerPos: Offset = Offset.Zero
    private var lastPointerButtons: PointerButtons = PointerButtons()
    private var lastModifiers: PointerKeyboardModifiers = PointerKeyboardModifiers()
    internal var lastInputSerial: UInt = 0u

    private val registryListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(2)
    private val wmBaseListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)
    private val seatListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(2)
    private val pointerListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(9)
    private val keyboardListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(6)

    init {
        XdgProtocolInterfaces.ensureInitialized(wl)
        xkbContext = xkbApi?.xkbContextNew?.invoke(0)

        registryListener[0] = staticCFunction(::wlRegistryGlobalCb).reinterpret()
        registryListener[1] = staticCFunction(::wlRegistryGlobalRemoveCb).reinterpret()
        wmBaseListener[0] = staticCFunction(::xdgWmBasePingCb).reinterpret()
        seatListener[0] = staticCFunction(::wlSeatCapabilitiesCb).reinterpret()
        seatListener[1] = staticCFunction(::wlSeatNameCb).reinterpret()

        pointerListener[0] = staticCFunction(::wlPointerEnterCb).reinterpret()
        pointerListener[1] = staticCFunction(::wlPointerLeaveCb).reinterpret()
        pointerListener[2] = staticCFunction(::wlPointerMotionCb).reinterpret()
        pointerListener[3] = staticCFunction(::wlPointerButtonCb).reinterpret()
        pointerListener[4] = staticCFunction(::wlPointerAxisCb).reinterpret()
        pointerListener[5] = staticCFunction(::wlPointerFrameCb).reinterpret()
        pointerListener[6] = staticCFunction(::wlPointerAxisSourceCb).reinterpret()
        pointerListener[7] = staticCFunction(::wlPointerAxisStopCb).reinterpret()
        pointerListener[8] = staticCFunction(::wlPointerAxisDiscreteCb).reinterpret()

        keyboardListener[0] = staticCFunction(::wlKeyboardKeymapCb).reinterpret()
        keyboardListener[1] = staticCFunction(::wlKeyboardEnterCb).reinterpret()
        keyboardListener[2] = staticCFunction(::wlKeyboardLeaveCb).reinterpret()
        keyboardListener[3] = staticCFunction(::wlKeyboardKeyCb).reinterpret()
        keyboardListener[4] = staticCFunction(::wlKeyboardModifiersCb).reinterpret()
        keyboardListener[5] = staticCFunction(::wlKeyboardRepeatInfoCb).reinterpret()

        // wl_display::get_registry (opcode 1, args: [new_id])
        val registry = memScoped {
            val args = allocArray<ULongVar>(1)
            args[0] = 0uL
            wl.marshalNewObject(display, 1u, wl.wlRegistryInterface, 1u, args)
        }
        if (registry != null) {
            wl.proxyAddListener(registry, registryListener, selfRef.asCPointer())
            wl.displayRoundtrip(display)
            wl.displayRoundtrip(display)
        }

        dispatcher.registerDisplaySource(this)
    }

    internal fun onRegistryGlobal(registry: COpaquePointer, name: UInt, iface: String, version: UInt) {
        when (iface) {
            "wl_compositor" -> {
                compositor = bindGlobal(registry, name, iface, wl.wlCompositorInterface, minOf(version, 4u))
            }
            "wl_shm" -> {
                shm = bindGlobal(registry, name, iface, wl.wlShmInterface, 1u)
            }
            "wl_seat" -> {
                val bound = bindGlobal(registry, name, iface, wl.wlSeatInterface, minOf(version, 5u))
                if (bound != null) {
                    seat = bound
                    wl.proxyAddListener(bound, seatListener, selfRef.asCPointer())
                }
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

    internal fun onSeatCapabilities(seatProxy: COpaquePointer, caps: UInt) {
        val hasPointer = (caps and 1u) != 0u
        val hasKeyboard = (caps and 2u) != 0u
        if (hasPointer && wlPointer == null) {
            val ptr = memScoped {
                val args = allocArray<ULongVar>(1)
                args[0] = 0uL
                wl.marshalNewObject(seatProxy, 0u, wl.wlPointerInterface, wl.proxyGetVersion(seatProxy), args)
            }
            if (ptr != null) {
                wlPointer = ptr
                wl.proxyAddListener(ptr, pointerListener, selfRef.asCPointer())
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

    internal fun onPointerEnter(serial: UInt, surface: COpaquePointer?, x: Float, y: Float) {
        lastInputSerial = serial
        val win = surface?.rawValue?.toLong()?.let { windowsBySurface[it] } ?: return
        hoveredWindow = win
        lastPointerPos = Offset(x * win.density, y * win.density)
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
        val composeBtn = when (button) {
            BTN_LEFT -> PointerButton.Primary
            BTN_RIGHT -> PointerButton.Secondary
            BTN_MIDDLE -> PointerButton.Tertiary
            BTN_SIDE -> PointerButton.Back
            BTN_EXTRA -> PointerButton.Forward
            else -> return
        }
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
        val win = hoveredWindow ?: return
        // Wayland axis: 0 = vertical (positive = down), 1 = horizontal (positive = right).
        // Scale 10 wl_fixed units ~= 1 scroll step.
        val step = value / 10f
        val delta = if (axis == 0u) Offset(0f, step) else Offset(step, 0f)
        win.callbacks.onPointerEvent(
            eventType = PointerEventType.Scroll,
            positionPx = lastPointerPos,
            scrollDelta = delta,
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
        val (composeKey, codePoint) = if (api != null && st != null) {
            val sym = api.xkbStateKeyGetOneSym(st, xkbCode)
            val utf32 = if (pressed) api.xkbStateKeyGetUtf32(st, xkbCode).toInt() else 0
            mapXkbKeysymToComposeKey(sym) to utf32
        } else {
            mapEvdevKeycodeToComposeKey(evdevKey.toInt()) to 0
        }
        win.callbacks.onKeyEvent(
            createLinuxKeyEvent(
                key = composeKey,
                type = if (pressed) KeyEventType.KeyDown else KeyEventType.KeyUp,
                codePoint = codePoint,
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

    fun createWindow(
        title: String,
        widthPx: Int,
        heightPx: Int,
        undecorated: Boolean,
        transparent: Boolean,
        resizable: Boolean,
        callbacks: NativeWindowCallbacks,
    ): LinuxWaylandWindow {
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
    }

    override fun flushBeforePoll() {
        wl.displayFlush(display)
    }

    override fun processPendingEvents() {
        wl.displayDispatchPending(display)
        if (wl.displayPrepareRead(display) == 0) {
            wl.displayFlush(display)
            wl.displayReadEvents(display)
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
            val conn = LinuxWaylandConnection(wl, egl, display, dispatcher)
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
    private val conn: LinuxWaylandConnection,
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
    private var frameCallback: COpaquePointer? = null

    private val xdgSurfaceListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)
    private val xdgToplevelListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(2)
    private val frameCallbackListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)
    private val decorationListener = nativeHeap.allocArray<CPointerVar<ByteVar>>(1)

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

    private var _title = initialTitle
    private var _visible = true
    private var _resizable = resizable
    private var _undecorated = undecorated
    private var _alwaysOnTop = false
    private var _enabled = true
    private var _focusable = true
    private var _darkTitleBar = false
    private var _minimumSizePx: IntSize? = null
    private var _isFocused = true
    private var _placement = WindowPlacement.Floating
    private var _isMinimized = false
    private var _contentSizePx = IntSize(initialWidthPx.coerceAtLeast(1), initialHeightPx.coerceAtLeast(1))
    private var _positionPx = IntOffset.Zero
    private var _density = 1f

    init {
        val comp = conn.compositor ?: error("Wayland wl_compositor unavailable")
        val wmBase = conn.xdgWmBase ?: error("Wayland xdg_wm_base unavailable")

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

        // Request server-side decoration when decorated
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
        commitSurface()
        wl.displayRoundtrip(conn.display)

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

    internal fun onXdgSurfaceConfigure(surf: COpaquePointer, serial: UInt) {
        memScoped {
            val args = allocArray<ULongVar>(1)
            args[0] = serial.toULong()
            wl.marshalNoReturn(surf, 4u, args) // ack_configure
        }
        configured = true
        requestFrame()
    }

    internal fun onXdgToplevelConfigure(width: Int, height: Int, @Suppress("UNUSED_PARAMETER") states: COpaquePointer?) {
        if (width > 0 && height > 0 && (width != _contentSizePx.width || height != _contentSizePx.height)) {
            _contentSizePx = IntSize(width, height)
            wlEglWindow?.let { egl?.eglWindowResize?.invoke(it, width, height, 0, 0) }
            callbacks.onResized(width, height, _density)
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

    override var maximumSizePx: IntSize? = null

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
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        _contentSizePx = IntSize(safeW, safeH)
        wlEglWindow?.let { egl?.eglWindowResize?.invoke(it, safeW, safeH, 0, 0) }
        if (!_resizable) applySizeLimits()
        requestFrame()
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

    override fun setPointerIcon(pointerIcon: PointerIcon) = Unit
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
        if (isDisposed || !configured) return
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
            args[1] = fd.toULong()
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

        // wl_surface::attach (opcode 1: buffer, x=0, y=0)
        memScoped {
            val attachArgs = allocArray<ULongVar>(3)
            attachArgs[0] = buffer.rawValue.toLong().toULong()
            attachArgs[1] = 0uL
            attachArgs[2] = 0uL
            wl.marshalNoReturn(wlSurface, 1u, attachArgs)

            // wl_surface::damage (opcode 2: x=0, y=0, width, height)
            val dmgArgs = allocArray<ULongVar>(4)
            dmgArgs[0] = 0uL
            dmgArgs[1] = 0uL
            dmgArgs[2] = width.toULong()
            dmgArgs[3] = height.toULong()
            wl.marshalNoReturn(wlSurface, 2u, dmgArgs)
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
            args[0] = if (serverSide) 2uL else 1uL
            wl.marshalNoReturn(dec, 2u, args) // set_mode
            wl.displayFlush(conn.display)
        }
    }

    private fun applySizeLimits() = memScoped {
        val minW = if (!_resizable) _contentSizePx.width else (_minimumSizePx?.width ?: 0)
        val minH = if (!_resizable) _contentSizePx.height else (_minimumSizePx?.height ?: 0)
        val minArgs = allocArray<ULongVar>(2)
        minArgs[0] = minW.toULong()
        minArgs[1] = minH.toULong()
        wl.marshalNoReturn(xdgToplevel, 8u, minArgs) // set_min_size

        val maxArgs = allocArray<ULongVar>(2)
        maxArgs[0] = if (!_resizable) _contentSizePx.width.toULong() else 0uL
        maxArgs[1] = if (!_resizable) _contentSizePx.height.toULong() else 0uL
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
