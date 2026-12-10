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

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposeNode
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.input.key.KeyShortcut

internal sealed class MutableMenuNode {
    class Container(
        var text: String = "",
        var enabled: Boolean = true,
        val children: MutableList<MutableMenuNode> = mutableListOf(),
    ) : MutableMenuNode()

    class ActionItem(
        var text: String = "",
        var enabled: Boolean = true,
        var onClick: () -> Unit = {},
    ) : MutableMenuNode()

    class CheckboxItemNode(
        var text: String = "",
        var checked: Boolean = false,
        var enabled: Boolean = true,
        var onCheckedChange: (Boolean) -> Unit = {},
    ) : MutableMenuNode()

    class SeparatorNode : MutableMenuNode()

    fun toEntries(): List<NativeMenuEntry> = when (this) {
        is Container -> children.mapNotNull { it.toEntry() }
        else -> listOfNotNull(toEntry())
    }

    private fun toEntry(): NativeMenuEntry? = when (this) {
        is Container -> NativeMenuEntry.SubMenu(text, enabled, children.mapNotNull { it.toEntry() })
        is ActionItem -> NativeMenuEntry.Item(text, enabled, onClick)
        is CheckboxItemNode -> NativeMenuEntry.Checkbox(text, checked, enabled, onCheckedChange)
        is SeparatorNode -> NativeMenuEntry.Separator
    }
}

internal class NativeMenuApplier(
    root: MutableMenuNode.Container,
    private val onTreeChanged: (List<NativeMenuEntry>) -> Unit,
) : AbstractApplier<MutableMenuNode>(root) {

    override fun insertTopDown(index: Int, instance: MutableMenuNode) {
        (current as? MutableMenuNode.Container)?.children?.add(index, instance)
    }

    override fun insertBottomUp(index: Int, instance: MutableMenuNode) = Unit

    override fun remove(index: Int, count: Int) {
        val container = current as? MutableMenuNode.Container ?: return
        repeat(count) {
            if (index < container.children.size) {
                container.children.removeAt(index)
            }
        }
    }

    override fun move(from: Int, to: Int, count: Int) {
        val container = current as? MutableMenuNode.Container ?: return
        container.children.move(from, to, count)
    }

    override fun onClear() {
        (root as? MutableMenuNode.Container)?.children?.clear()
    }

    override fun onEndChanges() {
        onTreeChanged((root as MutableMenuNode.Container).toEntries())
    }
}

internal fun createNativeMenuComposition(
    parentComposition: CompositionContext,
    onTreeChanged: (List<NativeMenuEntry>) -> Unit,
    content: @Composable @MenuComposable MenuScope.() -> Unit,
): Composition {
    val root = MutableMenuNode.Container()
    val applier = NativeMenuApplier(root, onTreeChanged)
    val composition = Composition(applier, parentComposition)
    val scope = MenuScope()
    composition.setContent {
        scope.content()
    }
    return composition
}

internal fun createNativeMenuBarComposition(
    parentComposition: CompositionContext,
    onTreeChanged: (List<NativeMenuEntry>) -> Unit,
    content: @Composable @MenuComposable MenuBarScope.() -> Unit,
): Composition {
    val root = MutableMenuNode.Container()
    val applier = NativeMenuApplier(root, onTreeChanged)
    val composition = Composition(applier, parentComposition)
    val scope = MenuBarScope()
    composition.setContent {
        scope.content()
    }
    return composition
}

class MenuBarScope internal constructor() {
    @Composable
    @MenuComposable
    fun Menu(
        text: String,
        mnemonic: Char? = null,
        enabled: Boolean = true,
        content: @Composable @MenuComposable MenuScope.() -> Unit,
    ) {
        @Suppress("UNUSED_VARIABLE")
        val unusedMnemonic = mnemonic
        ComposeNode<MutableMenuNode.Container, NativeMenuApplier>(
            factory = { MutableMenuNode.Container() },
            update = {
                set(text) { this.text = it }
                set(enabled) { this.enabled = it }
            },
            content = {
                val scope = MenuScope()
                scope.content()
            }
        )
    }
}

class MenuScope internal constructor() {
    @Composable
    @MenuComposable
    fun Menu(
        text: String,
        enabled: Boolean = true,
        mnemonic: Char? = null,
        content: @Composable @MenuComposable MenuScope.() -> Unit,
    ) {
        @Suppress("UNUSED_VARIABLE")
        val unusedMnemonic = mnemonic
        ComposeNode<MutableMenuNode.Container, NativeMenuApplier>(
            factory = { MutableMenuNode.Container() },
            update = {
                set(text) { this.text = it }
                set(enabled) { this.enabled = it }
            },
            content = {
                val scope = MenuScope()
                scope.content()
            }
        )
    }

    @Composable
    @MenuComposable
    fun Separator() {
        ComposeNode<MutableMenuNode.SeparatorNode, NativeMenuApplier>(
            factory = { MutableMenuNode.SeparatorNode() },
            update = {}
        )
    }

    @Composable
    @MenuComposable
    fun Item(
        text: String,
        icon: Painter? = null,
        enabled: Boolean = true,
        mnemonic: Char? = null,
        shortcut: KeyShortcut? = null,
        onClick: () -> Unit,
    ) {
        val currentOnClick by rememberUpdatedState(onClick)
        ComposeNode<MutableMenuNode.ActionItem, NativeMenuApplier>(
            factory = { MutableMenuNode.ActionItem() },
            update = {
                set(text) { this.text = it }
                set(enabled) { this.enabled = it }
                set(currentOnClick) { this.onClick = it }
            }
        )
    }

    @Composable
    @MenuComposable
    fun CheckboxItem(
        text: String,
        checked: Boolean,
        icon: Painter? = null,
        enabled: Boolean = true,
        mnemonic: Char? = null,
        shortcut: KeyShortcut? = null,
        onCheckedChange: (Boolean) -> Unit,
    ) {
        val currentOnCheckedChange by rememberUpdatedState(onCheckedChange)
        ComposeNode<MutableMenuNode.CheckboxItemNode, NativeMenuApplier>(
            factory = { MutableMenuNode.CheckboxItemNode() },
            update = {
                set(text) { this.text = it }
                set(checked) { this.checked = it }
                set(enabled) { this.enabled = it }
                set(currentOnCheckedChange) { this.onCheckedChange = it }
            }
        )
    }

    @Composable
    @MenuComposable
    fun RadioButtonItem(
        text: String,
        selected: Boolean,
        icon: Painter? = null,
        enabled: Boolean = true,
        mnemonic: Char? = null,
        shortcut: KeyShortcut? = null,
        onClick: () -> Unit,
    ) {
        val currentOnClick by rememberUpdatedState(onClick)
        ComposeNode<MutableMenuNode.CheckboxItemNode, NativeMenuApplier>(
            factory = { MutableMenuNode.CheckboxItemNode() },
            update = {
                set(text) { this.text = it }
                set(selected) { this.checked = it }
                set(enabled) { this.enabled = it }
                set(currentOnClick) { cb -> this.onCheckedChange = { cb() } }
            }
        )
    }
}
