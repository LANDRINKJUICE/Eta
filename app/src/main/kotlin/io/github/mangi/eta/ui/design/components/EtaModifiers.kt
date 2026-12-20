package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens

@Composable
fun Modifier.etaFocusRing(
    focused: Boolean,
    shape: Shape = RectangleShape,
): Modifier = if (focused) {
    border(EtaDimens.focusRing, Eta.colors.ring, shape)
} else {
    this
}
