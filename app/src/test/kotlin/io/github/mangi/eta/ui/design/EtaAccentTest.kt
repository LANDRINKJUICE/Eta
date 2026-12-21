package io.github.mangi.eta.ui.design

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

class EtaAccentTest {
    @Test
    fun `默认中性的浅色与深色强调色对比度达标`() {
        assertPalette(EtaAccentPalette.default(false), Color.White, Color(0xFFFFFFFF))
        assertPalette(EtaAccentPalette.default(true), Color(0xFF171717), Color(0xFF0A0A0A))
    }

    @Test
    fun `自定义强调色会自动校正浅色与深色对比度`() {
        val seeds = listOf(
            Color(0xFF4285F4),
            Color(0xFF7C4DFF),
            Color(0xFFE91E63),
            Color(0xFFEA4335),
            Color(0xFFFF5722),
            Color(0xFFFBBC04),
            Color(0xFF34A853),
            Color(0xFF00BCD4),
        )
        seeds.forEach { seed ->
            assertPalette(EtaAccentPalette.fromSeed(seed, false), Color.White, Color(0xFFFFFFFF))
            assertPalette(EtaAccentPalette.fromSeed(seed, true), Color(0xFF171717), Color(0xFF0A0A0A))
        }
    }

    private fun assertPalette(palette: EtaAccentPalette, card: Color, canvas: Color) {
        assertTrue("primary 上的前景对比度不足", contrast(palette.primary, palette.primaryForeground) >= 4.5f)
        assertTrue("brandForeground 在卡片上对比度不足", contrast(palette.brandForeground, card) >= 4.5f)
        assertTrue("brandForeground 在画布上对比度不足", contrast(palette.brandForeground, canvas) >= 4.5f)
        assertTrue(
            "primarySubtleForeground 在 subtle 底上对比度不足",
            contrast(palette.primarySubtleForeground, palette.primarySubtle) >= 4.5f,
        )
        assertTrue("onCompound 在 compound 上对比度不足", contrast(palette.onCompound, palette.brandCompound) >= 3.0f)
        assertTrue("ring 在画布上对比度不足", contrast(palette.ring, canvas) >= 4.5f)
    }
}
