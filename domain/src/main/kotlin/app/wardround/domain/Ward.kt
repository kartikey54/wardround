package app.wardround.domain

import kotlin.math.abs

/** A patient plus their current early-warning result; what the ward views render. */
data class WardPatient(val record: PatientRecord, val news2: News2Result) {
    val band: RiskBand get() = news2.band
    val bed: Int get() = record.bed

    companion object {
        fun of(record: PatientRecord): WardPatient {
            val latest = record.latestVitals ?: throw IllegalArgumentException("${record.id} has no observations")
            return WardPatient(record, News2.score(latest))
        }
    }
}

object Ward {
    /**
     * Round order: highest clinical risk first, then highest aggregate score,
     * then patients with a single parameter of 3, then bed number.
     */
    val riskOrder: Comparator<WardPatient> = compareByDescending<WardPatient> { it.news2.risk.ordinal }
        .thenByDescending { it.news2.total }
        .thenByDescending { it.news2.hasSingleThree }
        .thenBy { it.bed }

    fun sortByRisk(patients: List<WardPatient>): List<WardPatient> = patients.sortedWith(riskOrder)

    /** Next patient after [currentId] in risk order, wrapping around; first patient when none is open. */
    fun next(sorted: List<WardPatient>, currentId: String?): WardPatient? {
        if (sorted.isEmpty()) return null
        val i = sorted.indexOfFirst { it.record.id == currentId }
        return sorted[if (i < 0) 0 else (i + 1) % sorted.size]
    }
}

enum class LabFlag { LOW, NORMAL, HIGH }

data class LabView(val lab: LabResult, val flag: LabFlag, val delta: Double?, val worsening: Boolean)

object Labs {
    fun flag(lab: LabResult): LabFlag = when {
        lab.refLow != null && lab.latest < lab.refLow -> LabFlag.LOW
        lab.refHigh != null && lab.latest > lab.refHigh -> LabFlag.HIGH
        else -> LabFlag.NORMAL
    }

    /** Change since the previous result, rounded to 1 decimal place; null when there is no previous result. */
    fun delta(lab: LabResult): Double? = lab.previous?.let { Math.round((lab.latest - it) * 10.0) / 10.0 }

    /** True when the latest value moved further away from the reference range than the previous one. */
    fun worsening(lab: LabResult): Boolean {
        val prev = lab.previous ?: return false
        return distanceOutside(lab, lab.latest) > distanceOutside(lab, prev)
    }

    private fun distanceOutside(lab: LabResult, v: Double): Double = when {
        lab.refLow != null && v < lab.refLow -> abs(lab.refLow - v)
        lab.refHigh != null && v > lab.refHigh -> abs(v - lab.refHigh)
        else -> 0.0
    }

    fun view(lab: LabResult) = LabView(lab, flag(lab), delta(lab), worsening(lab))

    fun format(v: Double): String = if (v == Math.floor(v) && abs(v) < 1e7) v.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, v)
}
