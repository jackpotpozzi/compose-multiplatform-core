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

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.COpaquePointerVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
import org.jetbrains.skia.BackendRenderTarget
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
import org.jetbrains.skiko.NativeWin32Direct3DContext
import org.jetbrains.skiko.Win32Direct3DGpuPreference
import org.jetbrains.skiko.Win32Direct3DPresentResult
import platform.opengl32.GL_RENDERER
import platform.opengl32.GL_VENDOR
import platform.opengl32.glGetString
import platform.windows.BITMAPINFO
import platform.windows.BITMAPINFOHEADER
import platform.windows.BI_RGB
import platform.windows.BitBlt
import platform.windows.ChoosePixelFormat
import platform.windows.CreateCompatibleDC
import platform.windows.CreateDIBSection
import platform.windows.CreateWindowExW
import platform.windows.DIB_RGB_COLORS
import platform.windows.DefWindowProcW
import platform.windows.DeleteDC
import platform.windows.DeleteObject
import platform.windows.DestroyWindow
import platform.windows.GdiFlush
import platform.windows.GetDC
import platform.windows.GetModuleHandleW
import platform.windows.HBITMAP
import platform.windows.HDC
import platform.windows.HGDIOBJ
import platform.windows.HGLRC
import platform.windows.HWND
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.PFD_DOUBLEBUFFER
import platform.windows.PFD_DRAW_TO_WINDOW
import platform.windows.PFD_MAIN_PLANE
import platform.windows.PFD_SUPPORT_OPENGL
import platform.windows.PFD_TYPE_RGBA
import platform.windows.PIXELFORMATDESCRIPTOR
import platform.windows.RegisterClassExW
import platform.windows.ReleaseDC
import platform.windows.SRCCOPY
import platform.windows.SelectObject
import platform.windows.SetPixelFormat
import platform.windows.SwapBuffers
import platform.windows.UINT
import platform.windows.WNDCLASSEXW
import platform.windows.WPARAM
import platform.windows.wglCreateContext
import platform.windows.wglDeleteContext
import platform.windows.wglGetCurrentContext
import platform.windows.wglGetCurrentDC
import platform.windows.wglGetProcAddress
import platform.windows.wglMakeCurrent

private const val GR_GL_RGBA8: Int = 0x8058

private const val WGL_DRAW_TO_WINDOW_ARB = 0x2001
private const val WGL_ACCELERATION_ARB = 0x2003
private const val WGL_SUPPORT_OPENGL_ARB = 0x2010
private const val WGL_DOUBLE_BUFFER_ARB = 0x2011
private const val WGL_PIXEL_TYPE_ARB = 0x2013
private const val WGL_COLOR_BITS_ARB = 0x2014
private const val WGL_ALPHA_BITS_ARB = 0x201B
private const val WGL_DEPTH_BITS_ARB = 0x2022
private const val WGL_STENCIL_BITS_ARB = 0x2023
private const val WGL_FULL_ACCELERATION_ARB = 0x2027
private const val WGL_TYPE_RGBA_ARB = 0x202B

private const val WGL_CONTEXT_MAJOR_VERSION_ARB = 0x2091
private const val WGL_CONTEXT_MINOR_VERSION_ARB = 0x2092
private const val WGL_CONTEXT_PROFILE_MASK_ARB = 0x9126
private const val WGL_CONTEXT_CORE_PROFILE_BIT_ARB = 0x00000001
private const val WGL_CONTEXT_COMPATIBILITY_PROFILE_BIT_ARB = 0x00000002

private typealias WglChoosePixelFormatArbFn = CPointer<CFunction<(
    HDC?,
    CPointer<IntVar>?,
    CPointer<FloatVar>?,
    UInt,
    CPointer<IntVar>?,
    CPointer<UIntVar>?,
) -> Int>>

private typealias WglCreateContextAttribsArbFn = CPointer<CFunction<(
    HDC?,
    HGLRC?,
    CPointer<IntVar>?,
) -> HGLRC?>>

private typealias WglSwapIntervalExtFn = CPointer<CFunction<(Int) -> Int>>

internal enum class Win32RenderApi {
    AUTO,
    DIRECT3D,
    OPENGL,
    SOFTWARE,
}

internal fun parseWin32RenderApi(raw: String?): Win32RenderApi {
    return when (raw?.trim()?.uppercase()) {
        null, "", "AUTO" -> Win32RenderApi.AUTO
        "DIRECT3D", "D3D", "D3D12" -> Win32RenderApi.DIRECT3D
        "OPENGL", "GL" -> Win32RenderApi.OPENGL
        "SOFTWARE", "SW" -> Win32RenderApi.SOFTWARE
        else -> Win32RenderApi.AUTO
    }
}

internal class Win32RendererFailureException(message: String, cause: Throwable? = null) :
    RuntimeException(message, cause)

internal interface Win32SurfaceRenderer {
    val isGpuAccelerated: Boolean
    val apiName: String

    fun render(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)? = null,
        swapInterval: Int = 0,
    )

    fun dispose()
}

internal fun createWin32SurfaceRenderer(
    hwnd: HWND,
    initialWidth: Int,
    initialHeight: Int,
    renderApi: Win32RenderApi = Win32RenderApi.AUTO,
    transparent: Boolean = false,
): Win32SurfaceRenderer {
    return when (renderApi) {
        Win32RenderApi.SOFTWARE -> Win32SoftwareRenderer(hwnd, transparent)
        Win32RenderApi.OPENGL -> {
            tryCreateWin32OpenGLRenderer(hwnd, transparent)
                ?: Win32SoftwareRenderer(hwnd, transparent)
        }
        Win32RenderApi.AUTO, Win32RenderApi.DIRECT3D -> {
            tryCreateWin32Direct3DRenderer(hwnd, initialWidth, initialHeight, transparent)
                ?: tryCreateWin32OpenGLRenderer(hwnd, transparent)
                ?: Win32SoftwareRenderer(hwnd, transparent)
        }
    }
}

private const val MIN_GPU_RESOURCE_CACHE_BYTES: Long = 64L * 1024L * 1024L
private const val TARGET_GPU_RESOURCE_CACHE_BYTES: Long = 256L * 1024L * 1024L

private fun tuneGpuResourceCache(
    directContext: DirectContext,
    adapterMemoryBytes: Long = 0L,
) {
    val target = if (adapterMemoryBytes > 0L) {
        (adapterMemoryBytes / 4L).coerceIn(
            MIN_GPU_RESOURCE_CACHE_BYTES,
            TARGET_GPU_RESOURCE_CACHE_BYTES,
        )
    } else {
        TARGET_GPU_RESOURCE_CACHE_BYTES
    }
    if (directContext.resourceCacheLimit < target) {
        directContext.resourceCacheLimit = target
    }
}

internal fun tryCreateWin32Direct3DRenderer(
    hwnd: HWND,
    width: Int,
    height: Int,
    transparent: Boolean,
): Win32Direct3DRenderer? {
    val surfaceProps = SurfaceProps(pixelGeometry = PixelGeometry.UNKNOWN)
    val context = NativeWin32Direct3DContext.createOrNull(
        hwnd = hwnd,
        width = width.coerceAtLeast(1),
        height = height.coerceAtLeast(1),
        transparent = transparent,
        gpuPreference = Win32Direct3DGpuPreference.HIGH_PERFORMANCE,
        surfaceProps = surfaceProps,
    ) ?: return null
    tuneGpuResourceCache(context.directContext, context.adapterMemoryBytes)
    return Win32Direct3DRenderer(
        hwnd = hwnd,
        initialContext = context,
        transparent = transparent,
        surfaceProps = surfaceProps,
    )
}

internal class Win32Direct3DRenderer(
    private val hwnd: HWND,
    initialContext: NativeWin32Direct3DContext,
    private val transparent: Boolean = false,
    private val surfaceProps: SurfaceProps = SurfaceProps(pixelGeometry = PixelGeometry.UNKNOWN),
) : Win32SurfaceRenderer {

    override val isGpuAccelerated: Boolean = true
    override val apiName: String = "DIRECT3D"

    private val clearColorArgb: Int = if (transparent) 0x00000000 else 0xFF000000.toInt()
    private var context: NativeWin32Direct3DContext? = initialContext
    private var hasAttemptedRecovery: Boolean = false

    // Internal test hooks for verifying mid-session device-loss recreation and fallback.
    internal var simulateDeviceLostOnceForTest: Boolean = false
    internal var simulateRecreationFailureForTest: Boolean = false

    internal val adapterName: String
        get() = context?.adapterName.orEmpty()

    internal val isDirectCompositionActive: Boolean
        get() = context?.isDirectCompositionActive == true

    internal val isAllowTearingEnabled: Boolean
        get() = context?.isAllowTearingEnabled == true

    internal val isDeviceLost: Boolean
        get() = context?.isDeviceLost != false

    internal val currentWidth: Int
        get() = context?.width ?: 0

    internal val currentHeight: Int
        get() = context?.height ?: 0

    internal val recoveryAttempted: Boolean
        get() = hasAttemptedRecovery

    override fun render(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
        swapInterval: Int,
    ) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val desiredInterval = swapInterval.coerceIn(0, 1)

        val simulatedLoss = simulateDeviceLostOnceForTest
        if (simulatedLoss) {
            simulateDeviceLostOnceForTest = false
        }

        val currentCtx = context
        var needsRecovery = simulatedLoss || currentCtx == null || currentCtx.isDisposed || currentCtx.isDeviceLost

        if (!needsRecovery && currentCtx != null) {
            val result = executeDirect3DFrame(
                ctx = currentCtx,
                width = safeW,
                height = safeH,
                syncInterval = desiredInterval,
                onSnapshot = onSnapshot,
                draw = draw,
            )
            if (!currentCtx.isDeviceLost && !result.isDeviceLost && (result.isSuccess || result.isOccluded)) {
                return
            }
            needsRecovery = true
        }

        if (needsRecovery) {
            disposeContextQuietly()
            if (!hasAttemptedRecovery) {
                hasAttemptedRecovery = true
                val recreated = if (simulateRecreationFailureForTest) {
                    null
                } else {
                    NativeWin32Direct3DContext.createOrNull(
                        hwnd = hwnd,
                        width = safeW,
                        height = safeH,
                        transparent = transparent,
                        gpuPreference = Win32Direct3DGpuPreference.HIGH_PERFORMANCE,
                        surfaceProps = surfaceProps,
                    )
                }
                if (recreated != null) {
                    tuneGpuResourceCache(recreated.directContext, recreated.adapterMemoryBytes)
                    context = recreated
                    val retryResult = executeDirect3DFrame(
                        ctx = recreated,
                        width = safeW,
                        height = safeH,
                        syncInterval = desiredInterval,
                        onSnapshot = onSnapshot,
                        draw = draw,
                    )
                    if (!recreated.isDeviceLost &&
                        !retryResult.isDeviceLost &&
                        (retryResult.isSuccess || retryResult.isOccluded)
                    ) {
                        return
                    }
                    disposeContextQuietly()
                }
            }
            throw Win32RendererFailureException(
                "Direct3D 12 device lost or present failed; falling back to secondary renderer"
            )
        }
    }

    private fun executeDirect3DFrame(
        ctx: NativeWin32Direct3DContext,
        width: Int,
        height: Int,
        syncInterval: Int,
        onSnapshot: ((Surface) -> Unit)?,
        draw: (Canvas, Int, Int) -> Unit,
    ): Win32Direct3DPresentResult {
        if (!Win32FrameStats.enabled) {
            return ctx.renderFrame(
                width = width,
                height = height,
                syncInterval = syncInterval,
                onSnapshot = onSnapshot,
            ) { canvas, w, h ->
                canvas.clear(clearColorArgb)
                draw(canvas, w, h)
            }
        }

        val t0 = Win32Clock.monotonicTimeNanos()
        val surface = ctx.acquireCurrentSurface(width, height)
        val t1 = Win32Clock.monotonicTimeNanos()
        Win32FrameStats.phaseAcquireNs += (t1 - t0)
        if (surface == null) {
            val hr = ctx.lastHResult.let { if (it < 0) it else 0x80004005.toInt() }
            return Win32Direct3DPresentResult(hresult = hr, isDeviceLost = ctx.isDeviceLost)
        }

        val canvas = surface.canvas
        val saveCount = canvas.save()
        try {
            canvas.clear(clearColorArgb)
            draw(canvas, width, height)
        } finally {
            canvas.restoreToCount(saveCount)
        }
        val t2 = Win32Clock.monotonicTimeNanos()
        Win32FrameStats.phaseDrawNs += (t2 - t1)

        if (onSnapshot != null) {
            ctx.directContext.flushAndSubmit(surface, syncCpu = true)
            onSnapshot(surface)
        }

        val flushStartNs = Win32Clock.monotonicTimeNanos()
        val flushed = ctx.flushForPresent(surface)
        val presentStartNs = Win32Clock.monotonicTimeNanos()
        Win32FrameStats.phaseFlushNs += (presentStartNs - flushStartNs)
        if (!flushed) {
            val hr = ctx.lastHResult.let { if (it < 0) it else 0x80004005.toInt() }
            return Win32Direct3DPresentResult(hresult = hr, isDeviceLost = ctx.isDeviceLost)
        }
        val result = ctx.present(syncInterval)
        val presentEndNs = Win32Clock.monotonicTimeNanos()
        Win32FrameStats.phasePresentNs += (presentEndNs - presentStartNs)
        return result
    }

    private fun disposeContextQuietly() {
        val ctx = context
        context = null
        if (ctx != null) {
            try {
                ctx.dispose()
            } catch (_: Throwable) {
            }
        }
    }

    override fun dispose() {
        disposeContextQuietly()
    }
}

private fun dummyWglWndProc(
    hwnd: HWND?,
    msg: UINT,
    wParam: WPARAM,
    lParam: LPARAM,
): LRESULT = DefWindowProcW(hwnd, msg, wParam, lParam)

private data class WglExtensions(
    val choosePixelFormatArb: WglChoosePixelFormatArbFn?,
    val createContextAttribsArb: WglCreateContextAttribsArbFn?,
    val swapIntervalExt: WglSwapIntervalExtFn?,
)

private var dummyClassRegistered = false
private var cachedWglExtensions: WglExtensions? = null

private fun queryWglExtensions(): WglExtensions {
    cachedWglExtensions?.let { return it }
    val prevDc = wglGetCurrentDC()
    val prevCtx = wglGetCurrentContext()
    return memScoped {
        val hInstance = GetModuleHandleW(null)
        val className = "ComposeNativeWglDummy"
        if (!dummyClassRegistered) {
            val wc = alloc<WNDCLASSEXW>()
            wc.cbSize = sizeOf<WNDCLASSEXW>().toUInt()
            wc.lpfnWndProc = staticCFunction(::dummyWglWndProc)
            wc.hInstance = hInstance
            wc.lpszClassName = className.wcstr.ptr
            RegisterClassExW(wc.ptr)
            dummyClassRegistered = true
        }
        val dummyHwnd = CreateWindowExW(
            0u,
            className.wcstr.ptr,
            "".wcstr.ptr,
            0u,
            0, 0, 1, 1,
            null,
            null,
            hInstance,
            null,
        ) ?: return WglExtensions(null, null, null)

        val dummyDc = GetDC(dummyHwnd)
        if (dummyDc == null) {
            DestroyWindow(dummyHwnd)
            return WglExtensions(null, null, null)
        }

        var dummyCtx: HGLRC? = null
        try {
            val pfd = alloc<PIXELFORMATDESCRIPTOR>()
            pfd.nSize = sizeOf<PIXELFORMATDESCRIPTOR>().toUShort()
            pfd.nVersion = 1u
            pfd.dwFlags = (PFD_DRAW_TO_WINDOW or PFD_SUPPORT_OPENGL or PFD_DOUBLEBUFFER).toUInt()
            pfd.iPixelType = PFD_TYPE_RGBA.toUByte()
            pfd.cColorBits = 32u
            pfd.cAlphaBits = 8u
            pfd.cDepthBits = 24u
            pfd.cStencilBits = 8u
            pfd.iLayerType = PFD_MAIN_PLANE.toUByte()

            val fmt = ChoosePixelFormat(dummyDc, pfd.ptr)
            if (fmt == 0 || SetPixelFormat(dummyDc, fmt, pfd.ptr) == 0) {
                return WglExtensions(null, null, null)
            }
            dummyCtx = wglCreateContext(dummyDc) ?: return WglExtensions(null, null, null)
            if (wglMakeCurrent(dummyDc, dummyCtx) == 0) {
                return WglExtensions(null, null, null)
            }

            val chooseFn = wglGetProcAddress("wglChoosePixelFormatARB".cstr.ptr)
                ?.reinterpret<CFunction<(HDC?, CPointer<IntVar>?, CPointer<FloatVar>?, UInt, CPointer<IntVar>?, CPointer<UIntVar>?) -> Int>>()
            val createFn = wglGetProcAddress("wglCreateContextAttribsARB".cstr.ptr)
                ?.reinterpret<CFunction<(HDC?, HGLRC?, CPointer<IntVar>?) -> HGLRC?>>()
            val swapFn = wglGetProcAddress("wglSwapIntervalEXT".cstr.ptr)
                ?.reinterpret<CFunction<(Int) -> Int>>()
            WglExtensions(chooseFn, createFn, swapFn).also { cachedWglExtensions = it }
        } finally {
            wglMakeCurrent(prevDc, prevCtx)
            if (dummyCtx != null) wglDeleteContext(dummyCtx)
            ReleaseDC(dummyHwnd, dummyDc)
            DestroyWindow(dummyHwnd)
        }
    }
}

internal fun tryCreateWin32OpenGLRenderer(
    hwnd: HWND,
    transparent: Boolean,
): Win32OpenGLRenderer? {
    val prevDc = wglGetCurrentDC()
    val prevCtx = wglGetCurrentContext()
    val extensions = queryWglExtensions()
    val hdc = GetDC(hwnd) ?: return null
    var hglrc: HGLRC? = null
    var directContext: DirectContext? = null

    try {
        memScoped {
            val pfd = alloc<PIXELFORMATDESCRIPTOR>()
            pfd.nSize = sizeOf<PIXELFORMATDESCRIPTOR>().toUShort()
            pfd.nVersion = 1u
            pfd.dwFlags = (PFD_DRAW_TO_WINDOW or PFD_SUPPORT_OPENGL or PFD_DOUBLEBUFFER).toUInt()
            pfd.iPixelType = PFD_TYPE_RGBA.toUByte()
            pfd.cColorBits = 32u
            pfd.cAlphaBits = 8u
            pfd.cDepthBits = 0u
            pfd.cStencilBits = 8u
            pfd.iLayerType = PFD_MAIN_PLANE.toUByte()

            var pixelFormat = 0
            val chooseArb = extensions.choosePixelFormatArb
            if (chooseArb != null) {
                val attribs = allocArray<IntVar>(19)
                attribs[0] = WGL_DRAW_TO_WINDOW_ARB; attribs[1] = 1
                attribs[2] = WGL_SUPPORT_OPENGL_ARB; attribs[3] = 1
                attribs[4] = WGL_DOUBLE_BUFFER_ARB; attribs[5] = 1
                attribs[6] = WGL_ACCELERATION_ARB; attribs[7] = WGL_FULL_ACCELERATION_ARB
                attribs[8] = WGL_PIXEL_TYPE_ARB; attribs[9] = WGL_TYPE_RGBA_ARB
                attribs[10] = WGL_COLOR_BITS_ARB; attribs[11] = 32
                attribs[12] = WGL_ALPHA_BITS_ARB; attribs[13] = 8
                attribs[14] = WGL_DEPTH_BITS_ARB; attribs[15] = 0
                attribs[16] = WGL_STENCIL_BITS_ARB; attribs[17] = 8
                attribs[18] = 0

                val chosenFormat = alloc<IntVar>()
                val numFormats = alloc<UIntVar>()
                if (chooseArb(hdc, attribs, null, 1u, chosenFormat.ptr, numFormats.ptr) != 0 &&
                    numFormats.value > 0u
                ) {
                    pixelFormat = chosenFormat.value
                }
            }

            if (pixelFormat == 0) {
                pixelFormat = ChoosePixelFormat(hdc, pfd.ptr)
            }
            if (pixelFormat == 0 || SetPixelFormat(hdc, pixelFormat, pfd.ptr) == 0) {
                ReleaseDC(hwnd, hdc)
                return null
            }

            val createArb = extensions.createContextAttribsArb
            if (createArb != null) {
                // Request OpenGL 3.0+ Compatibility profile first for broadest Skia Ganesh GL
                // compatibility, then fall back to Core profile and legacy wglCreateContext.
                val attempts = listOf(
                    Triple(3, 3, WGL_CONTEXT_COMPATIBILITY_PROFILE_BIT_ARB),
                    Triple(3, 2, WGL_CONTEXT_COMPATIBILITY_PROFILE_BIT_ARB),
                    Triple(3, 0, WGL_CONTEXT_COMPATIBILITY_PROFILE_BIT_ARB),
                    Triple(3, 0, 0),
                    Triple(3, 3, WGL_CONTEXT_CORE_PROFILE_BIT_ARB),
                    Triple(3, 2, WGL_CONTEXT_CORE_PROFILE_BIT_ARB),
                )
                for ((major, minor, profile) in attempts) {
                    val ctxAttribs = allocArray<IntVar>(7)
                    ctxAttribs[0] = WGL_CONTEXT_MAJOR_VERSION_ARB; ctxAttribs[1] = major
                    ctxAttribs[2] = WGL_CONTEXT_MINOR_VERSION_ARB; ctxAttribs[3] = minor
                    if (profile != 0) {
                        ctxAttribs[4] = WGL_CONTEXT_PROFILE_MASK_ARB; ctxAttribs[5] = profile
                        ctxAttribs[6] = 0
                    } else {
                        ctxAttribs[4] = 0
                    }
                    hglrc = createArb(hdc, null, ctxAttribs)
                    if (hglrc != null) break
                }
            }
            if (hglrc == null) {
                hglrc = wglCreateContext(hdc)
            }
            if (hglrc == null || wglMakeCurrent(hdc, hglrc) == 0) {
                if (hglrc != null) wglDeleteContext(hglrc)
                ReleaseDC(hwnd, hdc)
                wglMakeCurrent(prevDc, prevCtx)
                return null
            }

            // Reject Microsoft's legacy software GDI Generic OpenGL 1.1 implementation so we fall
            // back to Skia's high-performance CPU raster renderer instead.
            val vendor = glGetString(GL_VENDOR.toUInt())?.reinterpret<ByteVar>()?.toKString().orEmpty()
            val renderer = glGetString(GL_RENDERER.toUInt())?.reinterpret<ByteVar>()?.toKString().orEmpty()
            if (vendor.contains("Microsoft Corporation", ignoreCase = true) ||
                renderer.contains("GDI Generic", ignoreCase = true)
            ) {
                wglMakeCurrent(prevDc, prevCtx)
                wglDeleteContext(hglrc)
                ReleaseDC(hwnd, hdc)
                return null
            }

            extensions.swapIntervalExt?.invoke(0)
            val createdContext = DirectContext.makeGL()
            tuneGpuResourceCache(createdContext)
            directContext = createdContext
            // Restore caller's previous WGL context (e.g., if a DialogWindow is created
            // during another Window's composition/render pass).
            wglMakeCurrent(prevDc, prevCtx)
            return Win32OpenGLRenderer(
                hwnd = hwnd,
                hdc = hdc,
                hglrc = hglrc!!,
                directContext = createdContext,
                swapIntervalExt = extensions.swapIntervalExt,
                transparent = transparent,
            )
        }
    } catch (_: Throwable) {
        try {
            directContext?.abandon()
            directContext?.close()
        } catch (_: Throwable) {
        }
        wglMakeCurrent(prevDc, prevCtx)
        if (hglrc != null) wglDeleteContext(hglrc)
        ReleaseDC(hwnd, hdc)
        return null
    }
}

internal class Win32OpenGLRenderer(
    private val hwnd: HWND,
    private val hdc: HDC,
    private val hglrc: HGLRC,
    private val directContext: DirectContext,
    private val swapIntervalExt: WglSwapIntervalExtFn? = null,
    private val transparent: Boolean = false,
) : Win32SurfaceRenderer {

    override val isGpuAccelerated: Boolean = true
    override val apiName: String = "OPENGL"

    private val clearColorArgb: Int = if (transparent) 0x00000000 else 0xFF000000.toInt()
    private var renderTarget: BackendRenderTarget? = null
    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var currentSwapInterval = 0

    private fun ensureCurrent(): Boolean {
        if (wglGetCurrentContext() == hglrc && wglGetCurrentDC() == hdc) {
            return true
        }
        return wglMakeCurrent(hdc, hglrc) != 0
    }

    override fun render(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
        swapInterval: Int,
    ) {
        val trace = Win32FrameStats.enabled
        val t0 = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        if (!ensureCurrent()) {
            throw Win32RendererFailureException("wglMakeCurrent failed before OpenGL frame render")
        }

        val desiredInterval = swapInterval.coerceIn(0, 1)
        if (swapIntervalExt != null && currentSwapInterval != desiredInterval) {
            swapIntervalExt.invoke(desiredInterval)
            currentSwapInterval = desiredInterval
        }

        if (surface == null || surfaceWidth != safeW || surfaceHeight != safeH) {
            surface?.close()
            renderTarget?.close()
            surface = null
            renderTarget = null

            val target = BackendRenderTarget.makeGL(
                width = safeW,
                height = safeH,
                sampleCnt = 0,
                stencilBits = 8,
                fbId = 0,
                fbFormat = GR_GL_RGBA8,
            )
            val newSurface = Surface.makeFromBackendRenderTarget(
                context = directContext,
                rt = target,
                origin = SurfaceOrigin.BOTTOM_LEFT,
                colorFormat = SurfaceColorFormat.RGBA_8888,
                colorSpace = ColorSpace.sRGB,
                surfaceProps = SurfaceProps(pixelGeometry = PixelGeometry.UNKNOWN),
            )
            if (newSurface == null) {
                target.close()
                throw Win32RendererFailureException("Failed to create Skia OpenGL surface (${safeW}x${safeH})")
            }
            renderTarget = target
            surface = newSurface
            surfaceWidth = safeW
            surfaceHeight = safeH
        }
        val t1 = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        if (trace) Win32FrameStats.phaseAcquireNs += (t1 - t0)

        val currentSurface = surface ?: return
        // Clear via Skia's Canvas rather than raw glClearColor/glClear/glViewport so Ganesh's
        // cached GL state (especially GL_COLOR_CLEAR_VALUE for transparent saveLayer/BlurEffect
        // offscreen FBOs) stays synchronized with the active OpenGL context.
        val canvas = currentSurface.canvas
        val saveCount = canvas.save()
        try {
            canvas.clear(clearColorArgb)
            draw(canvas, safeW, safeH)
        } finally {
            canvas.restoreToCount(saveCount)
        }
        val t2 = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        if (trace) Win32FrameStats.phaseDrawNs += (t2 - t1)

        // Re-ensure our WGL context is current in case draw() composed/disposed a nested window.
        if (!ensureCurrent()) {
            throw Win32RendererFailureException("wglMakeCurrent failed after OpenGL draw")
        }
        val flushStartNs = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        directContext.flushAndSubmit(currentSurface, syncCpu = onSnapshot != null)
        val flushEndNs = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        if (trace) Win32FrameStats.phaseFlushNs += (flushEndNs - flushStartNs)
        onSnapshot?.invoke(currentSurface)
        val presentStartNs = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        SwapBuffers(hdc)
        if (trace) {
            val presentEndNs = Win32Clock.monotonicTimeNanos()
            Win32FrameStats.phasePresentNs += (presentEndNs - presentStartNs)
        }
    }

    override fun dispose() {
        val prevDc = wglGetCurrentDC()
        val prevCtx = wglGetCurrentContext()
        if (prevCtx != hglrc || prevDc != hdc) {
            wglMakeCurrent(hdc, hglrc)
        }
        surface?.close()
        surface = null
        renderTarget?.close()
        renderTarget = null
        directContext.abandon()
        directContext.close()
        if (prevCtx != null && prevCtx != hglrc) {
            wglMakeCurrent(prevDc, prevCtx)
        } else {
            wglMakeCurrent(null, null)
        }
        wglDeleteContext(hglrc)
        ReleaseDC(hwnd, hdc)
    }
}

internal class Win32SoftwareRenderer(
    private val hwnd: HWND,
    private val transparent: Boolean = false,
) : Win32SurfaceRenderer {
    override val isGpuAccelerated: Boolean = false
    override val apiName: String = "SOFTWARE"

    private val clearColorArgb: Int = if (transparent) 0x00000000 else 0xFF000000.toInt()
    private val surfaceProps = SurfaceProps(pixelGeometry = PixelGeometry.UNKNOWN)

    private var memDc: HDC? = null
    private var dibBitmap: HBITMAP? = null
    private var prevBitmap: HGDIOBJ? = null
    private var dibBitsPtr: COpaquePointer? = null
    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var disposed = false

    internal val hasPersistentDibSection: Boolean
        get() = !disposed && memDc != null && dibBitmap != null && dibBitsPtr != null && surface != null

    internal val currentWidth: Int
        get() = surfaceWidth

    internal val currentHeight: Int
        get() = surfaceHeight

    private fun releaseBitmapAndSurface() {
        // Close Skia raster-direct Surface BEFORE deleting the underlying GDI DIB section pixels.
        surface?.close()
        surface = null
        dibBitsPtr = null
        val dc = memDc
        val oldBmp = prevBitmap
        if (dc != null && oldBmp != null) {
            SelectObject(dc, oldBmp)
        }
        prevBitmap = null
        val bmp = dibBitmap
        if (bmp != null) {
            DeleteObject(bmp)
        }
        dibBitmap = null
        surfaceWidth = 0
        surfaceHeight = 0
    }

    private fun ensureSurface(safeW: Int, safeH: Int): Surface? {
        if (disposed) return null
        val existing = surface
        if (existing != null &&
            memDc != null &&
            dibBitmap != null &&
            dibBitsPtr != null &&
            surfaceWidth == safeW &&
            surfaceHeight == safeH
        ) {
            return existing
        }

        releaseBitmapAndSurface()

        val windowDc = GetDC(hwnd)
        val refDc = windowDc ?: GetDC(null) ?: return null
        val refHwnd = if (windowDc != null) hwnd else null
        try {
            val dc = memDc ?: CreateCompatibleDC(refDc) ?: return null
            memDc = dc

            memScoped {
                val bmi = alloc<BITMAPINFO>()
                bmi.bmiHeader.biSize = sizeOf<BITMAPINFOHEADER>().toUInt()
                bmi.bmiHeader.biWidth = safeW
                bmi.bmiHeader.biHeight = -safeH // top-down 32bpp BGRA DIB
                bmi.bmiHeader.biPlanes = 1u
                bmi.bmiHeader.biBitCount = 32u
                bmi.bmiHeader.biCompression = BI_RGB.toUInt()
                bmi.bmiHeader.biSizeImage = (safeW * safeH * 4).toUInt()

                val bitsOut = alloc<COpaquePointerVar>()
                val hbmp = CreateDIBSection(
                    dc,
                    bmi.ptr,
                    DIB_RGB_COLORS.toUInt(),
                    bitsOut.ptr,
                    null,
                    0u,
                ) ?: return null

                val bitsPtr = bitsOut.value
                if (bitsPtr == null) {
                    DeleteObject(hbmp)
                    return null
                }

                val oldObj = SelectObject(dc, hbmp)
                if (oldObj == null) {
                    DeleteObject(hbmp)
                    return null
                }

                val imageInfo = ImageInfo(
                    width = safeW,
                    height = safeH,
                    colorType = ColorType.BGRA_8888,
                    alphaType = ColorAlphaType.PREMUL,
                    colorSpace = ColorSpace.sRGB,
                )
                val newSurface = try {
                    Surface.makeRasterDirect(
                        imageInfo = imageInfo,
                        pixelsPtr = bitsPtr.rawValue,
                        rowBytes = safeW * 4,
                        surfaceProps = surfaceProps,
                    )
                } catch (_: Throwable) {
                    SelectObject(dc, oldObj)
                    DeleteObject(hbmp)
                    return null
                }

                prevBitmap = oldObj
                dibBitmap = hbmp
                dibBitsPtr = bitsPtr
                surface = newSurface
                surfaceWidth = safeW
                surfaceHeight = safeH
                return newSurface
            }
        } finally {
            ReleaseDC(refHwnd, refDc)
        }
    }

    override fun render(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
        swapInterval: Int,
    ) {
        val trace = Win32FrameStats.enabled
        val t0 = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val currentSurface = ensureSurface(safeW, safeH) ?: return
        val dc = memDc ?: return
        val t1 = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        if (trace) Win32FrameStats.phaseAcquireNs += (t1 - t0)

        val canvas = currentSurface.canvas
        val saveCount = canvas.save()
        try {
            canvas.clear(clearColorArgb)
            draw(canvas, safeW, safeH)
        } finally {
            canvas.restoreToCount(saveCount)
        }
        val t2 = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        if (trace) Win32FrameStats.phaseDrawNs += (t2 - t1)

        currentSurface.flush()
        val flushEndNs = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        if (trace) Win32FrameStats.phaseFlushNs += (flushEndNs - t2)
        onSnapshot?.invoke(currentSurface)

        val hdc = GetDC(hwnd) ?: return
        val presentStartNs = if (trace) Win32Clock.monotonicTimeNanos() else 0L
        try {
            BitBlt(hdc, 0, 0, safeW, safeH, dc, 0, 0, SRCCOPY)
            GdiFlush()
        } finally {
            ReleaseDC(hwnd, hdc)
        }
        if (trace) {
            val presentEndNs = Win32Clock.monotonicTimeNanos()
            Win32FrameStats.phasePresentNs += (presentEndNs - presentStartNs)
        }
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        releaseBitmapAndSurface()
        val dc = memDc
        memDc = null
        if (dc != null) {
            DeleteDC(dc)
        }
    }
}
