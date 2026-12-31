package com.topz.stitchdraw.vectorart

import com.topz.stitchdraw.embroidery.DesignObject
import com.topz.stitchdraw.embroidery.StitchParams
import com.topz.stitchdraw.embroidery.StitchType
import com.topz.stitchdraw.vector.Vec2
import com.topz.stitchdraw.digitizing.auto.SatinSkeleton
import kotlin.math.max

/**
 * Explicit, non-destructive bridge from VecDraw vector paths to StitchDraw embroidery objects.
 * Original VObj data remains in the vector document; this adapter only creates a conversion preview.
 */
object VectorStitchAdapter {
    data class Conversion(
        val sourceUid: Int,
        val embroideryObject: DesignObject?,
        val warnings: List<String> = emptyList(),
    )

    data class BatchConversion(
        val sourceUid: Int,
        val stitchType: StitchType?,
        val embroideryObjects: List<DesignObject>,
        val warnings: List<String> = emptyList(),
    ) {
        val succeeded: Boolean get() = embroideryObjects.isNotEmpty()
    }

    /**
     * Convert a PATH object. Bézier handles are sampled into millimetre-space points.
     * Text and bitmap objects must first be converted to vector outlines / traced paths.
     */
    fun convertPath(
        source: VObj,
        objectId: Int,
        layerId: Int,
        threadIndex: Int,
        stitchType: StitchType,
        params: StitchParams = StitchParams(),
        curveStepsPerSegment: Int = 12,
    ): Conversion {
        if (source.kind != Kind.PATH) {
            return Conversion(source.uid, null, listOf("Only vector PATH objects can be digitized directly. Convert text to outlines or trace the image first."))
        }
        val warnings = mutableListOf<String>()
        val path = sampleContour(source.nodes, source.closed, curveStepsPerSegment)
        if (path.size < stitchType.minPoints) {
            return Conversion(source.uid, null, listOf("The source path has too few usable points for ${stitchType.label}."))
        }
        if (stitchType.isFill && !source.closed) {
            return Conversion(source.uid, null, listOf("A closed vector contour is required for ${stitchType.label}."))
        }
        if (source.fill2 != null || source.mesh != null || source.tMode != 0 || source.alpha < 0.999f) {
            warnings += "Vector gradients, mesh fills, transparency, and opacity are not embroidery properties; assign thread colors/regions manually."
        }
        val holes = source.holes.filter { it.closed }.mapNotNull { contour ->
            val points = sampleContour(contour.nodes, true, curveStepsPerSegment)
            points.takeIf { it.size >= 3 }
        }
        if (holes.isNotEmpty() && stitchType != StitchType.TATAMI) {
            warnings += "Interior contours are preserved only for TATAMI in the current embroidery model."
        }
        val obj = DesignObject(
            id = objectId,
            name = source.name.ifBlank { "Vector ${source.uid}" },
            type = stitchType,
            path = path,
            threadIndex = threadIndex.coerceAtLeast(0),
            layerId = layerId,
            params = params,
            holes = if (stitchType == StitchType.TATAMI) holes else emptyList(),
        )
        return Conversion(source.uid, obj, warnings)
    }


    /**
     * Converts a closed vector region into one or more satin-column objects using the existing
     * Zhang-Suen skeleton engine. The source artwork is never modified. Interior contours are
     * included in the even-odd raster so counters (for example the centre of an O) stay empty.
     */
    fun convertSatinColumns(
        source: VObj,
        firstObjectId: Int,
        layerId: Int,
        threadIndex: Int,
        params: StitchParams = StitchParams(),
        maxColumnWidthMm: Float = StitchParams.MAX_WIDTH,
        curveStepsPerSegment: Int = 16,
    ): BatchConversion {
        if (source.kind != Kind.PATH || !source.closed) {
            return BatchConversion(source.uid, StitchType.SATIN, emptyList(), listOf("Satin columns require a closed vector PATH. Close the path or use Running Stitch."))
        }
        val outer = sampleContour(source.nodes, true, curveStepsPerSegment)
        val holes = source.holes.filter { it.closed }.map { sampleContour(it.nodes, true, curveStepsPerSegment) }.filter { it.size >= 3 }
        if (outer.size < 3) return BatchConversion(source.uid, StitchType.SATIN, emptyList(), listOf("The vector outline has too few points."))

        val estimated = SatinSkeleton.thinWidthMm(outer, holes, maxColumnWidthMm.coerceIn(0.8f, StitchParams.MAX_WIDTH))
        val columns = SatinSkeleton.columnsFor(outer, holes)
            .filter { col -> col.path.size >= 2 && col.widthMm in SatinSkeleton.MIN_WIDTH_MM..maxColumnWidthMm.coerceIn(0.8f, StitchParams.MAX_WIDTH) }
        if (columns.isEmpty()) {
            val reason = if (estimated <= 0f) "The shape is too wide, too narrow, or too complex for reliable automatic satin skeleton detection." else "No usable satin centreline was detected."
            return BatchConversion(source.uid, StitchType.SATIN, emptyList(), listOf(reason, "Try Tatami Fill for broad regions."))
        }
        val objects = columns.mapIndexed { index, column ->
            val width = column.widthMm.coerceIn(StitchParams.MIN_WIDTH, StitchParams.MAX_WIDTH)
            DesignObject(
                id = firstObjectId + index,
                name = "${source.name.ifBlank { "Vector ${source.uid}" }} Satin ${index + 1}",
                type = StitchType.SATIN,
                path = column.path,
                threadIndex = threadIndex.coerceAtLeast(0),
                layerId = layerId,
                params = params.copy(widthMm = width),
            )
        }
        val warnings = mutableListOf<String>()
        if (columns.size > 1) warnings += "Detected ${columns.size} satin columns. Inspect junction overlaps and stitch simulation before machine export."
        if (source.fill2 != null || source.mesh != null || source.tMode != 0 || source.alpha < 0.999f) {
            warnings += "Vector gradients, mesh fills, transparency, and opacity were not transferred; embroidery uses the selected thread color."
        }
        return BatchConversion(source.uid, StitchType.SATIN, objects, warnings)
    }

    /**
     * Automatic region conversion: thin closed shapes become satin columns; broad regions become
     * hole-aware Tatami. Open paths fall back to Running Stitch. The original vector remains intact.
     */
    fun convertAuto(
        source: VObj,
        firstObjectId: Int,
        layerId: Int,
        threadIndex: Int,
        params: StitchParams = StitchParams(),
        satinMaxWidthMm: Float = 7.5f,
    ): BatchConversion {
        if (source.kind != Kind.PATH) return BatchConversion(source.uid, null, emptyList(), listOf("Convert text to outlines or trace the bitmap before digitizing."))
        if (!source.closed) {
            val running = convertPath(source, firstObjectId, layerId, threadIndex, StitchType.RUNNING, params)
            return BatchConversion(source.uid, StitchType.RUNNING, listOfNotNull(running.embroideryObject), running.warnings)
        }
        val outer = sampleContour(source.nodes, true, 16)
        val holes = source.holes.filter { it.closed }
            .map { sampleContour(it.nodes, true, 16) }.filter { it.size >= 3 }
        val maxSatinWidth = satinMaxWidthMm.coerceIn(0.8f, StitchParams.MAX_WIDTH)
        val estimatedWidth = if (outer.size >= 3) SatinSkeleton.thinWidthMm(outer, holes, maxSatinWidth) else 0f
        val satin = if (estimatedWidth > 0f)
            convertSatinColumns(source, firstObjectId, layerId, threadIndex, params, maxSatinWidth)
        else BatchConversion(source.uid, StitchType.SATIN, emptyList(), listOf("The region is not a narrow satin candidate."))
        if (satin.succeeded) return satin
        val tatami = convertPath(source, firstObjectId, layerId, threadIndex, StitchType.TATAMI, params)
        return BatchConversion(
            source.uid, StitchType.TATAMI, listOfNotNull(tatami.embroideryObject),
            satin.warnings + tatami.warnings + "Automatic selection chose Tatami Fill because the region is broad or no reliable satin skeleton was found."
        )
    }

    private fun sampleContour(nodes: List<Node>, closed: Boolean, steps: Int): List<Vec2> {
        if (nodes.isEmpty()) return emptyList()
        if (nodes.size == 1) return listOf(Vec2(nodes[0].x, nodes[0].y))
        val segments = if (closed) nodes.size else nodes.size - 1
        val subdivisions = max(2, steps)
        val out = ArrayList<Vec2>(segments * subdivisions + 1)
        for (i in 0 until segments) {
            val a = nodes[i]
            val b = nodes[(i + 1) % nodes.size]
            val curved = !a.outLine() || !b.inLine()
            val count = if (curved) subdivisions else 1
            for (j in 0 until count) {
                val t = j.toFloat() / count
                val u = 1f - t
                val x = u*u*u*a.x + 3f*u*u*t*a.ox + 3f*u*t*t*b.ix + t*t*t*b.x
                val y = u*u*u*a.y + 3f*u*u*t*a.oy + 3f*u*t*t*b.iy + t*t*t*b.y
                out += Vec2(x, y)
            }
        }
        if (!closed) out += Vec2(nodes.last().x, nodes.last().y)
        return out.distinct()
    }
}
