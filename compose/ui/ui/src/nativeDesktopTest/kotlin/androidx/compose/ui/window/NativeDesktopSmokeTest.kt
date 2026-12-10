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

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.renderComposeScene
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.jetbrains.skia.EncodedImageFormat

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
}
