package app.wardround.domain

/** Level of consciousness on the ACVPU scale (Alert, new Confusion, Voice, Pain, Unresponsive). */
enum class Acvpu { A, C, V, P, U;
    companion object {
        /**
         * Accepts the letter or the full word ("Alert", "New confusion", "Voice", ...), case-insensitive.
         * Unknown or missing values are rejected rather than silently scored as Alert.
         */
        fun parse(s: String?): Acvpu {
            val t = s?.trim()?.lowercase().orEmpty()
            return when {
                t == "a" || t == "alert" -> A
                t == "c" || t.contains("confus") -> C
                t == "v" || t.startsWith("voice") -> V
                t == "p" || t.startsWith("pain") -> P
                t == "u" || t.startsWith("unrespons") -> U
                else -> throw IllegalArgumentException("Unknown consciousness level: '$s'")
            }
        }
    }
}

/** One set of bedside observations taken at [time] (ISO-8601 UTC string). */
data class VitalSet(
    val time: String,
    val respRate: Int,
    val spo2: Int,
    val onOxygen: Boolean,
    val systolicBp: Int,
    val pulse: Int,
    val temperature: Double,
    val consciousness: Acvpu,
)

data class Medication(val name: String, val dose: String)

data class LabResult(
    val name: String,
    val unit: String,
    val refLow: Double?,
    val refHigh: Double?,
    val latest: Double,
    val latestTime: String,
    val previous: Double?,
    val previousTime: String?,
)

/** A synthetic patient record parsed from a bundled record bundle. */
data class PatientRecord(
    val id: String,
    val bed: Int,
    val givenName: String,
    val familyName: String,
    val sex: String,
    val birthDate: String,
    val ageYears: Int,
    val mrn: String,
    val address: String,
    val admissionReason: String,
    val admittedAt: String,
    val history: List<String>,
    val allergies: List<String>,
    val codeStatus: String,
    val notes: List<String>,
    val vitals: List<VitalSet>,
    val medications: List<Medication>,
    val labs: List<LabResult>,
    val synthetic: Boolean,
) {
    val displayName: String get() = "$givenName $familyName"
    val latestVitals: VitalSet? get() = vitals.lastOrNull()
}
