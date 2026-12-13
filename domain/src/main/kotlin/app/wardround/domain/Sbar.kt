package app.wardround.domain

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class Sbar(
    val situation: String,
    val background: String,
    val assessment: String,
    val recommendation: String,
    val questions: List<ChartQuestion>,
)

/** A suggested "ask the chart" question; [answer] is bundled for offline use, null when only the question exists. */
data class ChartQuestion(val question: String, val answer: String?)

/** A handover bundled at build time (assets/sbar/<patientId>.json). */
data class SbarAsset(
    val patientId: String,
    val model: String,
    val generatedAt: String,
    val source: String,
    val label: String,
    val sbar: Sbar,
)

class SbarParseException(message: String) : Exception(message)

object SbarPrompt {
    const val SYSTEM = "You are a senior ward clinician helping a colleague prepare a concise morning ward-round handover. " +
        "The record is synthetic demo data and already de-identified: keep the bracketed tokens such as [PATIENT] exactly as written " +
        "and never invent names, dates of birth, record numbers or addresses. Use only facts present in the record. " +
        "Be specific about trends and the early-warning score. This is decision support, not a diagnosis."

    fun sbarUserPrompt(d: DeidentifiedRecord): String =
        "Write an SBAR handover for this patient.\n" +
            "Return ONLY a JSON object, no markdown, with keys: situation, background, assessment, recommendation " +
            "(each 1-3 short sentences, plain text) and questions (an array of exactly 3 objects with keys question and " +
            "answer: short questions a clinician might ask about this chart, each answered in at most 3 sentences " +
            "using only the record).\n\nRECORD\n" + d.text

    fun askUserPrompt(d: DeidentifiedRecord, question: String): String =
        "Answer the question using only the record below. If the record does not contain the answer, say so. " +
            "Answer in at most 4 short sentences of plain text.\n\nQUESTION\n" +
            Deidentify.scrub(question.trim(), d.replacements) + "\n\nRECORD\n" + d.text
}

/** Builds and parses Anthropic Messages API payloads. Pure: no networking here. */
object MessagesApi {
    const val ENDPOINT = "https://api.anthropic.com/v1/messages"
    const val VERSION_HEADER = "2023-06-01"
    const val DEFAULT_MODEL = "claude-sonnet-5-5"

    fun requestBody(model: String, system: String, user: String, maxTokens: Int = 800): String =
        buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens)
            put("system", system)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", user)
                })
            })
        }.toString()

    /** Concatenated text blocks of a Messages API response; throws on an error payload. */
    fun responseText(body: String): String {
        val root = try {
            Json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw SbarParseException("Unreadable response from the model service")
        }
        (root["error"] as? JsonObject)?.let {
            throw SbarParseException("API error: " + ((it["message"] as? JsonPrimitive)?.content ?: "unknown"))
        }
        if ((root["stop_reason"] as? JsonPrimitive)?.content == "max_tokens") {
            throw SbarParseException("The model reply was cut off (token limit); try again")
        }
        val content = root["content"] as? JsonArray ?: throw SbarParseException("No content in response")
        return content.mapNotNull { block ->
            val o = block.jsonObject
            if ((o["type"] as? JsonPrimitive)?.content == "text") (o["text"] as? JsonPrimitive)?.content else null
        }.joinToString("").trim()
    }

    fun responseModel(body: String): String? = runCatching {
        (Json.parseToJsonElement(body).jsonObject["model"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    }.getOrNull()
}

object SbarParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** Extract the SBAR JSON object from model text, tolerating code fences or prose around it. */
    fun parseModelText(text: String): Sbar {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) throw SbarParseException("No JSON object in model output")
        val o = try {
            json.parseToJsonElement(text.substring(start, end + 1)).jsonObject
        } catch (e: Exception) {
            throw SbarParseException("Model output is not valid JSON: ${e.message}")
        }
        return fromJson(o)
    }

    fun fromJson(o: JsonObject): Sbar {
        fun f(k: String) = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw SbarParseException("Missing '$k'")
        val qs = (o["questions"] as? JsonArray)?.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.content.trim().takeIf { it.isNotEmpty() }?.let { ChartQuestion(it, null) }
                is JsonObject -> (el["question"] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { ChartQuestion(it, (el["answer"] as? JsonPrimitive)?.content?.trim()?.takeIf { a -> a.isNotEmpty() }) }
                else -> null
            }
        } ?: emptyList()
        return Sbar(f("situation"), f("background"), f("assessment"), f("recommendation"), qs.take(3))
    }

    fun parseAsset(text: String): SbarAsset {
        val o = json.parseToJsonElement(text).jsonObject
        fun s(k: String) = (o[k] as? JsonPrimitive)?.content ?: throw SbarParseException("Asset missing '$k'")
        val sbarObj = o["sbar"]?.jsonObject ?: throw SbarParseException("Asset missing 'sbar'")
        return SbarAsset(s("patientId"), s("model"), s("generatedAt"), s("source"), s("label"), fromJson(sbarObj))
    }
}
