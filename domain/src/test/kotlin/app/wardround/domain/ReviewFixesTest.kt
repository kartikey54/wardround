package app.wardround.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Edge cases added after the code review. */
class ReviewFixesTest {
    @Test fun consciousnessAcceptsLettersAndWords() {
        assertEquals(Acvpu.A, Acvpu.parse("A"))
        assertEquals(Acvpu.A, Acvpu.parse(" alert "))
        assertEquals(Acvpu.C, Acvpu.parse("C"))
        assertEquals(Acvpu.C, Acvpu.parse("New confusion"))
        assertEquals(Acvpu.V, Acvpu.parse("Voice"))
        assertEquals(Acvpu.P, Acvpu.parse("pain"))
        assertEquals(Acvpu.U, Acvpu.parse("Unresponsive"))
    }

    @Test(expected = IllegalArgumentException::class) fun unknownConsciousnessIsRejected() {
        Acvpu.parse("sleepy")
    }

    @Test(expected = IllegalArgumentException::class) fun missingConsciousnessIsRejected() {
        Acvpu.parse(null)
    }

    @Test fun newConfusionScoresThree() {
        assertEquals(3, News2.consciousness(Acvpu.parse("New confusion")))
    }

    @Test fun singleThreeResponseIncludesHourlyObservations() {
        val r = News2Result(listOf(ParameterScore(Parameter.RESP_RATE, "26 /min", 3)))
        assertEquals(ClinicalRisk.LOW_MEDIUM, r.risk)
        assertTrue(r.response.contains("hourly"))
    }

    @Test fun responseTextPerBand() {
        fun res(vararg s: Int) = News2Result(s.map { ParameterScore(Parameter.PULSE, "", it) })
        assertTrue(res(0).response.contains("12-hourly"))
        assertTrue(res(1, 2).response.contains("4-6 hourly"))
        assertEquals(ClinicalRisk.MEDIUM, res(2, 2, 1).risk)
        assertEquals(ClinicalRisk.HIGH, res(3, 2, 2).risk)
        assertEquals(RiskBand.RED, res(3, 2, 2).band)
    }

    private val rec = Fixtures.records.first()
    private val people = rec.copy(
        givenName = "May", familyName = "Hollins", birthDate = "1955-08-20",
        address = "14 Orchard Lane, Milltown, MT4 9QZ",
        notes = listOf("May may be discharged; lives in Milltown; DOB 20/08/1955; born 20 August 1955; Hollins family visited."),
    )

    @Test fun deidentifyScrubsDobFormatsAddressPartsAndNamesInNotes() {
        val d = Deidentify.deidentify(people, Fixtures.ROUND)
        for (leak in listOf("Hollins", "Milltown", "Orchard Lane", "MT4 9QZ", "20/08/1955", "20 August 1955", "1955-08-20")) {
            assertFalse("leaked $leak", d.text.contains(leak))
        }
        assertFalse(Regex("\\bMay\\b").containsMatchIn(d.text))
        // The ordinary word "may" survives: names are matched case-sensitively.
        assertTrue(d.text.contains("may be discharged"))
    }

    @Test fun questionsAreScrubbedToo() {
        val d = Deidentify.deidentify(people, Fixtures.ROUND)
        val prompt = SbarPrompt.askUserPrompt(d, "Does May Hollins from Milltown need oxygen?")
        assertFalse(prompt.contains("Hollins"))
        assertFalse(prompt.contains("Milltown"))
    }

    @Test fun reidentifyUsesFullValues() {
        assertEquals("May Hollins, 14 Orchard Lane, Milltown, MT4 9QZ",
            Deidentify.reidentify("${Deidentify.NAME}, ${Deidentify.ADDRESS}", people))
    }

    @Test fun nullFieldsAreRejectedNotStringified() {
        val text = """{"situation": null, "background": "b", "assessment": "a", "recommendation": "r"}"""
        try { SbarParser.parseModelText(text); throw AssertionError("expected failure") } catch (e: SbarParseException) {}
    }

    @Test(expected = SbarParseException::class) fun truncatedReplyIsReported() {
        MessagesApi.responseText("""{"stop_reason":"max_tokens","content":[{"type":"text","text":"{\"situation\":"}]}""")
    }

    @Test(expected = SbarParseException::class) fun nonJsonErrorBodyIsReported() {
        MessagesApi.responseText("<html>502 Bad Gateway</html>")
    }

    @Test fun nonJsonBodyHasNoModel() {
        assertEquals(null, MessagesApi.responseModel("<html>"))
    }
}
