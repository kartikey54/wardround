package app.wardround.domain

import java.util.Locale

/** One identifier that was replaced before anything leaves the device. */
data class Replacement(val kind: String, val original: String, val token: String, val caseSensitive: Boolean = false)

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

    fun replacements(r: PatientRecord): List<Replacement> = buildList {
        if (r.givenName.isNotBlank() && r.familyName.isNotBlank()) add(Replacement("Full name", r.displayName, NAME))
        // Names are matched case-sensitively so a given name such as "May" does not eat the word "may".
        if (r.familyName.isNotBlank()) add(Replacement("Family name", r.familyName, FAMILY, caseSensitive = true))
        r.givenName.split(Regex("\\s+")).filter { it.length >= 2 }.forEach {
            add(Replacement("Given name", it, GIVEN, caseSensitive = true))
        }
        if (r.birthDate.isNotBlank()) {
            add(Replacement("Date of birth", r.birthDate, DOB))
            dobVariants(r.birthDate).forEach { add(Replacement("Date of birth", it, DOB)) }
        }
        if (r.mrn.isNotBlank()) add(Replacement("Record number", r.mrn, MRN))
        if (r.address.isNotBlank()) {
            add(Replacement("Address", r.address, ADDRESS))
            // Street, town and postcode also get scrubbed on their own (e.g. "lives in Milltown").
            r.address.split(',').map { it.trim() }.filter { it.length >= 4 }.forEach {
                // Case-sensitive so a town such as "Reading" does not remove "BP reading" from notes.
                add(Replacement("Address part", it, ADDRESS, caseSensitive = true))
            }
        }
    }

    /** Other common spellings of an ISO date of birth (dd/MM/yyyy, MM/dd/yyyy, "20 August 1955"). */
    fun dobVariants(iso: String): List<String> {
        val m = Regex("^(\\d{4})-(\\d{2})-(\\d{2})$").find(iso.trim()) ?: return emptyList()
        val (y, mo, d) = m.destructured
        val months = listOf("January", "February", "March", "April", "May", "June", "July",
            "August", "September", "October", "November", "December")
        val month = months.getOrNull(mo.toInt() - 1) ?: return emptyList()
        val dd = d.toInt().toString()
        val mm = mo.toInt().toString()
        return listOf("$d/$mo/$y", "$mo/$d/$y", "$dd/$mm/$y", "$mm/$dd/$y", "$d.$mo.$y", "$dd $month $y", "$month $dd, $y").distinct()
    }

    /** Replace every whole-word identifier occurrence in [text], longest first, case-insensitively. */
    fun scrub(text: String, reps: List<Replacement>): String {
        var out = text
        for (rep in reps.sortedByDescending { it.original.length }) {
            val opts = if (rep.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
            out = out.replace(Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(rep.original) + "(?![\\p{L}\\p{N}])", opts), rep.token)
        }
        return out
    }

    /** Put local values back into model output for on-device display only. */
    fun reidentify(text: String, r: PatientRecord): String {
        // One display value per token (the first, most complete, replacement of each kind).
        val byToken = replacements(r).groupBy { it.token }.mapValues { it.value.first().original }
        return byToken.entries.fold(text) { acc, (token, original) -> acc.replace(token, original) }
    }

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
