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

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SkiaCanvasHolder
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.FrameRecomposer
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.renderComposeScene
import androidx.compose.ui.scene.CanvasLayersComposeScene
import androidx.compose.ui.scene.SingleComposeSceneRenderingScope
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

private val LocalSmokeTestTag = staticCompositionLocalOf { "default" }

class NativeDesktopSmokeTest {
    @Test
    fun windowAndDialogStateDefaults() {
        val windowState = WindowState(
            placement = WindowPlacement.Floating,
            isMinimized = false,
            position = WindowPosition.Aligned(Alignment.Center),
            size = DpSize(640.dp, 480.dp),
        )
        assertEquals(WindowPlacement.Floating, windowState.placement)
        assertEquals(640.dp, windowState.size.width)
        assertEquals(480.dp, windowState.size.height)

        val dialogState = DialogState(size = DpSize(320.dp, 200.dp))
        assertEquals(320.dp, dialogState.size.width)
        assertEquals(200.dp, dialogState.size.height)
    }

    @Test
    fun keyAndPointerIconConstants() {
        assertNotEquals(Key.A, Key.B)
        assertNotEquals(Key.Enter, Key.Escape)
        assertNotEquals(PointerIcon.Default, PointerIcon.Hand)
        assertNotEquals(PointerIcon.Text, PointerIcon.Crosshair)
    }

    @Test
    fun platformClockAndLocaleWork() {
        val t1 = NativeDesktopPlatform.monotonicTimeNanos()
        val t2 = NativeDesktopPlatform.monotonicTimeNanos()
        assertTrue(t2 >= t1)
        assertTrue(NativeDesktopPlatform.defaultDensity > 0f)

        val locale = Locale("en-US")
        assertEquals("en", locale.language)
        assertEquals("US", locale.region)
    }

    @Test
    fun renderComposeSceneDrawsPixelsAndEncodesPng() {
        val image = renderComposeScene(
            width = 64,
            height = 64,
            density = Density(1f),
        ) {
            Layout(
                modifier = Modifier.drawBehind {
                    drawRect(Color.Red)
                },
                measurePolicy = { _, constraints ->
                    layout(constraints.maxWidth, constraints.maxHeight) {}
                }
            )
        }
        try {
            assertEquals(64, image.width)
            assertEquals(64, image.height)
            val encoded = image.encodeToData(EncodedImageFormat.PNG)
            assertNotNull(encoded)
            val bytes = encoded.bytes
            assertTrue(bytes.size > 32)
            // Verify PNG signature: 89 50 4E 47 0D 0A 1A 0A
            assertEquals(0x89.toByte(), bytes[0])
            assertEquals(0x50.toByte(), bytes[1])
            assertEquals(0x4E.toByte(), bytes[2])
            assertEquals(0x47.toByte(), bytes[3])
        } finally {
            image.close()
        }
    }

    @Test
    fun mainDispatcherBoundedDrainTasksDoesNotStarveEventLoop() {
        val scope = CoroutineScope(NativeDesktopPlatform.mainDispatcher + SupervisorJob())
        var keepRunning = true
        var yieldTicks = 0
        var timerFired = false
        var loopChecks = 0

        val yieldJob = scope.launch {
            while (keepRunning) {
                yieldTicks++
                yield()
            }
        }
        val timerJob = scope.launch {
            delay(10L)
            timerFired = true
            keepRunning = false
        }

        try {
            // Bounded drainTasks() must yield control back to runEventLoop every turn so both
            // shouldContinue() checks and delayed timers make progress despite an active yield() loop.
            NativeDesktopPlatform.runEventLoop {
                loopChecks++
                !timerFired && loopChecks < 200_000
            }
        } finally {
            keepRunning = false
            yieldJob.cancel()
            timerJob.cancel()
            scope.cancel()
            // Drain cancellation cleanup via a sentinel task so runEventLoop never blocks on idle.
            var cleanupDone = false
            NativeDesktopPlatform.mainDispatcher.dispatch(
                EmptyCoroutineContext,
                Runnable { cleanupDone = true },
            )
            NativeDesktopPlatform.runEventLoop { !cleanupDone }
        }

        assertTrue(timerFired, "Continuous yield() loop must not starve delayed timers or event loop")
        assertTrue(loopChecks >= 4, "Expected multiple event loop turns while yield() ran, got $loopChecks")
        assertTrue(yieldTicks >= 1, "Expected yielding coroutine to run, got $yieldTicks")

        // Also verify strict per-turn bounding: stopping after 5 shouldContinue() checks must bound yield ticks.
        val boundScope = CoroutineScope(NativeDesktopPlatform.mainDispatcher + SupervisorJob())
        var boundKeepRunning = true
        var boundYieldTicks = 0
        var boundChecks = 0
        val boundJob = boundScope.launch {
            while (boundKeepRunning) {
                boundYieldTicks++
                yield()
            }
        }
        try {
            NativeDesktopPlatform.runEventLoop {
                boundChecks++
                if (boundChecks >= 5) {
                    boundKeepRunning = false
                    false
                } else {
                    true
                }
            }
        } finally {
            boundKeepRunning = false
            boundJob.cancel()
            boundScope.cancel()
            var cleanupDone = false
            NativeDesktopPlatform.mainDispatcher.dispatch(
                EmptyCoroutineContext,
                Runnable { cleanupDone = true },
            )
            NativeDesktopPlatform.runEventLoop { !cleanupDone }
        }

        assertEquals(5, boundChecks)
        assertTrue(
            boundYieldTicks in 1..8,
            "Expected strictly bounded yield ticks across 5 event loop checks, got $boundYieldTicks",
        )
    }

    @Test
    fun saveSurfaceAsPngAndRasterReadbackEncodeValidPng() {
        val surface = Surface.makeRasterN32Premul(32, 32)
        try {
            val canvas = surface.canvas
            canvas.clear(0xFF11162C.toInt())
            val paint = Paint().apply { color = 0xFFFF0000.toInt() }
            try {
                canvas.drawRect(Rect.makeLTRB(4f, 4f, 28f, 28f), paint)
            } finally {
                paint.close()
            }
            surface.flush()

            val readbackBytes = encodeSurfaceAsPngViaReadPixels(surface)
            assertNotNull(readbackBytes, "Expected raster readPixels PNG encoding to succeed")
            assertTrue(readbackBytes.size > 32)
            assertEquals(0x89.toByte(), readbackBytes[0])
            assertEquals(0x50.toByte(), readbackBytes[1])
            assertEquals(0x4E.toByte(), readbackBytes[2])
            assertEquals(0x47.toByte(), readbackBytes[3])

            val directBytes = encodeSurfaceAsPngBytes(surface)
            assertNotNull(directBytes, "Expected encodeSurfaceAsPngBytes to succeed")
            assertTrue(directBytes.size > 32)
            assertEquals(0x89.toByte(), directBytes[0])
            assertEquals(0x50.toByte(), directBytes[1])

            // Decode readback PNG and verify actual pixel colors
            val decoded = Image.makeFromEncoded(readbackBytes)
            val bitmap = Bitmap()
            try {
                assertEquals(32, decoded.width)
                assertEquals(32, decoded.height)
                assertTrue(bitmap.allocPixels(ImageInfo.makeN32Premul(32, 32, ColorSpace.sRGB)))
                assertTrue(decoded.readPixels(bitmap, 0, 0))
                val cornerPixel = bitmap.getColor(1, 1)
                val centerPixel = bitmap.getColor(16, 16)
                assertEquals(0xFF11162C.toInt(), cornerPixel)
                assertEquals(0xFFFF0000.toInt(), centerPixel)
            } finally {
                bitmap.close()
                decoded.close()
            }

            val tmpDir = NativeDesktopPlatform.getEnv("TEMP")
                ?: NativeDesktopPlatform.getEnv("TMP")
                ?: NativeDesktopPlatform.getEnv("TMPDIR")
                ?: "/tmp"
            val outPath = "$tmpDir/compose_native_smoke_readback.png"
            assertTrue(saveSurfaceAsPngFile(surface, outPath), "Expected saveSurfaceAsPngFile to write $outPath")
        } finally {
            surface.close()
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun frameRecomposerAdvancesWithFrameNanosAndPreservesCompositionLocals() {
        registerSkikoComposeImplementation()

        // Capture a CompositionLocalContext from a separate parent composition (simulating Application).
        var capturedLocals: CompositionLocalContext? = null
        val parentRecomposer = Recomposer(NativeDesktopPlatform.mainDispatcher)
        val parentComposition = Composition(NoOpApplier, parentRecomposer)
        parentComposition.setContent {
            CompositionLocalProvider(LocalSmokeTestTag provides "from-application") {
                capturedLocals = currentCompositionLocalContext
            }
        }
        assertNotNull(capturedLocals, "Expected parent CompositionLocalContext to be captured")

        var invalidations = 0
        val frameRecomposer = FrameRecomposer(NativeDesktopPlatform.mainDispatcher) {
            invalidations++
        }
        val sceneRenderingScope = SingleComposeSceneRenderingScope {
            invalidations++
        }
        val scene = CanvasLayersComposeScene(
            frameRecomposer = frameRecomposer,
            density = Density(1f),
            size = IntSize(64, 64),
            invalidateLayout = sceneRenderingScope::onSceneInvalidation,
            invalidateDraw = sceneRenderingScope::onSceneInvalidation,
        )
        val canvasHolder = SkiaCanvasHolder()
        val surface = Surface.makeRasterN32Premul(64, 64)
        var observedLocal = ""
        val recordedFrameTimes = mutableListOf<Long>()

        try {
            scene.compositionLocalContext = capturedLocals
            scene.setContent {
                observedLocal = LocalSmokeTestTag.current
                LaunchedEffect(Unit) {
                    while (true) {
                        withFrameNanos { frameNanos ->
                            recordedFrameTimes.add(frameNanos)
                        }
                    }
                }
                Layout(
                    modifier = Modifier.drawBehind { drawRect(Color.Blue) },
                    measurePolicy = { _, constraints ->
                        layout(constraints.maxWidth, constraints.maxHeight) {}
                    },
                )
            }

            // Pump the main dispatcher across 3 yield turns without rendering any scene frames:
            // withFrameNanos MUST stay suspended on FrameRecomposer's BroadcastFrameClock
            // rather than spinning on YieldFrameClock.
            val pumpScope = CoroutineScope(NativeDesktopPlatform.mainDispatcher + SupervisorJob())
            var idleDone = false
            pumpScope.launch {
                repeat(3) { yield() }
                idleDone = true
            }
            try {
                NativeDesktopPlatform.runEventLoop { !idleDone }
            } finally {
                pumpScope.cancel()
            }
            assertEquals("from-application", observedLocal)
            assertEquals(
                emptyList(),
                recordedFrameTimes,
                "withFrameNanos must not tick before FrameRecomposer.performFrame runs",
            )

            // Now drive 3 explicit frames and verify withFrameNanos receives each frame timestamp.
            val expectedTimestamps = listOf(1_000_000_000L, 1_016_666_667L, 1_033_333_333L)
            for (ts in expectedTimestamps) {
                with(sceneRenderingScope) {
                    canvasHolder.drawInto(surface.canvas) {
                        scene.render(frameRecomposer, this, ts)
                    }
                }
                var turnFlushed = false
                NativeDesktopPlatform.mainDispatcher.dispatch(
                    EmptyCoroutineContext,
                    Runnable { turnFlushed = true },
                )
                NativeDesktopPlatform.runEventLoop { !turnFlushed }
            }

            assertEquals(expectedTimestamps, recordedFrameTimes)
        } finally {
            surface.close()
            scene.close()
            frameRecomposer.close()
            parentComposition.dispose()
            parentRecomposer.cancel()
        }
    }
}

private object NoOpApplier : Applier<Any> {
    override val current: Any = Unit
    override fun down(node: Any) = Unit
    override fun up() = Unit
    override fun insertTopDown(index: Int, instance: Any) = Unit
    override fun insertBottomUp(index: Int, instance: Any) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun clear() = Unit
    override fun onEndChanges() = Unit
}
