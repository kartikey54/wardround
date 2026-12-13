package app.wardround.data

import android.content.Context
import app.wardround.domain.PatientRecord
import app.wardround.domain.RecordParser
import app.wardround.domain.SbarAsset
import app.wardround.domain.SbarParser
import app.wardround.domain.Ward
import app.wardround.domain.WardPatient

/** Loads the bundled synthetic ward and offline handovers from assets. No network. */
class WardRepository(private val context: Context) {
    val roundTime: String by lazy {
        Regex("\"roundTime\"\\s*:\\s*\"([^\"]+)\"").find(read("patients/index.json"))?.groupValues?.get(1) ?: ""
    }

    val patients: List<WardPatient> by lazy {
        val files = context.assets.list("patients").orEmpty().filter { it.matches(Regex("p\\d+\\.json")) }.sorted()
        Ward.sortByRisk(files.map { WardPatient.of(RecordParser.parse(read("patients/$it"))) })
    }

    fun offlineSbar(record: PatientRecord): SbarAsset? = runCatching {
        SbarParser.parseAsset(read("sbar/${record.id}.json"))
    }.getOrNull()

    private fun read(path: String): String = context.assets.open(path).bufferedReader().use { it.readText() }
}
