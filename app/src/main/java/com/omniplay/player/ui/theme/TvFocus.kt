package com.omniplay.player.ui.theme

import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * Adds a crisp electric-cyan focus ring & subtle GPU scale so Android TV remote / D-Pad navigation
 * stays responsive and unmistakable without triggering relayout passes or duplicate focus stops.
 */
fun Modifier.tvFocusHighlight(
    shape: Shape,
    focusColor: Color = ElectricCyan,
    focusedScale: Float = 1.03f
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { if (isFocused != it.isFocused) isFocused = it.isFocused }
        .then(
            if (isFocused) {
                Modifier
                    .graphicsLayer {
                        scaleX = focusedScale
                        scaleY = focusedScale
                    }
                    .border(width = 2.5.dp, color = focusColor, shape = shape)
            } else {
                Modifier
            }
        )
}
