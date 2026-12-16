package dev.fexed.onthisday

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryMapLayoutTest {
    @Test
    fun `visible height uses the intersection of the app window and visible frame`() {
        assertEquals(760, mapVisibleHeightPx(20, 900, 40, 800))
        assertEquals(500, mapVisibleHeightPx(100, 500, 20, 900))
        assertEquals(0, mapVisibleHeightPx(100, 100, 300, 500))
    }

    @Test
    fun `padding stays inside rounded corners and respects the minimum`() {
        assertEquals(48f, mapCornerPaddingPx(0, 48f), 0f)
        for (radius in listOf(30, 120, 300)) {
            val padding = mapCornerPaddingPx(radius, 48f)
            val distance = (radius - padding).coerceAtLeast(0f)
            assertTrue(2 * distance * distance <= radius.toFloat() * radius)
        }
    }
}
