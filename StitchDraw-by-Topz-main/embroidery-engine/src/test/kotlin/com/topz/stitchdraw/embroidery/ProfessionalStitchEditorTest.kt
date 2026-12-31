package com.topz.stitchdraw.embroidery

import com.topz.stitchdraw.vector.Vec2
import org.junit.Assert.*
import org.junit.Test

class ProfessionalStitchEditorTest {
    private fun design() = EmbroideryDesign(
        layers = listOf(Layer(1, "Editable"), Layer(2, "Locked", locked = true)),
        objects = listOf(
            DesignObject(10, "Satin", StitchType.SATIN, listOf(Vec2(0f, 0f), Vec2(10f, 0f)), 0, 1),
            DesignObject(11, "Tatami", StitchType.TATAMI, listOf(Vec2(0f, 0f), Vec2(10f, 0f), Vec2(10f, 10f)), 0, 2),
        ),
    )

    @Test fun appliesSettingsToSelectionAndPreservesGeometry() {
        val before = design()
        val settings = ProfessionalStitchSettings(2.0f, 0.32f, 4.5f, 225f, false, 0.35f)
        val result = ProfessionalStitchEditor.apply(before, setOf(10), settings)
        val edited = result.design.obj(10)!!
        assertEquals(2.0f, edited.params.stitchLengthMm)
        assertEquals(0.32f, edited.params.densityMm)
        assertEquals(4.5f, edited.params.widthMm)
        assertEquals(45f, edited.params.angleDeg)
        assertFalse(edited.params.underlay)
        assertEquals(0.35f, edited.params.pullCompMm)
        assertEquals(before.obj(10)!!.path, edited.path)
        assertEquals(listOf(10), result.updatedIds)
    }


    @Test fun appliesDetailedUnderlaySettings() {
        val settings = ProfessionalStitchSettings(
            2.5f, 0.4f, 3f, 45f, true, 0.2f,
            underlayType = UnderlayType.ZIGZAG,
            underlayInsetMm = 0.6f,
        )
        val result = ProfessionalStitchEditor.apply(design(), setOf(10), settings)
        assertEquals(UnderlayType.ZIGZAG, result.design.obj(10)!!.params.underlayType)
        assertEquals(0.6f, result.design.obj(10)!!.params.underlayInsetMm)
    }

    @Test fun lockedLayersAreNeverModified() {
        val before = design()
        val result = ProfessionalStitchEditor.apply(before, setOf(10, 11), ProfessionalStitchSettings.DEFAULT)
        assertEquals(listOf(10), result.updatedIds)
        assertEquals(listOf(11), result.skippedLockedIds)
        assertEquals(before.obj(11), result.design.obj(11))
    }

    @Test fun staleIdsAreReportedAndDoNotCrash() {
        val result = ProfessionalStitchEditor.apply(design(), setOf(999), ProfessionalStitchSettings.DEFAULT)
        assertFalse(result.changed)
        assertEquals(listOf(999), result.skippedMissingIds)
    }

    @Test fun rejectsOutOfRangeSettings() {
        assertThrows(IllegalArgumentException::class.java) {
            ProfessionalStitchSettings(2f, 99f, 3f, 0f, true, 0f)
        }
    }
}
