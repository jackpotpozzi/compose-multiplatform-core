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

@file:OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class, ExperimentalForeignApi::class)

package androidx.compose.ui.window

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.NativeDesktopCursor
import androidx.compose.ui.input.pointer.NativeDesktopCursorType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.createPlatformClipboard
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.linux.EVDEV_BTN_EXTRA
import androidx.compose.ui.window.linux.EVDEV_BTN_LEFT
import androidx.compose.ui.window.linux.EVDEV_BTN_MIDDLE
import androidx.compose.ui.window.linux.EVDEV_BTN_RIGHT
import androidx.compose.ui.window.linux.EVDEV_BTN_SIDE
import androidx.compose.ui.window.linux.LinuxWaylandWindow
import androidx.compose.ui.window.linux.LinuxX11Window
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_CROSSHAIR
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_DEFAULT
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_EW_RESIZE
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_MOVE
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_NOT_ALLOWED
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_NS_RESIZE
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_POINTER
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_TEXT
import androidx.compose.ui.window.linux.WP_CURSOR_SHAPE_WAIT
import androidx.compose.ui.window.linux.X11_P_MAX_SIZE
import androidx.compose.ui.window.linux.X11_P_MIN_SIZE
import androidx.compose.ui.window.linux.XkbCommonApi
import androidx.compose.ui.window.linux.XkbComposeResult
import androidx.compose.ui.window.linux.clampSizeToLimits
import androidx.compose.ui.window.linux.computeX11SizeHints
import androidx.compose.ui.window.linux.formatUriList
import androidx.compose.ui.window.linux.fractionalScale120ToDensity
import androidx.compose.ui.window.linux.mapNotificationIconName
import androidx.compose.ui.window.linux.mapNotificationUrgencyByte
import androidx.compose.ui.window.linux.mapPointerIconToWaylandCursorNames
import androidx.compose.ui.window.linux.mapPointerIconToWaylandCursorShape
import androidx.compose.ui.window.linux.mapWaylandButtonToPointerButton
import androidx.compose.ui.window.linux.mapX11ButtonToPointerButton
import androidx.compose.ui.window.linux.packNetWmIconData
import androidx.compose.ui.window.linux.parseUriList
import androidx.compose.ui.window.linux.percentDecodeUtf8
import androidx.compose.ui.window.linux.scaleLogicalToPhysicalPx
import androidx.compose.ui.window.linux.utf8ByteOffsetToCharIndex
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.invoke
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Runnable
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
import platform.posix.setenv
import platform.posix.unsetenv

private fun readFileBytes(path: String): ByteArray? {
    val file = fopen(path, "rb") ?: return null
    return try {
        if (fseek(file, 0, SEEK_END) != 0) return null
        val size = ftell(file).toInt()
        if (size <= 0) return null
        fseek(file, 0, SEEK_SET)
        val bytes = ByteArray(size)
        bytes.usePinned { pinned ->
            if (fread(pinned.addressOf(0), 1uL, size.toULong(), file).toInt() != size) return null
        }
        bytes
    } finally {
        fclose(file)
    }
}

private inline fun <T> withLinuxBackend(backend: String, block: () -> T): T {
    val previous = NativeDesktopPlatform.getEnv("COMPOSE_LINUX_BACKEND")
    setenv("COMPOSE_LINUX_BACKEND", backend, 1)
    return try {
        block()
    } finally {
        if (previous != null) {
            setenv("COMPOSE_LINUX_BACKEND", previous, 1)
        } else {
            unsetenv("COMPOSE_LINUX_BACKEND")
        }
    }
}

private fun pumpLinuxEventLoop(window: ComposeWindow? = null, turns: Int = 4) {
    repeat(turns) {
        if (window != null) {
            window.windowCallbacks.onNeedRender(NativeDesktopPlatform.monotonicTimeNanos())
        }
        var done = false
        NativeDesktopPlatform.mainDispatcher.dispatch(
            EmptyCoroutineContext,
            Runnable { done = true },
        )
        NativeDesktopPlatform.runEventLoop { !done }
    }
}

class LinuxWaylandX11ProductionTest {

    @Test
    fun uriListParsingPercentDecodingAndRoundTrip() {
        val raw = buildString {
            append("# RFC 2483 comment line\r\n")
            append("\r\n")
            append("file:///tmp/hello%20world.txt\r\n")
            append("file://localhost/home/user/caf%C3%A9%20%F0%9F%9A%80.png\n")
            append("file:/var/log/a%23b%3Fc.log\r\n")
            append("https://example.com/ignored.html\r\n")
            append("file:///tmp/bad%ZZescape.bin\n")
        }
        val parsed = parseUriList(raw)
        assertEquals(
            listOf(
                "/tmp/hello world.txt",
                "/home/user/café 🚀.png",
                "/var/log/a#b?c.log",
                "/tmp/bad%ZZescape.bin",
            ),
            parsed,
        )

        // UTF-8 percent decode direct check
        assertEquals("/tmp/日本語 ファイル.txt", percentDecodeUtf8("/tmp/%E6%97%A5%E6%9C%AC%E8%AA%9E%20%E3%83%95%E3%82%A1%E3%82%A4%E3%83%AB.txt"))

        // Round-trip POSIX paths with spaces, hashes, and Unicode
        val posixPaths = listOf(
            "/tmp/simple.txt",
            "/home/test/My Folder/café #1.png",
            "/opt/emoji 🚀/data.json",
        )
        val encoded = formatUriList(posixPaths)
        assertTrue(encoded.contains("file:///tmp/simple.txt\r\n"))
        assertTrue(encoded.contains("file:///home/test/My%20Folder/caf%C3%A9%20%231.png\r\n"))
        assertEquals(posixPaths, parseUriList(encoded))

        // Cross-platform Windows drive path round-trip compatibility
        val winPaths = listOf("C:\\temp\\sample_a.txt", "D:\\my folder\\pic.png")
        assertEquals(winPaths, parseUriList(formatUriList(winPaths)))
    }

    @Test
    fun waylandFractionalScaleCursorShapesButtonsAndUtf8Offsets() {
        // Fractional scale (120ths -> density & half-away-from-zero physical px rounding)
        assertEquals(1.0f, fractionalScale120ToDensity(120u))
        assertEquals(1.25f, fractionalScale120ToDensity(150u))
        assertEquals(1.5f, fractionalScale120ToDensity(180u))
        assertEquals(1.75f, fractionalScale120ToDensity(210u))
        assertEquals(2.0f, fractionalScale120ToDensity(240u))
        assertEquals(1.0f, fractionalScale120ToDensity(0u))

        assertEquals(1000, scaleLogicalToPhysicalPx(800, 150u)) // 800 * 1.25
        assertEquals(150, scaleLogicalToPhysicalPx(100, 180u))  // 100 * 1.5
        assertEquals(152, scaleLogicalToPhysicalPx(101, 180u))  // 151.5 -> 152 (half away from zero)
        assertEquals(175, scaleLogicalToPhysicalPx(100, 210u))  // 100 * 1.75

        // Cursor shape protocol mappings (wp_cursor_shape_device_v1) + libwayland-cursor fallback names
        assertEquals(WP_CURSOR_SHAPE_DEFAULT, mapPointerIconToWaylandCursorShape(PointerIcon.Default))
        assertEquals(WP_CURSOR_SHAPE_POINTER, mapPointerIconToWaylandCursorShape(PointerIcon.Hand))
        assertEquals(WP_CURSOR_SHAPE_TEXT, mapPointerIconToWaylandCursorShape(PointerIcon.Text))
        assertEquals(WP_CURSOR_SHAPE_CROSSHAIR, mapPointerIconToWaylandCursorShape(PointerIcon.Crosshair))
        assertEquals(WP_CURSOR_SHAPE_EW_RESIZE, mapPointerIconToWaylandCursorShape(NativeDesktopCursor(NativeDesktopCursorType.ResizeHorizontal)))
        assertEquals(WP_CURSOR_SHAPE_NS_RESIZE, mapPointerIconToWaylandCursorShape(NativeDesktopCursor(NativeDesktopCursorType.ResizeVertical)))
        assertEquals(WP_CURSOR_SHAPE_MOVE, mapPointerIconToWaylandCursorShape(NativeDesktopCursor(NativeDesktopCursorType.Move)))
        assertEquals(WP_CURSOR_SHAPE_WAIT, mapPointerIconToWaylandCursorShape(NativeDesktopCursor(NativeDesktopCursorType.Wait)))
        assertEquals(WP_CURSOR_SHAPE_NOT_ALLOWED, mapPointerIconToWaylandCursorShape(NativeDesktopCursor(NativeDesktopCursorType.NotAllowed)))
        assertTrue(mapPointerIconToWaylandCursorNames(PointerIcon.Hand).contains("pointer"))
        assertTrue(mapPointerIconToWaylandCursorNames(PointerIcon.Text).contains("xterm"))
        assertTrue(mapPointerIconToWaylandCursorNames(NativeDesktopCursor(NativeDesktopCursorType.ResizeHorizontal)).contains("ew-resize"))

        // Evdev Back/Forward buttons
        assertEquals(PointerButton.Primary, mapWaylandButtonToPointerButton(EVDEV_BTN_LEFT))
        assertEquals(PointerButton.Secondary, mapWaylandButtonToPointerButton(EVDEV_BTN_RIGHT))
        assertEquals(PointerButton.Tertiary, mapWaylandButtonToPointerButton(EVDEV_BTN_MIDDLE))
        assertEquals(PointerButton.Back, mapWaylandButtonToPointerButton(EVDEV_BTN_SIDE))
        assertEquals(PointerButton.Forward, mapWaylandButtonToPointerButton(EVDEV_BTN_EXTRA))
        assertNull(mapWaylandButtonToPointerButton(0x999u))

        // UTF-8 byte offsets -> UTF-16 char indices (zwp_text_input_v3 preedit_string)
        assertEquals(0, utf8ByteOffsetToCharIndex("你好", 0))
        assertEquals(1, utf8ByteOffsetToCharIndex("你好", 3))
        assertEquals(2, utf8ByteOffsetToCharIndex("你好", 6))
        assertEquals(2, utf8ByteOffsetToCharIndex("😀a", 4)) // 4-byte emoji = 2 UTF-16 chars
        assertEquals(3, utf8ByteOffsetToCharIndex("😀a", 5))
    }

    @Test
    fun x11NetWmIconPackingSizeHintsClampingAndBackForwardMapping() {
        // _NET_WM_ICON packing: [width, height, ARGB...] zero-extended to 64-bit CARDINAL longs
        val pixels = intArrayOf(
            0xFF112233.toInt(),
            0x80AABBCC.toInt(),
            0x00000000,
            0xFFFFFFFF.toInt(),
        )
        val packed = packNetWmIconData(pixels, 2, 2)
        assertNotNull(packed)
        assertEquals(6, packed.size)
        assertEquals(2L, packed[0])
        assertEquals(2L, packed[1])
        assertEquals(0x00000000FF112233L, packed[2])
        assertEquals(0x0000000080AABBCCL, packed[3])
        assertEquals(0x0000000000000000L, packed[4])
        assertEquals(0x00000000FFFFFFFFL, packed[5])

        assertNull(packNetWmIconData(null, 2, 2))
        assertNull(packNetWmIconData(pixels, 0, 2))
        assertNull(packNetWmIconData(pixels, 3, 3)) // array too small

        // WM_NORMAL_HINTS min/max size flags & clamping
        val fixedHints = computeX11SizeHints(
            resizable = false,
            contentSizePx = IntSize(640, 480),
            minimumSizePx = IntSize(200, 100),
            maximumSizePx = IntSize(1200, 900),
        )
        assertEquals(X11_P_MIN_SIZE or X11_P_MAX_SIZE, fixedHints.flags)
        assertEquals(640, fixedHints.minWidth)
        assertEquals(480, fixedHints.minHeight)
        assertEquals(640, fixedHints.maxWidth)
        assertEquals(480, fixedHints.maxHeight)

        val boundedHints = computeX11SizeHints(
            resizable = true,
            contentSizePx = IntSize(640, 480),
            minimumSizePx = IntSize(320, 240),
            maximumSizePx = IntSize(1280, 720),
        )
        assertEquals(X11_P_MIN_SIZE or X11_P_MAX_SIZE, boundedHints.flags)
        assertEquals(320, boundedHints.minWidth)
        assertEquals(240, boundedHints.minHeight)
        assertEquals(1280, boundedHints.maxWidth)
        assertEquals(720, boundedHints.maxHeight)

        // Inverted max < min must clamp max up to min
        val clampedHints = computeX11SizeHints(
            resizable = true,
            contentSizePx = IntSize(400, 300),
            minimumSizePx = IntSize(500, 400),
            maximumSizePx = IntSize(300, 200),
        )
        assertEquals(500, clampedHints.maxWidth)
        assertEquals(400, clampedHints.maxHeight)

        assertEquals(IntSize(320, 240), clampSizeToLimits(100, 100, IntSize(320, 240), IntSize(800, 600)))
        assertEquals(IntSize(800, 600), clampSizeToLimits(1920, 1080, IntSize(320, 240), IntSize(800, 600)))

        // X11 mouse button mapping (including 8 = Back, 9 = Forward)
        assertEquals(PointerButton.Primary, mapX11ButtonToPointerButton(1))
        assertEquals(PointerButton.Tertiary, mapX11ButtonToPointerButton(2))
        assertEquals(PointerButton.Secondary, mapX11ButtonToPointerButton(3))
        assertEquals(PointerButton.Back, mapX11ButtonToPointerButton(8))
        assertEquals(PointerButton.Forward, mapX11ButtonToPointerButton(9))
        assertNull(mapX11ButtonToPointerButton(4))
        assertNull(mapX11ButtonToPointerButton(5))
    }

    @Test
    fun xkbComposeStateDeadKeyCompositionWorksViaLibxkbcommon() {
        val api = XkbCommonApi.loadOrNull()
        assertNotNull(api, "Expected libxkbcommon.so.0 to load dynamically on Linux")
        val ctx = api.xkbContextNew(0)
        assertNotNull(ctx)
        try {
            val compose = api.createComposeState(ctx, preferredLocale = "en_US.UTF-8")
            assertNotNull(compose, "Expected xkb_compose_state to initialize from en_US.UTF-8 compose table")
            try {
                // dead_acute (0xFE51) + 'e' (0x0065) -> 'é' (U+00E9)
                val step1 = compose.feed(0xFE51u)
                assertEquals(XkbComposeResult.Composing, step1)
                val step2 = compose.feed('e'.code.toUInt())
                assertTrue(step2 is XkbComposeResult.Composed, "Expected Composed result, got $step2")
                assertEquals("é", step2.text)

                // dead_tilde (0xFE53) + 'n' (0x006E) -> 'ñ'
                assertEquals(XkbComposeResult.Composing, compose.feed(0xFE53u))
                val tildeRes = compose.feed('n'.code.toUInt())
                assertTrue(tildeRes is XkbComposeResult.Composed, "Expected Composed 'ñ', got $tildeRes")
                assertEquals("ñ", tildeRes.text)
            } finally {
                compose.dispose()
            }
        } finally {
            api.xkbContextUnref(ctx)
        }
    }

    @Test
    fun liveWaylandBackendEndToEndWindowClipboardImeFractionalScaleAndBlurScreenshot() = runBlocking {
        if (NativeDesktopPlatform.getEnv("WAYLAND_DISPLAY").isNullOrBlank()) return@runBlocking
        withLinuxBackend("wayland") {
            verifyLiveBackendEndToEnd(expectedBackend = "wayland")
        }
    }

    @Test
    fun liveX11BackendEndToEndWindowClipboardImeIconAndBlurScreenshot() = runBlocking {
        if (NativeDesktopPlatform.getEnv("DISPLAY").isNullOrBlank()) return@runBlocking
        withLinuxBackend("x11") {
            verifyLiveBackendEndToEnd(expectedBackend = "x11")
        }
    }

    @Test
    fun linuxTrayAndDesktopNotificationsAreSafeAndSupported() {
        assertTrue(isTraySupported, "Expected isTraySupported == true on Linux")
        assertEquals("dialog-information", mapNotificationIconName(Notification.Type.Info))
        assertEquals("dialog-warning", mapNotificationIconName(Notification.Type.Warning))
        assertEquals("dialog-error", mapNotificationIconName(Notification.Type.Error))
        assertEquals("", mapNotificationIconName(Notification.Type.None))
        assertEquals(2u.toUByte(), mapNotificationUrgencyByte(Notification.Type.Error))

        val tray = NativeDesktopPlatform.createTray(
            tooltip = "Compose Native Linux Tray Test",
            onAction = {},
        )
        assertNotNull(tray, "Expected LinuxTrayBackend instance even on minimal/headless WMs")
        try {
            tray.setTooltip("Updated Linux Tooltip")
            tray.setMenuItems(
                listOf(
                    NativeMenuEntry.Item("Open", enabled = true, onClick = {}),
                    NativeMenuEntry.Separator,
                    NativeMenuEntry.Checkbox("Auto-start", checked = true, enabled = true, onCheckedChange = {}),
                )
            )
            // Must never throw or hang even if no freedesktop notification daemon is running on WSL2
            tray.displayNotification("Compose Info", "Linux D-Bus / notify-send test", Notification.Type.Info)
            tray.displayNotification("Compose Warning", "Warning body", Notification.Type.Warning)
            tray.displayNotification("Compose Error", "Error body", Notification.Type.Error)
            tray.displayNotification("Compose Plain", "Plain body", Notification.Type.None)
        } finally {
            tray.dispose()
        }
    }

    private suspend fun verifyLiveBackendEndToEnd(expectedBackend: String) {
        registerSkikoComposeImplementation()
        val screenshotPath = "/tmp/compose_linux_${expectedBackend}_blur_test.png"
        remove(screenshotPath)

        val clipboard = createPlatformClipboard()
        val window = ComposeWindow(
            initialTitle = "Linux-${expectedBackend}-ProdTest",
            initialWidthPx = 220,
            initialHeightPx = 140,
            undecorated = true,
        )
        try {
            if (expectedBackend == "wayland") {
                assertTrue(
                    window.backend is LinuxWaylandWindow,
                    "Expected LinuxWaylandWindow when COMPOSE_LINUX_BACKEND=wayland, got ${window.backend}",
                )
            } else {
                assertTrue(
                    window.backend is LinuxX11Window,
                    "Expected LinuxX11Window when COMPOSE_LINUX_BACKEND=x11, got ${window.backend}",
                )
            }

            // 1. Min/Max size + PointerIcon + Window Icon (ARGB & ImageBitmap)
            window.minimumSize = DpSize(120.dp, 80.dp)
            window.maximumSize = DpSize(600.dp, 400.dp)
            assertNotNull(window.backend.minimumSizePx)
            assertNotNull(window.backend.maximumSizePx)

            window.backend.setPointerIcon(PointerIcon.Default)
            window.backend.setPointerIcon(PointerIcon.Hand)
            window.backend.setPointerIcon(PointerIcon.Text)
            window.backend.setPointerIcon(PointerIcon.Crosshair)
            window.backend.setPointerIcon(NativeDesktopCursor(NativeDesktopCursorType.ResizeHorizontal))
            window.backend.setPointerIcon(NativeDesktopCursor(NativeDesktopCursorType.ResizeVertical))

            val iconBitmap = ImageBitmap(16, 16, ImageBitmapConfig.Argb8888, hasAlpha = true)
            Canvas(iconBitmap).drawRect(0f, 0f, 16f, 16f, Paint().apply { color = Color(0xFF3388FF) })
            window.setIcon(iconBitmap)
            window.setIcon(intArrayOf(0xFFFF0000.toInt(), 0xFF00FF00.toInt(), 0xFF0000FF.toInt(), 0xFFFFFFFF.toInt()), 2, 2)
            window.setIcon(null as ImageBitmap?)

            // 2. Backend-specific live protocol verification
            if (expectedBackend == "wayland") {
                val wlWin = window.backend as LinuxWaylandWindow
                val wlConn = wlWin.conn
                val initialLogicalW = (wlWin.contentSizePx.width / wlWin.density)
                wlWin.onFractionalScalePreferred(180u) // 1.5x
                assertEquals(1.5f, wlWin.density)
                assertTrue(abs(wlWin.contentSizePx.width - (initialLogicalW * 1.5f)) <= 2f)
                // Restore to 1.0x (120u) before blur pixel coordinate checks
                wlWin.onFractionalScalePreferred(120u)
                assertEquals(1.0f, wlWin.density)

                // Exercise live Wayland pointer enter, BTN_SIDE/BTN_EXTRA Back/Forward buttons, and axis_value120 smooth scroll
                wlConn.onPointerEnter(100u, wlWin.wlSurface, 12f, 16f)
                wlConn.onPointerButton(101u, 1000u, EVDEV_BTN_SIDE, 1u)
                wlConn.onPointerButton(102u, 1010u, EVDEV_BTN_SIDE, 0u)
                wlConn.onPointerButton(103u, 1020u, EVDEV_BTN_EXTRA, 1u)
                wlConn.onPointerButton(104u, 1030u, EVDEV_BTN_EXTRA, 0u)
                wlConn.onPointerAxisValue120(0u, 60) // +0.5 vertical
                wlConn.onPointerAxisValue120(1u, -120) // -1.0 horizontal
                wlConn.onPointerFrame()
            } else {
                val xWin = window.backend as LinuxX11Window
                val xConn = xWin.conn
                // Verify XdndAware v5 is advertised on the live X11 window
                val xdndAware = xConn.readAtomListProperty(xWin.xWindow, xConn.xdndAwareAtom)
                assertEquals(listOf(5uL), xdndAware, "Expected XdndAware version 5 property on live X11 window")

                // Verify _NET_WM_ICON is actually written to X11 window properties
                val testPixels = intArrayOf(0xFF112233.toInt(), 0xFF445566.toInt())
                window.setIcon(testPixels, 2, 1)
                val iconProp = xConn.readAtomListProperty(xWin.xWindow, xConn.netWmIconAtom)
                assertEquals(
                    listOf(2uL, 1uL, 0xFF112233uL, 0xFF445566uL),
                    iconProp,
                    "Expected _NET_WM_ICON property to contain [w, h, argb...] on live X11 window",
                )
                window.setIcon(null as ImageBitmap?)
            }

            // 3. Rich Clipboard text + PNG + files round-trip on active backend
            clipboard.setClipEntry(null)
            clipboard.setClipEntry(ClipEntry.withPlainText("Linux $expectedBackend Clipboard 🚀"))
            val textClip = clipboard.getClipEntry()
            assertNotNull(textClip, "Expected plain text ClipEntry on $expectedBackend")
            assertEquals("Linux $expectedBackend Clipboard 🚀", textClip.getPlainText())
            assertTrue(textClip.clipMetadata.hasMimeType("text/plain"))

            val clipBmp = ImageBitmap(12, 12, ImageBitmapConfig.Argb8888, hasAlpha = true)
            val clipCanvas = Canvas(clipBmp)
            clipCanvas.drawRect(0f, 0f, 6f, 12f, Paint().apply { color = Color(0xFFEE2233) })
            clipCanvas.drawRect(6f, 0f, 12f, 12f, Paint().apply { color = Color(0xFF22CC55) })
            clipboard.setClipEntry(ClipEntry.withImageBitmap(clipBmp))
            val imgClip = clipboard.getClipEntry()
            assertNotNull(imgClip, "Expected PNG ClipEntry on $expectedBackend")
            assertTrue(imgClip.hasImage())
            assertTrue(imgClip.clipMetadata.hasMimeType("image/png"))
            val decodedClipBmp = imgClip.getImageBitmap()
            assertNotNull(decodedClipBmp)
            assertEquals(12, decodedClipBmp.width)
            assertEquals(12, decodedClipBmp.height)
            val decodedPixels = IntArray(12 * 12)
            decodedClipBmp.readPixels(decodedPixels)
            assertEquals(0xFFEE2233.toInt(), decodedPixels[3 * 12 + 2])
            assertEquals(0xFF22CC55.toInt(), decodedPixels[3 * 12 + 9])

            val fileList = listOf("/tmp/linux_${expectedBackend}_one.txt", "/tmp/café two.png")
            clipboard.setClipEntry(ClipEntry.withFiles(fileList))
            val filesClip = clipboard.getClipEntry()
            assertNotNull(filesClip, "Expected files ClipEntry on $expectedBackend")
            assertEquals(fileList, filesClip.getFiles())
            assertTrue(filesClip.clipMetadata.hasMimeType("text/uri-list"))
            clipboard.setClipEntry(null)

            // 4. BasicTextField(TextFieldState) BTF2 IME preedit + commit + cancel + cursor rect
            val textFieldState = TextFieldState()
            window.setContent {
                val focusRequester = remember { FocusRequester() }
                Box(Modifier.fillMaxSize()) {
                    BasicTextField(
                        state = textFieldState,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(focusRequester),
                    )
                }
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            }
            pumpLinuxEventLoop(window, turns = 6)
            assertTrue(
                window.inputMethodService2.isActive,
                "Expected NativeDesktopTextInputService2 active on $expectedBackend",
            )

            window.windowCallbacks.onImePreeditText("nihao", 5)
            pumpLinuxEventLoop(window, turns = 2)
            assertEquals("nihao", textFieldState.text.toString())
            assertEquals(TextRange(0, 5), textFieldState.composition)

            window.windowCallbacks.onImeCommitText("你好")
            pumpLinuxEventLoop(window, turns = 2)
            assertEquals("你好", textFieldState.text.toString())
            assertNull(textFieldState.composition)

            window.windowCallbacks.onImePreeditText("cancelme", 8)
            pumpLinuxEventLoop(window, turns = 2)
            window.windowCallbacks.onImeCancelComposition()
            pumpLinuxEventLoop(window, turns = 2)
            assertEquals("你好", textFieldState.text.toString())
            assertNull(textFieldState.composition)

            // Verify zwp_text_input_v3 double-buffered preedit/commit/done flow on Wayland
            if (expectedBackend == "wayland") {
                val wlWin = window.backend as LinuxWaylandWindow
                val wlConn = wlWin.conn
                wlConn.onTextInputEnter(wlWin.wlSurface)
                wlConn.onTextInputPreeditString("かんじ", 3, 3) // 3 UTF-8 bytes = after 'か' (char index 1)
                wlConn.onTextInputDone(1u)
                pumpLinuxEventLoop(window, turns = 2)
                assertEquals("你好かんじ", textFieldState.text.toString())
                assertEquals(TextRange(2, 5), textFieldState.composition)
                assertEquals(TextRange(3), textFieldState.selection)

                wlConn.onTextInputCommitString("漢字")
                wlConn.onTextInputDone(2u)
                pumpLinuxEventLoop(window, turns = 2)
                assertEquals("你好漢字", textFieldState.text.toString())
                assertNull(textFieldState.composition)
                wlWin.endComposition()
                wlConn.onTextInputLeave(wlWin.wlSurface)
            }

            // 5. GPU / Software captureScreenshotToFile PNG readback + BlurEffect background preservation
            window.setContent {
                Layout(
                    content = {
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
            pumpLinuxEventLoop(window, turns = 3)
            assertTrue(
                window.captureScreenshotToFile(screenshotPath),
                "captureScreenshotToFile must succeed on $expectedBackend",
            )

            val pngBytes = readFileBytes(screenshotPath)
            assertTrue(pngBytes != null && pngBytes.size > 64, "Expected valid PNG at $screenshotPath")
            assertEquals(0x89.toByte(), pngBytes[0])
            assertEquals(0x50.toByte(), pngBytes[1])
            assertEquals(0x4E.toByte(), pngBytes[2])
            assertEquals(0x47.toByte(), pngBytes[3])

            val decodedImg = Image.makeFromEncoded(pngBytes)
            val readbackBmp = Bitmap()
            try {
                assertTrue(decodedImg.width > 0 && decodedImg.height > 0)
                assertTrue(readbackBmp.allocPixels(ImageInfo.makeN32Premul(decodedImg.width, decodedImg.height, ColorSpace.sRGB)))
                assertTrue(decodedImg.readPixels(readbackBmp, 0, 0))

                // Bottom-left backing pixel must stay navy #11162C (not turned black by BlurEffect FBO clear)
                val cornerColor = readbackBmp.getColor(8, decodedImg.height - 8)
                val r = (cornerColor shr 16) and 0xFF
                val g = (cornerColor shr 8) and 0xFF
                val b = cornerColor and 0xFF
                assertTrue(
                    abs(r - 0x11) <= 5 && abs(g - 0x16) <= 5 && abs(b - 0x2C) <= 5,
                    "[$expectedBackend] Expected navy backing (#11162C), got #${cornerColor.toUInt().toString(16)}",
                )

                // Top-right corner must show cyan blur glow over navy (also proves top-down orientation!)
                val glowColor = readbackBmp.getColor(decodedImg.width - 12, 12)
                val glowG = (glowColor shr 8) and 0xFF
                val glowB = glowColor and 0xFF
                assertTrue(
                    glowB > b + 20 && glowG > g + 20,
                    "[$expectedBackend] Expected cyan blur glow at top-right, got #${glowColor.toUInt().toString(16)}",
                )
            } finally {
                readbackBmp.close()
                decodedImg.close()
            }

            // 6. Verify onFilesDropped callback integration
            var droppedFiles: List<String> = emptyList()
            window.onFilesDropped = { droppedFiles = it }
            val sampleDrop = parseUriList("file:///tmp/dropped%20item.txt\r\nfile:///tmp/caf%C3%A9.png\r\n")
            window.windowCallbacks.onFilesDropped(sampleDrop, Offset(24f, 32f))
            assertEquals(listOf("/tmp/dropped item.txt", "/tmp/café.png"), droppedFiles)

            // 7. Verify Back/Forward mouse buttons dispatch cleanly without throwing
            val backButtons = PointerButtons(isBackPressed = true)
            window.windowCallbacks.onPointerEvent(
                eventType = PointerEventType.Press,
                positionPx = Offset(10f, 10f),
                button = PointerButton.Back,
                buttons = backButtons,
            )
            assertTrue(backButtons.isBackPressed)
            assertFalse(backButtons.isForwardPressed)
        } finally {
            clipboard.setClipEntry(null)
            window.dispose()
            remove(screenshotPath)
        }
    }
}
