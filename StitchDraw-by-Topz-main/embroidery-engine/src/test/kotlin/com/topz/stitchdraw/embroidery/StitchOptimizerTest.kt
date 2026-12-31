package com.topz.stitchdraw.embroidery

import com.topz.stitchdraw.vector.Vec2
import org.junit.Assert.*
import org.junit.Test

class StitchOptimizerTest {
    private fun objectWith(id: Int, points: List<Vec2>, layer: Int = 1) = DesignObject(
        id, "object-$id", StitchType.RUNNING, points, 0, layer,
        StitchParams(tieIn = false, tieOut = false)
    )

    @Test fun removesTinyCollinearIntermediatePointAndKeepsEndpoints() {
        val path = listOf(Vec2(0f, 0f), Vec2(0.05f, 0f), Vec2(5f, 0f))
        val design = EmbroideryDesign().addObject(objectWith(1, path))
        val result = StitchOptimizer.optimize(design, StitchOptimizationOptions(optimizeSequence = false))
        assertTrue(result.changed)
        assertEquals(1, result.removedPoints)
        assertEquals(Vec2(0f, 0f), result.design.objects.single().path.first())
        assertEquals(Vec2(5f, 0f), result.design.objects.single().path.last())
    }

    @Test fun preservesSharpCornerEvenWhenOneSegmentIsShort() {
        val path = listOf(Vec2(0f, 0f), Vec2(0.05f, 0f), Vec2(0.05f, 5f))
        val design = EmbroideryDesign().addObject(objectWith(1, path))
        val result = StitchOptimizer.optimize(design, StitchOptimizationOptions(optimizeSequence = false))
        assertEquals(path, result.design.objects.single().path)
        assertEquals(0, result.removedPoints)
    }

    @Test fun doesNotModifyLockedLayerObjects() {
        val path = listOf(Vec2(0f, 0f), Vec2(0.05f, 0f), Vec2(5f, 0f))
        val design = EmbroideryDesign(layers = listOf(Layer(1, "Locked", locked = true)))
            .addObject(objectWith(1, path))
        val result = StitchOptimizer.optimize(design)
        assertEquals(path, result.design.objects.single().path)
        assertEquals(0, result.removedPoints)
    }

    @Test fun invalidThresholdsAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { StitchOptimizationOptions(minSegmentMm = 2f) }
        assertThrows(IllegalArgumentException::class.java) { StitchOptimizationOptions(straightnessToleranceMm = -1f) }
    }
}
