package com.topz.stitchdraw.embroidery

/**
 * Validated, immutable editing model for professional per-object stitch adjustments.
 * Values are stored in millimetres and degrees, matching StitchParams and the .STD model.
 * Applying settings creates replacement objects; source vector artwork is not touched.
 */
data class ProfessionalStitchSettings(
    val stitchLengthMm: Float,
    val densityMm: Float,
    val satinWidthMm: Float,
    val angleDeg: Float,
    val underlayEnabled: Boolean,
    val pullCompensationMm: Float,
    val underlayType: UnderlayType = UnderlayType.CENTER_AND_EDGE,
    val underlayInsetMm: Float = 0.35f,
) {
    init {
        require(stitchLengthMm.isFinite() && stitchLengthMm in StitchParams.MIN_LENGTH..StitchParams.MAX_LENGTH)
        require(densityMm.isFinite() && densityMm in StitchParams.MIN_DENSITY..StitchParams.MAX_DENSITY)
        require(satinWidthMm.isFinite() && satinWidthMm in StitchParams.MIN_WIDTH..StitchParams.MAX_WIDTH)
        require(angleDeg.isFinite())
        require(pullCompensationMm.isFinite() && pullCompensationMm in 0f..StitchParams.MAX_PULL)
        require(underlayInsetMm.isFinite() && underlayInsetMm in 0f..StitchParams.MAX_UNDERLAY_INSET)
    }

    /** Normalize angle to [0, 180), since fill direction is equivalent after a half-turn. */
    val normalizedAngleDeg: Float
        get() = ((angleDeg % 180f) + 180f) % 180f

    fun toParams(previous: StitchParams = StitchParams()): StitchParams = previous.copy(
        stitchLengthMm = stitchLengthMm,
        densityMm = densityMm,
        widthMm = satinWidthMm,
        angleDeg = normalizedAngleDeg,
        underlay = underlayEnabled,
        underlayType = if (underlayEnabled) underlayType else UnderlayType.NONE,
        underlayInsetMm = underlayInsetMm,
        pullCompMm = pullCompensationMm,
    )

    companion object {
        fun from(params: StitchParams) = ProfessionalStitchSettings(
            stitchLengthMm = params.stitchLengthMm,
            densityMm = params.densityMm,
            satinWidthMm = params.widthMm,
            angleDeg = params.angleDeg,
            underlayEnabled = params.underlay,
            pullCompensationMm = params.pullCompMm,
            underlayType = params.underlayType,
            underlayInsetMm = params.underlayInsetMm,
        )

        val DEFAULT = from(StitchParams())
    }
}

/** Result of applying the editor to a design selection. */
data class StitchEditResult(
    val design: EmbroideryDesign,
    val updatedIds: List<Int>,
    val skippedLockedIds: List<Int>,
    val skippedMissingIds: List<Int>,
) {
    val changed: Boolean get() = updatedIds.isNotEmpty()
}

object ProfessionalStitchEditor {
    /**
     * Apply parameters to selected embroidery objects in one immutable design operation.
     * Locked layers are never modified. Empty or stale selections are safely ignored.
     */
    fun apply(
        design: EmbroideryDesign,
        selectedObjectIds: Set<Int>,
        settings: ProfessionalStitchSettings,
    ): StitchEditResult {
        if (selectedObjectIds.isEmpty()) return StitchEditResult(design, emptyList(), emptyList(), emptyList())

        val layerById = design.layers.associateBy { it.id }
        val found = design.objects.filter { it.id in selectedObjectIds }
        val foundIds = found.mapTo(mutableSetOf()) { it.id }
        val missing = selectedObjectIds.filterNot { it in foundIds }.sorted()
        val locked = found.filter { layerById[it.layerId]?.locked == true }.map { it.id }
        val lockedSet = locked.toSet()
        val editable = found.filterNot { it.id in lockedSet }

        val replacements = editable.map { obj ->
            obj.copy(params = settings.toParams(obj.params))
        }
        val replacementById = replacements.associateBy { it.id }
        val updatedDesign = if (replacements.isEmpty()) design else design.copy(
            objects = design.objects.map { replacementById[it.id] ?: it }
        )
        return StitchEditResult(
            design = updatedDesign,
            updatedIds = replacements.map { it.id },
            skippedLockedIds = locked,
            skippedMissingIds = missing,
        )
    }

    /** Single-object convenience method, useful for a properties panel. */
    fun applyToObject(
        design: EmbroideryDesign,
        objectId: Int,
        settings: ProfessionalStitchSettings,
    ): StitchEditResult = apply(design, setOf(objectId), settings)
}
