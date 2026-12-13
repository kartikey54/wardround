package app.wardround.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.wardround.domain.LabFlag
import app.wardround.domain.Labs
import app.wardround.domain.News2
import app.wardround.domain.RiskBand
import app.wardround.domain.WardPatient
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.HorizontalDivider
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.ListItem
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- shared pieces

/** Risk colours are app-owned (clinical traffic-light meaning), not theme roles. */
object RiskColors {
    val red = Color(0xFFE5484D)
    val amber = Color(0xFFF5A524)
    val green = Color(0xFF30A46C)
    fun of(b: RiskBand) = when (b) { RiskBand.RED -> red; RiskBand.AMBER -> amber; RiskBand.GREEN -> green }
    fun label(b: RiskBand) = when (b) { RiskBand.RED -> "High risk"; RiskBand.AMBER -> "Medium risk"; RiskBand.GREEN -> "Low risk" }
}

/** Glass panel shell used by every window in the arc. */
@Composable
fun GlassPanel(title: String, modifier: Modifier = Modifier, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .backgroundMaterial(style = Material.Regular)
            .padding(horizontal = 28.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, style = PicoTheme.typography.headlineSmall, color = PicoTheme.colorScheme.labelPrimary)
        if (subtitle != null) Text(subtitle, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
        content()
    }
}

@Composable
fun SyntheticBadge() {
    Text(
        "Synthetic demo data",
        style = PicoTheme.typography.labelMedium,
        color = PicoTheme.colorScheme.labelPrimary,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(RiskColors.amber.copy(alpha = 0.28f)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun ScorePill(p: WardPatient) {
    Text(
        "NEWS2 ${p.news2.total}",
        style = PicoTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(RiskColors.of(p.band)).padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun Section(label: String) =
    Text(label.uppercase(), style = PicoTheme.typography.labelMedium, color = PicoTheme.colorScheme.labelTertiary)

@Composable
private fun Body(text: String, color: Color = PicoTheme.colorScheme.labelPrimary) =
    Text(text, style = PicoTheme.typography.bodyMediumMultiline, color = color)

// ---------------------------------------------------------------- onboarding

@Composable
fun OnboardingPanel(state: WardState) {
    GlassPanel("WardRound", subtitle = "A spatial cockpit for the morning ward round") {
        SyntheticBadge()
        Body("A miniature ward sits on the table in front of you. Each bed is coloured by its early-warning score: green low, amber medium, red high. High-risk beds pulse.")
        Body("Select a bed, or a row in the Ward list, to open that patient's chart as windows around you: summary, 48 hour vitals, medicines and labs, and an AI handover.")
        Body("To select: look and pinch, or point the controller and click.")
        Body("Every patient here is invented. No real patient data, no login and no network are needed.", PicoTheme.colorScheme.labelSecondary)
        Spacer(Modifier.height(6.dp))
        Button(onClick = { state.started = true }, size = ButtonDefaults.Max, modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Start ward round" }) {
            Text("Start ward round")
        }
    }
}

// ---------------------------------------------------------------- ward list

@Composable
fun WardListPanel(state: WardState) {
    val done = state.reviewed.size
    val total = state.patients.size
    GlassPanel("Ward list", subtitle = "Sorted by risk, highest first") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LinearProgressIndicator(progress = { if (total == 0) 0f else done.toFloat() / total }, modifier = Modifier.weight(1f))
            Text("$done / $total reviewed", style = PicoTheme.typography.labelMedium, color = PicoTheme.colorScheme.labelSecondary)
        }
        state.patients.forEach { p ->
            val selected = p.record.id == state.selectedId
            ListItem(
                headlineContent = {
                    Text("Bed ${p.bed}  ${p.record.displayName}", style = PicoTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                },
                supportingContent = { Text(p.record.admissionReason, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary, maxLines = 1) },
                leadingContent = { Box(Modifier.size(14.dp).clip(CircleShape).background(RiskColors.of(p.band))) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (p.record.id in state.reviewed) Text("Reviewed", style = PicoTheme.typography.labelSmall, color = RiskColors.green)
                        ScorePill(p)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .then(if (selected) Modifier.background(PicoTheme.colorScheme.fillTertiary) else Modifier)
                    .spatialHoverEffect()
                    .clickable { state.select(p.record.id) }
                    .semantics { contentDescription = "Open bed ${p.bed}" },
            )
        }
        Text("Synthetic demo data", style = PicoTheme.typography.labelSmall, color = PicoTheme.colorScheme.labelTertiary)
    }
}

// ---------------------------------------------------------------- summary

@Composable
fun SummaryPanel(state: WardState, p: WardPatient) {
    val r = p.record
    GlassPanel("Bed ${r.bed}  ${r.displayName}", subtitle = "${r.ageYears} y, ${r.sex}  ·  record ${r.mrn}") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ScorePill(p)
            Text(RiskColors.label(p.band), style = PicoTheme.typography.titleSmall, color = RiskColors.of(p.band))
            Spacer(Modifier.weight(1f))
            SyntheticBadge()
        }
        Body(p.news2.response, PicoTheme.colorScheme.labelSecondary)
        Section("Reason for admission"); Body(r.admissionReason)
        Section("Allergies"); Body(r.allergies.joinToString("; "))
        Section("Escalation status"); Body(r.codeStatus)
        Section("Early-warning score breakdown")
        p.news2.parts.forEach { part ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(part.parameter.label, style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelSecondary, modifier = Modifier.weight(1f))
                Text(part.value, style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelPrimary, modifier = Modifier.width(120.dp))
                Text(
                    part.score.toString(), style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White,
                    modifier = Modifier.width(34.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (part.score == 0) PicoTheme.colorScheme.fillTertiary else if (part.score == 3) RiskColors.red else RiskColors.amber)
                        .padding(vertical = 2.dp, horizontal = 12.dp),
                )
            }
        }
        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val reviewed = r.id in state.reviewed
            Button(onClick = { state.toggleReviewed(r.id) }, size = ButtonDefaults.Small,
                modifier = Modifier.semantics { contentDescription = if (reviewed) "Mark not reviewed" else "Mark reviewed" }) {
                Text(if (reviewed) "Reviewed ✓" else "Mark reviewed")
            }
            Button(onClick = { state.next() }, size = ButtonDefaults.Small, modifier = Modifier.semantics { contentDescription = "Next patient" }) { Text("Next patient") }
            Button(onClick = { state.close() }, size = ButtonDefaults.Small, modifier = Modifier.semantics { contentDescription = "Close chart" }) { Text("Close chart") }
        }
    }
}

// ---------------------------------------------------------------- vitals

private data class Series(val label: String, val unit: String, val values: List<Float>, val low: Float?, val high: Float?)

@Composable
fun VitalsPanel(p: WardPatient) {
    val v = p.record.vitals
    val series = listOf(
        Series("Resp rate", "/min", v.map { it.respRate.toFloat() }, 12f, 20f),
        Series("SpO2", "%", v.map { it.spo2.toFloat() }, 96f, null),
        Series("Systolic BP", "mmHg", v.map { it.systolicBp.toFloat() }, 111f, 219f),
        Series("Pulse", "/min", v.map { it.pulse.toFloat() }, 51f, 90f),
        Series("Temperature", "C", v.map { it.temperature.toFloat() }, 36.1f, 38f),
    )
    val timeline = News2.timeline(p.record).map { it.second }
    GlassPanel("Vitals, last 48 hours", subtitle = "4-hourly observations; shaded band = scores 0") {
        series.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                row.forEach { s -> MiniChart(s, Modifier.weight(1f)) }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        val o2 = v.count { it.onOxygen }
        Text(
            "Oxygen: ${if (v.last().onOxygen) "on supplemental oxygen" else "on air"}" + (if (o2 > 0) " ($o2 of ${v.size} sets on oxygen)" else "") +
                "  ·  Consciousness: ${v.last().consciousness.let { if (it.name == "A") "Alert" else it.name }}",
            style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary,
        )
        Section("Early-warning score timeline")
        ScoreBars(timeline)
    }
}

@Composable
private fun MiniChart(s: Series, modifier: Modifier) {
    val lineColor = PicoTheme.colorScheme.labelPrimary
    val bandColor = RiskColors.green.copy(alpha = 0.16f)
    Column(modifier) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(s.label, style = PicoTheme.typography.labelMedium, color = PicoTheme.colorScheme.labelSecondary, modifier = Modifier.weight(1f))
            Text("${fmt(s.values.last())} ${s.unit}", style = PicoTheme.typography.titleSmall, color = PicoTheme.colorScheme.labelPrimary)
        }
        Canvas(Modifier.fillMaxWidth().height(56.dp).padding(top = 4.dp)) {
            val lo = minOf(s.values.min(), s.low ?: s.values.min()) - 1f
            val hi = maxOf(s.values.max(), s.high ?: s.values.max()) + 1f
            val span = (hi - lo).takeIf { it > 0f } ?: 1f
            fun y(v: Float) = size.height - (v - lo) / span * size.height
            val bandTop = y(s.high ?: hi); val bandBottom = y(s.low ?: lo)
            drawRect(bandColor, topLeft = Offset(0f, bandTop), size = androidx.compose.ui.geometry.Size(size.width, bandBottom - bandTop))
            val dx = size.width / (s.values.size - 1).coerceAtLeast(1)
            val path = Path()
            s.values.forEachIndexed { i, v -> if (i == 0) path.moveTo(0f, y(v)) else path.lineTo(i * dx, y(v)) }
            drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx()))
            drawCircle(lineColor, radius = 4.dp.toPx(), center = Offset((s.values.size - 1) * dx, y(s.values.last())))
        }
    }
}

@Composable
private fun ScoreBars(scores: List<Int>) {
    val max = 12f
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        val w = size.width / scores.size
        scores.forEachIndexed { i, s ->
            val h = (s.coerceAtLeast(0) / max).coerceAtMost(1f) * size.height
            val c = when { s >= 7 -> RiskColors.red; s >= 5 -> RiskColors.amber; else -> RiskColors.green }
            drawRect(c, topLeft = Offset(i * w + w * 0.15f, size.height - h.coerceAtLeast(2f)), size = androidx.compose.ui.geometry.Size(w * 0.7f, h.coerceAtLeast(2f)))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Text("48 h ago: ${scores.first()}", style = PicoTheme.typography.labelSmall, color = PicoTheme.colorScheme.labelTertiary, modifier = Modifier.weight(1f))
        Text("now: ${scores.last()}", style = PicoTheme.typography.labelSmall, color = PicoTheme.colorScheme.labelTertiary)
    }
}

private fun fmt(v: Float) = if (v % 1f == 0f) v.toInt().toString() else "%.1f".format(v)

// ---------------------------------------------------------------- meds and labs

@Composable
fun MedsLabsPanel(p: WardPatient) {
    GlassPanel("Medicines and labs") {
        Section("Active medicines")
        p.record.medications.forEach { m ->
            Column {
                Text(m.name, style = PicoTheme.typography.titleSmall, color = PicoTheme.colorScheme.labelPrimary)
                Text(m.dose, style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
            }
        }
        HorizontalDivider()
        Section("Latest labs (change since previous)")
        p.record.labs.forEach { lab ->
            val v = Labs.view(lab)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(lab.name, style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelSecondary, modifier = Modifier.weight(1f))
                Text("${Labs.format(lab.latest)} ${lab.unit}", style = PicoTheme.typography.titleSmall,
                    color = if (v.flag == LabFlag.NORMAL) PicoTheme.colorScheme.labelPrimary else RiskColors.amber)
                val flag = when (v.flag) { LabFlag.HIGH -> " H"; LabFlag.LOW -> " L"; LabFlag.NORMAL -> "" }
                Text(flag, style = PicoTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = RiskColors.amber, modifier = Modifier.width(26.dp))
                val d = v.delta
                Text(
                    if (d == null) "" else (if (d > 0) "+" else "") + Labs.format(d) + (if (v.worsening) " ▲" else ""),
                    style = PicoTheme.typography.labelMedium,
                    color = if (v.worsening) RiskColors.red else PicoTheme.colorScheme.labelTertiary,
                    modifier = Modifier.width(90.dp),
                )
            }
        }
        Text("▲ moved further from the reference range", style = PicoTheme.typography.labelSmall, color = PicoTheme.colorScheme.labelTertiary)
    }
}

// ---------------------------------------------------------------- handover (AI)

@Composable
fun HandoverPanel(state: WardState, p: WardPatient) {
    val scope = rememberCoroutineScope()
    GlassPanel("Handover (SBAR)", subtitle = "AI decision support. Check against the chart.") {
        SegmentControl {
            SegmentItem(selected = state.tab == HandoverTab.HANDOVER, onClick = { state.tab = HandoverTab.HANDOVER }, title = { Text("Handover") })
            SegmentItem(selected = state.tab == HandoverTab.ASK, onClick = { state.tab = HandoverTab.ASK }, title = { Text("Ask the chart") })
            SegmentItem(selected = state.tab == HandoverTab.LIVE, onClick = { state.tab = HandoverTab.LIVE }, title = { Text("Live AI") })
        }
        Column(Modifier.heightIn(max = 720.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (state.tab) {
                HandoverTab.HANDOVER -> HandoverTabContent(state, p) { scope.launch { state.regenerate(p) } }
                HandoverTab.ASK -> AskTabContent(state, p) { q -> scope.launch { state.askLive(p, q) } }
                HandoverTab.LIVE -> LiveTabContent(state, p)
            }
        }
    }
}

@Composable
private fun HandoverTabContent(state: WardState, p: WardPatient, onRegenerate: () -> Unit) {
    val h = state.handover(p)
    if (h == null) { Body("No handover bundled for this patient."); return }
    Text(h.provenance, style = PicoTheme.typography.labelMedium, color = if (h.live) RiskColors.green else PicoTheme.colorScheme.labelTertiary)
    listOf("S  Situation" to h.sbar.situation, "B  Background" to h.sbar.background,
        "A  Assessment" to h.sbar.assessment, "R  Recommendation" to h.sbar.recommendation).forEach { (label, text) ->
        Section(label); Body(state.local(p, text))
    }
    HorizontalDivider()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = onRegenerate, enabled = state.hasKey && state.liveEnabled && !state.busy, size = ButtonDefaults.Small) {
            Text(if (state.busy) "Generating..." else "Regenerate live")
        }
        if (!state.hasKey || !state.liveEnabled) Text("Live mode is off. Add a key in Live AI to regenerate.", style = PicoTheme.typography.labelSmall, color = PicoTheme.colorScheme.labelTertiary)
    }
    state.liveError?.let { Text(it, style = PicoTheme.typography.labelMedium, color = RiskColors.red) }
}

@Composable
private fun AskTabContent(state: WardState, p: WardPatient, onAsk: (String) -> Unit) {
    val offline = state.offline(p)
    Section("Suggested questions")
    offline?.sbar?.questions?.forEach { q ->
        Text(
            state.local(p, q.question), style = PicoTheme.typography.bodyMedium, color = PicoTheme.colorScheme.labelPrimary,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(PicoTheme.colorScheme.fillTertiary)
                .spatialHoverEffect().clickable { state.askOffline(q) }.padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
    state.answer?.let { (q, a) ->
        HorizontalDivider()
        Text(state.local(p, q), style = PicoTheme.typography.titleSmall, color = PicoTheme.colorScheme.labelPrimary)
        Body(state.local(p, a))
        Text(state.answerSource, style = PicoTheme.typography.labelSmall, color = PicoTheme.colorScheme.labelTertiary)
    }
    HorizontalDivider()
    Section("Ask your own question (live mode)")
    var q by remember(p.record.id) { mutableStateOf("") }
    TextField(value = q, onValueChange = { q = it }, enabled = state.hasKey && state.liveEnabled, modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("e.g. What changed overnight?") })
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { onAsk(q) }, enabled = state.hasKey && state.liveEnabled && !state.busy && q.isNotBlank(), size = ButtonDefaults.Small) {
            Text(if (state.busy) "Asking..." else "Ask")
        }
        if (!state.hasKey || !state.liveEnabled) Text("Needs live mode and a key (Live AI tab).", style = PicoTheme.typography.labelSmall, color = PicoTheme.colorScheme.labelTertiary)
    }
    state.liveError?.let { Text(it, style = PicoTheme.typography.labelMedium, color = RiskColors.red) }
}

@Composable
private fun LiveTabContent(state: WardState, p: WardPatient) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Live mode", style = PicoTheme.typography.titleSmall, color = PicoTheme.colorScheme.labelPrimary, modifier = Modifier.weight(1f))
        Switch(checked = state.liveEnabled && state.hasKey, onCheckedChange = { state.liveEnabled = it }, enabled = state.hasKey)
    }
    Body(
        if (state.hasKey) "A key is stored in this app's private storage only. It is never logged or shown again."
        else "Offline by default. To regenerate handovers and ask free-text questions, paste an API key. It is stored only in this app's private storage.",
        PicoTheme.colorScheme.labelSecondary,
    )
    var key by remember { mutableStateOf("") }
    TextField(value = key, onValueChange = { key = it }, modifier = Modifier.fillMaxWidth(),
        visualTransformation = PasswordVisualTransformation(), placeholder = { Text(if (state.hasKey) "Key saved" else "Paste API key") })
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { state.saveKey(key); key = "" }, enabled = key.isNotBlank(), size = ButtonDefaults.Small) { Text("Save key") }
        Button(onClick = { state.clearKey() }, enabled = state.hasKey, size = ButtonDefaults.Small) { Text("Remove key") }
    }
    Text("Model: ${state.keys.model}", style = PicoTheme.typography.labelSmall, color = PicoTheme.colorScheme.labelTertiary)
    HorizontalDivider()
    val d = state.deidentified(p)
    Section("De-identified before sending")
    d.replacements.distinctBy { it.kind to it.token }.forEach { rep ->
        Text("${rep.kind} → ${rep.token}", style = PicoTheme.typography.bodySmall, color = PicoTheme.colorScheme.labelSecondary)
    }
    Section("Patient data that will be sent (with fixed instructions)")
    Text(
        d.text, style = PicoTheme.typography.bodyTiny, color = PicoTheme.colorScheme.labelSecondary,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PicoTheme.colorScheme.fillTertiary).padding(12.dp),
    )
}
