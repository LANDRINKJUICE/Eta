package io.github.mangi.eta.ui.markdown

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.mangi.eta.ui.design.Eta

/** 正文与思考共用同一套渲染器，只在字号、墨色浓度与留白节奏上区分层级。 */
internal enum class MarkdownTone { Answer, Thinking }

internal val EditorialLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

@Immutable
internal class MarkdownStyle(
    val tone: MarkdownTone,
    val isDark: Boolean,
    val body: TextStyle,
    private val headings: List<TextStyle>,
    val code: TextStyle,
    val table: TextStyle,
    val textColor: Color,
    val strongColor: Color,
    val quoteTextColor: Color,
    val secondaryColor: Color,
    val markerColor: Color,
    val subtleBorderColor: Color,
    val ruleColor: Color,
    val quoteBackground: Color,
    val quoteBarColor: Color,
    val codeBackground: Color,
    val codeHeaderBackground: Color,
    val tableHeaderBackground: Color,
    val inline: MarkdownInlineStyle,
) {
    fun heading(level: Int): TextStyle = headings[(level - 1).coerceIn(0, headings.lastIndex)]

    fun quoted(): MarkdownStyle = MarkdownStyle(
        tone = tone,
        isDark = isDark,
        body = body.copy(color = quoteTextColor),
        headings = headings.map { it.copy(color = strongColor) },
        code = code,
        table = table.copy(color = quoteTextColor),
        textColor = quoteTextColor,
        strongColor = strongColor,
        quoteTextColor = quoteTextColor,
        secondaryColor = secondaryColor,
        markerColor = markerColor,
        subtleBorderColor = subtleBorderColor,
        ruleColor = ruleColor,
        quoteBackground = quoteBackground,
        quoteBarColor = quoteBarColor,
        codeBackground = codeBackground,
        codeHeaderBackground = codeHeaderBackground,
        tableHeaderBackground = tableHeaderBackground,
        inline = inline,
    )
}

@Composable
internal fun rememberMarkdownStyle(tone: MarkdownTone): MarkdownStyle {
    val colors = Eta.colors
    val typography = Eta.typography
    return remember(tone, colors) {
        val answer = tone == MarkdownTone.Answer
        val isDark = colors.isDark
        val ink = colors.foreground.copy(alpha = 1f)
        val strongColor = if (answer) {
            ink.copy(alpha = if (isDark) 0.96f else 0.95f)
        } else {
            ink.copy(alpha = if (isDark) 0.78f else 0.74f)
        }
        val textColor = if (answer) {
            ink.copy(alpha = if (isDark) 0.88f else 0.86f)
        } else {
            ink.copy(alpha = if (isDark) 0.60f else 0.56f)
        }
        val quoteTextColor = if (answer) {
            ink.copy(alpha = if (isDark) 0.80f else 0.76f)
        } else {
            ink.copy(alpha = if (isDark) 0.56f else 0.52f)
        }
        val secondaryColor = if (answer) {
            ink.copy(alpha = if (isDark) 0.56f else 0.52f)
        } else {
            ink.copy(alpha = if (isDark) 0.48f else 0.44f)
        }
        val markerColor = if (answer) {
            ink.copy(alpha = if (isDark) 0.50f else 0.44f)
        } else {
            ink.copy(alpha = if (isDark) 0.44f else 0.40f)
        }
        val body = (if (answer) typography.body2 else typography.body1).copy(
            color = textColor,
            lineHeightStyle = EditorialLineHeightStyle,
        )
        val headings = if (answer) {
            listOf(typography.title2, typography.title3, typography.subtitle1, typography.subtitle2)
                .map { it.copy(fontWeight = FontWeight.Bold, color = strongColor, lineHeightStyle = EditorialLineHeightStyle) }
        } else {
            listOf(typography.body1Strong.copy(color = strongColor, lineHeightStyle = EditorialLineHeightStyle))
        }
        val inlineCodeColor = if (answer) {
            ink.copy(alpha = if (isDark) 0.93f else 0.90f)
        } else {
            strongColor
        }
        MarkdownStyle(
            tone = tone,
            isDark = isDark,
            body = body,
            headings = headings,
            code = typography.code.copy(
                color = inlineCodeColor,
                lineHeightStyle = EditorialLineHeightStyle,
            ),
            table = body.copy(fontSize = typography.body1.fontSize, lineHeight = typography.body1.lineHeight),
            textColor = textColor,
            strongColor = strongColor,
            quoteTextColor = quoteTextColor,
            secondaryColor = secondaryColor,
            markerColor = markerColor,
            subtleBorderColor = ink.copy(alpha = if (isDark) 0.11f else 0.075f),
            ruleColor = ink.copy(alpha = if (isDark) 0.09f else 0.065f),
            quoteBackground = ink.copy(alpha = if (isDark) 0.055f else 0.034f),
            quoteBarColor = ink.copy(alpha = if (isDark) 0.24f else 0.18f),
            codeBackground = colors.muted,
            codeHeaderBackground = ink.copy(alpha = if (isDark) 0.04f else 0.025f),
            tableHeaderBackground = ink.copy(alpha = if (isDark) 0.065f else 0.038f),
            inline = MarkdownInlineStyle(
                linkColor = colors.brandForeground,
                codeBackground = ink.copy(alpha = if (isDark) 0.11f else 0.06f),
                strongColor = strongColor,
                codeColor = inlineCodeColor,
            ),
        )
    }
}

/** 相邻块之间的留白。源码空行只切分块，可见间距按语义分配。 */
internal fun markdownBlockGap(previous: MarkdownBlock?, current: MarkdownBlock, tone: MarkdownTone): TextUnit {
    if (previous == null) return 0.sp
    val gap = when {
        previous is MarkdownRule || current is MarkdownRule -> 16f
        current is MarkdownHeading && previous is MarkdownHeading -> 8f
        current is MarkdownHeading -> when {
            current.level == 1 -> 22f
            current.level == 2 -> 20f
            else -> 16f
        }
        previous is MarkdownHeading && current is MarkdownMath -> 10f
        previous is MarkdownHeading -> 6f
        previous is MarkdownMath && current is MarkdownMath -> 12f
        previous is MarkdownMath || current is MarkdownMath -> 14f
        previous is MarkdownParagraph && current is MarkdownList -> 8f
        previous is MarkdownParagraph && current is MarkdownParagraph -> 11f
        else -> 13f
    }
    val scale = if (tone == MarkdownTone.Answer) 1f else THINKING_GAP_SCALE
    return (gap * scale).sp
}

internal fun markdownCompactGap(
    previous: MarkdownBlock?,
    current: MarkdownBlock,
    tone: MarkdownTone,
): TextUnit {
    if (previous == null) return 0.sp
    val structured = previous.isStructuredContainer() || current.isStructuredContainer()
    return when {
        structured -> if (tone == MarkdownTone.Answer) 8.sp else 6.sp
        else -> if (tone == MarkdownTone.Answer) 5.sp else 3.5.sp
    }
}

internal fun MarkdownBlock.isStructuredContainer(): Boolean = when (this) {
    is MarkdownQuote,
    is MarkdownCode,
    is MarkdownMath,
    is MarkdownAlert,
    is MarkdownTable,
    is MarkdownRule,
    -> true
    else -> false
}

private const val THINKING_GAP_SCALE = 0.75f

internal const val ANSWER_LINE_HEIGHT_SP = 25
internal const val THINKING_LINE_HEIGHT_SP = 21
