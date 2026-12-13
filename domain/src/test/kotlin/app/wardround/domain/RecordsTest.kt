package app.wardround.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

object Fixtures {
    val assets = File(System.getProperty("wardround.assets") ?: "../app/src/main/assets")
    val patientFiles: List<File> get() = File(assets, "patients").listFiles { f -> f.name.matches(Regex("p\\d+\\.json")) }!!.sortedBy { it.name }
    val records: List<PatientRecord> by lazy { patientFiles.map { RecordParser.parse(it.readText()) } }
    val ward: List<WardPatient> by lazy { records.map(WardPatient::of) }
    const val ROUND = "2026-12-14T07:00:00Z"
}

class RecordsTest {
    @Test fun parsesEveryBundledPatient() {
        assertEquals(8, Fixtures.patientFiles.size)
        Fixtures.records.forEach { r ->
            assertTrue(r.id, r.synthetic)
            assertTrue(r.id, r.givenName.isNotBlank() && r.familyName.isNotBlank())
            assertTrue(r.id, r.mrn.startsWith("SYN-"))
            assertEquals(r.id, 13, r.vitals.size)
            assertTrue(r.id, r.medications.isNotEmpty())
            assertTrue(r.id, r.labs.all { it.previous != null })
            assertTrue(r.id, r.admissionReason.isNotBlank())
            assertTrue(r.id, r.ageYears in 18..100)
            assertEquals(r.id, r.vitals.sortedBy { it.time }, r.vitals)
        }
        assertEquals((1..8).toList(), Fixtures.records.map { it.bed }.sorted())
    }

    @Test fun ageCalculation() {
        assertEquals(69, RecordParser.ageAt("1956-12-15", "2026-12-14T07:00:00Z"))
        assertEquals(71, RecordParser.ageAt("1955-12-14", "2026-12-14T07:00:00Z"))
    }

    @Test fun designedRiskMix() {
        val bands = Fixtures.ward.groupingBy { it.band }.eachCount()
        assertEquals(mapOf(RiskBand.RED to 2, RiskBand.AMBER to 2, RiskBand.GREEN to 4), bands)
    }

    @Test fun sortsByRiskThenScoreThenBed() {
        val sorted = Ward.sortByRisk(Fixtures.ward)
        assertEquals(listOf(RiskBand.RED, RiskBand.RED, RiskBand.AMBER, RiskBand.AMBER), sorted.take(4).map { it.band })
        assertTrue(sorted[0].news2.total >= sorted[1].news2.total)
        // medium (aggregate 5) outranks low-medium (single 3, aggregate 3)
        assertEquals(ClinicalRisk.MEDIUM, sorted[2].news2.risk)
        assertEquals(ClinicalRisk.LOW_MEDIUM, sorted[3].news2.risk)
        val greens = sorted.drop(4)
        for (i in 0 until greens.size - 1) {
            val a = greens[i]; val b = greens[i + 1]
            assertTrue(a.news2.total > b.news2.total || (a.news2.total == b.news2.total && a.bed < b.bed))
        }
    }

    @Test fun nextPatientWalksRiskOrderAndWraps() {
        val sorted = Ward.sortByRisk(Fixtures.ward)
        assertEquals(sorted[0], Ward.next(sorted, null))
        assertEquals(sorted[1], Ward.next(sorted, sorted[0].record.id))
        assertEquals(sorted[0], Ward.next(sorted, sorted.last().record.id))
        assertNull(Ward.next(emptyList(), null))
    }

    @Test fun labFlagsAndDeltas() {
        val lab = LabResult("CRP", "mg/L", 0.0, 5.0, 64.0, "t2", 38.0, "t1")
        assertEquals(LabFlag.HIGH, Labs.flag(lab)); assertEquals(26.0, Labs.delta(lab)!!, 1e-9); assertTrue(Labs.worsening(lab))
        val low = LabResult("Hb", "g/L", 130.0, 170.0, 74.0, "t2", 98.0, "t1")
        assertEquals(LabFlag.LOW, Labs.flag(low)); assertEquals(-24.0, Labs.delta(low)!!, 1e-9); assertTrue(Labs.worsening(low))
        val improving = LabResult("CRP", "mg/L", 0.0, 5.0, 41.0, "t2", 96.0, "t1")
        assertFalse(Labs.worsening(improving))
        val normal = LabResult("Na", "mmol/L", 135.0, 145.0, 135.0, "t2", null, null)
        assertEquals(LabFlag.NORMAL, Labs.flag(normal)); assertNull(Labs.delta(normal))
        assertEquals("0.4", Labs.format(0.4)); assertEquals("228", Labs.format(228.0))
    }

    @Test fun scoreTimelineCoversAllObservations() {
        val red = Ward.sortByRisk(Fixtures.ward).first()
        val tl = News2.timeline(red.record)
        assertEquals(13, tl.size)
        assertEquals(red.news2.total, tl.last().second)
        assertTrue("red patient deteriorated", tl.last().second > tl.first().second)
    }

    @Test fun rejectsNonBundle() {
        try { RecordParser.parse("{\"resourceType\":\"Patient\"}"); throw AssertionError("expected failure") }
        catch (e: RecordParseException) { assertNotNull(e.message) }
    }
}
