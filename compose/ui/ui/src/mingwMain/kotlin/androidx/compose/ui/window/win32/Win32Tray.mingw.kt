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

import androidx.compose.ui.window.NativeMenuEntry
import androidx.compose.ui.window.NativeTrayBackend
import androidx.compose.ui.window.Notification
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toLong
import kotlinx.cinterop.wcstr
import platform.windows.AppendMenuW
import platform.windows.CreatePopupMenu
import platform.windows.CreateWindowExW
import platform.windows.DefWindowProcW
import platform.windows.DestroyMenu
import platform.windows.DestroyWindow
import platform.windows.GetCursorPos
import platform.windows.GetModuleHandleW
import platform.windows.HMENU
import platform.windows.HWND
import platform.windows.HWND_MESSAGE
import platform.windows.IDI_APPLICATION
import platform.windows.LPARAM
import platform.windows.LRESULT
import platform.windows.LoadIconW
import platform.windows.MF_CHECKED
import platform.windows.MF_GRAYED
import platform.windows.MF_POPUP
import platform.windows.MF_SEPARATOR
import platform.windows.MF_STRING
import platform.windows.NIF_ICON
import platform.windows.NIF_INFO
import platform.windows.NIF_MESSAGE
import platform.windows.NIF_TIP
import platform.windows.NIIF_ERROR
import platform.windows.NIIF_INFO
import platform.windows.NIIF_NONE
import platform.windows.NIIF_WARNING
import platform.windows.NIM_ADD
import platform.windows.NIM_DELETE
import platform.windows.NIM_MODIFY
import platform.windows.NOTIFYICONDATAW
import platform.windows.POINT
import platform.windows.RegisterClassExW
import platform.windows.SetForegroundWindow
import platform.windows.Shell_NotifyIconW
import platform.windows.TPM_BOTTOMALIGN
import platform.windows.TPM_LEFTALIGN
import platform.windows.TPM_NONOTIFY
import platform.windows.TPM_RETURNCMD
import platform.windows.TrackPopupMenu
import platform.windows.UINT
import platform.windows.WM_LBUTTONDBLCLK
import platform.windows.WM_RBUTTONUP
import platform.windows.WNDCLASSEXW
import platform.windows.WPARAM

private const val WIN32_TRAY_CLASS_NAME = "ComposeNativeWin32TrayHost"
private var trayClassRegistered = false
private val activeTrays = mutableMapOf<Long, Win32Tray>()
private var nextTrayId: UInt = 1u

private fun win32TrayWndProc(
    hwnd: HWND?,
    msg: UINT,
    wParam: WPARAM,
    lParam: LPARAM,
): LRESULT {
    val tray = hwnd?.rawValue?.toLong()?.let { activeTrays[it] }
    if (tray != null && msg == WM_APP_TRAY) {
        tray.handleTrayEvent(lParam.toInt())
        return 0L
    }
    return DefWindowProcW(hwnd, msg, wParam, lParam)
}

internal class Win32Tray(
    initialTooltip: String?,
    private val onAction: () -> Unit,
) : NativeTrayBackend {

    private val hwnd: HWND
    private val trayId: UInt = nextTrayId++
    private var disposed = false
    private var menuEntries: List<NativeMenuEntry> = emptyList()

    init {
        val hInstance = GetModuleHandleW(null)
        memScoped {
            if (!trayClassRegistered) {
                val wc = alloc<WNDCLASSEXW>()
                wc.cbSize = sizeOf<WNDCLASSEXW>().toUInt()
                wc.lpfnWndProc = staticCFunction(::win32TrayWndProc)
                wc.hInstance = hInstance
                wc.lpszClassName = WIN32_TRAY_CLASS_NAME.wcstr.ptr
                RegisterClassExW(wc.ptr)
                trayClassRegistered = true
            }

            hwnd = CreateWindowExW(
                0u,
                WIN32_TRAY_CLASS_NAME.wcstr.ptr,
                "".wcstr.ptr,
                0u,
                0, 0, 0, 0,
                HWND_MESSAGE,
                null,
                hInstance,
                null,
            ) ?: error("Failed to create Win32 tray host window")

            activeTrays[hwnd.rawValue.toLong()] = this@Win32Tray

            val nid = alloc<NOTIFYICONDATAW>()
            nid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
            nid.hWnd = hwnd
            nid.uID = trayId
            nid.uFlags = (NIF_MESSAGE or NIF_ICON or NIF_TIP).toUInt()
            nid.uCallbackMessage = WM_APP_TRAY
            nid.hIcon = LoadIconW(null, IDI_APPLICATION)
            writeWideChars(nid.szTip, initialTooltip.orEmpty(), 128)
            Shell_NotifyIconW(NIM_ADD.toUInt(), nid.ptr)
        }
    }

    override fun setTooltip(tooltip: String?) {
        if (disposed) return
        memScoped {
            val nid = alloc<NOTIFYICONDATAW>()
            nid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
            nid.hWnd = hwnd
            nid.uID = trayId
            nid.uFlags = NIF_TIP.toUInt()
            writeWideChars(nid.szTip, tooltip.orEmpty(), 128)
            Shell_NotifyIconW(NIM_MODIFY.toUInt(), nid.ptr)
        }
    }

    override fun setMenuItems(items: List<NativeMenuEntry>) {
        menuEntries = items
    }

    override fun displayNotification(title: String, message: String, type: Notification.Type) {
        if (disposed) return
        memScoped {
            val nid = alloc<NOTIFYICONDATAW>()
            nid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
            nid.hWnd = hwnd
            nid.uID = trayId
            nid.uFlags = NIF_INFO.toUInt()
            nid.dwInfoFlags = when (type) {
                Notification.Type.None -> NIIF_NONE.toUInt()
                Notification.Type.Info -> NIIF_INFO.toUInt()
                Notification.Type.Warning -> NIIF_WARNING.toUInt()
                Notification.Type.Error -> NIIF_ERROR.toUInt()
            }
            writeWideChars(nid.szInfoTitle, title, 64)
            writeWideChars(nid.szInfo, message, 256)
            Shell_NotifyIconW(NIM_MODIFY.toUInt(), nid.ptr)
        }
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        memScoped {
            val nid = alloc<NOTIFYICONDATAW>()
            nid.cbSize = sizeOf<NOTIFYICONDATAW>().toUInt()
            nid.hWnd = hwnd
            nid.uID = trayId
            Shell_NotifyIconW(NIM_DELETE.toUInt(), nid.ptr)
        }
        activeTrays.remove(hwnd.rawValue.toLong())
        DestroyWindow(hwnd)
    }

    internal fun handleTrayEvent(mouseEvent: Int) {
        if (disposed) return
        when (mouseEvent) {
            WM_LBUTTONDBLCLK -> onAction()
            WM_RBUTTONUP -> showContextMenu()
        }
    }

    private fun showContextMenu() {
        if (menuEntries.isEmpty()) return
        val actions = mutableMapOf<Int, () -> Unit>()
        var nextCmdId = 1000
        val rootMenu = CreatePopupMenu() ?: return
        try {
            populateMenu(rootMenu, menuEntries, actions) { nextCmdId++ }
            memScoped {
                val pt = alloc<POINT>()
                GetCursorPos(pt.ptr)
                SetForegroundWindow(hwnd)
                val selected = TrackPopupMenu(
                    rootMenu,
                    (TPM_LEFTALIGN or TPM_BOTTOMALIGN or TPM_RETURNCMD or TPM_NONOTIFY).toUInt(),
                    pt.x,
                    pt.y,
                    0,
                    hwnd,
                    null,
                )
                if (selected != 0) {
                    actions[selected]?.invoke()
                }
            }
        } finally {
            DestroyMenu(rootMenu)
        }
    }

    private fun populateMenu(
        hMenu: HMENU,
        entries: List<NativeMenuEntry>,
        actions: MutableMap<Int, () -> Unit>,
        allocId: () -> Int,
    ): Unit = memScoped {
        for (entry in entries) {
            when (entry) {
                is NativeMenuEntry.Separator -> {
                    AppendMenuW(hMenu, MF_SEPARATOR.toUInt(), 0uL, null)
                }
                is NativeMenuEntry.Item -> {
                    val id = allocId()
                    actions[id] = entry.onClick
                    var flags = MF_STRING
                    if (!entry.enabled) flags = flags or MF_GRAYED
                    AppendMenuW(hMenu, flags.toUInt(), id.toULong(), entry.text.wcstr.ptr)
                }
                is NativeMenuEntry.Checkbox -> {
                    val id = allocId()
                    actions[id] = { entry.onCheckedChange(!entry.checked) }
                    var flags = MF_STRING
                    if (entry.checked) flags = flags or MF_CHECKED
                    if (!entry.enabled) flags = flags or MF_GRAYED
                    AppendMenuW(hMenu, flags.toUInt(), id.toULong(), entry.text.wcstr.ptr)
                }
                is NativeMenuEntry.SubMenu -> {
                    val subMenu = CreatePopupMenu()
                    if (subMenu != null) {
                        populateMenu(subMenu, entry.items, actions, allocId)
                        var flags = MF_POPUP
                        if (!entry.enabled) flags = flags or MF_GRAYED
                        AppendMenuW(
                            hMenu,
                            flags.toUInt(),
                            subMenu.rawValue.toLong().toULong(),
                            entry.text.wcstr.ptr,
                        )
                    }
                }
            }
        }
    }

    private fun writeWideChars(
        dest: kotlinx.cinterop.CArrayPointer<platform.windows.WCHARVar>,
        text: String,
        maxUnits: Int,
    ) {
        val count = minOf(text.length, maxUnits - 1)
        for (i in 0 until count) {
            dest[i] = text[i].code.toUShort()
        }
        dest[count] = 0u
    }
}
