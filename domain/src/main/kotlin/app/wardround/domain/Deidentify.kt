package app.wardround.domain

import java.util.Locale

/** One identifier that was replaced before anything leaves the device. */
data class Replacement(val kind: String, val original: String, val token: String)

/** The exact text that would be sent to a model, plus what was replaced to produce it. */
data class DeidentifiedRecord(val patientId: String, val text: String, val replacements: List<Replacement>)

/**
 * Deterministic de-identification. Direct identifiers (name, date of birth, record number,
 * address) are replaced with fixed tokens, observation timestamps become hours relative to the
 * ward round, and any identifier that also appears inside free-text notes is scrubbed there too.
 * Age is kept (capped at "90+") because it matters clinically and is not identifying here.
 */
object Deidentify {
    const val NAME = "[PATIENT]"
    const val GIVEN = "[GIVEN_NAME]"
    const val FAMILY = "[FAMILY_NAME]"
    const val DOB = "[DOB]"
    const val MRN = "[MRN]"
    const val ADDRESS = "[ADDRESS]"

    fun replacements(r: PatientRecord): List<Replacement> = listOfNotNull(
        Replacement("Full name", r.displayName, NAME).takeIf { r.givenName.isNotBlank() && r.familyName.isNotBlank() },
        Replacement("Family name", r.familyName, FAMILY).takeIf { r.familyName.isNotBlank() },
        Replacement("Given name", r.givenName, GIVEN).takeIf { r.givenName.isNotBlank() },
        Replacement("Date of birth", r.birthDate, DOB).takeIf { r.birthDate.isNotBlank() },
        Replacement("Record number", r.mrn, MRN).takeIf { r.mrn.isNotBlank() },
        Replacement("Address", r.address, ADDRESS).takeIf { r.address.isNotBlank() },
    )

    /** Replace every whole-word identifier occurrence in [text], longest first, case-insensitively. */
    fun scrub(text: String, reps: List<Replacement>): String {
        var out = text
        for (rep in reps.sortedByDescending { it.original.length }) {
            out = out.replace(Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(rep.original) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE), rep.token)
        }
        return out
    }

    /** Put local values back into model output for on-device display only. */
    fun reidentify(text: String, r: PatientRecord): String =
        replacements(r).fold(text) { acc, rep -> acc.replace(rep.token, rep.original) }

    fun deidentify(r: PatientRecord, roundTime: String): DeidentifiedRecord {
        val reps = replacements(r)
        val sb = StringBuilder()
        val age = if (r.ageYears >= 90) "90+" else r.ageYears.toString()
        sb.appendLine("Patient: $NAME, age $age, sex ${r.sex}, record $MRN, born $DOB, address $ADDRESS")
        sb.appendLine("Location: Bed ${r.bed}")
        sb.appendLine("Admitted: ${relHours(r.admittedAt, roundTime)} before this ward round")
        sb.appendLine("Reason for admission: ${r.admissionReason}")
        sb.appendLine("Background: ${r.history.joinToString("; ").ifEmpty { "none recorded" }}")
        sb.appendLine("Allergies: ${r.allergies.joinToString("; ").ifEmpty { "none recorded" }}")
        sb.appendLine("Escalation status: ${r.codeStatus}")
        sb.appendLine("Active medications:")
        r.medications.forEach { sb.appendLine("- ${it.name}: ${it.dose}") }
        sb.appendLine("Observations (oldest first; NEWS2 aggregate in brackets):")
        r.vitals.forEach { v ->
            val s = News2.score(v)
            sb.appendLine(
                "- ${relHours(v.time, roundTime)} ago: RR ${v.respRate}, SpO2 ${v.spo2}% on ${if (v.onOxygen) "oxygen" else "air"}, " +
                    "BP ${v.systolicBp} systolic, pulse ${v.pulse}, temp ${"%.1f".format(Locale.ROOT, v.temperature)} C, " +
                    "ACVPU ${v.consciousness} [NEWS2 ${s.total}]"
            )
        }
        r.latestVitals?.let { latest ->
            val s = News2.score(latest)
            sb.appendLine("Current NEWS2: ${s.total} (${s.risk.name.lowercase().replace('_', '-')} clinical risk). " +
                s.parts.filter { it.score > 0 }.joinToString(", ") { "${it.parameter.label} ${it.value} scores ${it.score}" })
        }
        sb.appendLine("Laboratory results (latest vs previous):")
        r.labs.forEach { l ->
            val v = Labs.view(l)
            val range = listOfNotNull(l.refLow?.let { Labs.format(it) }, l.refHigh?.let { Labs.format(it) }).joinToString("-")
            sb.appendLine(
                "- ${l.name}: ${Labs.format(l.latest)} ${l.unit} (ref $range, ${v.flag.name.lowercase()})" +
                    (v.delta?.let { ", previous ${Labs.format(l.previous!!)}, change ${if (it > 0) "+" else ""}${Labs.format(it)}" } ?: "")
            )
        }
        if (r.notes.isNotEmpty()) {
            sb.appendLine("Nursing and medical notes:")
            r.notes.forEach { sb.appendLine("- $it") }
        }
        return DeidentifiedRecord(r.id, scrub(sb.toString().trimEnd(), reps), reps)
    }

    /** "Xh" between an ISO timestamp and the round time; "unknown" when unparsable. */
    fun relHours(time: String, roundTime: String): String {
        val a = epochHours(time) ?: return "unknown"
        val b = epochHours(roundTime) ?: return "unknown"
        return "${Math.round(b - a)}h"
    }

    private fun epochHours(iso: String): Double? = try {
        java.time.Instant.parse(iso).epochSecond / 3600.0
    } catch (e: Exception) {
        null
    }
}
