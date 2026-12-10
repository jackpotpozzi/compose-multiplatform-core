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

import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.cstr
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.set
import platform.posix._exit
import platform.posix.execvp
import platform.posix.fork
import platform.posix.waitpid

private class LinuxUriHandler : UriHandler {
    override fun openUri(uri: String) {
        if (uri.isBlank()) return
        val firstPid = fork()
        if (firstPid == 0) {
            // Double-fork so the child is reparented to init and never becomes a zombie.
            val secondPid = fork()
            if (secondPid == 0) {
                memScoped {
                    val argv = allocArray<CPointerVar<ByteVar>>(3)
                    argv[0] = "xdg-open".cstr.ptr
                    argv[1] = uri.cstr.ptr
                    argv[2] = null
                    execvp("xdg-open", argv)
                }
                _exit(127)
            }
            _exit(0)
        } else if (firstPid > 0) {
            waitpid(firstPid, null, 0)
        }
    }
}

internal actual fun createPlatformUriHandler(): UriHandler = LinuxUriHandler()
