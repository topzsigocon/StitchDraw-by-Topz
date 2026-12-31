package com.topz.stitchdraw.digitizing

import com.topz.stitchdraw.embroidery.StitchType
import com.topz.stitchdraw.embroidery.DesignObject
import com.topz.stitchdraw.embroidery.StitchParams
import com.topz.stitchdraw.embroidery.Layer
import com.topz.stitchdraw.embroidery.EmbroideryDesign
import com.topz.stitchdraw.embroidery.ProfessionalStitchSettings
import com.topz.stitchdraw.vector.Vec2
import com.topz.stitchdraw.workspace.*
import org.junit.Assert.*
import org.junit.Test

class SessionTest {
    private fun drawing(): DigitizingSession {
        val s = DigitizingSession()
        s.selectTool(DigitizingTool.RUNNING)
        s.addPoint(Vec2(0f, 0f)); s.addPoint(Vec2(10f, 0f)); s.addPoint(Vec2(10f, 10f))
        return s
    }

    @Test fun finishCommitsObjectAndPlanUpdates() {
        val s = drawing()
        val o = s.finishObject()!!
        assertEquals(StitchType.RUNNING, o.type)
        assertEquals(3, o.path.size)
        assertTrue(s.pending.isEmpty())
        assertTrue(s.plan.stats.stitchCount > 5)
    }

    @Test fun needsTwoPointsAndIgnoresDuplicates() {
        val s = DigitizingSession(); s.selectTool(DigitizingTool.RUNNING)
        assertTrue(s.addPoint(Vec2(1f, 1f))); assertFalse(s.addPoint(Vec2(1.05f, 1f)))
        assertNull(s.finishObject())
        assertFalse(DigitizingSession().addPoint(Vec2(1f, 1f))) // SELECT tool does not draw
    }

    @Test fun undoRedoPointsThenObjects() {
        val s = drawing()
        s.undo(); assertEquals(2, s.pending.size)
        s.finishObject(); assertEquals(1, s.design.objects.size)
        s.undo(); assertEquals(0, s.design.objects.size)
        s.redo(); assertEquals(1, s.design.objects.size)
    }

    @Test fun externallyConvertedVectorObjectUsesNormalUndoRedoHistory() {
        val s = DigitizingSession()
        val converted = DesignObject(
            id = s.design.nextObjectId, name = "Vector ellipse", type = StitchType.RUNNING,
            path = listOf(Vec2(-10f, 0f), Vec2(10f, 0f)), threadIndex = 0,
            layerId = s.design.layers.first().id, params = StitchParams(),
        )
        val added = s.addExternalObject(converted)
        assertEquals("Vector ellipse", s.design.obj(added.id)?.name)
        assertEquals(1, s.design.objects.size)
        s.undo()
        assertTrue(s.design.objects.isEmpty())
        s.redo()
        assertEquals("Vector ellipse", s.design.objects.single().name)
    }

    @Test fun externalBatchIsOneUndoableOperationAndIdsStayUnique() {
        val s = DigitizingSession()
        val layer = s.design.layers.first().id
        fun item(id: Int, name: String) = DesignObject(
            id = id, name = name, type = StitchType.SATIN,
            path = listOf(Vec2(0f, id.toFloat()), Vec2(8f, id.toFloat())),
            threadIndex = 0, layerId = layer, params = StitchParams(),
        )
        val added = s.addExternalObjects(listOf(item(1, "Column 1"), item(1, "Column 2"), item(3, "Column 3")))
        assertEquals(3, added.size)
        assertEquals(3, s.design.objects.map { it.id }.distinct().size)
        assertEquals(3, s.design.objects.size)
        s.undo()
        assertTrue(s.design.objects.isEmpty())
        s.redo()
        assertEquals(3, s.design.objects.size)
    }

    @Test fun editOperations() {
        val s = drawing(); val id = s.finishObject()!!.id
        s.changeStitchType(id, StitchType.TRIPLE_RUNNING)
        assertEquals(StitchType.TRIPLE_RUNNING, s.design.obj(id)!!.type)
        val dup = s.duplicateObject(id)!!
        assertEquals(2, s.design.objects.size)
        s.moveObject(dup.id, -1); assertEquals(dup.id, s.design.objects.first().id)
        s.setObjectThread(id, 3); assertEquals(3, s.design.obj(id)!!.threadIndex)
        s.deleteObject(id); assertNull(s.design.obj(id))
        assertEquals(dup.id, s.hitTest(Vec2(12f, 2f), 1f)?.id)
    }


    @Test fun lockedLayerBlocksEveryDirectObjectMutation() {
        val base = DigitizingSession()
        val layerId = 77
        val locked = DesignObject(
            id = 10, name = "Protected satin", type = StitchType.SATIN,
            path = listOf(Vec2(0f, 0f), Vec2(12f, 0f)), threadIndex = 0,
            layerId = layerId, params = StitchParams(),
        )
        val other = DesignObject(
            id = 11, name = "Other object", type = StitchType.RUNNING,
            path = listOf(Vec2(20f, 0f), Vec2(30f, 0f)), threadIndex = 1,
            layerId = 1, params = StitchParams(),
        )
        base.load(base.design.copy(
            layers = base.design.layers + Layer(layerId, "Locked", locked = true),
            objects = listOf(locked, other), nextObjectId = 12,
        ))
        base.select(10)
        val before = base.design

        assertFalse(base.isObjectEditable(10))
        base.changeStitchType(10, StitchType.TATAMI)
        base.setObjectThread(10, 2)
        base.setObjectParams(10, StitchParams(densityMm = 0.8f))
        assertNull(base.duplicateObject(10))
        base.moveObject(10, +1)
        base.deleteObject(10)
        assertFalse(base.transformSelected(ObjectTransform(dxMm = 5f, dyMm = 5f)))
        assertSame(before, base.design)
        assertEquals(locked, base.design.obj(10))
    }

    @Test fun professionalEditorBatchSkipsLockedObjectsAndCommitsOneUndoStep() {
        val s = DigitizingSession()
        val lockedLayerId = 9
        val unlocked = DesignObject(1, "Editable", StitchType.SATIN,
            listOf(Vec2(0f, 0f), Vec2(10f, 0f)), 0, 1)
        val locked = DesignObject(2, "Protected", StitchType.SATIN,
            listOf(Vec2(0f, 5f), Vec2(10f, 5f)), 0, lockedLayerId)
        s.load(s.design.copy(
            layers = s.design.layers + Layer(lockedLayerId, "Protected", locked = true),
            objects = listOf(unlocked, locked), nextObjectId = 3,
        ))
        val settings = ProfessionalStitchSettings(3.0f, 0.55f, 4.0f, 225f, false, 0.3f)
        val result = s.applyProfessionalSettings(setOf(1, 2, 999), settings)
        assertEquals(listOf(1), result.updatedIds)
        assertEquals(listOf(2), result.skippedLockedIds)
        assertEquals(listOf(999), result.skippedMissingIds)
        assertEquals(45f, s.design.obj(1)!!.params.angleDeg, 0.001f)
        assertEquals(StitchParams(), s.design.obj(2)!!.params)
        s.undo()
        assertEquals(StitchParams(), s.design.obj(1)!!.params)
    }

    /**
     * Core design requirement: rearranging the workspace must never affect a digitizing
     * operation that is in progress.
     */
    @Test fun workspaceChangesNeverTouchDigitizingState() {
        val s = drawing()
        s.finishObject()
        s.addPoint(Vec2(30f, 30f)); s.addPoint(Vec2(40f, 35f))   // object in progress

        val designBefore = s.design
        val pendingBefore = s.pending.toList()
        val toolBefore = s.tool
        val planBefore = s.plan
        var notified = 0
        s.addListener { notified++ }

        val ws = WorkspaceController()
        val rnd = java.util.Random(7)
        val ids = PanelId.values()
        repeat(3000) {
            val id = ids[rnd.nextInt(ids.size)]
            ws.dispatch(when (rnd.nextInt(8)) {
                0 -> WorkspaceAction.ToggleFocus
                1 -> WorkspaceAction.Undock(id)
                2 -> WorkspaceAction.Dock(id, DockZone.values()[rnd.nextInt(3)])
                3 -> WorkspaceAction.Close(id)
                4 -> WorkspaceAction.Open(id)
                5 -> WorkspaceAction.SetMaximized(id, rnd.nextBoolean())
                6 -> WorkspaceAction.SetZoneCollapsed(DockZone.values()[rnd.nextInt(3)], rnd.nextBoolean())
                else -> WorkspaceAction.Replace(WorkspacePresets.create(WorkspacePresets.builtInNames[rnd.nextInt(WorkspacePresets.builtInNames.size)])!!)
            })
        }

        assertSame(designBefore, s.design)
        assertEquals(pendingBefore, s.pending)
        assertEquals(toolBefore, s.tool)
        assertSame(planBefore, s.plan)
        assertEquals(0, notified)
        // ...and digitizing continues normally afterwards.
        assertTrue(s.finishObject() != null)
        assertEquals(2, s.design.objects.size)
    }
}
