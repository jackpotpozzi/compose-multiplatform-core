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
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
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

private val LocalWin32AppTag = staticCompositionLocalOf { "unset" }

private fun readAllFileBytes(path: String): ByteArray? {
    val file = fopen(path, "rb") ?: return null
    return try {
        if (fseek(file, 0, SEEK_END) != 0) return null
        val size = ftell(file).toInt()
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
}
