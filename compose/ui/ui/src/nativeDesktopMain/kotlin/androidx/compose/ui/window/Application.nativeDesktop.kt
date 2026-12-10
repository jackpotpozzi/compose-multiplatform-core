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

@file:OptIn(ExperimentalComposeUiApi::class)

package androidx.compose.ui.window

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.GlobalSnapshotManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsResourceCache
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.isRtl
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.system.exitProcess
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

private val eventLoopActive = atomic(false)

fun application(
    exitProcessOnExit: Boolean = true,
    content: @Composable ApplicationScope.() -> Unit,
) {
    registerSkikoComposeImplementation()
    ensureMainDispatcherInjected()

    val isRunning = atomic(true)
    var failure: Throwable? = null
    val appScope = CoroutineScope(NativeDesktopPlatform.mainDispatcher + SupervisorJob())

    val wasActive = eventLoopActive.getAndSet(true)
    try {
        appScope.launch {
            try {
                runApplicationInsideMainDispatcher(content)
            } catch (t: Throwable) {
                failure = t
            } finally {
                isRunning.value = false
                NativeDesktopPlatform.wakeUpEventLoop()
            }
        }

        NativeDesktopPlatform.runEventLoop { isRunning.value }
    } finally {
        eventLoopActive.value = wasActive
        appScope.cancel()
    }

    failure?.let { throw it }

    if (exitProcessOnExit) {
        exitProcess(0)
    }
}

fun CoroutineScope.launchApplication(
    content: @Composable ApplicationScope.() -> Unit,
): Job = launch {
    awaitApplication(content = content)
}

suspend fun awaitApplication(
    content: @Composable ApplicationScope.() -> Unit,
) {
    registerSkikoComposeImplementation()
    ensureMainDispatcherInjected()

    if (eventLoopActive.value) {
        withContext(NativeDesktopPlatform.mainDispatcher) {
            runApplicationInsideMainDispatcher(content)
        }
    } else {
        // Standalone awaitApplication (e.g. called from runBlocking): drive the native event loop
        // directly until the application exits.
        val isRunning = atomic(true)
        var failure: Throwable? = null
        val driverScope = CoroutineScope(NativeDesktopPlatform.mainDispatcher + SupervisorJob())
        val wasActive = eventLoopActive.getAndSet(true)
        try {
            driverScope.launch {
                try {
                    runApplicationInsideMainDispatcher(content)
                } catch (t: Throwable) {
                    failure = t
                } finally {
                    isRunning.value = false
                    NativeDesktopPlatform.wakeUpEventLoop()
                }
            }
            NativeDesktopPlatform.runEventLoop { isRunning.value }
        } finally {
            eventLoopActive.value = wasActive
            driverScope.cancel()
        }
        failure?.let { throw it }
    }
}

private suspend fun runApplicationInsideMainDispatcher(
    content: @Composable ApplicationScope.() -> Unit,
) {
    withContext(YieldFrameClock) {
        val globalSnapshotRegistration =
            GlobalSnapshotManager.register(NativeDesktopPlatform.mainDispatcher)
        val recomposer = Recomposer(coroutineContext)
        var isOpen by mutableStateOf(true)

        val applicationScope = object : ApplicationScope {
            override fun exitApplication() {
                isOpen = false
                NativeDesktopPlatform.wakeUpEventLoop()
            }
        }

        launch {
            recomposer.runRecomposeAndApplyChanges()
        }

        launch {
            val applier = ApplicationApplier()
            val composition = Composition(applier, recomposer)
            try {
                @Suppress("DEPRECATION")
                val layoutDirection = if (Locale.current.isRtl()) {
                    LayoutDirection.Rtl
                } else {
                    LayoutDirection.Ltr
                }
                val density = Density(NativeDesktopPlatform.defaultDensity.coerceAtLeast(0.5f))
                composition.setContent {
                    if (isOpen) {
                        CompositionLocalProvider(
                            LocalDensity provides density,
                            LocalLayoutDirection provides layoutDirection,
                            LocalGraphicsResourceCache providesDefault null,
                        ) {
                            applicationScope.content()
                        }
                    }
                }
                recomposer.close()
                recomposer.join()
            } finally {
                composition.dispose()
                globalSnapshotRegistration?.close()
            }
        }
    }
}

@Stable
interface ApplicationScope {
    fun exitApplication()
}

private object YieldFrameClock : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(
        onFrame: (frameTimeNanos: Long) -> R,
    ): R {
        yield()
        return onFrame(NativeDesktopPlatform.monotonicTimeNanos())
    }
}

private class ApplicationApplier : Applier<Any> {
    override val current: Any = Unit
    override fun down(node: Any) = Unit
    override fun up() = Unit
    override fun insertTopDown(index: Int, instance: Any) {
        if (instance !is Unit) {
            throw IllegalStateException(
                "Composable content may not be added directly into ${ApplicationScope::class.simpleName}"
            )
        }
    }
    override fun insertBottomUp(index: Int, instance: Any) {
        if (instance !is Unit) {
            throw IllegalStateException(
                "Composable content may not be added directly into ${ApplicationScope::class.simpleName}"
            )
        }
    }
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun clear() = Unit
    override fun onEndChanges() = Unit
}
