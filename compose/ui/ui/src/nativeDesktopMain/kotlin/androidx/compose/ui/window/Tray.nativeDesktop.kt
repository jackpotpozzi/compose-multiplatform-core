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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposableOpenTarget
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.painter.Painter
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow

val isTraySupported: Boolean
    get() = NativeDesktopPlatform.isTraySupported

@Suppress("unused")
@Composable
@ComposableOpenTarget(-1)
fun ApplicationScope.Tray(
    icon: Painter,
    state: TrayState = rememberTrayState(),
    tooltip: String? = null,
    onAction: () -> Unit = {},
    menu: @Composable @MenuComposable MenuScope.() -> Unit = {},
) {
    if (!isTraySupported) {
        return
    }

    val currentOnAction by rememberUpdatedState(onAction)
    val currentMenu by rememberUpdatedState(menu)
    val parentComposition = rememberCompositionContext()
    val coroutineScope = rememberCoroutineScope()

    val trayBackend = remember {
        NativeDesktopPlatform.createTray(
            tooltip = tooltip,
            onAction = { currentOnAction() },
        )
    } ?: return

    SideEffect {
        trayBackend.setTooltip(tooltip)
    }

    DisposableEffect(trayBackend) {
        val menuComposition = createNativeMenuComposition(
            parentComposition = parentComposition,
            onTreeChanged = { items -> trayBackend.setMenuItems(items) },
            content = currentMenu,
        )

        val notificationJob = state.notificationFlow
            .onEach { notification ->
                trayBackend.displayNotification(
                    title = notification.title,
                    message = notification.message,
                    type = notification.type,
                )
            }
            .launchIn(coroutineScope)

        onDispose {
            notificationJob.cancel()
            menuComposition.dispose()
            trayBackend.dispose()
        }
    }
}

@Composable
fun rememberTrayState(): TrayState = remember { TrayState() }

class TrayState {
    private val notificationChannel = Channel<Notification>(Channel.RENDEZVOUS)

    val notificationFlow: Flow<Notification>
        get() = notificationChannel.receiveAsFlow()

    fun sendNotification(notification: Notification) {
        notificationChannel.trySend(notification)
    }
}
