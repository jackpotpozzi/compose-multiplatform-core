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

package androidx.compose.ui.platform

import kotlin.math.abs
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKStringFromUtf16
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.wcstr
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.posix.memcpy
import platform.posix.memset
import platform.windows.BITMAPINFOHEADER
import platform.windows.BITMAPV5HEADER
import platform.windows.BI_BITFIELDS
import platform.windows.BI_RGB
import platform.windows.CF_DIB
import platform.windows.CF_DIBV5
import platform.windows.CF_HDROP
import platform.windows.CF_UNICODETEXT
import platform.windows.CloseClipboard
import platform.windows.DROPFILES
import platform.windows.DragQueryFileW
import platform.windows.EmptyClipboard
import platform.windows.GMEM_MOVEABLE
import platform.windows.GMEM_ZEROINIT
import platform.windows.GetClipboardData
import platform.windows.GlobalAlloc
import platform.windows.GlobalFree
import platform.windows.GlobalLock
import platform.windows.GlobalSize
import platform.windows.GlobalUnlock
import platform.windows.HDROP__
import platform.windows.IsClipboardFormatAvailable
import platform.windows.OpenClipboard
import platform.windows.RegisterClipboardFormatW
import platform.windows.SetClipboardData
import platform.windows.Sleep
import platform.windows.WCHARVar

private const val LCS_SRGB_VALUE: UInt = 0x73524742u // 'sRGB'
private const val LCS_GM_IMAGES_VALUE: UInt = 4u

private val cfPngFormat: UInt by lazy {
    memScoped {
        RegisterClipboardFormatW("PNG".wcstr.ptr)
    }
}

private val win32Clipboard: NativeDesktopClipboard = NativeDesktopClipboard(
    readTextImpl = ::readWin32ClipboardText,
    writeTextImpl = ::writeWin32ClipboardText,
    hasTextImpl = { IsClipboardFormatAvailable(CF_UNICODETEXT.toUInt()) != 0 },
    readImagePngImpl = ::readWin32ClipboardImagePng,
    writeImagePngImpl = ::writeWin32ClipboardImagePng,
    hasImageImpl = ::hasWin32ClipboardImage,
    readFilesImpl = ::readWin32ClipboardFiles,
    writeFilesImpl = ::writeWin32ClipboardFiles,
    hasFilesImpl = { IsClipboardFormatAvailable(CF_HDROP.toUInt()) != 0 },
    clearImpl = ::clearWin32Clipboard,
    writeRichImpl = ::writeWin32ClipboardRich,
)

internal actual fun getPlatformNativeClipboard(): NativeDesktopClipboard = win32Clipboard

private fun openWin32ClipboardWithRetry(): Boolean {
    repeat(6) { attempt ->
        if (OpenClipboard(null) != 0) return true
        if (attempt < 5) {
            Sleep(5u)
        }
    }
    return false
}

private fun clearWin32Clipboard() {
    if (!openWin32ClipboardWithRetry()) return
    try {
        EmptyClipboard()
    } finally {
        CloseClipboard()
    }
}

private fun readWin32ClipboardText(): String? {
    if (IsClipboardFormatAvailable(CF_UNICODETEXT.toUInt()) == 0) return null
    if (!openWin32ClipboardWithRetry()) return null
    try {
        val handle = GetClipboardData(CF_UNICODETEXT.toUInt()) ?: return null
        val locked = GlobalLock(handle) ?: return null
        try {
            return locked.reinterpret<UShortVar>().toKStringFromUtf16()
        } finally {
            GlobalUnlock(handle)
        }
    } finally {
        CloseClipboard()
    }
}

private fun writeWin32ClipboardText(text: String?) {
    if (!openWin32ClipboardWithRetry()) return
    try {
        EmptyClipboard()
        if (text == null) return
        setClipboardUnicodeTextOpen(text)
    } finally {
        CloseClipboard()
    }
}

private fun setClipboardUnicodeTextOpen(text: String) {
    val utf16Units = CharArray(text.length + 1)
    for (i in text.indices) {
        utf16Units[i] = text[i]
    }
    utf16Units[text.length] = '\u0000'
    val byteCount = (utf16Units.size * 2).toULong()
    val hMem = GlobalAlloc(GMEM_MOVEABLE.toUInt(), byteCount) ?: return
    val locked = GlobalLock(hMem)
    if (locked == null) {
        GlobalFree(hMem)
        return
    }
    try {
        utf16Units.usePinned { pinned ->
            memcpy(locked, pinned.addressOf(0), byteCount)
        }
    } finally {
        GlobalUnlock(hMem)
    }
    if (SetClipboardData(CF_UNICODETEXT.toUInt(), hMem) == null) {
        GlobalFree(hMem)
    }
}

private fun hasWin32ClipboardImage(): Boolean {
    val pngFmt = cfPngFormat
    return (pngFmt != 0u && IsClipboardFormatAvailable(pngFmt) != 0) ||
        IsClipboardFormatAvailable(CF_DIBV5.toUInt()) != 0 ||
        IsClipboardFormatAvailable(CF_DIB.toUInt()) != 0
}

private fun readWin32ClipboardImagePng(): ByteArray? {
    if (!hasWin32ClipboardImage()) return null
    if (!openWin32ClipboardWithRetry()) return null
    try {
        // 1. Prefer native registered "PNG" clipboard format (lossless, preserves exact alpha/bytes)
        val pngFmt = cfPngFormat
        if (pngFmt != 0u && IsClipboardFormatAvailable(pngFmt) != 0) {
            val bytes = readGlobalBytesOpen(pngFmt)
            if (bytes != null && bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() &&
                bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() &&
                bytes[3] == 0x47.toByte()
            ) {
                return bytes
            }
        }

        // 2. Fall back to CF_DIBV5 or CF_DIB and encode as PNG via Skia
        val dibFormat = when {
            IsClipboardFormatAvailable(CF_DIBV5.toUInt()) != 0 -> CF_DIBV5.toUInt()
            IsClipboardFormatAvailable(CF_DIB.toUInt()) != 0 -> CF_DIB.toUInt()
            else -> return null
        }
        val dibBytes = readGlobalBytesOpen(dibFormat) ?: return null
        return decodeWin32DibToPng(dibBytes)
    } finally {
        CloseClipboard()
    }
}

private fun readGlobalBytesOpen(format: UInt): ByteArray? {
    val handle = GetClipboardData(format) ?: return null
    val size = GlobalSize(handle).toInt()
    if (size <= 0) return null
    val locked = GlobalLock(handle) ?: return null
    try {
        val result = ByteArray(size)
        result.usePinned { pinned ->
            memcpy(pinned.addressOf(0), locked, size.toULong())
        }
        return result
    } finally {
        GlobalUnlock(handle)
    }
}

private fun writeWin32ClipboardImagePng(bytes: ByteArray?) {
    if (!openWin32ClipboardWithRetry()) return
    try {
        EmptyClipboard()
        if (bytes == null || bytes.isEmpty()) return
        setClipboardImagePngOpen(bytes)
    } finally {
        CloseClipboard()
    }
}

private fun setClipboardImagePngOpen(pngBytes: ByteArray) {
    // 1. Store lossless registered "PNG" format
    val pngFmt = cfPngFormat
    if (pngFmt != 0u) {
        setGlobalBytesOpen(pngFmt, pngBytes)
    }

    // 2. Also store CF_DIBV5 (32-bit BGRA bottom-up) so standard Windows apps (Paint, Word, etc.)
    //    can paste the image directly, and Windows synthesizes CF_DIB / CF_BITMAP automatically.
    val dibV5Bytes = encodePngToWin32DibV5(pngBytes)
    if (dibV5Bytes != null) {
        setGlobalBytesOpen(CF_DIBV5.toUInt(), dibV5Bytes)
    }
}

private fun setGlobalBytesOpen(format: UInt, bytes: ByteArray) {
    if (bytes.isEmpty()) return
    val size = bytes.size.toULong()
    val hMem = GlobalAlloc(GMEM_MOVEABLE.toUInt(), size) ?: return
    val locked = GlobalLock(hMem)
    if (locked == null) {
        GlobalFree(hMem)
        return
    }
    try {
        bytes.usePinned { pinned ->
            memcpy(locked, pinned.addressOf(0), size)
        }
    } finally {
        GlobalUnlock(hMem)
    }
    if (SetClipboardData(format, hMem) == null) {
        GlobalFree(hMem)
    }
}

private fun encodePngToWin32DibV5(pngBytes: ByteArray): ByteArray? {
    val image = try {
        Image.makeFromEncoded(pngBytes)
    } catch (_: Throwable) {
        return null
    }
    val bitmap = Bitmap()
    return try {
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null
        val info = ImageInfo(
            width = width,
            height = height,
            colorType = ColorType.BGRA_8888,
            alphaType = ColorAlphaType.UNPREMUL,
            colorSpace = ColorSpace.sRGB,
        )
        if (!bitmap.allocPixels(info)) return null
        if (!image.readPixels(bitmap, 0, 0)) return null
        val rowBytes = width * 4
        val topDownPixels = bitmap.readPixels(info, rowBytes, 0, 0) ?: return null

        val headerSize = sizeOf<BITMAPV5HEADER>().toInt()
        val pixelSize = topDownPixels.size
        val out = ByteArray(headerSize + pixelSize)
        out.usePinned { pinned ->
            val basePtr: COpaquePointer = pinned.addressOf(0)
            memset(basePtr, 0, headerSize.toULong())
            val hdr = basePtr.reinterpret<BITMAPV5HEADER>().pointed
            hdr.bV5Size = headerSize.toUInt()
            hdr.bV5Width = width
            hdr.bV5Height = height // positive = bottom-up DIB for broadest Win32 compatibility
            hdr.bV5Planes = 1u
            hdr.bV5BitCount = 32u
            hdr.bV5Compression = BI_BITFIELDS.toUInt()
            hdr.bV5SizeImage = pixelSize.toUInt()
            hdr.bV5RedMask = 0x00FF0000u
            hdr.bV5GreenMask = 0x0000FF00u
            hdr.bV5BlueMask = 0x000000FFu
            hdr.bV5AlphaMask = 0xFF000000u
            hdr.bV5CSType = LCS_SRGB_VALUE
            hdr.bV5Intent = LCS_GM_IMAGES_VALUE
        }

        // Write pixels bottom-up into the DIB payload
        for (y in 0 until height) {
            val srcOffset = (height - 1 - y) * rowBytes
            val dstOffset = headerSize + y * rowBytes
            topDownPixels.copyInto(out, dstOffset, srcOffset, srcOffset + rowBytes)
        }
        out
    } catch (_: Throwable) {
        null
    } finally {
        bitmap.close()
        image.close()
    }
}

private fun decodeWin32DibToPng(dibBytes: ByteArray): ByteArray? {
    val minHeaderSize = sizeOf<BITMAPINFOHEADER>().toInt()
    if (dibBytes.size < minHeaderSize) return null

    var biSize = 0
    var width = 0
    var rawHeight = 0
    var bitCount = 0
    var compression = 0
    var clrUsed = 0
    var redMask = 0x00FF0000u
    var greenMask = 0x0000FF00u
    var blueMask = 0x000000FFu
    var alphaMask = 0xFF000000u

    dibBytes.usePinned { pinned ->
        val hdr = pinned.addressOf(0).reinterpret<BITMAPINFOHEADER>().pointed
        biSize = hdr.biSize.toInt()
        width = hdr.biWidth
        rawHeight = hdr.biHeight
        bitCount = hdr.biBitCount.toInt()
        compression = hdr.biCompression.toInt()
        clrUsed = hdr.biClrUsed.toInt()

        if (biSize >= sizeOf<BITMAPV5HEADER>().toInt() && dibBytes.size >= biSize) {
            val v5 = pinned.addressOf(0).reinterpret<BITMAPV5HEADER>().pointed
            if (compression == BI_BITFIELDS) {
                redMask = v5.bV5RedMask
                greenMask = v5.bV5GreenMask
                blueMask = v5.bV5BlueMask
                alphaMask = v5.bV5AlphaMask
            }
        }
    }

    val height = abs(rawHeight)
    val isTopDown = rawHeight < 0
    if (biSize < minHeaderSize || width <= 0 || height <= 0) return null
    if (bitCount != 32 && bitCount != 24) return null
    if (compression != BI_RGB && compression != BI_BITFIELDS) return null

    var pixelOffset = biSize + (clrUsed.coerceAtLeast(0) * 4)
    if (compression == BI_BITFIELDS && biSize == minHeaderSize) {
        if (dibBytes.size < biSize + 12) return null
        redMask = readLeUInt32(dibBytes, biSize)
        greenMask = readLeUInt32(dibBytes, biSize + 4)
        blueMask = readLeUInt32(dibBytes, biSize + 8)
        alphaMask = 0u
        pixelOffset = biSize + 12
    }

    val srcStride = ((width * bitCount + 31) / 32) * 4
    if (pixelOffset < 0 || pixelOffset + srcStride.toLong() * height > dibBytes.size) return null

    val dstRowBytes = width * 4
    val bgraPixels = ByteArray(dstRowBytes * height)
    var hasAnyNonZeroAlpha = false

    if (bitCount == 24) {
        for (y in 0 until height) {
            val srcY = if (isTopDown) y else (height - 1 - y)
            val srcRow = pixelOffset + srcY * srcStride
            val dstRow = y * dstRowBytes
            for (x in 0 until width) {
                val s = srcRow + x * 3
                val d = dstRow + x * 4
                bgraPixels[d] = dibBytes[s]
                bgraPixels[d + 1] = dibBytes[s + 1]
                bgraPixels[d + 2] = dibBytes[s + 2]
                bgraPixels[d + 3] = 0xFF.toByte()
            }
        }
        hasAnyNonZeroAlpha = true
    } else {
        val useStandardBgra = compression == BI_RGB ||
            (redMask == 0x00FF0000u && greenMask == 0x0000FF00u && blueMask == 0x000000FFu)
        val rShift = maskShift(redMask)
        val gShift = maskShift(greenMask)
        val bShift = maskShift(blueMask)
        val aShift = maskShift(alphaMask)

        for (y in 0 until height) {
            val srcY = if (isTopDown) y else (height - 1 - y)
            val srcRow = pixelOffset + srcY * srcStride
            val dstRow = y * dstRowBytes
            for (x in 0 until width) {
                val s = srcRow + x * 4
                val d = dstRow + x * 4
                if (useStandardBgra) {
                    val b = dibBytes[s]
                    val g = dibBytes[s + 1]
                    val r = dibBytes[s + 2]
                    val a = if (compression == BI_BITFIELDS && alphaMask == 0u) 0xFF.toByte() else dibBytes[s + 3]
                    if (a != 0.toByte()) hasAnyNonZeroAlpha = true
                    bgraPixels[d] = b
                    bgraPixels[d + 1] = g
                    bgraPixels[d + 2] = r
                    bgraPixels[d + 3] = a
                } else {
                    val px = readLeUInt32(dibBytes, s)
                    val r = extractMaskedByte(px, redMask, rShift)
                    val g = extractMaskedByte(px, greenMask, gShift)
                    val b = extractMaskedByte(px, blueMask, bShift)
                    val a = if (alphaMask != 0u) extractMaskedByte(px, alphaMask, aShift) else 0xFF
                    if (a != 0) hasAnyNonZeroAlpha = true
                    bgraPixels[d] = b.toByte()
                    bgraPixels[d + 1] = g.toByte()
                    bgraPixels[d + 2] = r.toByte()
                    bgraPixels[d + 3] = a.toByte()
                }
            }
        }

        // Legacy GDI CF_DIB 32bpp screenshots often leave the alpha byte zeroed for every pixel;
        // promote alpha to 0xFF in that case so the decoded image is visible rather than transparent.
        if (!hasAnyNonZeroAlpha) {
            var i = 3
            while (i < bgraPixels.size) {
                bgraPixels[i] = 0xFF.toByte()
                i += 4
            }
        }
    }

    val bitmap = Bitmap()
    return try {
        val info = ImageInfo(
            width = width,
            height = height,
            colorType = ColorType.BGRA_8888,
            alphaType = ColorAlphaType.UNPREMUL,
            colorSpace = ColorSpace.sRGB,
        )
        if (!bitmap.allocPixels(info)) return null
        if (!bitmap.installPixels(info, bgraPixels, dstRowBytes)) return null
        val image = Image.makeFromBitmap(bitmap)
        try {
            val data = image.encodeToData(EncodedImageFormat.PNG) ?: return null
            try {
                data.bytes
            } finally {
                data.close()
            }
        } finally {
            image.close()
        }
    } catch (_: Throwable) {
        null
    } finally {
        bitmap.close()
    }
}

private fun readLeUInt32(bytes: ByteArray, offset: Int): UInt {
    val b0 = bytes[offset].toUInt() and 0xFFu
    val b1 = bytes[offset + 1].toUInt() and 0xFFu
    val b2 = bytes[offset + 2].toUInt() and 0xFFu
    val b3 = bytes[offset + 3].toUInt() and 0xFFu
    return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
}

private fun maskShift(mask: UInt): Int {
    if (mask == 0u) return 0
    return mask.countTrailingZeroBits()
}

private fun extractMaskedByte(pixel: UInt, mask: UInt, shift: Int): Int {
    if (mask == 0u) return 0
    val maxVal = mask shr shift
    if (maxVal == 0u) return 0
    val raw = (pixel and mask) shr shift
    return ((raw * 255u) / maxVal).toInt().coerceIn(0, 255)
}

private fun readWin32ClipboardFiles(): List<String> {
    if (IsClipboardFormatAvailable(CF_HDROP.toUInt()) == 0) return emptyList()
    if (!openWin32ClipboardWithRetry()) return emptyList()
    try {
        val handle = GetClipboardData(CF_HDROP.toUInt()) ?: return emptyList()
        val hDrop = handle.reinterpret<HDROP__>()
        // Note: Do NOT call DragFinish on a clipboard HDROP handle — Windows owns it.
        return memScoped {
            val count = DragQueryFileW(hDrop, 0xFFFFFFFFu, null, 0u).toInt()
            if (count <= 0) return@memScoped emptyList()
            val files = ArrayList<String>(count)
            for (i in 0 until count) {
                val len = DragQueryFileW(hDrop, i.toUInt(), null, 0u).toInt()
                if (len > 0) {
                    val buf = allocArray<WCHARVar>(len + 1)
                    DragQueryFileW(hDrop, i.toUInt(), buf, (len + 1).toUInt())
                    files.add(buf.toKStringFromUtf16())
                }
            }
            files
        }
    } finally {
        CloseClipboard()
    }
}

private fun writeWin32ClipboardFiles(paths: List<String>?) {
    if (!openWin32ClipboardWithRetry()) return
    try {
        EmptyClipboard()
        val nonEmpty = paths?.filter { it.isNotEmpty() }
        if (nonEmpty.isNullOrEmpty()) return
        setClipboardFilesOpen(nonEmpty)
    } finally {
        CloseClipboard()
    }
}

private fun setClipboardFilesOpen(paths: List<String>) {
    var totalChars = 1 // final double-null terminator
    for (p in paths) {
        totalChars += p.length + 1
    }
    val utf16Units = CharArray(totalChars)
    var pos = 0
    for (p in paths) {
        for (i in p.indices) {
            utf16Units[pos++] = p[i]
        }
        utf16Units[pos++] = '\u0000'
    }
    utf16Units[pos] = '\u0000'

    val headerSize = sizeOf<DROPFILES>().toInt()
    val payloadBytes = utf16Units.size * 2
    val totalBytes = (headerSize + payloadBytes).toULong()
    val hMem = GlobalAlloc((GMEM_MOVEABLE or GMEM_ZEROINIT).toUInt(), totalBytes) ?: return
    val locked = GlobalLock(hMem)
    if (locked == null) {
        GlobalFree(hMem)
        return
    }
    try {
        val dropFiles = locked.reinterpret<DROPFILES>().pointed
        dropFiles.pFiles = headerSize.toUInt()
        dropFiles.pt.x = 0
        dropFiles.pt.y = 0
        dropFiles.fNC = 0
        dropFiles.fWide = 1
        val destPtr = locked.reinterpret<ByteVar>() + headerSize
        utf16Units.usePinned { pinned ->
            memcpy(destPtr, pinned.addressOf(0), payloadBytes.toULong())
        }
    } finally {
        GlobalUnlock(hMem)
    }
    if (SetClipboardData(CF_HDROP.toUInt(), hMem) == null) {
        GlobalFree(hMem)
    }
}

private fun writeWin32ClipboardRich(
    text: String?,
    imagePngBytes: ByteArray?,
    files: List<String>?,
) {
    if (!openWin32ClipboardWithRetry()) return
    try {
        EmptyClipboard()
        if (text != null) {
            setClipboardUnicodeTextOpen(text)
        }
        if (imagePngBytes != null && imagePngBytes.isNotEmpty()) {
            setClipboardImagePngOpen(imagePngBytes)
        }
        val nonEmptyFiles = files?.filter { it.isNotEmpty() }
        if (!nonEmptyFiles.isNullOrEmpty()) {
            setClipboardFilesOpen(nonEmptyFiles)
        }
    } finally {
        CloseClipboard()
    }
}
