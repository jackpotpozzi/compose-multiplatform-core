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

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

class ComposeWindowSnapshotHooksTest {

    @BeforeTest
    fun setUp() {
        resetNativeDesktopRuntimeConfigForTest()
    }

    @AfterTest
    fun tearDown() {
        resetNativeDesktopRuntimeConfigForTest()
    }

    @Test
    fun runtimeConfigParsesEqualsAndSeparatedArgs() {
        NativeDesktopRuntimeConfig.configureFromArgs(
            arrayOf(
                "--screenshot=out/frame.png",
                "--exit-after-frames=4",
                "--inspect-socket=/tmp/compose-inspect.sock",
            )
        )
        assertEquals("out/frame.png", NativeDesktopRuntimeConfig.screenshotPath)
        assertEquals(4, NativeDesktopRuntimeConfig.exitAfterFrames)
        assertEquals("/tmp/compose-inspect.sock", NativeDesktopRuntimeConfig.inspectSocketPath)

        NativeDesktopRuntimeConfig.configureFromArgs(
            arrayOf(
                "--screenshot", "  out/second.png  ",
                "--exit-after-frames", "9",
                "--inspect-socket", "  \\\\.\\pipe\\beaton-inspect  ",
            )
        )
        assertEquals("out/second.png", NativeDesktopRuntimeConfig.screenshotPath)
        assertEquals(9, NativeDesktopRuntimeConfig.exitAfterFrames)
        assertEquals("\\\\.\\pipe\\beaton-inspect", NativeDesktopRuntimeConfig.inspectSocketPath)

        // Dangling flags at end of argv do not crash or clobber existing values
        NativeDesktopRuntimeConfig.configureFromArgs(arrayOf("--inspect-socket"))
        assertEquals("\\\\.\\pipe\\beaton-inspect", NativeDesktopRuntimeConfig.inspectSocketPath)

        // Reset clears all explicit values
        resetNativeDesktopRuntimeConfigForTest()
        assertEquals(
            NativeDesktopPlatform.getEnv("COMPOSE_INSPECT_SOCKET")?.trim()?.takeIf { it.isNotEmpty() },
            NativeDesktopRuntimeConfig.inspectSocketPath,
        )
    }

    @Test
    fun runtimeConfigHandlesBlankValuesAndEnvPrecedence() {
        val fromEnv = NativeDesktopRuntimeConfig.parsePlatformConfig(
            envScreenshotRaw = "  env/shot.png ",
            envExitAfterRaw = "12",
            envInspectSocketRaw = "  \\\\.\\pipe\\env-inspect  ",
            cmdArgs = listOf(
                "--screenshot=arg/shot.png",
                "--exit-after-frames=3",
                "--inspect-socket=/tmp/arg.sock",
            ),
        )
        assertEquals("env/shot.png", fromEnv.screenshotPath)
        assertEquals(12, fromEnv.exitAfterFrames)
        assertEquals("\\\\.\\pipe\\env-inspect", fromEnv.inspectSocketPath)

        val fallbackToArgs = NativeDesktopRuntimeConfig.parsePlatformConfig(
            envScreenshotRaw = "   ",
            envExitAfterRaw = "not-an-int",
            envInspectSocketRaw = "",
            cmdArgs = listOf(
                "--screenshot", "arg/shot.png",
                "--exit-after-frames", "5",
                "--inspect-socket=/tmp/arg.sock",
            ),
        )
        assertEquals("arg/shot.png", fallbackToArgs.screenshotPath)
        assertEquals(5, fallbackToArgs.exitAfterFrames)
        assertEquals("/tmp/arg.sock", fallbackToArgs.inspectSocketPath)

        val emptyBoth = NativeDesktopRuntimeConfig.parsePlatformConfig(
            envScreenshotRaw = null,
            envExitAfterRaw = null,
            envInspectSocketRaw = null,
            cmdArgs = listOf("--screenshot=", "--inspect-socket="),
        )
        assertNull(emptyBoth.screenshotPath)
        assertEquals(0, emptyBoth.exitAfterFrames)
        assertNull(emptyBoth.inspectSocketPath)
    }

    @Test
    fun encodeSurfaceRegionAsPngBytesCropsClampsAndHandlesEmpty() {
        val surface = Surface.makeRasterN32Premul(16, 16)
        try {
            val canvas = surface.canvas
            val paint = Paint()
            try {
                paint.color = Color.RED
                canvas.drawRect(Rect.makeXYWH(0f, 0f, 8f, 8f), paint)
                paint.color = Color.GREEN
                canvas.drawRect(Rect.makeXYWH(8f, 0f, 8f, 8f), paint)
                paint.color = Color.BLUE
                canvas.drawRect(Rect.makeXYWH(0f, 8f, 8f, 8f), paint)
                paint.color = Color.YELLOW
                canvas.drawRect(Rect.makeXYWH(8f, 8f, 8f, 8f), paint)
            } finally {
                paint.close()
            }

            // Full surface PNG round-trip
            val fullBytes = encodeSurfaceAsPngBytes(surface)
            assertNotNull(fullBytes)
            assertPngHeader(fullBytes)
            decodePng(fullBytes).let { bmp ->
                try {
                    assertEquals(16, bmp.width)
                    assertEquals(16, bmp.height)
                    assertEquals(Color.RED, bmp.getColor(2, 2))
                    assertEquals(Color.GREEN, bmp.getColor(12, 2))
                    assertEquals(Color.BLUE, bmp.getColor(2, 12))
                    assertEquals(Color.YELLOW, bmp.getColor(12, 12))
                } finally {
                    bmp.close()
                }
            }

            // Exact interior crop of bottom-right yellow quadrant
            val yellowCrop = encodeSurfaceRegionAsPngBytes(surface, 8, 8, 8, 8)
            assertNotNull(yellowCrop)
            assertPngHeader(yellowCrop)
            decodePng(yellowCrop).let { bmp ->
                try {
                    assertEquals(8, bmp.width)
                    assertEquals(8, bmp.height)
                    assertEquals(Color.YELLOW, bmp.getColor(0, 0))
                    assertEquals(Color.YELLOW, bmp.getColor(7, 7))
                } finally {
                    bmp.close()
                }
            }

            // Negative origin clamps to 0,0
            val clampedTopLeft = encodeSurfaceRegionAsPngBytes(surface, -4, -3, 10, 9)
            assertNotNull(clampedTopLeft)
            decodePng(clampedTopLeft).let { bmp ->
                try {
                    assertEquals(6, bmp.width)
                    assertEquals(6, bmp.height)
                    assertEquals(Color.RED, bmp.getColor(0, 0))
                    assertEquals(Color.RED, bmp.getColor(5, 5))
                } finally {
                    bmp.close()
                }
            }

            // Overflow-safe clamping past right/bottom edges
            val clampedOverflow = encodeSurfaceRegionAsPngBytes(surface, 10, 12, Int.MAX_VALUE, Int.MAX_VALUE)
            assertNotNull(clampedOverflow)
            decodePng(clampedOverflow).let { bmp ->
                try {
                    assertEquals(6, bmp.width)
                    assertEquals(4, bmp.height)
                    assertEquals(Color.YELLOW, bmp.getColor(0, 0))
                    assertEquals(Color.YELLOW, bmp.getColor(5, 3))
                } finally {
                    bmp.close()
                }
            }

            // Empty and out-of-bounds crops return null
            assertNull(encodeSurfaceRegionAsPngBytes(surface, 0, 0, 0, 8))
            assertNull(encodeSurfaceRegionAsPngBytes(surface, 0, 0, 8, -1))
            assertNull(encodeSurfaceRegionAsPngBytes(surface, 16, 0, 4, 4))
            assertNull(encodeSurfaceRegionAsPngBytes(surface, 0, 20, 4, 4))
            assertNull(encodeSurfaceRegionAsPngBytes(surface, -10, -10, 5, 5))
        } finally {
            surface.close()
        }
    }

    private fun assertPngHeader(bytes: ByteArray) {
        assertTrue(bytes.size > 8)
        assertEquals(0x89.toByte(), bytes[0])
        assertEquals(0x50.toByte(), bytes[1])
        assertEquals(0x4E.toByte(), bytes[2])
        assertEquals(0x47.toByte(), bytes[3])
    }

    private fun decodePng(bytes: ByteArray): Bitmap {
        val image = Image.makeFromEncoded(bytes)
        val bitmap = Bitmap()
        try {
            assertTrue(bitmap.allocPixels(ImageInfo.makeN32Premul(image.width, image.height, ColorSpace.sRGB)))
            assertTrue(image.readPixels(bitmap, 0, 0))
        } finally {
            image.close()
        }
        return bitmap
    }
}
