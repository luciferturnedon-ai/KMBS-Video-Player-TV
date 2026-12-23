package com.omniplay.player.ui.theme

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Adds a crisp electric-cyan focus ring & subtle zoom so Android TV remote / D-Pad navigation
 * is unmistakable across every button, chip, and media card.
 */
fun Modifier.tvFocusHighlight(
    shape: Shape,
    focusColor: Color = ElectricCyan,
    focusedScale: Float = 1.05f
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { isFocused = it.isFocused }
        .scale(if (isFocused) focusedScale else 1f)
        .then(
            if (isFocused) {
                Modifier.border(width = 2.5.dp, color = focusColor, shape = shape)
            } else {
                Modifier
            }
        )
        .focusable()
}
