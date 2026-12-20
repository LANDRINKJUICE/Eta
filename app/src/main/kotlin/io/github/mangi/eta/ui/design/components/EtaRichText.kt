package io.github.mangi.eta.ui.design.components

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.mangi.eta.ui.design.Eta

/** EtaText 的 AnnotatedString 形态：终端 ANSI 输出和命令提示需要局部着色。 */
@Composable
fun EtaRichText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = Eta.typography.body1,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    textAlign: TextAlign? = null,
) {
    val resolved = when {
        color != Color.Unspecified -> style.copy(color = color)
        style.color != Color.Unspecified -> style
        else -> style.copy(color = Eta.colors.foreground)
    }
    BasicText(
        text = text,
        modifier = modifier,
        style = if (textAlign != null) resolved.copy(textAlign = textAlign) else resolved,
        maxLines = maxLines,
        overflow = overflow,
    )
}
