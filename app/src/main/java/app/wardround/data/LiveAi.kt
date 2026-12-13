package app.wardround.data

import android.content.Context
import app.wardround.domain.MessagesApi
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional live mode. The API key lives only in this app's private SharedPreferences
 * (MODE_PRIVATE, excluded from cloud backup and device transfer by res/xml rules) and is never logged or displayed after entry.
 */
class KeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("live_ai", Context.MODE_PRIVATE)

    var apiKey: String?
        get() = prefs.getString(KEY, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().apply { if (value.isNullOrBlank()) remove(KEY) else putString(KEY, value.trim()) }.apply()
        }

    var model: String
        get() = prefs.getString(MODEL, null) ?: MessagesApi.DEFAULT_MODEL
        set(value) = prefs.edit().putString(MODEL, value.trim()).apply()

    val hasKey: Boolean get() = apiKey != null

    companion object {
        private const val KEY = "anthropic_api_key"
        private const val MODEL = "model"
    }
}

class LiveAiException(message: String) : Exception(message)

object LiveAiClient {
    /** Blocking call; run off the main thread. Returns (text, model). */
    fun complete(apiKey: String, model: String, system: String, user: String, maxTokens: Int = 800): Pair<String, String> {
        val conn = (URL(MessagesApi.ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 90_000
            doOutput = true
            setRequestProperty("content-type", "application/json")
            setRequestProperty("x-api-key", apiKey)
            setRequestProperty("anthropic-version", MessagesApi.VERSION_HEADER)
        }
        try {
            conn.outputStream.use { it.write(MessagesApi.requestBody(model, system, user, maxTokens).toByteArray()) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                val msg = runCatching { MessagesApi.responseText(body) }.exceptionOrNull()?.message
                    ?.takeIf { it.startsWith("API error") } ?: "HTTP $code"
                throw LiveAiException(msg)
            }
            return MessagesApi.responseText(body) to (MessagesApi.responseModel(body) ?: model)
        } catch (e: IOException) {
            throw LiveAiException("Network error: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn.disconnect()
        }
    }
}
