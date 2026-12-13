package app.wardround.domain

import kotlin.math.roundToInt

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class RecordParseException(message: String) : Exception(message)

/**
 * Parses a "Bundle of resources" clinical record (the shape written by scripts/gen_patients.py)
 * into a [PatientRecord]. Only the resource types and fields WardRound needs are read.
 */
object RecordParser {
    private val json = Json { ignoreUnknownKeys = true }

    private const val LOINC_RR = "9279-1"
    private const val LOINC_SPO2 = "59408-5"
    private const val LOINC_SBP = "8480-6"
    private const val LOINC_HR = "8867-4"
    private const val LOINC_TEMP = "8310-5"

    fun parse(text: String): PatientRecord {
        val root = json.parseToJsonElement(text).jsonObject
        if (root.str("resourceType") != "Bundle") throw RecordParseException("Not a record bundle")
        val resources = root["entry"]?.jsonArray?.mapNotNull { it.jsonObject["resource"]?.jsonObject }
            ?: throw RecordParseException("Bundle has no entries")
        val byType = resources.groupBy { it.str("resourceType") }

        val patient = byType["Patient"]?.firstOrNull() ?: throw RecordParseException("No Patient resource")
        val name = patient.arr("name").firstOrNull()?.jsonObject
        val given = name?.arr("given")?.firstOrNull()?.jsonPrimitive?.content.orEmpty()
        val family = name?.str("family").orEmpty()
        val mrn = patient.arr("identifier").map { it.jsonObject }
            .firstOrNull { it.obj("type")?.str("text") == "MRN" }?.str("value").orEmpty()
        val address = patient.arr("address").firstOrNull()?.jsonObject?.str("text").orEmpty()
        val synthetic = (patient.obj("meta")?.arr("tag") ?: JsonArray(emptyList()))
            .any { it.jsonObject.str("code") == "synthetic" }

        val encounter = byType["Encounter"]?.firstOrNull() ?: throw RecordParseException("No Encounter resource")
        val bedText = encounter.arr("location").firstOrNull()?.jsonObject?.obj("location")?.str("display").orEmpty()
        val bed = Regex("\\d+").find(bedText)?.value?.toInt() ?: throw RecordParseException("No bed number")
        val admittedAt = encounter.obj("period")?.str("start").orEmpty()

        val observations = byType["Observation"].orEmpty()
        val vitalObs = observations.filter { it.category() == "vital-signs" }
        val vitals = vitalObs.groupBy { it.str("effectiveDateTime").orEmpty() }.toSortedMap().map { (time, obs) ->
            fun num(code: String) = obs.firstOrNull { it.loinc() == code }?.obj("valueQuantity")?.num("value")
                ?: throw RecordParseException("Missing vital $code at $time")
            VitalSet(
                time = time,
                respRate = num(LOINC_RR).roundToInt(),
                spo2 = num(LOINC_SPO2).roundToInt(),
                onOxygen = obs.firstOrNull { it.codeText() == "Supplemental oxygen" }
                    ?.get("valueBoolean")?.jsonPrimitive?.booleanOrNull
                    ?: throw RecordParseException("Missing supplemental oxygen status at $time"),
                systolicBp = num(LOINC_SBP).roundToInt(),
                pulse = num(LOINC_HR).roundToInt(),
                temperature = num(LOINC_TEMP),
                consciousness = try {
                    Acvpu.parse(obs.firstOrNull { it.codeText()?.startsWith("Level of consciousness") == true }?.str("valueString"))
                } catch (e: IllegalArgumentException) {
                    throw RecordParseException("${e.message} at $time")
                },
            )
        }

        val labs = observations.filter { it.category() == "laboratory" }
            .groupBy { it.codeText().orEmpty() }
            .map { (labName, obs) ->
                val sorted = obs.sortedBy { it.str("effectiveDateTime") }
                val last = sorted.last()
                val prev = sorted.getOrNull(sorted.size - 2)
                val range = last.arr("referenceRange").firstOrNull()?.jsonObject
                LabResult(
                    name = labName,
                    unit = last.obj("valueQuantity")?.str("unit").orEmpty(),
                    refLow = range?.obj("low")?.num("value"),
                    refHigh = range?.obj("high")?.num("value"),
                    latest = last.obj("valueQuantity")?.num("value") ?: throw RecordParseException("Lab $labName has no value"),
                    latestTime = last.str("effectiveDateTime").orEmpty(),
                    previous = prev?.obj("valueQuantity")?.num("value"),
                    previousTime = prev?.str("effectiveDateTime"),
                )
            }

        val roundTime = root.str("timestamp") ?: vitals.lastOrNull()?.time.orEmpty()
        val birthDate = patient.str("birthDate").orEmpty()

        return PatientRecord(
            id = patient.str("id") ?: throw RecordParseException("Patient has no id"),
            bed = bed,
            givenName = given,
            familyName = family,
            sex = patient.str("gender").orEmpty(),
            birthDate = birthDate,
            ageYears = ageAt(birthDate, roundTime),
            mrn = mrn,
            address = address,
            admissionReason = encounter.arr("reasonCode").firstOrNull()?.jsonObject?.str("text").orEmpty(),
            admittedAt = admittedAt,
            history = byType["Condition"].orEmpty().mapNotNull { it.codeText() },
            allergies = byType["AllergyIntolerance"].orEmpty().mapNotNull { it.codeText() },
            codeStatus = byType["Flag"].orEmpty().firstOrNull { it.category() == "code-status" }?.codeText() ?: "Not recorded",
            notes = encounter.arr("note").mapNotNull { it.jsonObject.str("text") },
            vitals = vitals,
            medications = byType["MedicationRequest"].orEmpty().filter { it.str("status") == "active" }.map {
                Medication(
                    it.obj("medicationCodeableConcept")?.str("text").orEmpty(),
                    it.arr("dosageInstruction").firstOrNull()?.jsonObject?.str("text").orEmpty(),
                )
            },
            labs = labs,
            synthetic = synthetic,
        )
    }

    /** Whole years between an ISO date (yyyy-MM-dd) and an ISO timestamp. */
    fun ageAt(birthDate: String, at: String): Int {
        if (birthDate.length < 10 || at.length < 10) return 0
        val (by, bm, bd) = birthDate.substring(0, 10).split("-").map { it.toInt() }
        val (ay, am, ad) = at.substring(0, 10).split("-").map { it.toInt() }
        var age = ay - by
        if (am < bm || (am == bm && ad < bd)) age--
        return age
    }

    // ---- small JSON helpers
    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
    private fun JsonObject.arr(k: String): List<JsonElement> = (this[k] as? JsonArray).orEmpty()
    private fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.category(): String? = arr("category").firstOrNull()?.jsonObject?.str("text")
    private fun JsonObject.codeText(): String? = obj("code")?.str("text")
    private fun JsonObject.loinc(): String? =
        obj("code")?.arr("coding")?.firstOrNull()?.jsonObject?.str("code")
}
