package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import io.github.mangi.eta.ui.design.Eta
import io.github.mangi.eta.ui.design.EtaDimens

@Composable
fun EtaText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = Eta.typography.body1,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null,
    fontSize: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
) {
    val base = when {
        color != Color.Unspecified -> style.copy(color = color)
        style.color != Color.Unspecified -> style
        else -> style.copy(color = Eta.colors.foreground)
    }
    var resolved = if (textAlign != null) base.copy(textAlign = textAlign) else base
    if (fontSize != TextUnit.Unspecified) resolved = resolved.copy(fontSize = fontSize)
    if (lineHeight != TextUnit.Unspecified) resolved = resolved.copy(lineHeight = lineHeight)
    if (fontWeight != null) resolved = resolved.copy(fontWeight = fontWeight)
    BasicText(
        text = text,
        modifier = modifier,
        style = resolved,
        maxLines = maxLines,
        overflow = overflow,
    )
}

@Composable
fun EtaIcon(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = Eta.colors.mutedForeground,
    contentDescription: String? = null,
    size: Dp = EtaDimens.icon,
) {
    Image(
        imageVector = icon,
        contentDescription = contentDescription,
        modifier = modifier.size(size),
        colorFilter = ColorFilter.tint(tint),
    )
}
