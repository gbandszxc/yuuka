package com.github.gbandszxc.yuuka.ui.browser

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.github.gbandszxc.yuuka.R

internal fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply {
    add(to, removeAt(from))
}

@Composable
internal fun Modifier.reorderActions(index: Int, lastIndex: Int, onMove: (Int) -> Unit): Modifier {
    val moveUp = stringResource(R.string.common_move_up)
    val moveDown = stringResource(R.string.common_move_down)
    return semantics(mergeDescendants = true) {
        customActions = buildList {
            if (index > 0) add(CustomAccessibilityAction(moveUp) {
                onMove(index - 1)
                true
            })
            if (index < lastIndex) add(CustomAccessibilityAction(moveDown) {
                onMove(index + 1)
                true
            })
        }
    }
}
