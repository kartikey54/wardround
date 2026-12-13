package app.wardround.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HandoverTest {
    private fun identifiers(r: PatientRecord) = listOf(r.givenName, r.familyName, r.displayName, r.birthDate, r.mrn, r.address)

    @Test fun deidentificationRemovesEveryIdentifierFromEveryPrompt() {
        Fixtures.records.forEach { r ->
            val d = Deidentify.deidentify(r, Fixtures.ROUND)
            val prompts = listOf(
                d.text,
                SbarPrompt.sbarUserPrompt(d),
                SbarPrompt.askUserPrompt(d, "Is ${r.givenName} ${r.familyName} (${r.mrn}) safe to leave ${r.address.uppercase()}?"),
                MessagesApi.requestBody("m", SbarPrompt.SYSTEM, SbarPrompt.sbarUserPrompt(d)),
            )
            prompts.forEach { p ->
                identifiers(r).forEach { id -> assertFalse("${r.id}: '$id' leaked", p.contains(id, ignoreCase = true)) }
                // no absolute timestamps either
                assertFalse("${r.id}: timestamp leaked", Regex("\\d{4}-\\d{2}-\\d{2}").containsMatchIn(p))
            }
            assertTrue(d.text.contains(Deidentify.NAME))
            assertTrue(d.text.contains(Deidentify.MRN))
            assertTrue(d.replacements.size >= 6) // plus DOB spellings and address parts
        }
    }

    @Test fun notesAreScrubbed() {
        val r = Fixtures.records.first { it.notes.any { n -> n.contains(it.familyName) } }
        val d = Deidentify.deidentify(r, Fixtures.ROUND)
        assertTrue(d.text.contains("[PATIENT]"))
        assertFalse(d.text.contains(r.familyName))
    }

    @Test fun scrubIsWholeWordOnly() {
        val reps = listOf(Replacement("Given name", "Ann", Deidentify.GIVEN))
        assertEquals("[GIVEN_NAME] has annual review; [GIVEN_NAME].", Deidentify.scrub("Ann has annual review; ANN.", reps))
    }

    @Test fun reidentifyRestoresLocally() {
        val r = Fixtures.records.first()
        assertEquals("${r.displayName} ${r.mrn}", Deidentify.reidentify("[PATIENT] [MRN]", r))
    }

    @Test fun relativeHours() {
        assertEquals("48h", Deidentify.relHours("2026-12-12T07:00:00Z", Fixtures.ROUND))
        assertEquals("unknown", Deidentify.relHours("garbage", Fixtures.ROUND))
    }

    @Test fun requestBodyShape() {
        val body = Json.parseToJsonElement(MessagesApi.requestBody("claude-x", "sys", "hello \"q\"", 500)).jsonObject
        assertEquals("claude-x", body["model"]!!.jsonPrimitive.content)
        assertEquals(500, body["max_tokens"]!!.jsonPrimitive.content.toInt())
        val msg = body["messages"]!!.jsonArray.single().jsonObject
        assertEquals("user", msg["role"]!!.jsonPrimitive.content)
        assertEquals("hello \"q\"", msg["content"]!!.jsonPrimitive.content)
    }

    @Test fun parsesMessagesResponseAndFencedJson() {
        val sbarJson = "{\"situation\":\"S\",\"background\":\"B\",\"assessment\":\"A\",\"recommendation\":\"R\",\"questions\":[\"q1\",\"q2\",\"q3\",\"q4\"]}"
        val api = "{\"model\":\"claude-y\",\"content\":[{\"type\":\"text\",\"text\":${Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive("```json\n$sbarJson\n```"))}}]}"
        assertEquals("claude-y", MessagesApi.responseModel(api))
        val sbar = SbarParser.parseModelText(MessagesApi.responseText(api))
        assertEquals("S", sbar.situation); assertEquals("R", sbar.recommendation); assertEquals(3, sbar.questions.size)
    }

    @Test fun parsesQuestionObjectsWithAnswers() {
        val s = SbarParser.parseModelText("{\"situation\":\"S\",\"background\":\"B\",\"assessment\":\"A\",\"recommendation\":\"R\"," +
            "\"questions\":[{\"question\":\"Q1\",\"answer\":\"A1\"},{\"question\":\"Q2\"},\"Q3\"]}")
        assertEquals(listOf(ChartQuestion("Q1", "A1"), ChartQuestion("Q2", null), ChartQuestion("Q3", null)), s.questions)
    }

    @Test(expected = SbarParseException::class) fun apiErrorIsReported() {
        MessagesApi.responseText("{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}")
    }

    @Test(expected = SbarParseException::class) fun missingFieldRejected() {
        SbarParser.parseModelText("{\"situation\":\"S\"}")
    }

    @Test fun offlineSbarAssetsLoadForEveryPatient() {
        val dir = File(Fixtures.assets, "sbar")
        Fixtures.records.forEach { r ->
            val f = File(dir, "${r.id}.json")
            assertTrue("missing ${f.path}", f.exists())
            val a = SbarParser.parseAsset(f.readText())
            assertEquals(r.id, a.patientId)
            assertTrue(a.model.isNotBlank()); assertTrue(a.label.isNotBlank()); assertTrue(a.generatedAt.isNotBlank())
            assertEquals(3, a.sbar.questions.size)
            // bundled text was produced from de-identified input: it must not contain identifiers
            assertTrue("${r.id}: offline answers bundled", a.sbar.questions.all { !it.answer.isNullOrBlank() })
            val all = listOf(a.sbar.situation, a.sbar.background, a.sbar.assessment, a.sbar.recommendation) +
                a.sbar.questions.flatMap { listOfNotNull(it.question, it.answer) }
            all.forEach { t -> identifiers(r).forEach { id -> assertFalse("${r.id}: '$id' in asset", t.contains(id, ignoreCase = true)) } }
        }
    }
}
