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

import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.atomicfu.atomic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainCoroutineDispatcher

private val mainDispatcherInjected = atomic(false)

/**
 * Platform-specific hook that injects [dispatcher] into [Dispatchers.Main] on Kotlin/Native
 * targets where `kotlinx.coroutines.Dispatchers.injectMain` is exposed in the target klib.
 */
internal expect fun platformInjectMainDispatcher(dispatcher: MainCoroutineDispatcher)

/**
 * Installs [NativeDesktopPlatform.mainDispatcher] as [Dispatchers.Main] if no main dispatcher
 * has been installed yet (for instance by a unit-test harness).
 */
internal fun ensureMainDispatcherInjected() {
    if (!mainDispatcherInjected.compareAndSet(expect = false, update = true)) return
    val hasWorkingMain = try {
        val currentMain = Dispatchers.Main
        currentMain.isDispatchNeeded(EmptyCoroutineContext)
        true
    } catch (_: Throwable) {
        false
    }
    if (!hasWorkingMain) {
        try {
            val dispatcher: MainCoroutineDispatcher = NativeDesktopPlatform.mainDispatcher
            platformInjectMainDispatcher(dispatcher)
        } catch (_: Throwable) {
            // Best-effort: if the runtime does not expose injectMain or already locked Main,
            // Compose still runs on NativeDesktopPlatform.mainDispatcher directly.
        }
    }
}
