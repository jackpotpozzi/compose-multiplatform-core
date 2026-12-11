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

package androidx.compose.ui.window.linux

import androidx.compose.ui.window.NativeDesktopPlatform
import androidx.compose.ui.window.NativeMenuEntry
import androidx.compose.ui.window.NativeTrayBackend
import androidx.compose.ui.window.Notification
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CFunction
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.cstr
import kotlinx.cinterop.invoke
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.free
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlinx.coroutines.Runnable
import platform.posix.RTLD_LAZY
import platform.posix.RTLD_LOCAL
import platform.posix.X_OK
import platform.posix._exit
import platform.posix.access
import platform.posix.dlopen
import platform.posix.dlsym
import platform.posix.execv
import platform.posix.fork
import platform.posix.getpid
import platform.posix.memset
import platform.posix.waitpid

// libdbus-1 ABI constants (verified on 64-bit LP64 Linux)
private const val DBUS_BUS_SESSION = 0
private const val DBUS_ERROR_SIZE = 32
private const val DBUS_MESSAGE_ITER_SIZE = 72
private const val DBUS_OBJECT_PATH_VTABLE_SIZE = 48
private const val DBUS_NAME_FLAG_DO_NOT_QUEUE: UInt = 0x4u

private const val DBUS_TYPE_BYTE = 'y'.code
private const val DBUS_TYPE_BOOLEAN = 'b'.code
private const val DBUS_TYPE_INT32 = 'i'.code
private const val DBUS_TYPE_UINT32 = 'u'.code
private const val DBUS_TYPE_STRING = 's'.code
private const val DBUS_TYPE_OBJECT_PATH = 'o'.code
private const val DBUS_TYPE_ARRAY = 'a'.code
private const val DBUS_TYPE_STRUCT = 'r'.code
private const val DBUS_TYPE_VARIANT = 'v'.code
private const val DBUS_TYPE_DICT_ENTRY = 'e'.code

private const val DBUS_HANDLER_RESULT_HANDLED = 0
private const val DBUS_HANDLER_RESULT_NOT_YET_HANDLED = 1

private const val SNI_OBJECT_PATH = "/StatusNotifierItem"
private const val SNI_INTERFACE = "org.kde.StatusNotifierItem"
private const val DBUS_PROPERTIES_INTERFACE = "org.freedesktop.DBus.Properties"
private const val DBUS_INTROSPECTABLE_INTERFACE = "org.freedesktop.DBus.Introspectable"

private const val SNI_INTROSPECTION_XML =
    """<!DOCTYPE node PUBLIC "-//freedesktop//DTD D-BUS Object Introspection 1.0//EN"
"http://www.freedesktop.org/standards/dbus/1.0/introspect.dtd">
<node>
  <interface name="org.kde.StatusNotifierItem">
    <property name="Category" type="s" access="read"/>
    <property name="Id" type="s" access="read"/>
    <property name="Title" type="s" access="read"/>
    <property name="Status" type="s" access="read"/>
    <property name="IconName" type="s" access="read"/>
    <property name="ItemIsMenu" type="b" access="read"/>
    <property name="ToolTip" type="(sa(iiay)ss)" access="read"/>
    <method name="Activate">
      <arg name="x" type="i" direction="in"/>
      <arg name="y" type="i" direction="in"/>
    </method>
    <method name="SecondaryActivate">
      <arg name="x" type="i" direction="in"/>
      <arg name="y" type="i" direction="in"/>
    </method>
    <method name="ContextMenu">
      <arg name="x" type="i" direction="in"/>
      <arg name="y" type="i" direction="in"/>
    </method>
  </interface>
  <interface name="org.freedesktop.DBus.Properties">
    <method name="Get">
      <arg name="interface_name" type="s" direction="in"/>
      <arg name="property_name" type="s" direction="in"/>
      <arg name="value" type="v" direction="out"/>
    </method>
    <method name="GetAll">
      <arg name="interface_name" type="s" direction="in"/>
      <arg name="properties" type="a{sv}" direction="out"/>
    </method>
  </interface>
</node>"""

private var nextTrayInstanceId = 1

internal class DbusLib private constructor(
    val errorInit: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val errorFree: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val errorIsSet: CPointer<CFunction<(COpaquePointer?) -> Int>>,
    val busGet: CPointer<CFunction<(Int, COpaquePointer?) -> COpaquePointer?>>,
    val busRequestName: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, UInt, COpaquePointer?) -> Int>>,
    val connectionUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val connectionFlush: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val connectionSend: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, CPointer<UIntVar>?) -> Int>>,
    val connectionSendWithReplyAndBlock: CPointer<CFunction<(COpaquePointer?, COpaquePointer?, Int, COpaquePointer?) -> COpaquePointer?>>,
    val connectionRegisterObjectPath: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, COpaquePointer?, COpaquePointer?) -> Int>>,
    val connectionUnregisterObjectPath: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?) -> Int>>,
    val connectionReadWriteDispatch: CPointer<CFunction<(COpaquePointer?, Int) -> Int>>,
    val connectionGetUnixFd: CPointer<CFunction<(COpaquePointer?, CPointer<IntVar>?) -> Int>>?,
    val messageNewMethodCall: CPointer<CFunction<(CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?, CPointer<ByteVar>?) -> COpaquePointer?>>,
    val messageNewMethodReturn: CPointer<CFunction<(COpaquePointer?) -> COpaquePointer?>>,
    val messageUnref: CPointer<CFunction<(COpaquePointer?) -> Unit>>,
    val messageIsMethodCall: CPointer<CFunction<(COpaquePointer?, CPointer<ByteVar>?, CPointer<ByteVar>?) -> Int>>,
    val messageIterInit: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>,
    val messageIterInitAppend: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Unit>>,
    val messageIterAppendBasic: CPointer<CFunction<(COpaquePointer?, Int, COpaquePointer?) -> Int>>,
    val messageIterOpenContainer: CPointer<CFunction<(COpaquePointer?, Int, CPointer<ByteVar>?, COpaquePointer?) -> Int>>,
    val messageIterCloseContainer: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Int>>,
    val messageIterGetBasic: CPointer<CFunction<(COpaquePointer?, COpaquePointer?) -> Unit>>,
    val messageIterNext: CPointer<CFunction<(COpaquePointer?) -> Int>>,
) {
    companion object {
        private var cachedChecked = false
        private var cachedLib: DbusLib? = null

        fun loadOrNull(): DbusLib? {
            if (cachedChecked) return cachedLib
            cachedChecked = true
            val lib = dlopen("libdbus-1.so.3", RTLD_LAZY or RTLD_LOCAL)
                ?: dlopen("libdbus-1.so", RTLD_LAZY or RTLD_LOCAL)
                ?: return null
            fun sym(name: String): COpaquePointer? = dlsym(lib, name)
            cachedLib = DbusLib(
                errorInit = sym("dbus_error_init")?.reinterpret() ?: return null,
                errorFree = sym("dbus_error_free")?.reinterpret() ?: return null,
                errorIsSet = sym("dbus_error_is_set")?.reinterpret() ?: return null,
                busGet = sym("dbus_bus_get")?.reinterpret() ?: return null,
                busRequestName = sym("dbus_bus_request_name")?.reinterpret() ?: return null,
                connectionUnref = sym("dbus_connection_unref")?.reinterpret() ?: return null,
                connectionFlush = sym("dbus_connection_flush")?.reinterpret() ?: return null,
                connectionSend = sym("dbus_connection_send")?.reinterpret() ?: return null,
                connectionSendWithReplyAndBlock = sym("dbus_connection_send_with_reply_and_block")?.reinterpret() ?: return null,
                connectionRegisterObjectPath = sym("dbus_connection_register_object_path")?.reinterpret() ?: return null,
                connectionUnregisterObjectPath = sym("dbus_connection_unregister_object_path")?.reinterpret() ?: return null,
                connectionReadWriteDispatch = sym("dbus_connection_read_write_dispatch")?.reinterpret() ?: return null,
                connectionGetUnixFd = sym("dbus_connection_get_unix_fd")?.reinterpret(),
                messageNewMethodCall = sym("dbus_message_new_method_call")?.reinterpret() ?: return null,
                messageNewMethodReturn = sym("dbus_message_new_method_return")?.reinterpret() ?: return null,
                messageUnref = sym("dbus_message_unref")?.reinterpret() ?: return null,
                messageIsMethodCall = sym("dbus_message_is_method_call")?.reinterpret() ?: return null,
                messageIterInit = sym("dbus_message_iter_init")?.reinterpret() ?: return null,
                messageIterInitAppend = sym("dbus_message_iter_init_append")?.reinterpret() ?: return null,
                messageIterAppendBasic = sym("dbus_message_iter_append_basic")?.reinterpret() ?: return null,
                messageIterOpenContainer = sym("dbus_message_iter_open_container")?.reinterpret() ?: return null,
                messageIterCloseContainer = sym("dbus_message_iter_close_container")?.reinterpret() ?: return null,
                messageIterGetBasic = sym("dbus_message_iter_get_basic")?.reinterpret() ?: return null,
                messageIterNext = sym("dbus_message_iter_next")?.reinterpret() ?: return null,
            )
            return cachedLib
        }
    }
}

private fun linuxSniMessageHandler(
    @Suppress("UNUSED_PARAMETER") conn: COpaquePointer?,
    msg: COpaquePointer?,
    userData: COpaquePointer?,
): Int {
    val tray = userData?.asStableRef<LinuxTrayBackend>()?.get() ?: return DBUS_HANDLER_RESULT_NOT_YET_HANDLED
    return tray.handleDbusMessage(msg ?: return DBUS_HANDLER_RESULT_NOT_YET_HANDLED)
}

internal fun mapNotificationIconName(type: Notification.Type): String = when (type) {
    Notification.Type.Info -> "dialog-information"
    Notification.Type.Warning -> "dialog-warning"
    Notification.Type.Error -> "dialog-error"
    Notification.Type.None -> ""
}

internal fun mapNotificationUrgencyByte(type: Notification.Type): UByte = when (type) {
    Notification.Type.Error -> 2u // critical
    Notification.Type.Warning -> 1u // normal
    Notification.Type.Info -> 1u // normal
    Notification.Type.None -> 1u // normal
}

internal fun mapNotificationUrgencyName(type: Notification.Type): String = when (type) {
    Notification.Type.Error -> "critical"
    Notification.Type.Warning -> "normal"
    Notification.Type.Info -> "normal"
    Notification.Type.None -> "low"
}

/**
 * Linux system tray and desktop notification backend.
 *
 * - Attempts D-Bus `org.kde.StatusNotifierItem` / `org.kde.StatusNotifierWatcher` registration
 *   via dynamically loaded `libdbus-1.so.3`.
 * - Falls back cleanly to notification-only mode on headless/minimal WMs without a tray watcher.
 * - Delivers desktop notifications via `org.freedesktop.Notifications.Notify` over D-Bus, falling
 *   back to `notify-send` if the D-Bus notification daemon is unavailable.
 */
internal class LinuxTrayBackend(
    initialTooltip: String?,
    private val onAction: () -> Unit,
    private val dispatcher: LinuxMainDispatcher,
) : NativeTrayBackend {

    private val instanceId = nextTrayInstanceId++
    private val serviceName = "org.kde.StatusNotifierItem-${getpid()}-$instanceId"
    private val dbus: DbusLib? = DbusLib.loadOrNull()

    private var dbusConnection: COpaquePointer? = null
    private var objectPathRegistered = false
    internal var statusNotifierRegistered = false
        private set
    private var dbusEventSource: LinuxDisplayEventSource? = null
    private var selfRef: StableRef<LinuxTrayBackend>? = null
    private var vtableBuf: CPointer<ByteVar>? = null

    private var disposed = false
    private var tooltip: String = initialTooltip.orEmpty()
    private var menuEntries: List<NativeMenuEntry> = emptyList()

    init {
        tryRegisterStatusNotifierItem()
    }

    private fun tryRegisterStatusNotifierItem() {
        val api = dbus ?: return
        val conn = openSessionBus(api) ?: return
        dbusConnection = conn

        try {
            memScoped {
                val err = allocArray<ByteVar>(DBUS_ERROR_SIZE)
                api.errorInit(err)
                try {
                    api.busRequestName(conn, serviceName.cstr.ptr, DBUS_NAME_FLAG_DO_NOT_QUEUE, err)
                    if (api.errorIsSet(err) != 0) {
                        api.errorFree(err)
                        return
                    }
                } finally {
                    api.errorFree(err)
                }

                val ref = StableRef.create(this@LinuxTrayBackend)
                val vtable = nativeHeap.allocArray<ByteVar>(DBUS_OBJECT_PATH_VTABLE_SIZE)
                memset(vtable, 0, DBUS_OBJECT_PATH_VTABLE_SIZE.toULong())
                // DBusObjectPathVTable (LP64): offset 0 = unregister_function, offset 8 = message_function
                (vtable + 8)!!.reinterpret<CPointerVar<ByteVar>>().pointed.value =
                    staticCFunction(::linuxSniMessageHandler).reinterpret()

                val regOk = api.connectionRegisterObjectPath(
                    conn,
                    SNI_OBJECT_PATH.cstr.ptr,
                    vtable,
                    ref.asCPointer(),
                )
                if (regOk != 0) {
                    selfRef = ref
                    vtableBuf = vtable
                    objectPathRegistered = true
                } else {
                    ref.dispose()
                    return
                }

                // Register with org.kde.StatusNotifierWatcher (short timeout so headless/minimal WMs never stall)
                val call = api.messageNewMethodCall(
                    "org.kde.StatusNotifierWatcher".cstr.ptr,
                    "/StatusNotifierWatcher".cstr.ptr,
                    "org.kde.StatusNotifierWatcher".cstr.ptr,
                    "RegisterStatusNotifierItem".cstr.ptr,
                )
                if (call != null) {
                    try {
                        val iter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                        api.messageIterInitAppend(call, iter)
                        appendDbusString(api, iter, serviceName)

                        val watcherErr = allocArray<ByteVar>(DBUS_ERROR_SIZE)
                        api.errorInit(watcherErr)
                        try {
                            val reply = api.connectionSendWithReplyAndBlock(conn, call, 300, watcherErr)
                            if (reply != null) {
                                api.messageUnref(reply)
                                statusNotifierRegistered = true
                            }
                        } finally {
                            api.errorFree(watcherErr)
                        }
                    } finally {
                        api.messageUnref(call)
                    }
                }

                if (statusNotifierRegistered) {
                    val fdOut = alloc<IntVar>()
                    if (api.connectionGetUnixFd?.invoke(conn, fdOut.ptr) != 0 && fdOut.value >= 0) {
                        val fd = fdOut.value
                        val source = object : LinuxDisplayEventSource {
                            override val displayFd: Int = fd
                            override fun flushBeforePoll() {
                                if (!disposed) api.connectionFlush(conn)
                            }
                            override fun processPendingEvents() {
                                if (!disposed) {
                                    api.connectionReadWriteDispatch(conn, 0)
                                }
                            }
                            override fun hasPendingFrames(): Boolean = false
                            override fun renderDirtyWindows(frameTimeNanos: Long) = Unit
                        }
                        dbusEventSource = source
                        dispatcher.registerDisplaySource(source)
                    }
                }
            }
        } catch (_: Throwable) {
            statusNotifierRegistered = false
        }
    }

    override fun setTooltip(tooltip: String?) {
        if (disposed) return
        this.tooltip = tooltip.orEmpty()
    }

    override fun setMenuItems(items: List<NativeMenuEntry>) {
        if (disposed) return
        menuEntries = items
    }

    override fun displayNotification(title: String, message: String, type: Notification.Type) {
        if (disposed) return
        val deliveredViaDbus = sendFreedesktopNotificationViaDbus(
            appName = tooltip.ifEmpty { "Compose" },
            title = title,
            message = message,
            type = type,
        )
        if (!deliveredViaDbus) {
            sendNotificationViaNotifySend(title, message, type)
        }
    }

    internal fun sendFreedesktopNotificationViaDbus(
        appName: String,
        title: String,
        message: String,
        type: Notification.Type,
    ): Boolean {
        val api = dbus ?: return false
        val conn = dbusConnection ?: openSessionBus(api)?.also { dbusConnection = it } ?: return false
        return try {
            memScoped {
                val msg = api.messageNewMethodCall(
                    "org.freedesktop.Notifications".cstr.ptr,
                    "/org/freedesktop/Notifications".cstr.ptr,
                    "org.freedesktop.Notifications".cstr.ptr,
                    "Notify".cstr.ptr,
                ) ?: return false

                try {
                    val iter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                    api.messageIterInitAppend(msg, iter)

                    // 1. app_name (s)
                    appendDbusString(api, iter, appName)

                    // 2. replaces_id (u)
                    val replacesId = alloc<UIntVar>()
                    replacesId.value = 0u
                    api.messageIterAppendBasic(iter, DBUS_TYPE_UINT32, replacesId.ptr)

                    // 3. app_icon (s)
                    appendDbusString(api, iter, mapNotificationIconName(type))

                    // 4. summary (s)
                    appendDbusString(api, iter, title)

                    // 5. body (s)
                    appendDbusString(api, iter, message)

                    // 6. actions (as) - empty array
                    val actionsIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                    api.messageIterOpenContainer(iter, DBUS_TYPE_ARRAY, "s".cstr.ptr, actionsIter)
                    api.messageIterCloseContainer(iter, actionsIter)

                    // 7. hints (a{sv}) - urgency hint
                    val hintsIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                    val entryIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                    val varIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                    api.messageIterOpenContainer(iter, DBUS_TYPE_ARRAY, "{sv}".cstr.ptr, hintsIter)
                    api.messageIterOpenContainer(hintsIter, DBUS_TYPE_DICT_ENTRY, null, entryIter)
                    appendDbusString(api, entryIter, "urgency")
                    api.messageIterOpenContainer(entryIter, DBUS_TYPE_VARIANT, "y".cstr.ptr, varIter)
                    val urgency = alloc<UByteVar>()
                    urgency.value = mapNotificationUrgencyByte(type)
                    api.messageIterAppendBasic(varIter, DBUS_TYPE_BYTE, urgency.ptr)
                    api.messageIterCloseContainer(entryIter, varIter)
                    api.messageIterCloseContainer(hintsIter, entryIter)
                    api.messageIterCloseContainer(iter, hintsIter)

                    // 8. expire_timeout (i) - server default (-1)
                    val timeout = alloc<IntVar>()
                    timeout.value = -1
                    api.messageIterAppendBasic(iter, DBUS_TYPE_INT32, timeout.ptr)

                    val err = allocArray<ByteVar>(DBUS_ERROR_SIZE)
                    api.errorInit(err)
                    try {
                        val reply = api.connectionSendWithReplyAndBlock(conn, msg, 1000, err)
                        if (reply != null) {
                            api.messageUnref(reply)
                            true
                        } else {
                            false
                        }
                    } finally {
                        api.errorFree(err)
                    }
                } finally {
                    api.messageUnref(msg)
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    internal fun handleDbusMessage(msg: COpaquePointer): Int {
        val api = dbus ?: return DBUS_HANDLER_RESULT_NOT_YET_HANDLED
        val conn = dbusConnection ?: return DBUS_HANDLER_RESULT_NOT_YET_HANDLED
        if (disposed) return DBUS_HANDLER_RESULT_NOT_YET_HANDLED

        return memScoped {
            if (api.messageIsMethodCall(msg, SNI_INTERFACE.cstr.ptr, "Activate".cstr.ptr) != 0) {
                dispatcher.dispatch(EmptyCoroutineContext, Runnable { onAction() })
                sendEmptyMethodReply(api, conn, msg)
                return@memScoped DBUS_HANDLER_RESULT_HANDLED
            }
            if (api.messageIsMethodCall(msg, SNI_INTERFACE.cstr.ptr, "SecondaryActivate".cstr.ptr) != 0 ||
                api.messageIsMethodCall(msg, SNI_INTERFACE.cstr.ptr, "ContextMenu".cstr.ptr) != 0
            ) {
                sendEmptyMethodReply(api, conn, msg)
                return@memScoped DBUS_HANDLER_RESULT_HANDLED
            }
            if (api.messageIsMethodCall(msg, DBUS_INTROSPECTABLE_INTERFACE.cstr.ptr, "Introspect".cstr.ptr) != 0) {
                val reply = api.messageNewMethodReturn(msg)
                if (reply != null) {
                    try {
                        val iter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                        api.messageIterInitAppend(reply, iter)
                        appendDbusString(api, iter, SNI_INTROSPECTION_XML)
                        api.connectionSend(conn, reply, null)
                        api.connectionFlush(conn)
                    } finally {
                        api.messageUnref(reply)
                    }
                }
                return@memScoped DBUS_HANDLER_RESULT_HANDLED
            }
            if (api.messageIsMethodCall(msg, DBUS_PROPERTIES_INTERFACE.cstr.ptr, "Get".cstr.ptr) != 0) {
                val readIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                if (api.messageIterInit(msg, readIter) != 0 && api.messageIterNext(readIter) != 0) {
                    val propPtr = alloc<CPointerVar<ByteVar>>()
                    api.messageIterGetBasic(readIter, propPtr.ptr)
                    val propName = propPtr.value?.toKString().orEmpty()
                    val reply = api.messageNewMethodReturn(msg)
                    if (reply != null) {
                        try {
                            val outIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                            api.messageIterInitAppend(reply, outIter)
                            appendSniPropertyVariant(api, outIter, propName)
                            api.connectionSend(conn, reply, null)
                            api.connectionFlush(conn)
                        } finally {
                            api.messageUnref(reply)
                        }
                    }
                    return@memScoped DBUS_HANDLER_RESULT_HANDLED
                }
            }
            if (api.messageIsMethodCall(msg, DBUS_PROPERTIES_INTERFACE.cstr.ptr, "GetAll".cstr.ptr) != 0) {
                val reply = api.messageNewMethodReturn(msg)
                if (reply != null) {
                    try {
                        val outIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                        val dictIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                        api.messageIterInitAppend(reply, outIter)
                        api.messageIterOpenContainer(outIter, DBUS_TYPE_ARRAY, "{sv}".cstr.ptr, dictIter)
                        for (prop in listOf("Category", "Id", "Title", "Status", "IconName", "ItemIsMenu", "ToolTip")) {
                            val entryIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                            api.messageIterOpenContainer(dictIter, DBUS_TYPE_DICT_ENTRY, null, entryIter)
                            appendDbusString(api, entryIter, prop)
                            appendSniPropertyVariant(api, entryIter, prop)
                            api.messageIterCloseContainer(dictIter, entryIter)
                        }
                        api.messageIterCloseContainer(outIter, dictIter)
                        api.connectionSend(conn, reply, null)
                        api.connectionFlush(conn)
                    } finally {
                        api.messageUnref(reply)
                    }
                }
                return@memScoped DBUS_HANDLER_RESULT_HANDLED
            }
            DBUS_HANDLER_RESULT_NOT_YET_HANDLED
        }
    }

    private fun appendSniPropertyVariant(
        api: DbusLib,
        parentIter: COpaquePointer,
        propName: String,
    ) = memScoped {
        val varIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
        when (propName) {
            "Category" -> {
                api.messageIterOpenContainer(parentIter, DBUS_TYPE_VARIANT, "s".cstr.ptr, varIter)
                appendDbusString(api, varIter, "ApplicationStatus")
                api.messageIterCloseContainer(parentIter, varIter)
            }
            "Id" -> {
                api.messageIterOpenContainer(parentIter, DBUS_TYPE_VARIANT, "s".cstr.ptr, varIter)
                appendDbusString(api, varIter, "compose-native-tray-$instanceId")
                api.messageIterCloseContainer(parentIter, varIter)
            }
            "Title" -> {
                api.messageIterOpenContainer(parentIter, DBUS_TYPE_VARIANT, "s".cstr.ptr, varIter)
                appendDbusString(api, varIter, tooltip.ifEmpty { "Compose" })
                api.messageIterCloseContainer(parentIter, varIter)
            }
            "Status" -> {
                api.messageIterOpenContainer(parentIter, DBUS_TYPE_VARIANT, "s".cstr.ptr, varIter)
                appendDbusString(api, varIter, "Active")
                api.messageIterCloseContainer(parentIter, varIter)
            }
            "IconName" -> {
                api.messageIterOpenContainer(parentIter, DBUS_TYPE_VARIANT, "s".cstr.ptr, varIter)
                appendDbusString(api, varIter, "application-x-executable")
                api.messageIterCloseContainer(parentIter, varIter)
            }
            "ItemIsMenu" -> {
                api.messageIterOpenContainer(parentIter, DBUS_TYPE_VARIANT, "b".cstr.ptr, varIter)
                val b = alloc<UIntVar>()
                b.value = 0u
                api.messageIterAppendBasic(varIter, DBUS_TYPE_BOOLEAN, b.ptr)
                api.messageIterCloseContainer(parentIter, varIter)
            }
            "ToolTip" -> {
                api.messageIterOpenContainer(parentIter, DBUS_TYPE_VARIANT, "(sa(iiay)ss)".cstr.ptr, varIter)
                val structIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                val pixmapArrIter = allocArray<ByteVar>(DBUS_MESSAGE_ITER_SIZE)
                api.messageIterOpenContainer(varIter, DBUS_TYPE_STRUCT, null, structIter)
                appendDbusString(api, structIter, "")
                api.messageIterOpenContainer(structIter, DBUS_TYPE_ARRAY, "(iiay)".cstr.ptr, pixmapArrIter)
                api.messageIterCloseContainer(structIter, pixmapArrIter)
                appendDbusString(api, structIter, tooltip)
                appendDbusString(api, structIter, "")
                api.messageIterCloseContainer(varIter, structIter)
                api.messageIterCloseContainer(parentIter, varIter)
            }
            else -> {
                api.messageIterOpenContainer(parentIter, DBUS_TYPE_VARIANT, "s".cstr.ptr, varIter)
                appendDbusString(api, varIter, "")
                api.messageIterCloseContainer(parentIter, varIter)
            }
        }
    }

    private fun sendEmptyMethodReply(api: DbusLib, conn: COpaquePointer, msg: COpaquePointer) {
        val reply = api.messageNewMethodReturn(msg) ?: return
        try {
            api.connectionSend(conn, reply, null)
            api.connectionFlush(conn)
        } finally {
            api.messageUnref(reply)
        }
    }

    override fun dispose() {
        if (disposed) return
        disposed = true
        dbusEventSource?.let {
            dispatcher.unregisterDisplaySource(it)
            dbusEventSource = null
        }
        val api = dbus
        val conn = dbusConnection
        if (api != null && conn != null) {
            if (objectPathRegistered) {
                memScoped {
                    api.connectionUnregisterObjectPath(conn, SNI_OBJECT_PATH.cstr.ptr)
                }
                objectPathRegistered = false
            }
            api.connectionUnref(conn)
            dbusConnection = null
        }
        selfRef?.dispose()
        selfRef = null
        vtableBuf?.let { nativeHeap.free(it) }
        vtableBuf = null
    }

    private fun openSessionBus(api: DbusLib): COpaquePointer? = memScoped {
        val err = allocArray<ByteVar>(DBUS_ERROR_SIZE)
        api.errorInit(err)
        try {
            val conn = api.busGet(DBUS_BUS_SESSION, err)
            if (api.errorIsSet(err) != 0) null else conn
        } finally {
            api.errorFree(err)
        }
    }

    private fun appendDbusString(api: DbusLib, iter: COpaquePointer, value: String) = memScoped {
        val strPtr = alloc<CPointerVar<ByteVar>>()
        strPtr.value = value.cstr.ptr
        api.messageIterAppendBasic(iter, DBUS_TYPE_STRING, strPtr.ptr)
    }

    companion object {
        internal fun sendNotificationViaNotifySend(
            title: String,
            message: String,
            type: Notification.Type,
        ): Boolean {
            val binPath = findExecutableOnPath("notify-send") ?: return false
            val urgencyArg = mapNotificationUrgencyName(type)
            val iconName = mapNotificationIconName(type)
            val argsList = buildList {
                add(binPath)
                add("--urgency=$urgencyArg")
                if (iconName.isNotEmpty()) {
                    add("--icon=$iconName")
                }
                add("--")
                add(title)
                if (message.isNotEmpty()) {
                    add(message)
                }
            }
            return memScoped {
                val cPath = binPath.cstr.ptr
                val argv = allocArray<CPointerVar<ByteVar>>(argsList.size + 1)
                for (i in argsList.indices) {
                    argv[i] = argsList[i].cstr.ptr
                }
                argv[argsList.size] = null

                // Double-fork so the notification helper is immediately reaped without blocking
                // the Compose UI loop or leaving zombie processes.
                val pid = fork()
                if (pid < 0) {
                    false
                } else if (pid == 0) {
                    val grandPid = fork()
                    if (grandPid == 0) {
                        execv(cPath, argv)
                        _exit(127)
                    }
                    _exit(0)
                    false
                } else {
                    val status = alloc<IntVar>()
                    waitpid(pid, status.ptr, 0)
                    true
                }
            }
        }

        internal fun findExecutableOnPath(executableName: String): String? {
            val pathEnv = NativeDesktopPlatform.getEnv("PATH") ?: return null
            memScoped {
                for (dir in pathEnv.split(':')) {
                    if (dir.isBlank()) continue
                    val candidate = if (dir.endsWith('/')) "$dir$executableName" else "$dir/$executableName"
                    if (access(candidate.cstr.ptr, X_OK) == 0) {
                        return candidate
                    }
                }
            }
            return null
        }
    }
}
