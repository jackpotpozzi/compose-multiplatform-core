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
import androidx.compose.runtime.remember

@Composable
fun rememberNotification(
    title: String,
    message: String,
    type: Notification.Type = Notification.Type.None
): Notification = remember(title, message, type) {
    Notification(title, message, type)
}

class Notification(
    val title: String,
    val message: String,
    val type: Type = Type.None,
) {
    fun copy(
        title: String = this.title,
        message: String = this.message,
        type: Type = this.type,
    ) = Notification(title, message, type)

    override fun toString(): String = "Notification(title=$title, message=$message, type=$type)"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Notification) return false
        return title == other.title && message == other.message && type == other.type
    }

    override fun hashCode(): Int {
        var result = title.hashCode()
        result = 31 * result + message.hashCode()
        result = 31 * result + type.hashCode()
        return result
    }

    enum class Type {
        None,
        Info,
        Warning,
        Error,
    }
}
