package app.wardround.domain

/**
 * National Early Warning Score 2 (NEWS2), Royal College of Physicians, 2017.
 * Scoring table implemented here (SpO2 Scale 1 only; Scale 2 for confirmed hypercapnic
 * respiratory failure is out of scope for this demo):
 *
 * | Parameter            | 3      | 2       | 1          | 0          | 1          | 2          | 3      |
 * |----------------------|--------|---------|------------|------------|------------|------------|--------|
 * | Respiration (/min)   | <=8    |         | 9-11       | 12-20      |            | 21-24      | >=25   |
 * | SpO2 Scale 1 (%)     | <=91   | 92-93   | 94-95      | >=96       |            |            |        |
 * | Air or oxygen?       |        | Oxygen  |            | Air        |            |            |        |
 * | Systolic BP (mmHg)   | <=90   | 91-100  | 101-110    | 111-219    |            |            | >=220  |
 * | Pulse (/min)         | <=40   |         | 41-50      | 51-90      | 91-110     | 111-130    | >=131  |
 * | Consciousness        |        |         |            | Alert      |            |            | C,V,P,U|
 * | Temperature (C)      | <=35.0 |         | 35.1-36.0  | 36.1-38.0  | 38.1-39.0  | >=39.1     |        |
 *
 * Clinical risk: aggregate 0-4 low; a score of 3 in any single parameter low-medium;
 * aggregate 5-6 medium; aggregate 7 or more high.
 * WardRound bands: GREEN = low, AMBER = low-medium or medium, RED = high.
 */
enum class Parameter(val label: String) {
    RESP_RATE("Respiration rate"),
    SPO2("SpO2 (Scale 1)"),
    OXYGEN("Air or oxygen"),
    SYSTOLIC_BP("Systolic BP"),
    PULSE("Pulse"),
    CONSCIOUSNESS("Consciousness"),
    TEMPERATURE("Temperature"),
}

enum class RiskBand { GREEN, AMBER, RED }

enum class ClinicalRisk { LOW, LOW_MEDIUM, MEDIUM, HIGH }

data class ParameterScore(val parameter: Parameter, val value: String, val score: Int)

data class News2Result(val parts: List<ParameterScore>) {
    val total: Int get() = parts.sumOf { it.score }
    val hasSingleThree: Boolean get() = parts.any { it.score == 3 }
    val risk: ClinicalRisk
        get() = when {
            total >= 7 -> ClinicalRisk.HIGH
            total >= 5 -> ClinicalRisk.MEDIUM
            hasSingleThree -> ClinicalRisk.LOW_MEDIUM
            else -> ClinicalRisk.LOW
        }
    val band: RiskBand
        get() = when (risk) {
            ClinicalRisk.HIGH -> RiskBand.RED
            ClinicalRisk.MEDIUM, ClinicalRisk.LOW_MEDIUM -> RiskBand.AMBER
            ClinicalRisk.LOW -> RiskBand.GREEN
        }
    val response: String
        get() = when (risk) {
            ClinicalRisk.HIGH -> "Emergency response: urgent review by a team with critical care skills; continuous monitoring."
            ClinicalRisk.MEDIUM -> "Urgent ward-based response: urgent review by a clinician; observations at least hourly."
            ClinicalRisk.LOW_MEDIUM -> "Urgent ward-based response: review by a clinician to decide on escalation; observations at least hourly."
            ClinicalRisk.LOW -> if (total == 0) "Routine monitoring: observations at least 12-hourly."
            else "Ward-based response: nurse to assess; observations at least 4-6 hourly."
        }
}

object News2 {
    fun respRate(v: Int) = when {
        v <= 8 -> 3
        v <= 11 -> 1
        v <= 20 -> 0
        v <= 24 -> 2
        else -> 3
    }

    fun spo2Scale1(v: Int) = when {
        v <= 91 -> 3
        v <= 93 -> 2
        v <= 95 -> 1
        else -> 0
    }

    fun oxygen(onOxygen: Boolean) = if (onOxygen) 2 else 0

    fun systolicBp(v: Int) = when {
        v <= 90 -> 3
        v <= 100 -> 2
        v <= 110 -> 1
        v <= 219 -> 0
        else -> 3
    }

    fun pulse(v: Int) = when {
        v <= 40 -> 3
        v <= 50 -> 1
        v <= 90 -> 0
        v <= 110 -> 1
        v <= 130 -> 2
        else -> 3
    }

    fun consciousness(v: Acvpu) = if (v == Acvpu.A) 0 else 3

    /** Temperature is scored on one decimal place, as charted. */
    fun temperature(v: Double): Int {
        val t = Math.round(v * 10.0) / 10.0
        return when {
            t <= 35.0 -> 3
            t <= 36.0 -> 1
            t <= 38.0 -> 0
            t <= 39.0 -> 1
            else -> 2
        }
    }

    fun score(v: VitalSet) = News2Result(
        listOf(
            ParameterScore(Parameter.RESP_RATE, "${v.respRate} /min", respRate(v.respRate)),
            ParameterScore(Parameter.SPO2, "${v.spo2} %", spo2Scale1(v.spo2)),
            ParameterScore(Parameter.OXYGEN, if (v.onOxygen) "Oxygen" else "Air", oxygen(v.onOxygen)),
            ParameterScore(Parameter.SYSTOLIC_BP, "${v.systolicBp} mmHg", systolicBp(v.systolicBp)),
            ParameterScore(Parameter.PULSE, "${v.pulse} /min", pulse(v.pulse)),
            ParameterScore(Parameter.CONSCIOUSNESS, if (v.consciousness == Acvpu.A) "Alert" else v.consciousness.name, consciousness(v.consciousness)),
            ParameterScore(Parameter.TEMPERATURE, "%.1f C".format(java.util.Locale.ROOT, v.temperature), temperature(v.temperature)),
        )
    )

    /** NEWS2 for every observation set, oldest first (the score timeline). */
    fun timeline(record: PatientRecord): List<Pair<String, Int>> = record.vitals.map { it.time to score(it).total }
}
