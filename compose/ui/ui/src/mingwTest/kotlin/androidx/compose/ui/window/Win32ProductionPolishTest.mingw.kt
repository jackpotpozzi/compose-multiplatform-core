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

@file:OptIn(
    ExperimentalForeignApi::class,
    ExperimentalComposeUiApi::class,
    InternalComposeUiApi::class,
)

package androidx.compose.ui.window

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.NativeDesktopCursor
import androidx.compose.ui.input.pointer.NativeDesktopCursorType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.getPlatformNativeClipboard
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.win32.MAX_REFRESH_RATE_HZ
import androidx.compose.ui.window.win32.MIN_REFRESH_RATE_HZ
import androidx.compose.ui.window.win32.Win32Clock
import androidx.compose.ui.window.win32.Win32Direct3DRenderer
import androidx.compose.ui.window.win32.Win32FrameStats
import androidx.compose.ui.window.win32.Win32RenderApi
import androidx.compose.ui.window.win32.Win32SoftwareRenderer
import androidx.compose.ui.window.win32.Win32Window
import androidx.compose.ui.window.win32.Win32WindowRegistry
import androidx.compose.ui.window.win32.queryMonitorRefreshRateHz
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.interpretCPointer
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeNullPtr
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.wcstr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.RuntimeEffect
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.memcpy
import platform.posix.memset
import platform.posix.remove
import platform.windows.BITMAPINFOHEADER
import platform.windows.BI_RGB
import platform.windows.CF_DIB
import platform.windows.CF_DIBV5
import platform.windows.CF_HDROP
import platform.windows.ClientToScreen
import platform.windows.CloseClipboard
import platform.windows.DROPFILES
import platform.windows.EmptyClipboard
import platform.windows.GMEM_MOVEABLE
import platform.windows.GMEM_ZEROINIT
import platform.windows.GWLP_HWNDPARENT
import platform.windows.GetWindowLongPtrW
import platform.windows.GlobalAlloc
import platform.windows.GlobalFree
import platform.windows.GlobalLock
import platform.windows.GlobalUnlock
import platform.windows.HTCLIENT
import platform.windows.HWND
import platform.windows.HWND__
import platform.windows.ICON_BIG
import platform.windows.ICON_SMALL
import platform.windows.IsClipboardFormatAvailable
import platform.windows.IsWindowEnabled
import platform.windows.MINMAXINFO
import platform.windows.MK_LBUTTON
import platform.windows.MK_MBUTTON
import platform.windows.MK_RBUTTON
import platform.windows.MK_XBUTTON1
import platform.windows.MK_XBUTTON2
import platform.windows.OpenClipboard
import platform.windows.POINT
import platform.windows.PostMessageW
import platform.windows.RECT
import platform.windows.RegisterClipboardFormatW
import platform.windows.SIZE_RESTORED
import platform.windows.SendMessageW
import platform.windows.SetClipboardData
import platform.windows.SetEnvironmentVariableW
import platform.windows.WM_CHAR
import platform.windows.WM_DPICHANGED
import platform.windows.WM_DROPFILES
import platform.windows.WM_ENTERSIZEMOVE
import platform.windows.WM_EXITSIZEMOVE
import platform.windows.WM_GETICON
import platform.windows.WM_GETMINMAXINFO
import platform.windows.WM_IME_COMPOSITION
import platform.windows.WM_IME_ENDCOMPOSITION
import platform.windows.WM_IME_STARTCOMPOSITION
import platform.windows.WM_KILLFOCUS
import platform.windows.WM_LBUTTONDOWN
import platform.windows.WM_LBUTTONUP
import platform.windows.WM_MBUTTONDOWN
import platform.windows.WM_MBUTTONUP
import platform.windows.WM_MOUSEHWHEEL
import platform.windows.WM_MOUSEMOVE
import platform.windows.WM_MOUSEWHEEL
import platform.windows.WM_PAINT
import platform.windows.WM_RBUTTONDOWN
import platform.windows.WM_RBUTTONUP
import platform.windows.WM_SETCURSOR
import platform.windows.WM_SETFOCUS
import platform.windows.WM_SIZE
import platform.windows.WM_SIZING
import platform.windows.WM_TIMER
import platform.windows.WM_XBUTTONDOWN
import platform.windows.WM_XBUTTONUP
import platform.windows.XBUTTON1
import platform.windows.XBUTTON2

private fun ComposeWindow.hwnd(): HWND =
    interpretCPointer<HWND__>(nativeNullPtr + nativeHandle)!!

private fun packMouseLParam(x: Int, y: Int): Long =
    ((y and 0xFFFF).toLong() shl 16) or (x and 0xFFFF).toLong()

private fun packWheelWParam(delta: Int, buttons: Int = 0): ULong =
    (((delta and 0xFFFF).toULong() shl 16) or (buttons and 0xFFFF).toULong())

private fun packXButtonWParam(xButton: Int, buttons: Int): ULong =
    (((xButton and 0xFFFF).toULong() shl 16) or (buttons and 0xFFFF).toULong())

private fun pumpWin32Turn(window: ComposeWindow? = null, turns: Int = 3) {
    repeat(turns) {
        if (window != null) {
            window.windowCallbacks.onNeedRender(Win32Clock.monotonicTimeNanos())
        }
        var done = false
        NativeDesktopPlatform.mainDispatcher.dispatch(
            EmptyCoroutineContext,
            Runnable { done = true },
        )
        NativeDesktopPlatform.runEventLoop { !done }
    }
}

private fun loadFileBytes(path: String): ByteArray? {
    val file = fopen(path, "rb") ?: return null
    return try {
        if (fseek(file, 0, SEEK_END) != 0) return null
        val size = ftell(file)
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

private fun decodePngToBitmap(path: String): Bitmap {
    val bytes = loadFileBytes(path) ?: error("Missing PNG screenshot at $path")
    assertEquals(0x89.toByte(), bytes[0])
    assertEquals(0x50.toByte(), bytes[1])
    assertEquals(0x4E.toByte(), bytes[2])
    assertEquals(0x47.toByte(), bytes[3])
    val img = Image.makeFromEncoded(bytes)
    val bmp = Bitmap()
    try {
        assertTrue(bmp.allocPixels(ImageInfo.makeN32Premul(img.width, img.height, ColorSpace.sRGB)))
        assertTrue(img.readPixels(bmp, 0, 0))
    } finally {
        img.close()
    }
    return bmp
}

class Win32ProductionPolishTest {

    @Test
    fun win32MouseButtonsIncludingBackAndForwardDispatchToCompose() {
        val window = ComposeWindow(
            initialTitle = "MouseButtonsTest",
            initialWidthPx = 200,
            initialHeightPx = 200,
            undecorated = true,
        )
        data class RecordedEvent(
            val type: PointerEventType,
            val button: PointerButton?,
            val buttons: PointerButtons,
        )
        val events = mutableListOf<RecordedEvent>()

        try {
            window.setContent {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    events.add(RecordedEvent(event.type, event.button, event.buttons))
                                }
                            }
                        }
                )
            }
            pumpWin32Turn(window, turns = 3)
            val hwnd = window.hwnd()
            val pos = packMouseLParam(50, 50)

            // Left
            SendMessageW(hwnd, WM_LBUTTONDOWN.toUInt(), MK_LBUTTON.toULong(), pos)
            SendMessageW(hwnd, WM_LBUTTONUP.toUInt(), 0uL, pos)
            // Right
            SendMessageW(hwnd, WM_RBUTTONDOWN.toUInt(), MK_RBUTTON.toULong(), pos)
            SendMessageW(hwnd, WM_RBUTTONUP.toUInt(), 0uL, pos)
            // Middle
            SendMessageW(hwnd, WM_MBUTTONDOWN.toUInt(), MK_MBUTTON.toULong(), pos)
            SendMessageW(hwnd, WM_MBUTTONUP.toUInt(), 0uL, pos)
            // Back (XBUTTON1)
            val backDownRes = SendMessageW(
                hwnd,
                WM_XBUTTONDOWN.toUInt(),
                packXButtonWParam(XBUTTON1, MK_XBUTTON1),
                pos,
            )
            val backUpRes = SendMessageW(
                hwnd,
                WM_XBUTTONUP.toUInt(),
                packXButtonWParam(XBUTTON1, 0),
                pos,
            )
            // Forward (XBUTTON2)
            val fwdDownRes = SendMessageW(
                hwnd,
                WM_XBUTTONDOWN.toUInt(),
                packXButtonWParam(XBUTTON2, MK_XBUTTON2),
                pos,
            )
            val fwdUpRes = SendMessageW(
                hwnd,
                WM_XBUTTONUP.toUInt(),
                packXButtonWParam(XBUTTON2, 0),
                pos,
            )

            assertEquals(1L, backDownRes)
            assertEquals(1L, backUpRes)
            assertEquals(1L, fwdDownRes)
            assertEquals(1L, fwdUpRes)

            val presses = events.filter { it.type == PointerEventType.Press }
            val releases = events.filter { it.type == PointerEventType.Release }

            assertTrue(presses.any { it.button == PointerButton.Primary && it.buttons.isPrimaryPressed })
            assertTrue(presses.any { it.button == PointerButton.Secondary && it.buttons.isSecondaryPressed })
            assertTrue(presses.any { it.button == PointerButton.Tertiary && it.buttons.isTertiaryPressed })
            assertTrue(presses.any { it.button == PointerButton.Back && it.buttons.isBackPressed })
            assertTrue(presses.any { it.button == PointerButton.Forward && it.buttons.isForwardPressed })

            assertTrue(releases.any { it.button == PointerButton.Back && !it.buttons.isBackPressed })
            assertTrue(releases.any { it.button == PointerButton.Forward && !it.buttons.isForwardPressed })
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32HighPrecisionVerticalAndHorizontalScrollDispatch() {
        val window = ComposeWindow(
            initialTitle = "ScrollTest",
            initialWidthPx = 200,
            initialHeightPx = 200,
            undecorated = true,
        )
        val scrollDeltas = mutableListOf<Offset>()

        try {
            window.setContent {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    if (event.type == PointerEventType.Scroll) {
                                        scrollDeltas.add(event.changes.first().scrollDelta)
                                    }
                                }
                            }
                        }
                )
            }
            pumpWin32Turn(window, turns = 3)
            val hwnd = window.hwnd()
            val screenLParam = memScoped {
                val pt = alloc<POINT>()
                pt.x = 60
                pt.y = 60
                ClientToScreen(hwnd, pt.ptr)
                packMouseLParam(pt.x, pt.y)
            }

            // Full vertical notch up (+120 -> y = -1.0f)
            SendMessageW(hwnd, WM_MOUSEWHEEL.toUInt(), packWheelWParam(120), screenLParam)
            // Fractional precision vertical notch down (-30 -> y = +0.25f)
            SendMessageW(hwnd, WM_MOUSEWHEEL.toUInt(), packWheelWParam(-30), screenLParam)
            // Full horizontal right (+120 -> x = +1.0f)
            SendMessageW(hwnd, WM_MOUSEHWHEEL.toUInt(), packWheelWParam(120), screenLParam)
            // Fractional horizontal left (-60 -> x = -0.5f)
            SendMessageW(hwnd, WM_MOUSEHWHEEL.toUInt(), packWheelWParam(-60), screenLParam)

            assertEquals(4, scrollDeltas.size, "Expected 4 scroll events, got $scrollDeltas")
            assertEquals(Offset(0f, -1f), scrollDeltas[0])
            assertEquals(Offset(0f, 0.25f), scrollDeltas[1])
            assertEquals(Offset(1f, 0f), scrollDeltas[2])
            assertEquals(Offset(-0.5f, 0f), scrollDeltas[3])
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32PointerIconSwitchesNativeCursors() {
        val window = ComposeWindow(
            initialTitle = "PointerIconTest",
            initialWidthPx = 200,
            initialHeightPx = 120,
            undecorated = true,
        )
        try {
            val win32 = window.backend as Win32Window
            val hwnd = window.hwnd()

            win32.setPointerIcon(PointerIcon.Default)
            val defaultHandle = win32.currentCursorHandle
            assertNotNull(defaultHandle)

            win32.setPointerIcon(PointerIcon.Hand)
            val handHandle = win32.currentCursorHandle
            assertNotNull(handHandle)
            assertNotEquals(defaultHandle, handHandle)

            win32.setPointerIcon(PointerIcon.Text)
            val textHandle = win32.currentCursorHandle
            assertNotNull(textHandle)
            assertNotEquals(handHandle, textHandle)

            win32.setPointerIcon(NativeDesktopCursor(NativeDesktopCursorType.ResizeHorizontal))
            val resizeHHandle = win32.currentCursorHandle
            assertNotNull(resizeHHandle)

            val res = SendMessageW(hwnd, WM_SETCURSOR.toUInt(), hwnd.rawValue.toLong().toULong(), HTCLIENT.toLong())
            assertEquals(1L, res)
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32WmCharUtf16SurrogatePairsCommitEmojiIntoBasicTextField() {
        val window = ComposeWindow(
            initialTitle = "SurrogatePairTest",
            initialWidthPx = 360,
            initialHeightPx = 120,
            undecorated = true,
        )
        val state = TextFieldState()
        try {
            window.setContent {
                val focusRequester = remember { FocusRequester() }
                Box(Modifier.fillMaxSize()) {
                    BasicTextField(
                        state = state,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(focusRequester),
                    )
                }
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            }
            pumpWin32Turn(window, turns = 6)
            val hwnd = window.hwnd()

            // 😀 = U+1F600 = UTF-16 surrogate pair 0xD83D + 0xDE00
            SendMessageW(hwnd, WM_CHAR.toUInt(), 0xD83DuL, 0L)
            assertEquals("", state.text.toString(), "High surrogate alone must be buffered")
            SendMessageW(hwnd, WM_CHAR.toUInt(), 0xDE00uL, 0L)
            assertEquals("😀", state.text.toString())

            // Regular BMP char
            SendMessageW(hwnd, WM_CHAR.toUInt(), '!'.code.toULong(), 0L)

            // 🚀 = U+1F680 = UTF-16 surrogate pair 0xD83D + 0xDE80
            SendMessageW(hwnd, WM_CHAR.toUInt(), 0xD83DuL, 0L)
            SendMessageW(hwnd, WM_CHAR.toUInt(), 0xDE80uL, 0L)

            // Orphaned low surrogate must be ignored
            SendMessageW(hwnd, WM_CHAR.toUInt(), 0xDE00uL, 0L)

            // High surrogate cleared by WM_KILLFOCUS must not pair with subsequent low surrogate
            SendMessageW(hwnd, WM_CHAR.toUInt(), 0xD83DuL, 0L)
            SendMessageW(hwnd, WM_KILLFOCUS.toUInt(), 0uL, 0L)
            SendMessageW(hwnd, WM_SETFOCUS.toUInt(), 0uL, 0L)
            SendMessageW(hwnd, WM_CHAR.toUInt(), 0xDE00uL, 0L)

            pumpWin32Turn(window, turns = 2)
            assertEquals("😀!🚀", state.text.toString())
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32ImeMessagesAndEndCompositionLifecycle() {
        val window = ComposeWindow(
            initialTitle = "Win32ImeTest",
            initialWidthPx = 320,
            initialHeightPx = 120,
            undecorated = true,
        )
        val state = TextFieldState()
        try {
            window.setContent {
                val focusRequester = remember { FocusRequester() }
                Box(Modifier.fillMaxSize()) {
                    BasicTextField(
                        state = state,
                        modifier = Modifier
                            .fillMaxSize()
                            .focusRequester(focusRequester),
                    )
                }
                LaunchedEffect(Unit) {
                    focusRequester.requestFocus()
                }
            }
            pumpWin32Turn(window, turns = 6)
            val hwnd = window.hwnd()

            // Position composition & candidate windows
            window.backend.setImeCursorRect(24, 32, 2, 20)
            assertEquals(0L, SendMessageW(hwnd, WM_IME_STARTCOMPOSITION.toUInt(), 0uL, 0L))

            // Active preedit cancelled by WM_IME_COMPOSITION with lParam == 0
            window.windowCallbacks.onImePreeditText("kanji", 5)
            assertEquals("kanji", state.text.toString())
            assertEquals(0L, SendMessageW(hwnd, WM_IME_COMPOSITION.toUInt(), 0uL, 0L))
            assertEquals("", state.text.toString())

            // WM_IME_ENDCOMPOSITION cancels any dangling composition cleanly
            window.windowCallbacks.onImePreeditText("temp", 4)
            assertEquals(0L, SendMessageW(hwnd, WM_IME_ENDCOMPOSITION.toUInt(), 0uL, 0L))
            assertEquals("", state.text.toString())

            // endComposition() invokes ImmNotifyIME(NI_COMPOSITIONSTR, CPS_COMPLETE) cleanly
            window.backend.endComposition()
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32ClipboardDibAndPngAndHdropFormats() {
        registerSkikoComposeImplementation()
        val nativeClipboard = getPlatformNativeClipboard()
        try {
            // 1. Writing PNG sets BOTH registered "PNG" format AND CF_DIBV5
            val src = ImageBitmap(8, 8, ImageBitmapConfig.Argb8888, hasAlpha = true)
            val canvas = androidx.compose.ui.graphics.Canvas(src)
            canvas.drawRect(0f, 0f, 8f, 8f, androidx.compose.ui.graphics.Paint().apply {
                color = Color(0xFF1234AB)
            })
            nativeClipboard.setImageBitmap(src)
            val cfPng = memScoped { RegisterClipboardFormatW("PNG".wcstr.ptr) }
            assertTrue(cfPng != 0u)
            assertTrue(IsClipboardFormatAvailable(cfPng) != 0, "Expected registered PNG clipboard format")
            assertTrue(IsClipboardFormatAvailable(CF_DIBV5.toUInt()) != 0, "Expected CF_DIBV5 clipboard format")

            // 2. Writing raw 32-bit BI_RGB CF_DIB (bottom-up, zero alpha like legacy GDI screenshots)
            //    directly to Win32 clipboard is decoded cleanly into PNG / ImageBitmap!
            val w = 4
            val h = 4
            val headerSize = sizeOf<BITMAPINFOHEADER>().toInt()
            val payloadSize = w * h * 4
            val totalSize = (headerSize + payloadSize).toULong()
            assertTrue(OpenClipboard(null) != 0)
            try {
                EmptyClipboard()
                val hMem = GlobalAlloc((GMEM_MOVEABLE or GMEM_ZEROINIT).toUInt(), totalSize)
                assertNotNull(hMem)
                val locked = GlobalLock(hMem)
                assertNotNull(locked)
                try {
                    val hdr = locked.reinterpret<BITMAPINFOHEADER>().pointed
                    hdr.biSize = headerSize.toUInt()
                    hdr.biWidth = w
                    hdr.biHeight = h // bottom-up
                    hdr.biPlanes = 1u
                    hdr.biBitCount = 32u
                    hdr.biCompression = BI_RGB.toUInt()
                    hdr.biSizeImage = payloadSize.toUInt()

                    // Fill BGR0 with pure orange-red (R=0xEE, G=0x55, B=0x11, A=0x00)
                    val pixels = ByteArray(payloadSize)
                    for (i in 0 until w * h) {
                        pixels[i * 4] = 0x11.toByte()     // B
                        pixels[i * 4 + 1] = 0x55.toByte() // G
                        pixels[i * 4 + 2] = 0xEE.toByte() // R
                        pixels[i * 4 + 3] = 0x00.toByte() // A=0 (legacy GDI)
                    }
                    pixels.usePinned { pinned ->
                        memcpy(locked.reinterpret<ByteVar>() + headerSize, pinned.addressOf(0), payloadSize.toULong())
                    }
                } finally {
                    GlobalUnlock(hMem)
                }
                assertNotNull(SetClipboardData(CF_DIB.toUInt(), hMem))
            } finally {
                CloseClipboard()
            }

            assertTrue(nativeClipboard.hasImage())
            val decodedDib = nativeClipboard.getImageBitmap()
            assertNotNull(decodedDib, "Expected CF_DIB to decode into ImageBitmap")
            assertEquals(w, decodedDib.width)
            assertEquals(h, decodedDib.height)
            val outPx = IntArray(w * h)
            decodedDib.readPixels(outPx)
            assertEquals(0xFFEE5511.toInt(), outPx[0])

            // 3. 24-bit BGR bottom-up CF_DIB decoding (e.g. classic Paint / GDI)
            val w24 = 3
            val h24 = 2
            val stride24 = ((w24 * 24 + 31) / 32) * 4 // 12 bytes per row (9 + 3 padding)
            val payload24 = stride24 * h24
            assertTrue(OpenClipboard(null) != 0)
            try {
                EmptyClipboard()
                val hMem24 = GlobalAlloc((GMEM_MOVEABLE or GMEM_ZEROINIT).toUInt(), (headerSize + payload24).toULong())
                assertNotNull(hMem24)
                val locked24 = GlobalLock(hMem24)
                assertNotNull(locked24)
                try {
                    val hdr24 = locked24.reinterpret<BITMAPINFOHEADER>().pointed
                    hdr24.biSize = headerSize.toUInt()
                    hdr24.biWidth = w24
                    hdr24.biHeight = h24 // bottom-up
                    hdr24.biPlanes = 1u
                    hdr24.biBitCount = 24u
                    hdr24.biCompression = BI_RGB.toUInt()
                    hdr24.biSizeImage = payload24.toUInt()

                    val px24 = ByteArray(payload24)
                    // Row 0 in bottom-up DIB is bottom row (y=1): blue (B=0xFF, G=0x10, R=0x20)
                    for (x in 0 until w24) {
                        px24[x * 3] = 0xFF.toByte()
                        px24[x * 3 + 1] = 0x10.toByte()
                        px24[x * 3 + 2] = 0x20.toByte()
                    }
                    // Row 1 in bottom-up DIB is top row (y=0): green (B=0x10, G=0xEE, R=0x30)
                    for (x in 0 until w24) {
                        px24[stride24 + x * 3] = 0x10.toByte()
                        px24[stride24 + x * 3 + 1] = 0xEE.toByte()
                        px24[stride24 + x * 3 + 2] = 0x30.toByte()
                    }
                    px24.usePinned { pinned ->
                        memcpy(locked24.reinterpret<ByteVar>() + headerSize, pinned.addressOf(0), payload24.toULong())
                    }
                } finally {
                    GlobalUnlock(hMem24)
                }
                assertNotNull(SetClipboardData(CF_DIB.toUInt(), hMem24))
            } finally {
                CloseClipboard()
            }

            val decoded24 = nativeClipboard.getImageBitmap()
            assertNotNull(decoded24, "Expected 24-bit CF_DIB to decode into ImageBitmap")
            assertEquals(w24, decoded24.width)
            assertEquals(h24, decoded24.height)
            val outPx24 = IntArray(w24 * h24)
            decoded24.readPixels(outPx24)
            assertEquals(0xFF30EE10.toInt(), outPx24[0]) // top row y=0
            assertEquals(0xFF2010FF.toInt(), outPx24[w24]) // bottom row y=1

            // 4. CF_HDROP file list round-trip
            val paths = listOf("D:\\Sample\\one.txt", "D:\\Sample\\two.png")
            nativeClipboard.setFiles(paths)
            assertTrue(IsClipboardFormatAvailable(CF_HDROP.toUInt()) != 0)
            assertTrue(nativeClipboard.hasFiles())
            assertEquals(paths, nativeClipboard.getFiles())
        } finally {
            nativeClipboard.clear()
        }
    }

    @Test
    fun win32MinMaxSizeClampingAndDpiChangedScaling() {
        val window = ComposeWindow(
            initialTitle = "MinMaxDpiTest",
            initialWidthPx = 300,
            initialHeightPx = 220,
            undecorated = false,
        )
        try {
            val hwnd = window.hwnd()
            val d = window.backend.density.coerceAtLeast(0.5f)
            window.minimumSize = DpSize(240.dp, 180.dp)
            window.maximumSize = DpSize(480.dp, 360.dp)

            val expectedMinW = (240f * d).toInt()
            val expectedMaxW = (480f * d).toInt()

            // Verify WM_GETMINMAXINFO populates both ptMinTrackSize and ptMaxTrackSize
            memScoped {
                val mmi = alloc<MINMAXINFO>()
                SendMessageW(hwnd, WM_GETMINMAXINFO.toUInt(), 0uL, mmi.ptr.rawValue.toLong())
                assertTrue(
                    mmi.ptMinTrackSize.x >= expectedMinW - 1,
                    "Expected ptMinTrackSize.x >= $expectedMinW, got ${mmi.ptMinTrackSize.x}",
                )
                assertTrue(
                    mmi.ptMaxTrackSize.x >= expectedMaxW - 1,
                    "Expected ptMaxTrackSize.x >= $expectedMaxW, got ${mmi.ptMaxTrackSize.x}",
                )
                assertTrue(mmi.ptMaxTrackSize.x > mmi.ptMinTrackSize.x)
                assertTrue(mmi.ptMaxTrackSize.y > mmi.ptMinTrackSize.y)
            }

            // Clamp below minimum and above maximum
            window.backend.setSizePx(80, 60)
            assertEquals(window.backend.minimumSizePx, window.backend.contentSizePx)
            window.backend.setSizePx(1200, 1000)
            assertEquals(window.backend.maximumSizePx, window.backend.contentSizePx)

            // Simulate WM_DPICHANGED to 192 DPI (2.0x density) with suggested rect
            memScoped {
                val suggested = alloc<RECT>()
                suggested.left = 100
                suggested.top = 100
                suggested.right = 700
                suggested.bottom = 550
                val dpiWParam = ((192uL shl 16) or 192uL)
                SendMessageW(hwnd, WM_DPICHANGED.toUInt(), dpiWParam, suggested.ptr.rawValue.toLong())
            }
            assertEquals(2.0f, window.density.density, 0.001f)
            assertEquals(IntSize(480, 360), window.backend.minimumSizePx)
            assertEquals(IntSize(960, 720), window.backend.maximumSizePx)
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32WindowIconSetReplaceAndClear() {
        registerSkikoComposeImplementation()
        val window = ComposeWindow(
            initialTitle = "IconTest",
            initialWidthPx = 200,
            initialHeightPx = 150,
            undecorated = false,
        )
        try {
            val win32 = window.backend as Win32Window
            val hwnd = window.hwnd()

            // 1. Raw ARGB pixels
            val pixels = IntArray(32 * 32) { 0xFF3388FF.toInt() }
            window.setIcon(pixels, 32, 32)
            assertTrue(win32.hasCustomIcon)
            val firstBig = SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_BIG.toULong(), 0L)
            val firstSmall = SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_SMALL.toULong(), 0L)
            assertNotEquals(0L, firstBig)
            assertEquals(firstBig, firstSmall)

            // 2. Painter icon replaces HICON safely
            window.icon = ColorPainter(Color(0xFFE91E63))
            assertTrue(win32.hasCustomIcon)
            val secondBig = SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_BIG.toULong(), 0L)
            assertNotEquals(0L, secondBig)
            assertNotEquals(firstBig, secondBig)

            // 3. ImageBitmap icon
            val bmp = ImageBitmap(16, 16, ImageBitmapConfig.Argb8888, hasAlpha = true)
            window.setIcon(bmp)
            assertTrue(win32.hasCustomIcon)
            val thirdBig = SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_BIG.toULong(), 0L)
            assertNotEquals(0L, thirdBig)

            // 4. Clear icon
            window.icon = null
            assertFalse(win32.hasCustomIcon)
            assertEquals(0L, SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_BIG.toULong(), 0L))
            assertEquals(0L, SendMessageW(hwnd, WM_GETICON.toUInt(), ICON_SMALL.toULong(), 0L))
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32LiveResizeAndFilesDropped() {
        val window = ComposeWindow(
            initialTitle = "LiveResizeDropTest",
            initialWidthPx = 200,
            initialHeightPx = 150,
            undecorated = true,
        )
        val droppedFiles = mutableListOf<List<String>>()
        try {
            window.onFilesDropped = { droppedFiles.add(it) }
            window.setContent {
                Layout(
                    modifier = Modifier.drawBehind { drawRect(Color(0xFF223344)) },
                    measurePolicy = { _, c -> layout(c.maxWidth, c.maxHeight) {} },
                )
            }
            val win32 = window.backend as Win32Window
            val hwnd = window.hwnd()

            // Live resize sequence
            SendMessageW(hwnd, WM_ENTERSIZEMOVE.toUInt(), 0uL, 0L)
            assertTrue(win32.isInSizeMove)
            memScoped {
                val rect = alloc<RECT>()
                rect.left = 0; rect.top = 0; rect.right = 320; rect.bottom = 240
                SendMessageW(hwnd, WM_SIZING.toUInt(), 0uL, rect.ptr.rawValue.toLong())
            }
            SendMessageW(
                hwnd,
                WM_SIZE.toUInt(),
                SIZE_RESTORED.toULong(),
                packMouseLParam(320, 240),
            )
            assertEquals(IntSize(320, 240), win32.contentSizePx)
            SendMessageW(hwnd, WM_TIMER.toUInt(), 1uL, 0L)
            SendMessageW(hwnd, WM_EXITSIZEMOVE.toUInt(), 0uL, 0L)
            assertFalse(win32.isInSizeMove)

            // Synthesize real Win32 HDROP and dispatch WM_DROPFILES
            val expected = listOf("C:\\test\\drop1.txt", "C:\\test\\drop2.png")
            var chars = 1
            for (p in expected) chars += p.length + 1
            val utf16 = CharArray(chars)
            var idx = 0
            for (p in expected) {
                for (c in p) utf16[idx++] = c
                utf16[idx++] = '\u0000'
            }
            utf16[idx] = '\u0000'
            val headerSize = sizeOf<DROPFILES>().toInt()
            val payloadBytes = utf16.size * 2
            val hDropMem = GlobalAlloc((GMEM_MOVEABLE or GMEM_ZEROINIT).toUInt(), (headerSize + payloadBytes).toULong())
            assertNotNull(hDropMem)
            val locked = GlobalLock(hDropMem)
            assertNotNull(locked)
            try {
                val df = locked.reinterpret<DROPFILES>().pointed
                df.pFiles = headerSize.toUInt()
                df.pt.x = 25
                df.pt.y = 30
                df.fNC = 0
                df.fWide = 1
                utf16.usePinned { pinned ->
                    memcpy(locked.reinterpret<ByteVar>() + headerSize, pinned.addressOf(0), payloadBytes.toULong())
                }
            } finally {
                GlobalUnlock(hDropMem)
            }
            // Note: Win32Window.handleDropFiles calls DragFinish(hDrop) which frees hDropMem!
            SendMessageW(hwnd, WM_DROPFILES.toUInt(), hDropMem.rawValue.toLong().toULong(), 0L)
            assertEquals(listOf(expected), droppedFiles)
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32ModalDialogDisablesOwnerAndRestoresOnClose() {
        val owner = ComposeWindow(
            initialTitle = "ModalOwner",
            initialWidthPx = 220,
            initialHeightPx = 160,
            undecorated = true,
        )
        val sibling = ComposeWindow(
            initialTitle = "ModalSibling",
            initialWidthPx = 220,
            initialHeightPx = 160,
            undecorated = true,
        )
        try {
            val ownerHwnd = owner.hwnd()
            val siblingHwnd = sibling.hwnd()
            assertTrue(IsWindowEnabled(ownerHwnd) != 0)
            assertTrue(IsWindowEnabled(siblingHwnd) != 0)

            // 1. DocumentModal disables ONLY owner and links GWLP_HWNDPARENT
            val docDialog = ComposeDialog(
                initialTitle = "DocModalDialog",
                initialWidthPx = 160,
                initialHeightPx = 120,
                undecorated = true,
                ownerWindow = owner,
                modalityType = DialogModalityType.DocumentModal,
            )
            try {
                docDialog.visible = true
                assertEquals(
                    owner.nativeHandle,
                    GetWindowLongPtrW(docDialog.hwnd(), GWLP_HWNDPARENT),
                )
                assertEquals(0, IsWindowEnabled(ownerHwnd), "DocumentModal must disable owner window")
                assertTrue(IsWindowEnabled(siblingHwnd) != 0, "DocumentModal must not disable unrelated sibling")
            } finally {
                docDialog.dispose()
            }
            assertTrue(IsWindowEnabled(ownerHwnd) != 0, "Disposing DocumentModal must re-enable owner")

            // 2. ApplicationModal disables BOTH owner and sibling, and restores on hide
            val appDialog = ComposeDialog(
                initialTitle = "AppModalDialog",
                initialWidthPx = 160,
                initialHeightPx = 120,
                undecorated = true,
                ownerWindow = owner,
                modalityType = DialogModalityType.ApplicationModal,
            )
            try {
                appDialog.visible = true
                assertEquals(0, IsWindowEnabled(ownerHwnd), "ApplicationModal must disable owner")
                assertEquals(0, IsWindowEnabled(siblingHwnd), "ApplicationModal must disable sibling")
                appDialog.visible = false
                assertTrue(IsWindowEnabled(ownerHwnd) != 0, "Hiding ApplicationModal must re-enable owner")
                assertTrue(IsWindowEnabled(siblingHwnd) != 0, "Hiding ApplicationModal must re-enable sibling")
            } finally {
                appDialog.dispose()
            }

            // 3. Modeless leaves owner enabled
            val modeless = ComposeDialog(
                initialTitle = "ModelessDialog",
                initialWidthPx = 160,
                initialHeightPx = 120,
                undecorated = true,
                ownerWindow = owner,
                modalityType = DialogModalityType.Modeless,
            )
            try {
                modeless.visible = true
                assertTrue(IsWindowEnabled(ownerHwnd) != 0, "Modeless dialog must leave owner enabled")
            } finally {
                modeless.dispose()
            }
        } finally {
            sibling.dispose()
            owner.dispose()
        }
    }

    @Test
    fun win32MultiWindowIndependentRenderingWithoutVsyncStall() {
        val tmpDir = NativeDesktopPlatform.getEnv("TEMP") ?: "."
        val path1 = "$tmpDir\\compose_win32_multi_1.png"
        val path2 = "$tmpDir\\compose_win32_multi_2.png"
        remove(path1)
        remove(path2)

        val win1 = ComposeWindow(
            initialTitle = "MultiWin1",
            initialWidthPx = 120,
            initialHeightPx = 80,
            undecorated = true,
        )
        val win2 = ComposeWindow(
            initialTitle = "MultiWin2",
            initialWidthPx = 120,
            initialHeightPx = 80,
            undecorated = true,
        )
        try {
            win1.setContent {
                Layout(
                    modifier = Modifier.drawBehind { drawRect(Color(0xFFDD2222)) },
                    measurePolicy = { _, c -> layout(c.maxWidth, c.maxHeight) {} },
                )
            }
            win2.setContent {
                Layout(
                    modifier = Modifier.drawBehind { drawRect(Color(0xFF22CC44)) },
                    measurePolicy = { _, c -> layout(c.maxWidth, c.maxHeight) {} },
                )
            }

            // Mark both dirty and render through Win32WindowRegistry across multiple frames
            repeat(3) {
                win1.backend.requestFrame()
                win2.backend.requestFrame()
                Win32WindowRegistry.renderDirtyWindows(Win32Clock.monotonicTimeNanos())
            }

            assertTrue(win1.captureScreenshotToFile(path1))
            assertTrue(win2.captureScreenshotToFile(path2))

            val bmp1 = decodePngToBitmap(path1)
            val bmp2 = decodePngToBitmap(path2)
            try {
                val c1 = bmp1.getColor(60, 40)
                val c2 = bmp2.getColor(60, 40)
                assertTrue(abs(((c1 shr 16) and 0xFF) - 0xDD) <= 4 && ((c1 shr 8) and 0xFF) < 0x30)
                assertTrue(abs(((c2 shr 8) and 0xFF) - 0xCC) <= 4 && ((c2 shr 16) and 0xFF) < 0x30)
            } finally {
                bmp1.close()
                bmp2.close()
            }
        } finally {
            win2.dispose()
            win1.dispose()
            remove(path1)
            remove(path2)
        }
    }

    @Test
    fun win32GpuAndSoftwareRenderSkslShaderBlurEffectAndDropShadow() {
        val tmpDir = NativeDesktopPlatform.getEnv("TEMP") ?: "."
        val sksl = """
            half4 main(float2 fragCoord) {
                return half4(1.0, 0.0, 1.0, 1.0);
            }
        """.trimIndent()
        val effect = RuntimeEffect.makeForShader(sksl)

        fun verifyRendererMode(api: Win32RenderApi, suffix: String) {
            val path = "$tmpDir\\compose_win32_fx_$suffix.png"
            remove(path)
            val window = ComposeWindow(
                initialTitle = "FxTest-$suffix",
                initialWidthPx = 240,
                initialHeightPx = 160,
                undecorated = true,
            )
            try {
                val win32 = window.backend as Win32Window
                if (api != Win32RenderApi.AUTO) {
                    win32.forceRendererForTest(api)
                    if (api == Win32RenderApi.SOFTWARE) {
                        assertFalse(win32.isGpuAccelerated)
                    }
                }

                window.setContent {
                    val density = LocalDensity.current
                    val shaderBrush = remember {
                        ShaderBrush(effect.makeShader(null, null, null).asComposeShader())
                    }
                    Box(
                        Modifier
                            .fillMaxSize()
                            .drawBehind {
                                drawRect(Color(0xFF11162C))
                                // Top-left SkSL magenta shader square (8..52, 8..52)
                                drawRect(
                                    brush = shaderBrush,
                                    topLeft = Offset(8f, 8f),
                                    size = Size(44f, 44f),
                                )
                            }
                    ) {
                        // Top-right BlurEffect cyan glow
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    renderEffect = BlurEffect(
                                        radiusX = 12f,
                                        radiusY = 12f,
                                        edgeTreatment = TileMode.Decal,
                                    )
                                }
                                .drawBehind {
                                    drawRect(
                                        color = Color(0xAA22D3EE),
                                        topLeft = Offset(size.width - 48f, 8f),
                                        size = Size(40f, 40f),
                                    )
                                }
                        )
                        // Bottom-center white card (80..140, 76..116 px) with red-orange dropShadow
                        val cardModifier = with(density) {
                            Modifier
                                .offset(x = 80.toDp(), y = 76.toDp())
                                .size(width = 60.toDp(), height = 40.toDp())
                                .dropShadow(
                                    shape = RectangleShape,
                                    shadow = Shadow(
                                        radius = 6.toDp(),
                                        color = Color(0xFFFF3300),
                                        offset = DpOffset(12.toDp(), 12.toDp()),
                                    ),
                                )
                        }
                        Box(cardModifier.drawBehind { drawRect(Color.White) })
                    }
                }

                assertTrue(
                    window.captureScreenshotToFile(path),
                    "captureScreenshotToFile failed for $suffix",
                )
                val bmp = decodePngToBitmap(path)
                try {
                    // 1. Background corner (bottom-left) stays navy #11162C
                    val bg = bmp.getColor(8, bmp.height - 8)
                    val bgR = (bg shr 16) and 0xFF
                    val bgG = (bg shr 8) and 0xFF
                    val bgB = bg and 0xFF
                    assertTrue(
                        abs(bgR - 0x11) <= 5 && abs(bgG - 0x16) <= 5 && abs(bgB - 0x2C) <= 5,
                        "[$suffix] Expected navy bg #11162C, got #${bg.toUInt().toString(16)}",
                    )

                    // 2. SkSL shader region renders pure magenta (R>240, G<15, B>240)
                    val skslPx = bmp.getColor(24, 24)
                    val sR = (skslPx shr 16) and 0xFF
                    val sG = (skslPx shr 8) and 0xFF
                    val sB = skslPx and 0xFF
                    assertTrue(
                        sR > 240 && sG < 15 && sB > 240,
                        "[$suffix] Expected SkSL magenta pixel, got #${skslPx.toUInt().toString(16)}",
                    )

                    // 3. BlurEffect region near top-right shows cyan glow
                    val blurPx = bmp.getColor(bmp.width - 24, 24)
                    val blG = (blurPx shr 8) and 0xFF
                    val blB = blurPx and 0xFF
                    assertTrue(
                        blG > bgG + 30 && blB > bgB + 30,
                        "[$suffix] Expected cyan BlurEffect pixel, got #${blurPx.toUInt().toString(16)}",
                    )

                    // 4. White card interior (110, 96) + red-orange dropShadow right below card (115, 122)
                    val cardPx = bmp.getColor(110, 96)
                    assertTrue(
                        ((cardPx shr 16) and 0xFF) > 245 &&
                            ((cardPx shr 8) and 0xFF) > 245 &&
                            (cardPx and 0xFF) > 245,
                        "[$suffix] Expected white card pixel, got #${cardPx.toUInt().toString(16)}",
                    )

                    val shadowPx = bmp.getColor(115, 122)
                    val shR = (shadowPx shr 16) and 0xFF
                    assertTrue(
                        shR > bgR + 40,
                        "[$suffix] Expected red-orange dropShadow pixel at (115,122), got #${shadowPx.toUInt().toString(16)}",
                    )
                } finally {
                    bmp.close()
                }
            } finally {
                window.dispose()
                remove(path)
            }
        }

        try {
            // Test default renderer (D3D12 on GPU machines), explicit OpenGL, AND zero-copy Software DIB
            verifyRendererMode(api = Win32RenderApi.AUTO, suffix = "d3d12")
            verifyRendererMode(api = Win32RenderApi.OPENGL, suffix = "gl")
            verifyRendererMode(api = Win32RenderApi.SOFTWARE, suffix = "sw")
        } finally {
            effect.close()
        }
    }

    @Test
    fun windowComposableIconAndNestedModalDialogInsideApplication() = runBlocking {
        var sawCustomIconOnWindow = false
        var sawOwnerDisabledWhileDialogVisible = false
        var sawOwnerReEnabledAfterDialogClosed = false

        awaitApplication {
            CompositionLocalProvider(
                LocalWindowExceptionHandlerFactory provides WindowExceptionHandlerFactory {
                    WindowExceptionHandler { throw it }
                }
            ) {
                var showDialog by remember { mutableStateOf(true) }
                val windowIcon = remember { ColorPainter(Color(0xFF00C853)) }

                Window(
                    onCloseRequest = ::exitApplication,
                    visible = true,
                    title = "AppIconModalTest",
                    icon = windowIcon,
                    state = WindowState(size = DpSize(220.dp, 160.dp)),
                    undecorated = true,
                ) {
                    val parentWindow = this.window
                    val parentHwnd = parentWindow.hwnd()
                    val parentWin32 = parentWindow.backend as Win32Window

                    if (showDialog) {
                        DialogWindow(
                            onCloseRequest = { showDialog = false },
                            visible = true,
                            title = "NestedModalDialog",
                            state = DialogState(size = DpSize(140.dp, 100.dp)),
                            undecorated = true,
                            modalityType = DialogModalityType.DocumentModal,
                        ) {
                            LaunchedEffect(Unit) {
                                sawCustomIconOnWindow = parentWin32.hasCustomIcon &&
                                    SendMessageW(parentHwnd, WM_GETICON.toUInt(), ICON_BIG.toULong(), 0L) != 0L
                                sawOwnerDisabledWhileDialogVisible = IsWindowEnabled(parentHwnd) == 0
                                showDialog = false
                            }
                            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color(0xFF222233)) })
                        }
                    } else {
                        LaunchedEffect(Unit) {
                            sawOwnerReEnabledAfterDialogClosed = IsWindowEnabled(parentHwnd) != 0
                            exitApplication()
                        }
                    }
                    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color(0xFF11162C)) })
                }
            }
        }

        assertTrue(sawCustomIconOnWindow, "Expected Window(icon = ...) to install Win32 HICON")
        assertTrue(sawOwnerDisabledWhileDialogVisible, "Expected nested DocumentModal DialogWindow to disable owner")
        assertTrue(sawOwnerReEnabledAfterDialogClosed, "Expected closing DialogWindow to re-enable owner")
    }

    @Test
    fun win32MouseMoveCoalescingRespectsDeferFlagAndPreservesButtonTransitions() {
        val window = ComposeWindow(
            initialTitle = "MouseCoalesceTest",
            initialWidthPx = 240,
            initialHeightPx = 200,
            undecorated = true,
        )
        data class PointerRecord(val type: PointerEventType, val pos: Offset)
        val records = mutableListOf<PointerRecord>()

        val previousDefer = Win32WindowRegistry.deferMouseMoveCoalescing
        try {
            window.setContent {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val pos = ev.changes.firstOrNull()?.position ?: Offset.Zero
                                    records.add(PointerRecord(ev.type, pos))
                                }
                            }
                        }
                )
            }
            pumpWin32Turn(window, turns = 3)
            val hwnd = window.hwnd()

            // Prime pointer inside window so Enter event doesn't skew Move assertions
            SendMessageW(hwnd, WM_MOUSEMOVE.toUInt(), 0uL, packMouseLParam(5, 5))
            records.clear()

            // 1. Default mode (deferMouseMoveCoalescing = false): coalesce consecutive WM_MOUSEMOVE
            //    messages for the same HWND & wParam, without dropping button transitions.
            Win32WindowRegistry.deferMouseMoveCoalescing = false
            for (step in 1..5) {
                PostMessageW(hwnd, WM_MOUSEMOVE.toUInt(), 0uL, packMouseLParam(step * 10, step * 10))
            }
            PostMessageW(hwnd, WM_LBUTTONDOWN.toUInt(), MK_LBUTTON.toULong(), packMouseLParam(50, 50))
            for (step in 6..8) {
                PostMessageW(hwnd, WM_MOUSEMOVE.toUInt(), MK_LBUTTON.toULong(), packMouseLParam(step * 10, step * 10))
            }
            PostMessageW(hwnd, WM_LBUTTONUP.toUInt(), 0uL, packMouseLParam(80, 80))

            var coalescedDone = false
            NativeDesktopPlatform.mainDispatcher.dispatch(
                EmptyCoroutineContext,
                Runnable { coalescedDone = true },
            )
            NativeDesktopPlatform.runEventLoop { !coalescedDone }

            val movesAndClicks = records.filter {
                it.type == PointerEventType.Move ||
                    it.type == PointerEventType.Press ||
                    it.type == PointerEventType.Release
            }
            assertEquals(
                listOf(
                    PointerRecord(PointerEventType.Move, Offset(50f, 50f)),
                    PointerRecord(PointerEventType.Press, Offset(50f, 50f)),
                    PointerRecord(PointerEventType.Move, Offset(80f, 80f)),
                    PointerRecord(PointerEventType.Release, Offset(80f, 80f)),
                ),
                movesAndClicks,
                "Expected consecutive WM_MOUSEMOVE messages to coalesce while preserving Press/Release order",
            )

            // 2. Gated mode (deferMouseMoveCoalescing = true): deliver every queued WM_MOUSEMOVE
            records.clear()
            Win32WindowRegistry.deferMouseMoveCoalescing = true
            for (step in 1..5) {
                PostMessageW(hwnd, WM_MOUSEMOVE.toUInt(), 0uL, packMouseLParam(step * 12, step * 8))
            }

            var deferredDone = false
            NativeDesktopPlatform.mainDispatcher.dispatch(
                EmptyCoroutineContext,
                Runnable { deferredDone = true },
            )
            NativeDesktopPlatform.runEventLoop { !deferredDone }

            val deferredMoves = records.filter { it.type == PointerEventType.Move }
            assertEquals(
                listOf(
                    PointerRecord(PointerEventType.Move, Offset(12f, 8f)),
                    PointerRecord(PointerEventType.Move, Offset(24f, 16f)),
                    PointerRecord(PointerEventType.Move, Offset(36f, 24f)),
                    PointerRecord(PointerEventType.Move, Offset(48f, 32f)),
                    PointerRecord(PointerEventType.Move, Offset(60f, 40f)),
                ),
                deferredMoves,
                "Expected all queued WM_MOUSEMOVE messages to be delivered when deferMouseMoveCoalescing == true",
            )
        } finally {
            Win32WindowRegistry.deferMouseMoveCoalescing = previousDefer
            window.dispose()
        }
    }

    @Test
    fun win32MonitorRefreshRateIsClampedAndResizePaintDeduplicatesToSingleRender() {
        val window = ComposeWindow(
            initialTitle = "RefreshRateResizeDedupTest",
            initialWidthPx = 220,
            initialHeightPx = 150,
            undecorated = true,
        )
        try {
            window.setContent {
                Layout(
                    modifier = Modifier.drawBehind { drawRect(Color(0xFF1A2538)) },
                    measurePolicy = { _, c -> layout(c.maxWidth, c.maxHeight) {} },
                )
            }
            val win32 = window.backend as Win32Window
            val hwnd = window.hwnd()

            val queriedHz = queryMonitorRefreshRateHz(hwnd)
            assertTrue(
                queriedHz in MIN_REFRESH_RATE_HZ..MAX_REFRESH_RATE_HZ,
                "Expected monitor refresh rate in $MIN_REFRESH_RATE_HZ..$MAX_REFRESH_RATE_HZ Hz, got $queriedHz",
            )
            assertTrue(
                win32.refreshRateHz in MIN_REFRESH_RATE_HZ..MAX_REFRESH_RATE_HZ,
                "Expected window refreshRateHz in $MIN_REFRESH_RATE_HZ..$MAX_REFRESH_RATE_HZ Hz, got ${win32.refreshRateHz}",
            )
            assertEquals(1_000_000_000L / win32.refreshRateHz, win32.frameIntervalNanos)

            // Reset render counter and dispatch a full live-resize burst:
            // WM_ENTERSIZEMOVE -> WM_SIZING -> WM_SIZE -> WM_PAINT -> WM_TIMER -> WM_EXITSIZEMOVE.
            // Must render at most ONCE (in WM_SIZE) instead of 3-4 redundant renders!
            win32.renderCountForTest = 0
            SendMessageW(hwnd, WM_ENTERSIZEMOVE.toUInt(), 0uL, 0L)
            memScoped {
                val rect = alloc<RECT>()
                rect.left = 0; rect.top = 0; rect.right = 340; rect.bottom = 260
                SendMessageW(hwnd, WM_SIZING.toUInt(), 0uL, rect.ptr.rawValue.toLong())
            }
            SendMessageW(
                hwnd,
                WM_SIZE.toUInt(),
                SIZE_RESTORED.toULong(),
                packMouseLParam(340, 260),
            )
            SendMessageW(hwnd, WM_PAINT.toUInt(), 0uL, 0L)
            SendMessageW(hwnd, WM_TIMER.toUInt(), 1uL, 0L)
            SendMessageW(hwnd, WM_EXITSIZEMOVE.toUInt(), 0uL, 0L)

            assertEquals(
                1,
                win32.renderCountForTest,
                "Expected resize+paint+timer burst to deduplicate to 1 render, got ${win32.renderCountForTest}",
            )
        } finally {
            window.dispose()
        }
    }

    @Test
    fun win32LiveDragResizeBurstPacesIntermediateRendersAndRendersFinalSize() {
        val window = ComposeWindow(
            initialTitle = "LiveDragResizePacingTest",
            initialWidthPx = 220,
            initialHeightPx = 150,
            undecorated = true,
        )
        try {
            window.setContent {
                Layout(
                    modifier = Modifier.drawBehind { drawRect(Color(0xFF1A2538)) },
                    measurePolicy = { _, c -> layout(c.maxWidth, c.maxHeight) {} },
                )
            }
            // Warm up initial compose/renderer state before measuring resize burst pacing.
            pumpWin32Turn(window, turns = 1)

            val win32 = window.backend as Win32Window
            val hwnd = window.hwnd()
            val resizeSteps = listOf(
                IntSize(240, 160),
                IntSize(260, 180),
                IntSize(280, 200),
                IntSize(300, 220),
                IntSize(320, 240),
            )

            win32.renderCountForTest = 0
            SendMessageW(hwnd, WM_ENTERSIZEMOVE.toUInt(), 0uL, 0L)
            for (step in resizeSteps) {
                SendMessageW(
                    hwnd,
                    WM_SIZE.toUInt(),
                    SIZE_RESTORED.toULong(),
                    packMouseLParam(step.width, step.height),
                )
            }

            assertEquals(
                1,
                win32.renderCountForTest,
                "Expected 5 rapid WM_SIZE messages within frame interval to render once during burst, got ${win32.renderCountForTest}",
            )
            assertEquals(resizeSteps.last(), win32.contentSizePx)

            SendMessageW(hwnd, WM_EXITSIZEMOVE.toUInt(), 0uL, 0L)
            assertFalse(win32.isInSizeMove)
            assertTrue(
                win32.renderCountForTest < resizeSteps.size,
                "Expected paced render count < ${resizeSteps.size}, got ${win32.renderCountForTest}",
            )
            assertEquals(
                2,
                win32.renderCountForTest,
                "Expected 1 burst render + 1 WM_EXITSIZEMOVE catch-up render, got ${win32.renderCountForTest}",
            )
            assertEquals(resizeSteps.last(), win32.contentSizePx)
            assertEquals(resizeSteps.last(), win32.lastRenderedSizePxForTest)
            when (val renderer = win32.activeRenderer) {
                is Win32Direct3DRenderer -> {
                    assertEquals(resizeSteps.last().width, renderer.currentWidth)
                    assertEquals(resizeSteps.last().height, renderer.currentHeight)
                }
                is Win32SoftwareRenderer -> {
                    assertEquals(resizeSteps.last().width, renderer.currentWidth)
                    assertEquals(resizeSteps.last().height, renderer.currentHeight)
                }
                else -> Unit
            }
        } finally {
            window.dispose()
        }
    }

    @OptIn(InternalCoroutinesApi::class)
    @Test
    fun win32MainImmediateDispatcherImplementsDelayAndRunsOnEventLoop() {
        ensureMainDispatcherInjected()
        val immediate = NativeDesktopPlatform.mainDispatcher.immediate
        assertTrue(immediate is Delay, "Expected Win32 mainDispatcher.immediate to implement Delay")
        assertTrue(Dispatchers.Main.immediate is Delay, "Expected Dispatchers.Main.immediate to implement Delay")

        val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        var delayedRan = false
        val job = scope.launch {
            withContext(Dispatchers.Main.immediate) {
                delay(5L)
                delayedRan = true
            }
        }
        try {
            NativeDesktopPlatform.runEventLoop { !delayedRan }
        } finally {
            job.cancel()
            scope.cancel()
            var cleanupDone = false
            NativeDesktopPlatform.mainDispatcher.dispatch(
                EmptyCoroutineContext,
                Runnable { cleanupDone = true },
            )
            NativeDesktopPlatform.runEventLoop { !cleanupDone }
        }
        assertTrue(delayedRan, "Expected delay() inside Dispatchers.Main.immediate to resume on Win32 event loop")
    }

    @Test
    fun nativeDesktopRuntimeConfigCachesPlatformValuesAndResetsForTest() {
        val previousExit = NativeDesktopPlatform.getEnv("COMPOSE_EXIT_AFTER_FRAMES")
        try {
            memScoped {
                SetEnvironmentVariableW("COMPOSE_EXIT_AFTER_FRAMES".wcstr.ptr, "7".wcstr.ptr)
            }
            resetNativeDesktopRuntimeConfigForTest()
            assertEquals(7, NativeDesktopRuntimeConfig.exitAfterFrames)

            // Mutating the OS env var after caching must keep returning the cached value until reset
            memScoped {
                SetEnvironmentVariableW("COMPOSE_EXIT_AFTER_FRAMES".wcstr.ptr, "12".wcstr.ptr)
            }
            assertEquals(7, NativeDesktopRuntimeConfig.exitAfterFrames)

            resetNativeDesktopRuntimeConfigForTest()
            assertEquals(12, NativeDesktopRuntimeConfig.exitAfterFrames)
        } finally {
            memScoped {
                SetEnvironmentVariableW("COMPOSE_EXIT_AFTER_FRAMES".wcstr.ptr, previousExit?.wcstr?.ptr)
            }
            resetNativeDesktopRuntimeConfigForTest()
        }
    }

    @Test
    fun win32FrameStatsFormatsSevenPhasesAndResetsAccumulators() {
        try {
            Win32FrameStats.phaseAcquireNs = 1_100_000L
            Win32FrameStats.phaseRecomposeNs = 2_200_000L
            Win32FrameStats.phaseLayoutNs = 3_300_000L
            Win32FrameStats.phaseDrawRecNs = 4_400_000L
            Win32FrameStats.phaseDrawNs = 9_900_000L
            Win32FrameStats.phaseFlushNs = 5_500_000L
            Win32FrameStats.phasePresentNs = 6_600_000L

            Win32FrameStats.resetPhases()
            assertEquals(0L, Win32FrameStats.phaseAcquireNs)
            assertEquals(0L, Win32FrameStats.phaseRecomposeNs)
            assertEquals(0L, Win32FrameStats.phaseLayoutNs)
            assertEquals(0L, Win32FrameStats.phaseDrawRecNs)
            assertEquals(0L, Win32FrameStats.phaseDrawNs)
            assertEquals(0L, Win32FrameStats.phaseFlushNs)
            assertEquals(0L, Win32FrameStats.phasePresentNs)

            val spikeLine = Win32FrameStats.formatFrameSpike(
                api = "DIRECT3D",
                reason = "size",
                width = 1280,
                height = 720,
                totalNs = 23_100_000L,
                acquireNs = 1_100_000L,
                recomposeNs = 2_200_000L,
                layoutNs = 3_300_000L,
                drawRecNs = 4_400_000L,
                flushNs = 5_500_000L,
                presentNs = 6_600_000L,
                gapNs = 16_670_000L,
            )
            assertEquals(
                "[FRAME_SPIKE] api=DIRECT3D reason=size size=1280x720 total=23.10ms " +
                    "acquire=1.10ms recompose=2.20ms layout=3.30ms drawRec=4.40ms " +
                    "flush=5.50ms present=6.60ms gap=16.67ms",
                spikeLine,
            )

            val summaryLine = Win32FrameStats.formatFrameSummary(
                api = "DIRECT3D",
                totals = listOf(10_000_000L, 15_000_000L, 20_000_000L),
                recomposes = listOf(1_000_000L, 2_000_000L, 3_000_000L),
                layouts = listOf(1_500_000L, 2_500_000L, 3_500_000L),
                drawRecs = listOf(2_000_000L, 3_000_000L, 4_000_000L),
                flushes = listOf(2_500_000L, 3_500_000L, 4_500_000L),
                presents = listOf(500_000L, 1_000_000L, 1_500_000L),
                acquireMaxNs = 1_200_000L,
                inputMaxNs = 2_300_000L,
                tasksMaxNs = 3_400_000L,
            )
            assertEquals(
                "[FRAME_SUMMARY] api=DIRECT3D frames=3 p50=15.00ms p95=15.00ms max=20.00ms | " +
                    "recompose(p95=2.00ms,max=3.00ms) layout(p95=2.50ms,max=3.50ms) " +
                    "drawRec(p95=3.00ms,max=4.00ms) flush(p95=3.50ms,max=4.50ms) " +
                    "present(p95=1.00ms,max=1.50ms) acquireMax=1.20ms inputMax=2.30ms tasksMax=3.40ms",
                summaryLine,
            )
        } finally {
            Win32FrameStats.resetPhases()
        }
    }
}
