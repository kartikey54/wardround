package app.wardround.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class News2Test {
    private fun check(f: (Int) -> Int, cases: Map<Int, Int>) = cases.forEach { (v, s) -> assertEquals("value $v", s, f(v)) }

    @Test fun respirationBoundaries() = check(News2::respRate,
        mapOf(0 to 3, 8 to 3, 9 to 1, 11 to 1, 12 to 0, 20 to 0, 21 to 2, 24 to 2, 25 to 3, 40 to 3))

    @Test fun spo2Scale1Boundaries() = check(News2::spo2Scale1,
        mapOf(80 to 3, 91 to 3, 92 to 2, 93 to 2, 94 to 1, 95 to 1, 96 to 0, 100 to 0))

    @Test fun oxygen() {
        assertEquals(2, News2.oxygen(true)); assertEquals(0, News2.oxygen(false))
    }

    @Test fun systolicBoundaries() = check(News2::systolicBp,
        mapOf(60 to 3, 90 to 3, 91 to 2, 100 to 2, 101 to 1, 110 to 1, 111 to 0, 219 to 0, 220 to 3, 250 to 3))

    @Test fun pulseBoundaries() = check(News2::pulse,
        mapOf(30 to 3, 40 to 3, 41 to 1, 50 to 1, 51 to 0, 90 to 0, 91 to 1, 110 to 1, 111 to 2, 130 to 2, 131 to 3))

    @Test fun consciousness() {
        assertEquals(0, News2.consciousness(Acvpu.A))
        listOf(Acvpu.C, Acvpu.V, Acvpu.P, Acvpu.U).forEach { assertEquals(3, News2.consciousness(it)) }
    }

    @Test fun temperatureBoundaries() {
        mapOf(34.0 to 3, 35.0 to 3, 35.1 to 1, 36.0 to 1, 36.1 to 0, 38.0 to 0, 38.1 to 1, 39.0 to 1, 39.1 to 2, 41.0 to 2)
            .forEach { (v, s) -> assertEquals("temp $v", s, News2.temperature(v)) }
        // charted to one decimal place: 36.04 rounds to 36.0
        assertEquals(1, News2.temperature(36.04))
    }

    private fun vitals(rr: Int = 16, spo2: Int = 97, o2: Boolean = false, sbp: Int = 125, hr: Int = 75, t: Double = 37.0, c: Acvpu = Acvpu.A) =
        VitalSet("2026-12-14T07:00:00Z", rr, spo2, o2, sbp, hr, t, c)

    @Test fun normalIsGreenZero() {
        val r = News2.score(vitals())
        assertEquals(0, r.total); assertEquals(RiskBand.GREEN, r.band); assertEquals(ClinicalRisk.LOW, r.risk)
    }

    @Test fun aggregateFourIsGreen() {
        val r = News2.score(vitals(rr = 21, hr = 95, t = 38.5)) // 2 + 1 + 1
        assertEquals(4, r.total); assertFalse(r.hasSingleThree); assertEquals(RiskBand.GREEN, r.band)
    }

    @Test fun aggregateFiveAndSixAreAmber() {
        assertEquals(RiskBand.AMBER, News2.score(vitals(rr = 21, spo2 = 92, hr = 95)).band) // 2+2+1 = 5
        val six = News2.score(vitals(rr = 21, spo2 = 92, o2 = true))
        assertEquals(6, six.total); assertEquals(ClinicalRisk.MEDIUM, six.risk); assertEquals(RiskBand.AMBER, six.band)
    }

    @Test fun singleParameterThreeEscalatesToAmber() {
        val r = News2.score(vitals(spo2 = 91))
        assertEquals(3, r.total); assertTrue(r.hasSingleThree)
        assertEquals(ClinicalRisk.LOW_MEDIUM, r.risk); assertEquals(RiskBand.AMBER, r.band)
        assertEquals(RiskBand.AMBER, News2.score(vitals(c = Acvpu.C)).band)
    }

    @Test fun sevenIsRed() {
        val r = News2.score(vitals(rr = 25, spo2 = 93, o2 = true)) // 3+2+2
        assertEquals(7, r.total); assertEquals(ClinicalRisk.HIGH, r.risk); assertEquals(RiskBand.RED, r.band)
    }

    @Test fun breakdownHasSevenParameters() {
        assertEquals(Parameter.entries.toSet(), News2.score(vitals()).parts.map { it.parameter }.toSet())
    }
}
