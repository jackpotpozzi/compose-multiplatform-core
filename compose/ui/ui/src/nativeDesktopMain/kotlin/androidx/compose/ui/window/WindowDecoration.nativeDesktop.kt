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

import androidx.compose.runtime.Immutable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowDecoration.Companion.Undecorated
import androidx.compose.ui.window.WindowDecoration.SystemDefault

@ExperimentalComposeUiApi
sealed interface WindowDecoration {
    data object SystemDefault : WindowDecoration

    companion object {
        fun Undecorated(
            resizerThickness: Dp = WindowDecorationDefaults.ResizerThickness
        ): WindowDecoration = UndecoratedWindowDecoration(resizerThickness)
    }
}

@Immutable
internal class UndecoratedWindowDecoration(val resizerThickness: Dp) : WindowDecoration {
    override fun equals(other: Any?): Boolean {
        if (other !is UndecoratedWindowDecoration) return false
        return other.resizerThickness == resizerThickness
    }

    override fun hashCode(): Int = resizerThickness.hashCode()
}

@ExperimentalComposeUiApi
object WindowDecorationDefaults {
    val ResizerThickness: Dp = 8.dp
}

internal fun windowDecorationFromFlag(undecorated: Boolean): WindowDecoration =
    if (undecorated) Undecorated() else SystemDefault
