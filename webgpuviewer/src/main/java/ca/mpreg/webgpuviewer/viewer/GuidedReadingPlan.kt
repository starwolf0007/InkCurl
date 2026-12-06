package ca.mpreg.webgpuviewer.viewer

import kotlin.math.min

/** Detector-neutral, source-normalized reading stops. No GPU or screen coordinates. */
object GuidedReadingPlan {
    data class Bounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val valid: Boolean get() = listOf(left, top, right, bottom).all { it.isFinite() && it in 0f..1f } &&
            right > left && bottom > top
        val area: Float get() = (right - left) * (bottom - top)
        val centerX: Float get() = (left + right) / 2f
        val height: Float get() = bottom - top
        fun intersection(other: Bounds): Float =
            (min(right, other.right) - maxOf(left, other.left)).coerceAtLeast(0f) *
                (min(bottom, other.bottom) - maxOf(top, other.top)).coerceAtLeast(0f)
    }

    data class Region(val id: String, val bounds: Bounds, val confidence: Float)
    enum class Direction { LTR, RTL }
    enum class Mode { PANEL, DIALOGUE }
    enum class Kind { PAGE, PANEL, DIALOGUE }
    data class Stop(val id: String, val bounds: Bounds, val kind: Kind)
    data class Plan(val stops: List<Stop>, val needsReview: Boolean)

    /** Panels must arrive in reading order for this page. IDs must be stable within the page.
     * Direction controls ordering within each panel, not the supplied panel sequence.
     * Ambiguous detections return the original full page, never a silent omission.
     * Confidence and overlap thresholds are initial heuristics, not calibrated model scores.
     */
    fun build(
        panels: List<Region>,
        balloons: List<Region>,
        mode: Mode,
        direction: Direction,
        confidenceFloor: Float = 0.5f,
    ): Plan {
        fun fallback() = Plan(listOf(Stop("page", Bounds(0f, 0f, 1f, 1f), Kind.PAGE)), true)
        fun valid(regions: List<Region>): Boolean = regions.map { it.id }.distinct().size == regions.size &&
            regions.all { it.id.isNotBlank() && it.bounds.valid && it.confidence.isFinite() &&
                it.confidence in confidenceFloor..1f }
        if (!confidenceFloor.isFinite() || confidenceFloor !in 0f..1f || panels.isEmpty() || !valid(panels)) {
            return fallback()
        }
        fun panelStop(p: Region) = Stop("panel:${p.id}", p.bounds, Kind.PANEL)
        if (mode == Mode.PANEL) return Plan(panels.map(::panelStop), false)
        if (!valid(balloons)) return fallback()
        val assigned = panels.associate { it.id to mutableListOf<Region>() }
        for (bubble in balloons) {
            val owners = panels.map { it to it.bounds.intersection(bubble.bounds) / bubble.bounds.area }
                .sortedByDescending { it.second }
            val best = owners.first()
            val second = owners.getOrNull(1)?.second ?: 0f
            if (best.second < 0.5f || best.second - second < 0.1f) return fallback()
            assigned.getValue(best.first.id).add(bubble)
        }
        val stops = panels.flatMap { panel ->
            val regions = assigned.getValue(panel.id)
            if (regions.isEmpty()) listOf(panelStop(panel))
            else orderedRows(regions, direction).map { Stop("dialogue:${it.id}", it.bounds, Kind.DIALOGUE) }
        }
        return Plan(stops, false)
    }

    private fun orderedRows(regions: List<Region>, direction: Direction): List<Region> {
        val rows = mutableListOf<MutableList<Region>>()
        for (region in regions.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }, { it.id }))) {
            val row = rows.lastOrNull()
            val anchor = row?.firstOrNull()?.bounds
            val box = region.bounds
            val overlap = if (anchor == null) 0f else
                min(anchor.bottom, box.bottom) - maxOf(anchor.top, box.top)
            if (row != null && anchor != null && overlap >= 0.5f * min(anchor.height, box.height)) {
                row.add(region)
            } else {
                rows.add(mutableListOf(region))
            }
        }
        return rows.flatMap { row ->
            row.sortedWith(compareBy<Region>({ if (direction == Direction.RTL) -it.bounds.centerX else it.bounds.centerX }, { it.id }))
        }
    }
}
