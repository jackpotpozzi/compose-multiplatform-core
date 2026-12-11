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

package androidx.compose.ui.window

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.win32.Win32Direct3DRenderer
import androidx.compose.ui.window.win32.Win32OpenGLRenderer
import androidx.compose.ui.window.win32.Win32SoftwareRenderer
import androidx.compose.ui.window.win32.Win32Window
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeNullPtr
import kotlinx.cinterop.plus
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.wcstr
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.remove
import platform.windows.HWND__
import platform.windows.SIZE_RESTORED
import platform.windows.SendMessageW
import platform.windows.SetEnvironmentVariableW
import platform.windows.WM_SIZE

private val LocalWin32AppTag = staticCompositionLocalOf { "unset" }

private fun readAllFileBytes(path: String): ByteArray? {
    val file = fopen(path, "rb") ?: return null
    return try {
        if (fseek(file, 0, SEEK_END) != 0) return null
        val size = ftell(file)
        if (size <= 0) return null
        fseek(file, 0, SEEK_SET)
        val bytes = ByteArray(size)
        bytes.usePinned { pinned ->
            val read = fread(pinned.addressOf(0), 1uL, size.toULong(), file).toInt()
            if (read != size) return null
        }
        bytes
    } finally {
        fclose(file)
    }
}

private inline fun <T> withWin32RenderApiEnv(value: String?, block: () -> T): T {
    val previous = NativeDesktopPlatform.getEnv("COMPOSE_RENDER_API")
    memScoped {
        SetEnvironmentVariableW("COMPOSE_RENDER_API".wcstr.ptr, value?.wcstr?.ptr)
    }
    return try {
        block()
    } finally {
        memScoped {
            SetEnvironmentVariableW("COMPOSE_RENDER_API".wcstr.ptr, previous?.wcstr?.ptr)
        }
    }
}

private fun decodeScreenshotBitmap(path: String): Bitmap {
    val bytes = readAllFileBytes(path)
    assertTrue(bytes != null && bytes.size > 64, "Expected non-empty PNG file at $path")
    assertEquals(0x89.toByte(), bytes[0])
    assertEquals(0x50.toByte(), bytes[1])
    assertEquals(0x4E.toByte(), bytes[2])
    assertEquals(0x47.toByte(), bytes[3])
    val decoded = Image.makeFromEncoded(bytes)
    val bitmap = Bitmap()
    try {
        assertTrue(decoded.width > 0 && decoded.height > 0)
        assertTrue(
            bitmap.allocPixels(
                ImageInfo.makeN32Premul(decoded.width, decoded.height, ColorSpace.sRGB)
            )
        )
        assertTrue(decoded.readPixels(bitmap, 0, 0))
    } finally {
        decoded.close()
    }
    return bitmap
}

class Win32OpenGLRenderTest {
    @Test
    fun composeWindowGpuScreenshotAndBlurEffectPreserveBackground() {
        val tmpDir = NativeDesktopPlatform.getEnv("TEMP") ?: "."
        val screenshotPath = "$tmpDir\\compose_win32_gpu_blur_test.png"
        remove(screenshotPath)

        val window = ComposeWindow(
            initialTitle = "BlurTest",
            initialWidthPx = 200,
            initialHeightPx = 120,
            undecorated = true,
        )
        try {
            window.setContent {
                Layout(
                    content = {
                        // Top-layer BlurEffect overlay like NowSpinningStageCard
                        Layout(
                            modifier = Modifier
                                .graphicsLayer {
                                    renderEffect = BlurEffect(
                                        radiusX = 16f,
                                        radiusY = 16f,
                                        edgeTreatment = TileMode.Decal,
                                    )
                                }
                                .drawBehind {
                                    drawRect(
                                        color = Color(0x8022D3EE),
                                        topLeft = Offset(size.width - 40f, 0f),
                                        size = Size(40f, 40f),
                                    )
                                },
                            measurePolicy = { _, constraints ->
                                layout(constraints.maxWidth, constraints.maxHeight) {}
                            },
                        )
                    },
                    modifier = Modifier.drawBehind {
                        // Solid dark navy card backing
                        drawRect(Color(0xFF11162C))
                    },
                    measurePolicy = { measurables, constraints ->
                        val placeables = measurables.map { it.measure(constraints) }
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeables.forEach { it.place(0, 0) }
                        }
                    },
                )
            }

            // Capture screenshot directly from the active Win32 surface (WGL OpenGL GPU or software fallback)
            assertTrue(
                window.captureScreenshotToFile(screenshotPath),
                "captureScreenshotToFile must succeed on GPU and software Win32 surfaces",
            )

            val bytes = readAllFileBytes(screenshotPath)
            assertTrue(bytes != null && bytes.size > 64, "Expected non-empty PNG file at $screenshotPath")
            assertEquals(0x89.toByte(), bytes[0])
            assertEquals(0x50.toByte(), bytes[1])
            assertEquals(0x4E.toByte(), bytes[2])
            assertEquals(0x47.toByte(), bytes[3])

            val decoded = Image.makeFromEncoded(bytes)
            val bitmap = Bitmap()
            try {
                assertTrue(decoded.width > 0 && decoded.height > 0)
                assertTrue(
                    bitmap.allocPixels(
                        ImageInfo.makeN32Premul(decoded.width, decoded.height, ColorSpace.sRGB)
                    )
                )
                assertTrue(decoded.readPixels(bitmap, 0, 0))

                // Bottom-left corner is far away from the blurred cyan rect at top-right.
                // Before the GL state sync fix, raw glClearColor(0,0,0,1) poisoned Ganesh's
                // cached clear color and turned the entire BlurEffect saveLayer opaque black (#000000).
                val cornerColor = bitmap.getColor(8, decoded.height - 8)
                val r = (cornerColor shr 16) and 0xFF
                val g = (cornerColor shr 8) and 0xFF
                val b = cornerColor and 0xFF
                assertTrue(
                    abs(r - 0x11) <= 4 && abs(g - 0x16) <= 4 && abs(b - 0x2C) <= 4,
                    "Expected BlurEffect backing pixel to stay navy (#11162C), got #${cornerColor.toUInt().toString(16)}",
                )

                // Top-right corner should show cyan glow blended over navy (confirming top-down orientation too!)
                val glowColor = bitmap.getColor(decoded.width - 12, 12)
                val glowB = glowColor and 0xFF
                val glowG = (glowColor shr 8) and 0xFF
                assertTrue(
                    glowB > b + 20 && glowG > g + 20,
                    "Expected cyan blur glow near top-right corner, got #${glowColor.toUInt().toString(16)}",
                )
            } finally {
                bitmap.close()
                decoded.close()
            }
        } finally {
            window.dispose()
            remove(screenshotPath)
        }
    }

    @Test
    fun windowInsideApplicationPropagatesLocalsAndTicksFrameClock() = runBlocking {
        var observedLocal = ""
        val frameTimestamps = mutableListOf<Long>()

        awaitApplication {
            CompositionLocalProvider(LocalWin32AppTag provides "win32-app-local") {
                Window(
                    onCloseRequest = ::exitApplication,
                    visible = false,
                    state = WindowState(size = DpSize(160.dp, 120.dp)),
                    title = "FrameClockTest",
                ) {
                    observedLocal = LocalWin32AppTag.current
                    LaunchedEffect(Unit) {
                        repeat(3) {
                            withFrameNanos { ts ->
                                frameTimestamps.add(ts)
                            }
                        }
                        exitApplication()
                    }
                    Layout(
                        modifier = Modifier.drawBehind { drawRect(Color(0xFF11162C)) },
                        measurePolicy = { _, constraints ->
                            layout(constraints.maxWidth, constraints.maxHeight) {}
                        },
                    )
                }
            }
        }

        assertEquals("win32-app-local", observedLocal)
        assertEquals(3, frameTimestamps.size, "Expected 3 frame clock ticks inside Window")
        assertTrue(
            frameTimestamps[2] >= frameTimestamps[1] && frameTimestamps[1] >= frameTimestamps[0],
            "Expected monotonic frame timestamps: $frameTimestamps",
        )
    }

    @Test
    fun defaultWin32RendererUsesDirect3DRendersResizesSnapshotsAndRecoversFromDeviceLoss() {
        val tmpDir = NativeDesktopPlatform.getEnv("TEMP") ?: "."
        val initialPath = "$tmpDir\\compose_win32_d3d12_initial.png"
        val resizedPath = "$tmpDir\\compose_win32_d3d12_resized.png"
        val recoveredPath = "$tmpDir\\compose_win32_d3d12_recovered.png"
        val fallbackPath = "$tmpDir\\compose_win32_d3d12_fallback.png"
        val transparentPath = "$tmpDir\\compose_win32_d3d12_transparent.png"
        listOf(initialPath, resizedPath, recoveredPath, fallbackPath, transparentPath).forEach { remove(it) }

        withWin32RenderApiEnv(null) {
            val window = ComposeWindow(
                initialTitle = "Direct3D12DefaultTest",
                initialWidthPx = 200,
                initialHeightPx = 120,
                undecorated = true,
            )
            try {
                val win32 = window.backend as Win32Window
                val d3d = win32.activeRenderer as? Win32Direct3DRenderer
                assertTrue(
                    d3d != null,
                    "Expected default Win32 renderer to be Win32Direct3DRenderer, got ${win32.activeRenderer?.apiName}",
                )
                assertTrue(win32.isGpuAccelerated)
                assertTrue(d3d.adapterName.isNotBlank(), "Expected non-blank D3D12 adapter name")

                window.setContent {
                    Layout(
                        modifier = Modifier.drawBehind {
                            drawRect(Color(0xFF142238))
                            drawRect(
                                color = Color(0xFF22CC66),
                                topLeft = Offset(20f, 20f),
                                size = Size(60f, 40f),
                            )
                        },
                        measurePolicy = { _, constraints ->
                            layout(constraints.maxWidth, constraints.maxHeight) {}
                        },
                    )
                }

                // 1. Initial frame snapshot readback via D3D12
                assertTrue(window.captureScreenshotToFile(initialPath))
                val bmp1 = decodeScreenshotBitmap(initialPath)
                try {
                    assertEquals(200, bmp1.width)
                    assertEquals(120, bmp1.height)
                    val bg = bmp1.getColor(4, 4)
                    val fg = bmp1.getColor(40, 35)
                    assertTrue(
                        abs(((bg shr 16) and 0xFF) - 0x14) <= 4 &&
                            abs(((bg shr 8) and 0xFF) - 0x22) <= 4 &&
                            abs((bg and 0xFF) - 0x38) <= 4,
                        "Expected D3D12 navy background #142238, got #${bg.toUInt().toString(16)}",
                    )
                    assertTrue(
                        abs(((fg shr 16) and 0xFF) - 0x22) <= 4 &&
                            abs(((fg shr 8) and 0xFF) - 0xCC) <= 4 &&
                            abs((fg and 0xFF) - 0x66) <= 4,
                        "Expected D3D12 green foreground #22CC66, got #${fg.toUInt().toString(16)}",
                    )
                } finally {
                    bmp1.close()
                }

                // 2. Real OS window + swapchain resize + snapshot verification
                window.backend.setSizePx(300, 180)
                assertEquals(300, d3d.currentWidth)
                assertEquals(180, d3d.currentHeight)

                assertTrue(window.captureScreenshotToFile(resizedPath))
                val bmp2 = decodeScreenshotBitmap(resizedPath)
                try {
                    assertEquals(300, bmp2.width)
                    assertEquals(180, bmp2.height)
                    val corner = bmp2.getColor(290, 170)
                    assertTrue(
                        abs(((corner shr 16) and 0xFF) - 0x14) <= 4 &&
                            abs((corner and 0xFF) - 0x38) <= 4,
                        "Expected resized D3D12 corner #142238, got #${corner.toUInt().toString(16)}",
                    )
                } finally {
                    bmp2.close()
                }

                // 3. First device loss triggers ONE clean D3D12 recreation and renders without blank frame
                d3d.simulateDeviceLostOnceForTest = true
                assertTrue(window.captureScreenshotToFile(recoveredPath))
                assertTrue(d3d.recoveryAttempted)
                assertTrue(win32.activeRenderer is Win32Direct3DRenderer)
                val bmpRecovered = decodeScreenshotBitmap(recoveredPath)
                try {
                    val fg = bmpRecovered.getColor(40, 35)
                    assertTrue(
                        abs(((fg shr 8) and 0xFF) - 0xCC) <= 4,
                        "Expected green pixel after D3D12 recreation, got #${fg.toUInt().toString(16)}",
                    )
                } finally {
                    bmpRecovered.close()
                }

                // 4. Subsequent device loss falls back mid-session cleanly to OpenGL or Software
                d3d.simulateDeviceLostOnceForTest = true
                assertTrue(window.captureScreenshotToFile(fallbackPath))
                assertFalse(
                    win32.activeRenderer is Win32Direct3DRenderer,
                    "Expected mid-session fallback away from D3D12 after repeated device loss",
                )
                assertTrue(
                    win32.activeRenderer is Win32OpenGLRenderer || win32.activeRenderer is Win32SoftwareRenderer,
                    "Expected fallback to OpenGL or Software, got ${win32.activeRenderer?.apiName}",
                )
                val bmpFallback = decodeScreenshotBitmap(fallbackPath)
                try {
                    val fg = bmpFallback.getColor(40, 35)
                    assertTrue(
                        abs(((fg shr 8) and 0xFF) - 0xCC) <= 4,
                        "Expected green pixel after fallback render, got #${fg.toUInt().toString(16)}",
                    )
                } finally {
                    bmpFallback.close()
                }
            } finally {
                window.dispose()
            }

            // 5. Transparent D3D12 (DirectComposition) window renders transparent alpha cleanly
            val transparentWindow = ComposeWindow(
                initialTitle = "Direct3D12TransparentTest",
                initialWidthPx = 160,
                initialHeightPx = 120,
                undecorated = true,
                transparent = true,
            )
            try {
                val win32 = transparentWindow.backend as Win32Window
                assertTrue(win32.activeRenderer is Win32Direct3DRenderer)
                transparentWindow.setContent {
                    Layout(
                        modifier = Modifier.drawBehind {
                            drawRect(
                                color = Color(0xFF33AAEE),
                                topLeft = Offset(40f, 30f),
                                size = Size(80f, 60f),
                            )
                        },
                        measurePolicy = { _, constraints ->
                            layout(constraints.maxWidth, constraints.maxHeight) {}
                        },
                    )
                }
                assertTrue(transparentWindow.captureScreenshotToFile(transparentPath))
                val bmpTrans = decodeScreenshotBitmap(transparentPath)
                try {
                    val cornerAlpha = (bmpTrans.getColor(4, 4) ushr 24) and 0xFF
                    assertEquals(0, cornerAlpha, "Expected transparent D3D12 corner alpha == 0")
                    val center = bmpTrans.getColor(80, 60)
                    assertEquals(0xFF, (center ushr 24) and 0xFF)
                    assertTrue(abs((center and 0xFF) - 0xEE) <= 4)
                } finally {
                    bmpTrans.close()
                }
            } finally {
                transparentWindow.dispose()
                listOf(initialPath, resizedPath, recoveredPath, fallbackPath, transparentPath).forEach { remove(it) }
            }
        }
    }

    @Test
    fun explicitOpenGLRenderApiRendersViaWin32OpenGLRenderer() {
        val tmpDir = NativeDesktopPlatform.getEnv("TEMP") ?: "."
        val glPath = "$tmpDir\\compose_win32_explicit_gl.png"
        remove(glPath)

        withWin32RenderApiEnv("OPENGL") {
            val window = ComposeWindow(
                initialTitle = "ExplicitOpenGLTest",
                initialWidthPx = 200,
                initialHeightPx = 120,
                undecorated = true,
            )
            try {
                val win32 = window.backend as Win32Window
                assertTrue(
                    win32.activeRenderer is Win32OpenGLRenderer,
                    "Expected Win32OpenGLRenderer when COMPOSE_RENDER_API=OPENGL, got ${win32.activeRenderer?.apiName}",
                )
                assertTrue(win32.isGpuAccelerated)

                window.setContent {
                    Layout(
                        content = {
                            Layout(
                                modifier = Modifier
                                    .graphicsLayer {
                                        renderEffect = BlurEffect(
                                            radiusX = 12f,
                                            radiusY = 12f,
                                            edgeTreatment = TileMode.Decal,
                                        )
                                    }
                                    .drawBehind {
                                        drawRect(
                                            color = Color(0x9022D3EE),
                                            topLeft = Offset(size.width - 44f, 0f),
                                            size = Size(44f, 44f),
                                        )
                                    },
                                measurePolicy = { _, constraints ->
                                    layout(constraints.maxWidth, constraints.maxHeight) {}
                                },
                            )
                        },
                        modifier = Modifier.drawBehind {
                            drawRect(Color(0xFF11162C))
                        },
                        measurePolicy = { measurables, constraints ->
                            val placeables = measurables.map { it.measure(constraints) }
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeables.forEach { it.place(0, 0) }
                            }
                        },
                    )
                }

                // Render two frames so guarded wglMakeCurrent fast-path executes on frame 2 as well
                assertTrue(window.captureScreenshotToFile(glPath))
                assertTrue(window.captureScreenshotToFile(glPath))
                val bmp = decodeScreenshotBitmap(glPath)
                try {
                    val bg = bmp.getColor(8, bmp.height - 8)
                    val bgR = (bg shr 16) and 0xFF
                    val bgG = (bg shr 8) and 0xFF
                    val bgB = bg and 0xFF
                    assertTrue(
                        abs(bgR - 0x11) <= 4 && abs(bgG - 0x16) <= 4 && abs(bgB - 0x2C) <= 4,
                        "Expected OpenGL navy bg #11162C, got #${bg.toUInt().toString(16)}",
                    )
                    val glow = bmp.getColor(bmp.width - 14, 14)
                    assertTrue(
                        ((glow shr 8) and 0xFF) > bgG + 20 && (glow and 0xFF) > bgB + 20,
                        "Expected OpenGL cyan blur glow, got #${glow.toUInt().toString(16)}",
                    )
                } finally {
                    bmp.close()
                }
            } finally {
                window.dispose()
                remove(glPath)
            }
        }
    }

    @Test
    fun explicitSoftwareRenderApiUsesZeroCopyDibSectionWithResizeAndTransparency() {
        val tmpDir = NativeDesktopPlatform.getEnv("TEMP") ?: "."
        val swPath1 = "$tmpDir\\compose_win32_sw_dib_1.png"
        val swPath2 = "$tmpDir\\compose_win32_sw_dib_2.png"
        val swTransPath = "$tmpDir\\compose_win32_sw_dib_trans.png"
        listOf(swPath1, swPath2, swTransPath).forEach { remove(it) }

        withWin32RenderApiEnv("SOFTWARE") {
            val window = ComposeWindow(
                initialTitle = "ZeroCopySoftwareDibTest",
                initialWidthPx = 180,
                initialHeightPx = 120,
                undecorated = true,
            )
            try {
                val win32 = window.backend as Win32Window
                val sw = win32.activeRenderer as? Win32SoftwareRenderer
                assertTrue(
                    sw != null,
                    "Expected Win32SoftwareRenderer when COMPOSE_RENDER_API=SOFTWARE, got ${win32.activeRenderer?.apiName}",
                )
                assertFalse(win32.isGpuAccelerated)

                window.setContent {
                    Layout(
                        modifier = Modifier.drawBehind {
                            drawRect(Color(0xFF182034))
                            drawRect(
                                color = Color(0xFFEE4422),
                                topLeft = Offset(16f, 16f),
                                size = Size(48f, 36f),
                            )
                        },
                        measurePolicy = { _, constraints ->
                            layout(constraints.maxWidth, constraints.maxHeight) {}
                        },
                    )
                }

                assertTrue(window.captureScreenshotToFile(swPath1))
                assertTrue(sw.hasPersistentDibSection, "Expected persistent DIB section to be active after render")
                assertEquals(180, sw.currentWidth)
                assertEquals(120, sw.currentHeight)

                val bmp1 = decodeScreenshotBitmap(swPath1)
                try {
                    val fg = bmp1.getColor(32, 32)
                    assertEquals(0xFFEE4422.toInt(), fg)
                } finally {
                    bmp1.close()
                }

                // Resize DIB section cleanly and verify new dimensions & pixels
                val hwnd = interpretCPointer<HWND__>(nativeNullPtr + window.nativeHandle)!!
                val resizedLParam = ((160 and 0xFFFF).toLong() shl 16) or (260 and 0xFFFF).toLong()
                SendMessageW(hwnd, WM_SIZE.toUInt(), SIZE_RESTORED.toULong(), resizedLParam)
                assertTrue(window.captureScreenshotToFile(swPath2))
                assertTrue(sw.hasPersistentDibSection)
                assertEquals(260, sw.currentWidth)
                assertEquals(160, sw.currentHeight)

                val bmp2 = decodeScreenshotBitmap(swPath2)
                try {
                    assertEquals(260, bmp2.width)
                    assertEquals(160, bmp2.height)
                    assertEquals(0xFF182034.toInt(), bmp2.getColor(250, 150))
                    assertEquals(0xFFEE4422.toInt(), bmp2.getColor(32, 32))
                } finally {
                    bmp2.close()
                }
            } finally {
                val sw = (window.backend as Win32Window).activeRenderer as? Win32SoftwareRenderer
                window.dispose()
                if (sw != null) {
                    assertFalse(sw.hasPersistentDibSection, "Expected DIB section handles released on dispose")
                }
            }

            // Transparent software window check
            val transWindow = ComposeWindow(
                initialTitle = "ZeroCopySoftwareTransparentTest",
                initialWidthPx = 120,
                initialHeightPx = 90,
                undecorated = true,
                transparent = true,
            )
            try {
                val sw = (transWindow.backend as Win32Window).activeRenderer as? Win32SoftwareRenderer
                assertTrue(sw != null)
                transWindow.setContent {
                    Layout(
                        modifier = Modifier.drawBehind {
                            drawRect(
                                color = Color(0xFF44DD88),
                                topLeft = Offset(30f, 20f),
                                size = Size(60f, 50f),
                            )
                        },
                        measurePolicy = { _, constraints ->
                            layout(constraints.maxWidth, constraints.maxHeight) {}
                        },
                    )
                }
                assertTrue(transWindow.captureScreenshotToFile(swTransPath))
                val bmpTrans = decodeScreenshotBitmap(swTransPath)
                try {
                    assertEquals(0, (bmpTrans.getColor(4, 4) ushr 24) and 0xFF)
                    assertEquals(0xFF44DD88.toInt(), bmpTrans.getColor(60, 45))
                } finally {
                    bmpTrans.close()
                }
            } finally {
                transWindow.dispose()
                listOf(swPath1, swPath2, swTransPath).forEach { remove(it) }
            }
        }
    }
}
