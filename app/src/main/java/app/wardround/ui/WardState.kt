package app.wardround.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.wardround.data.KeyStore
import app.wardround.data.LiveAiClient
import app.wardround.data.WardRepository
import app.wardround.domain.ChartQuestion
import app.wardround.domain.Deidentify
import app.wardround.domain.DeidentifiedRecord
import app.wardround.domain.Sbar
import app.wardround.domain.SbarAsset
import app.wardround.domain.SbarParser
import app.wardround.domain.SbarPrompt
import app.wardround.domain.Ward
import app.wardround.domain.WardPatient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class HandoverTab { HANDOVER, ASK, LIVE }

/** What the handover window shows for the open patient. */
data class HandoverView(val sbar: Sbar, val provenance: String, val live: Boolean)

/** Single source of UI state for the stage. All mutations happen on the main thread. */
class WardState(context: Context) {
    private val repo = WardRepository(context.applicationContext)
    val keys = KeyStore(context.applicationContext)

    val patients: List<WardPatient> get() = repo.patients
    val roundTime: String get() = repo.roundTime

    var started by mutableStateOf(false)
    var selectedId by mutableStateOf<String?>(null)
        private set
    val reviewed = mutableStateListOf<String>()

    var tab by mutableStateOf(HandoverTab.HANDOVER)
    // Live mode always starts off; the user turns it on each session.
    var liveEnabled by mutableStateOf(false)
    var hasKey by mutableStateOf(keys.hasKey)
    var busy by mutableStateOf(false)
    var liveError by mutableStateOf<String?>(null)
    private val liveSbar = mutableStateOf<Map<String, HandoverView>>(emptyMap())
    var answer by mutableStateOf<Pair<String, String>?>(null) // question to answer
    var answerSource by mutableStateOf("")

    val selected: WardPatient? get() = patients.firstOrNull { it.record.id == selectedId }

    fun select(id: String?) {
        if (id == selectedId) return
        selectedId = id
        tab = HandoverTab.HANDOVER
        answer = null
        liveError = null
    }

    fun next() = select(Ward.next(patients, selectedId)?.record?.id)
    fun close() = select(null)

    fun toggleReviewed(id: String) {
        if (id in reviewed) reviewed.remove(id) else reviewed.add(id)
    }

    private val offlineCache = HashMap<String, SbarAsset?>()

    /** Bundled build-time handover, read and parsed once per patient. */
    fun offline(p: WardPatient): SbarAsset? = offlineCache.getOrPut(p.record.id) {
        try { repo.offlineSbar(p.record) } catch (e: Exception) { null }
    }

    fun handover(p: WardPatient): HandoverView? {
        liveSbar.value[p.record.id]?.let { return it }
        val a = offline(p) ?: return null
        return HandoverView(a.sbar, a.label, live = false)
    }

    fun deidentified(p: WardPatient): DeidentifiedRecord = Deidentify.deidentify(p.record, roundTime)

    /** Local display only: put the real (synthetic) identifiers back into model text. */
    fun local(p: WardPatient, text: String) = Deidentify.reidentify(text, p.record)

    fun saveKey(key: String) {
        keys.apiKey = key
        hasKey = keys.hasKey
        liveEnabled = hasKey
        liveError = null
    }

    fun clearKey() {
        keys.apiKey = null
        hasKey = false
        liveEnabled = false
    }

    fun askOffline(q: ChartQuestion) {
        answer = q.question to (q.answer ?: "No bundled answer for this question. Turn on live mode to ask it.")
        answerSource = "Bundled answer, generated at build time"
    }

    suspend fun regenerate(p: WardPatient) {
        if (!liveEnabled) return
        val key = keys.apiKey ?: return
        val forId = p.record.id
        busy = true; liveError = null
        try {
            val d = deidentified(p)
            val (text, model) = withContext(Dispatchers.IO) {
                LiveAiClient.complete(key, keys.model, SbarPrompt.SYSTEM, SbarPrompt.sbarUserPrompt(d), 1200)
            }
            val sbar = SbarParser.parseModelText(text)
            liveSbar.value = liveSbar.value + (forId to HandoverView(sbar, "AI-generated live (model id: $model) from the de-identified record", live = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (selectedId == forId) liveError = e.message ?: e.javaClass.simpleName
        } finally {
            busy = false
        }
    }

    suspend fun askLive(p: WardPatient, question: String) {
        if (!liveEnabled) return
        val key = keys.apiKey ?: return
        val forId = p.record.id
        if (question.isBlank()) return
        busy = true; liveError = null
        try {
            val d = deidentified(p)
            val (text, model) = withContext(Dispatchers.IO) {
                LiveAiClient.complete(key, keys.model, SbarPrompt.SYSTEM, SbarPrompt.askUserPrompt(d, question), 600)
            }
            // The user may have moved to another bed while the request ran: never show
            // one patient's answer on another patient's chart.
            if (selectedId == forId) {
                answer = question to text
                answerSource = "AI answer, live (model id: $model) from the de-identified record"
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (selectedId == forId) liveError = e.message ?: e.javaClass.simpleName
        } finally {
            busy = false
        }
    }
}
