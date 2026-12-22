package io.github.mangi.eta.ui.components.chat

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatStatsPopoverPositionTest {
    private val marginPx = 36 // 12dp * 3
    private val verticalGapPx = 24 // 8dp * 3

    @Test
    fun placement_staysAboveFloatingRingWhenKeyboardOpen() {
        val placement = calculateStatsPopoverPlacement(
            anchorBounds = IntRect(left = 900, top = 1_140, right = 1_044, bottom = 1_284),
            windowSize = IntSize(width = 1_080, height = 1_500),
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = IntSize(width = 720, height = 900),
            marginPx = marginPx,
            verticalGapPx = verticalGapPx,
        )

        assertEquals(IntOffset(324, 216), placement.offset)
        assertEquals(1_140, placement.offset.y + 900 + verticalGapPx)
        assertEquals(0.9f, placement.anchorOriginX, 0.001f)
        assertEquals(1f, placement.anchorOriginY, 0.001f)
    }

    @Test
    fun maxHeightAboveAnchor_keepsTallPopupAnchoredAboveRing() {
        val maxHeight = statsPopoverMaxHeightAboveAnchorPx(
            anchorTopPx = 1_140,
            marginPx = marginPx,
            verticalGapPx = verticalGapPx,
        )
        assertEquals(1_080, maxHeight)

        val placement = calculateStatsPopoverPlacement(
            anchorBounds = IntRect(left = 900, top = 1_140, right = 1_044, bottom = 1_284),
            windowSize = IntSize(width = 1_080, height = 1_500),
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = IntSize(width = 720, height = maxHeight),
            marginPx = marginPx,
            verticalGapPx = verticalGapPx,
        )

        assertEquals(marginPx, placement.offset.y)
        assertEquals(1_140, placement.offset.y + maxHeight + verticalGapPx)
    }

    @Test
    fun placement_fallsBelowWhenAnchorNearTopAndBelowFits() {
        val placement = calculateStatsPopoverPlacement(
            anchorBounds = IntRect(left = 100, top = 200, right = 244, bottom = 344),
            windowSize = IntSize(width = 1_080, height = 2_400),
            layoutDirection = LayoutDirection.Ltr,
            popupContentSize = IntSize(width = 720, height = 600),
            marginPx = marginPx,
            verticalGapPx = verticalGapPx,
        )

        assertEquals(368, placement.offset.y)
    }
}
