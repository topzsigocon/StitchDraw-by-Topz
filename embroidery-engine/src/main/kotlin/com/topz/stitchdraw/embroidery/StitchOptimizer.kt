package com.topz.stitchdraw.embroidery

import com.topz.stitchdraw.vector.Vec2
import kotlin.math.hypot

/** Conservative cleanup settings. All distances are millimetres. */
data class StitchOptimizationOptions(
    val minSegmentMm: Float = 0.15f,
    val straightnessToleranceMm: Float = 0.08f,
    val optimizeSequence: Boolean = true,
) {
    init {
        require(minSegmentMm in 0f..1f) { "minimum segment must be between 0 and 1 mm" }
        require(straightnessToleranceMm in 0f..0.5f) { "straightness tolerance must be between 0 and 0.5 mm" }
    }
}

data class StitchOptimizationResult(
    val design: EmbroideryDesign,
    val removedPoints: Int,
    val sequenceChanged: Boolean,
    val before: SequenceStats,
    val after: SequenceStats,
) {
    val changed: Boolean get() = removedPoints > 0 || sequenceChanged
}

/**
 * Conservative pre-generation optimization. It removes only tiny, nearly-collinear intermediate
 * points; endpoints, corners, holes, object settings and stitch types are preserved. Sequence
 * optimization is delegated to [Sequencer], which protects overlap order across thread colours.
 */
object StitchOptimizer {
    private const val MIN_DIRECTION_COSINE = 0.985f

    fun optimize(
        design: EmbroideryDesign,
        options: StitchOptimizationOptions = StitchOptimizationOptions(),
    ): StitchOptimizationResult {
        val before = Sequencer.measure(design)
        val lockedLayerIds = design.layers.filter { it.locked }.map { it.id }.toSet()
        var removed = 0
        val cleaned = design.objects.map { obj ->
            if (obj.layerId in lockedLayerIds) return@map obj
            val path = simplify(obj.path, options).also { removed += obj.path.size - it.size }
            val holes = obj.holes.map { hole ->
                simplify(hole, options).also { removed += hole.size - it.size }
            }
            if (path == obj.path && holes == obj.holes) obj else obj.copy(path = path, holes = holes)
        }
        var candidate = design.copy(objects = cleaned)
        var sequenceChanged = false
        // Reordering can affect layer locks and object stacking, so skip it whenever any locked
        // object exists. Geometry cleanup above already skipped those objects individually.
        if (options.optimizeSequence && lockedLayerIds.isEmpty() && candidate.objects.size >= 3) {
            val sequence = Sequencer.optimize(candidate)
            if (sequence.changed) {
                candidate = candidate.copy(objects = sequence.objects)
                sequenceChanged = true
            }
        }
        val after = Sequencer.measure(candidate)
        return StitchOptimizationResult(candidate, removed, sequenceChanged, before, after)
    }

    private fun simplify(points: List<Vec2>, options: StitchOptimizationOptions): List<Vec2> {
        if (points.size <= 2 || options.minSegmentMm <= 0f) return points
        val result = ArrayList<Vec2>(points.size)
        result.add(points.first())
        for (i in 1 until points.lastIndex) {
            val previous = result.last()
            val current = points[i]
            val next = points[i + 1]
            val incoming = distance(previous, current)
            val outgoing = distance(current, next)
            val deviation = distanceToSegment(current, previous, next)
            // Distance from the chord alone is not enough: a short leg followed by a long
            // perpendicular leg can still sit close to the chord (and look falsely redundant).
            // Require the two travel directions to be almost parallel as well as close to the
            // chord, so corners and deliberate direction changes are retained.
            val directionallyStraight = isNearlyCollinear(previous, current, next)
            val redundant = (incoming < options.minSegmentMm || outgoing < options.minSegmentMm) &&
                directionallyStraight && deviation <= options.straightnessToleranceMm
            if (!redundant) result.add(current)
        }
        result.add(points.last())
        val minimum = if (points.size >= 3 && points.first() == points.last()) 4 else 2
        return if (result.size >= minimum) result else points
    }

    private fun distance(a: Vec2, b: Vec2): Float = hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()

    /** True only when both path legs travel in almost the same direction (within ~10 degrees). */
    private fun isNearlyCollinear(previous: Vec2, current: Vec2, next: Vec2): Boolean {
        val ax = current.x - previous.x
        val ay = current.y - previous.y
        val bx = next.x - current.x
        val by = next.y - current.y
        val aLength = hypot(ax.toDouble(), ay.toDouble())
        val bLength = hypot(bx.toDouble(), by.toDouble())
        if (aLength <= 1e-6 || bLength <= 1e-6) return false
        val dot = ax.toDouble() * bx.toDouble() + ay.toDouble() * by.toDouble()
        val cosine = (dot / (aLength * bLength)).toFloat()
        return cosine >= MIN_DIRECTION_COSINE
    }

    private fun distanceToSegment(p: Vec2, a: Vec2, b: Vec2): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val length2 = dx * dx + dy * dy
        if (length2 <= 1e-12f) return distance(p, a)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / length2).coerceIn(0f, 1f)
        val q = Vec2(a.x + t * dx, a.y + t * dy)
        return distance(p, q)
    }
}
