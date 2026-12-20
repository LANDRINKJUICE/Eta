package io.github.mangi.eta.ui.design.components

import androidx.compose.ui.graphics.Color

/**
 * 角色字标的身份配色。只按名字散列取一组，不参与主题语义；
 * 用 HSV 生成而非十六进制常量，避免和 Eta 语义 token 混淆。
 */
internal object EtaAvatarPalette {
    private val Hues = floatArrayOf(338f, 224f, 166f, 28f, 266f, 116f)

    fun gradient(name: String): List<Color> {
        val index = Math.floorMod(name.trim().hashCode(), Hues.size)
        val hue = Hues[index]
        return listOf(
            Color.hsv(hue, 0.42f, 0.96f),
            Color.hsv((hue + 18f) % 360f, 0.48f, 0.78f),
        )
    }
}
