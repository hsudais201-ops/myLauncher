package dev.mclauncher.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SkinModelTest {
    private val solid = 0xFF336699.toInt()

    private fun front(height: Int = 64, pixel: (Int, Int) -> Int = { _, _ -> solid }) =
        SkinModel.quads(64, height, pixel, 0f, 0f)

    private fun width(quads: List<SkinQuad>): Float {
        val xs = quads.flatMap { q -> listOf(q.points[0], q.points[2], q.points[4], q.points[6]) }
        return xs.max() - xs.min()
    }

    @Test
    fun fromTheFrontOnlyFrontFacesShow() {
        // Head 8x8, body 8x12, two arms and two legs 4x12, each with its outer layer.
        assertEquals(2 * (64 + 96 + 4 * 48), front().size)
    }

    @Test
    fun transparentTexelsAreSkipped() {
        assertTrue(front { _, _ -> 0 }.isEmpty())
    }

    @Test
    fun anEmptyArmColumnMeansNarrowArms() {
        val narrow = front { x, y -> if (x == 54 && y == 20) 0 else solid }
        // The widest parts are the two arm layers: 4+8+4 texels become 3+8+3, plus 0.5 of growth.
        assertEquals(16.5f, width(front()), 0.01f)
        assertEquals(14.5f, width(narrow), 0.01f)
    }

    @Test
    fun oldSkinsHaveNoOuterLayerBeyondTheHat() {
        // A solid hat area in an old skin is not a hat.
        assertEquals(64 + 96 + 4 * 48, front(height = 32).size)
    }

    @Test
    fun nearerTexelsAreDrawnLast() {
        val depths = SkinModel.quads(64, 64, { _, _ -> solid }, 0.7f, 0.2f).map { it.depth }
        assertEquals(depths.sorted(), depths)
    }
}
