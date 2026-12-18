package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics

internal fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply {
    add(to, removeAt(from))
}

internal fun Modifier.reorderActions(index: Int, lastIndex: Int, onMove: (Int) -> Unit) =
    semantics(mergeDescendants = true) {
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction("前移") {
                onMove(index - 1)
                true
            })
            if (index < lastIndex) add(CustomAccessibilityAction("后移") {
                onMove(index + 1)
                true
            })
        }
    }
