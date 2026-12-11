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
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.cinterop.wcstr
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
import platform.opengl32.GL_RENDERER
import platform.opengl32.GL_VENDOR
import platform.opengl32.glGetString
import platform.windows.BI_RGB
import platform.windows.BITMAPINFO
import platform.windows.ChoosePixelFormat
import platform.windows.CreateWindowExW
import platform.windows.DIB_RGB_COLORS
import platform.windows.DefWindowProcW
import platform.windows.DestroyWindow
import platform.windows.GetDC
import platform.windows.GetModuleHandleW
import platform.windows.HDC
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
import platform.windows.SetPixelFormat
import platform.windows.StretchDIBits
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

internal interface Win32SurfaceRenderer {
    val isGpuAccelerated: Boolean

    fun render(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)? = null,
        swapInterval: Int = 1,
    )

    fun dispose()
}

internal fun createWin32SurfaceRenderer(
    hwnd: HWND,
    preferSoftware: Boolean,
    transparent: Boolean = false,
): Win32SurfaceRenderer {
    if (!preferSoftware) {
        val gpuRenderer = tryCreateWin32OpenGLRenderer(hwnd, transparent)
        if (gpuRenderer != null) return gpuRenderer
    }
    return Win32SoftwareRenderer(hwnd, transparent)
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
        wc.cbSize = kotlinx.cinterop.sizeOf<WNDCLASSEXW>().toUInt()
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
        pfd.nSize = kotlinx.cinterop.sizeOf<PIXELFORMATDESCRIPTOR>().toUShort()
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

private fun tryCreateWin32OpenGLRenderer(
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
            pfd.nSize = kotlinx.cinterop.sizeOf<PIXELFORMATDESCRIPTOR>().toUShort()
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
                // Prefer OpenGL 3.3 Core, then 3.2 Core, then compatibility
                val attempts = listOf(
                    Triple(3, 3, WGL_CONTEXT_CORE_PROFILE_BIT_ARB),
                    Triple(3, 2, WGL_CONTEXT_CORE_PROFILE_BIT_ARB),
                    Triple(3, 3, WGL_CONTEXT_COMPATIBILITY_PROFILE_BIT_ARB),
                )
                for ((major, minor, profile) in attempts) {
                    val ctxAttribs = allocArray<IntVar>(7)
                    ctxAttribs[0] = WGL_CONTEXT_MAJOR_VERSION_ARB; ctxAttribs[1] = major
                    ctxAttribs[2] = WGL_CONTEXT_MINOR_VERSION_ARB; ctxAttribs[3] = minor
                    ctxAttribs[4] = WGL_CONTEXT_PROFILE_MASK_ARB; ctxAttribs[5] = profile
                    ctxAttribs[6] = 0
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
            directContext = DirectContext.makeGL()
            // Restore caller's previous WGL context (e.g., if a DialogWindow is created
            // during another Window's composition/render pass).
            wglMakeCurrent(prevDc, prevCtx)
            return Win32OpenGLRenderer(
                hwnd = hwnd,
                hdc = hdc,
                hglrc = hglrc!!,
                directContext = directContext!!,
                swapIntervalExt = extensions.swapIntervalExt,
                transparent = transparent,
            )
        }
    } catch (_: Throwable) {
        try {
            directContext?.abandon()
            directContext?.close()
        } catch (_: Throwable) {}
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
    private val clearColorArgb: Int = if (transparent) 0x00000000 else 0xFF000000.toInt()
    private var renderTarget: BackendRenderTarget? = null
    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var currentSwapInterval = 0

    override fun render(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
        swapInterval: Int,
    ) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        if (wglMakeCurrent(hdc, hglrc) == 0) return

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
                return
            }
            renderTarget = target
            surface = newSurface
            surfaceWidth = safeW
            surfaceHeight = safeH
        }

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
        // Re-ensure our WGL context is current in case draw() composed/disposed a nested window.
        if (wglMakeCurrent(hdc, hglrc) == 0) return
        directContext.flushAndSubmit(currentSurface, syncCpu = onSnapshot != null)
        onSnapshot?.invoke(currentSurface)
        SwapBuffers(hdc)
    }

    override fun dispose() {
        val prevDc = wglGetCurrentDC()
        val prevCtx = wglGetCurrentContext()
        wglMakeCurrent(hdc, hglrc)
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
    private val clearColorArgb: Int = if (transparent) 0x00000000 else 0xFF000000.toInt()
    private var surface: Surface? = null
    private var bitmap: Bitmap? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    override fun render(
        width: Int,
        height: Int,
        draw: (Canvas, Int, Int) -> Unit,
        onSnapshot: ((Surface) -> Unit)?,
        swapInterval: Int,
    ) {
        val safeW = width.coerceAtLeast(1)
        val safeH = height.coerceAtLeast(1)
        val imageInfo = ImageInfo(
            width = safeW,
            height = safeH,
            colorType = ColorType.BGRA_8888,
            alphaType = ColorAlphaType.PREMUL,
            colorSpace = ColorSpace.sRGB,
        )
        if (surface == null || surfaceWidth != safeW || surfaceHeight != safeH) {
            surface?.close()
            bitmap?.close()
            surface = Surface.makeRaster(imageInfo)
            bitmap = Bitmap().apply { allocPixels(imageInfo) }
            surfaceWidth = safeW
            surfaceHeight = safeH
        }

        val currentSurface = surface ?: return
        val currentBitmap = bitmap ?: return
        val canvas = currentSurface.canvas
        val saveCount = canvas.save()
        try {
            canvas.clear(clearColorArgb)
            draw(canvas, safeW, safeH)
        } finally {
            canvas.restoreToCount(saveCount)
        }
        currentSurface.flush()
        onSnapshot?.invoke(currentSurface)

        val rowBytes = safeW * 4
        if (!currentSurface.readPixels(currentBitmap, 0, 0)) return
        val pixels = currentBitmap.readPixels(imageInfo, rowBytes, 0, 0) ?: return

        val hdc = GetDC(hwnd) ?: return
        try {
            memScoped {
                val bmi = alloc<BITMAPINFO>()
                bmi.bmiHeader.biSize = kotlinx.cinterop.sizeOf<platform.windows.BITMAPINFOHEADER>().toUInt()
                bmi.bmiHeader.biWidth = safeW
                bmi.bmiHeader.biHeight = -safeH // top-down DIB
                bmi.bmiHeader.biPlanes = 1u
                bmi.bmiHeader.biBitCount = 32u
                bmi.bmiHeader.biCompression = BI_RGB.toUInt()
                bmi.bmiHeader.biSizeImage = pixels.size.toUInt()

                pixels.usePinned { pinned ->
                    StretchDIBits(
                        hdc,
                        0, 0, safeW, safeH,
                        0, 0, safeW, safeH,
                        pinned.addressOf(0),
                        bmi.ptr,
                        DIB_RGB_COLORS.toUInt(),
                        SRCCOPY.toUInt(),
                    )
                }
            }
        } finally {
            ReleaseDC(hwnd, hdc)
        }
    }

    override fun dispose() {
        surface?.close()
        surface = null
        bitmap?.close()
        bitmap = null
    }
}
