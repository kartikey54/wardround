package app.wardround.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.wardround.domain.RiskBand
import app.wardround.domain.WardPatient
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.LookAtComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationBindTarget
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.animation.EaseType
import com.pico.spatial.core.ecs.animation.RepeatMode
import com.pico.spatial.core.ecs.animation.SpatialAnimation
import com.pico.spatial.core.ecs.animation.TweenAnimation
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.LocalAudioEffectPlayer
import com.pico.spatial.ui.platform.Material
import com.pico.spatial.ui.platform.SpatialSoundEffect
import kotlin.math.cos
import kotlin.math.sin

/*
 * Stage layout (metres; origin on the floor under the user, +X right, +Y up, +Z toward the user).
 * The miniature ward sits at table height in front of the user; chart windows stand on an arc
 * around the user and turn to face them.
 */
private val WARD_ORIGIN = Vector3(0f, 1.0f, -1.25f)
private const val WARD_TILT_DEG = 25f // tip the far edge up so the whole ward is readable from standing height
private const val WARD_SCALE = 0.9f
private const val ARC_RADIUS = 1.3f
private const val ARC_BOTTOM_Y = 1.32f // onboarding panel bottom edge
private const val ARC_TOP_Y = 2.05f   // chart windows hang down from this top edge
private const val BED_W = 0.085f
private const val BED_H = 0.035f
private const val BED_L = 0.16f
private const val PLINTH_H = 0.008f
private const val BED_MODEL_H = 0.09f
private const val BED_MODEL_URI = "asset://models/bed.glb"

private enum class PanelId(val angleDeg: Float) {
    ONBOARDING(0f), WARD_LIST(-56f), SUMMARY(-28f), VITALS(0f), MEDS_LABS(28f), HANDOVER(56f)
}

/** Holds the live ECS objects created in SpatialView.initial so effects can update them. */
private class Scene {
    val bedByEntityId = HashMap<Long, String>()
    val bedEntities = HashMap<String, Entity>()
    val panels = HashMap<PanelId, Entity>()
    var marker: Entity? = null
    val pulses = mutableListOf<AnimationPlaybackController>()
    val owned = mutableListOf<Entity>()
    var ready by mutableStateOf(false)
}

/** Bed position in ward-local space: beds 1-4 along the back wall, 5-8 along the front. */
private fun bedLocal(bed: Int): Vector3 {
    val i = (bed - 1) % 4
    val back = bed <= 4
    return Vector3(-0.33f + i * 0.22f, 0.012f + BED_H / 2f, if (back) -0.15f else 0.15f)
}

private fun color4(c: Color) = Color4(c.red, c.green, c.blue, c.alpha)

private fun box(size: Vector3, color: Color4, at: Vector3): ModelEntity =
    ModelEntity(MeshResource.createBox(size, 0.004f), UnlitMaterial.create().apply { setBaseColor(color) }).also {
        it.components.get<TransformComponent>()?.setPosition(at)
    }

@Composable
fun WardStage(state: WardState) {
    val context = LocalContext.current
    val audio = LocalAudioEffectPlayer.current
    val scene = remember { Scene() }
    var lastShown by remember { mutableStateOf<WardPatient?>(null) }
    state.selected?.let { lastShown = it }
    val chart = lastShown

    DisposableEffect(Unit) {
        onDispose {
            scene.pulses.forEach { runCatching { it.stop(); it.close() } }
            scene.owned.forEach { runCatching { it.destroy() } }
        }
    }

    // Show / hide panels and move the selection marker whenever the round state changes.
    LaunchedEffect(scene.ready, state.started, state.selectedId) {
        if (!scene.ready) return@LaunchedEffect
        val open = state.selectedId != null
        scene.panels[PanelId.ONBOARDING]?.enabled = !state.started
        scene.panels[PanelId.WARD_LIST]?.enabled = state.started
        listOf(PanelId.SUMMARY, PanelId.VITALS, PanelId.MEDS_LABS, PanelId.HANDOVER).forEach { scene.panels[it]?.enabled = open }
        val m = scene.marker
        val sel = state.selected
        if (m != null) {
            m.enabled = sel != null
            if (sel != null) m.components.get<TransformComponent>()?.setPosition(bedLocal(sel.bed).let { Vector3(it.x, 0.015f, it.z) })
        }
    }
    LaunchedEffect(state.selectedId) {
        val sel = state.selected ?: return@LaunchedEffect
        audio.playSystem(if (sel.band == RiskBand.RED) SpatialSoundEffect.StateFailure else SpatialSoundEffect.StateSelected)
    }

    // Explicit heights: a wrap-content attachment height is capped and clips long panels.
    val onboardingSize = panelSize(640.dp, Dp.Unspecified)
    val listSize = panelSize(640.dp, 800.dp)
    val summarySize = panelSize(640.dp, 880.dp)
    val vitalsSize = panelSize(640.dp, 640.dp)
    val medsSize = panelSize(640.dp, 700.dp)
    val handoverSize = panelSize(680.dp, 980.dp)
    val labelSize = panelSize(110.dp, Dp.Unspecified)

    SpatialView(
        modifier = Modifier.pointerInput(context) {
            detectSpatialTapGesture(context, targetedToEntity = TargetEntity.any { it.id in scene.bedByEntityId }) { tap ->
                var e = tap.targetEntity
                while (e != null && e.id !in scene.bedByEntityId) e = e.getParent()
                e?.let { hit -> scene.bedByEntityId[hit.id]?.let { id -> state.started = true; state.select(id) } }
            }
        },
        attachments = {
            AttachmentPanel(PanelId.ONBOARDING, size = onboardingSize, alignment = AttachmentPanelComponent.Alignment.BOTTOM_CENTER) {
                PicoTheme { OnboardingPanel(state) }
            }
            AttachmentPanel(PanelId.WARD_LIST, size = listSize, alignment = AttachmentPanelComponent.Alignment.TOP_CENTER) {
                PicoTheme { WardListPanel(state) }
            }
            AttachmentPanel(PanelId.SUMMARY, size = summarySize, alignment = AttachmentPanelComponent.Alignment.TOP_CENTER) {
                PicoTheme { chart?.let { SummaryPanel(state, it) } }
            }
            AttachmentPanel(PanelId.VITALS, size = vitalsSize, alignment = AttachmentPanelComponent.Alignment.TOP_CENTER) {
                PicoTheme { chart?.let { VitalsPanel(it) } }
            }
            AttachmentPanel(PanelId.MEDS_LABS, size = medsSize, alignment = AttachmentPanelComponent.Alignment.TOP_CENTER) {
                PicoTheme { chart?.let { MedsLabsPanel(it) } }
            }
            AttachmentPanel(PanelId.HANDOVER, size = handoverSize, alignment = AttachmentPanelComponent.Alignment.TOP_CENTER) {
                PicoTheme { chart?.let { HandoverPanel(state, it) } }
            }
            state.patients.forEach { p ->
                AttachmentPanel("label-${p.record.id}", size = labelSize, alignment = AttachmentPanelComponent.Alignment.BOTTOM_CENTER) {
                    PicoTheme { BedLabel(p, selected = p.record.id == state.selectedId) { state.started = true; state.select(p.record.id) } }
                }
            }
        },
        initial = { content, attachments ->
            // ---- the miniature ward
            val ward = Entity().apply { setName("ward") }
            ward.components.get<TransformComponent>()?.apply { setPosition(WARD_ORIGIN); setEulerAngles(EulerAngles(pitch = WARD_TILT_DEG)); setScaleVector(Vector3(WARD_SCALE, WARD_SCALE, WARD_SCALE)) }
            scene.owned += ward
            ward.addChild(box(Vector3(0.92f, 0.012f, 0.56f), Color4(0.86f, 0.89f, 0.91f, 1f), Vector3(0f, 0.006f, 0f)))      // floor
            ward.addChild(box(Vector3(0.92f, 0.07f, 0.012f), Color4(0.70f, 0.78f, 0.82f, 1f), Vector3(0f, 0.047f, -0.274f))) // back wall
            ward.addChild(box(Vector3(0.012f, 0.07f, 0.56f), Color4(0.70f, 0.78f, 0.82f, 1f), Vector3(-0.454f, 0.047f, 0f))) // side walls
            ward.addChild(box(Vector3(0.012f, 0.07f, 0.56f), Color4(0.70f, 0.78f, 0.82f, 1f), Vector3(0.454f, 0.047f, 0f)))
            ward.addChild(box(Vector3(0.16f, 0.05f, 0.06f), Color4(0.55f, 0.66f, 0.74f, 1f), Vector3(0f, 0.037f, 0f)))       // nurses' station

            scene.marker = box(Vector3(BED_W + 0.04f, 0.004f, BED_L + 0.04f), Color4(0.25f, 0.55f, 0.95f, 1f), Vector3.ZERO).also {
                it.setName("selection-marker"); it.enabled = false; ward.addChild(it)
            }

            state.patients.forEach { p ->
                val pos = bedLocal(p.bed)
                val tint = color4(RiskColors.of(p.band))
                // Meshy-made hospital bed (models/bed.glb, baked to ward units, head towards -Z).
                // It stands on a glowing plinth tinted by the early-warning band.
                val model = runCatching { Entity.load(BED_MODEL_URI) }.getOrNull()
                val body = if (model != null) {
                    box(Vector3(BED_W + 0.016f, PLINTH_H, BED_L + 0.016f), tint, Vector3(pos.x, 0.012f + PLINTH_H / 2f, pos.z)).also { plinth ->
                        model.components.get<TransformComponent>()?.apply {
                            setPosition(Vector3(0f, PLINTH_H / 2f, 0f))
                            if (p.bed > 4) setEulerAngles(EulerAngles(yaw = 180f))
                        }
                        plinth.addChild(model)
                    }
                } else {
                    box(Vector3(BED_W, BED_H, BED_L), tint, pos).also { b ->
                        // pillow at the head end (towards the nearest wall)
                        val headZ = if (p.bed <= 4) -BED_L / 2f + 0.025f else BED_L / 2f - 0.025f
                        b.addChild(box(Vector3(BED_W * 0.8f, 0.012f, 0.03f), Color4.WHITE, Vector3(0f, BED_H / 2f + 0.006f, headZ)))
                    }
                }
                body.setName("bed-${p.bed}")
                body.components.set(CollisionComponent(listOf(ShapeResource.createBox(Vector3(BED_W, BED_MODEL_H * 2f, BED_L))), PhysicsMaterialResource()))
                body.components.set(InteractableComponent())
                body.components.set(HoverEffectComponent())
                ward.addChild(body)
                scene.bedByEntityId[body.id] = p.record.id
                scene.bedEntities[p.record.id] = body

                if (p.band == RiskBand.RED) {
                    val tween = TweenAnimation.createTweenAnimation(
                        name = "pulse-${p.bed}", bindTarget = AnimationBindTarget.bindScale(),
                        from = Vector3(1f, 1f, 1f), to = Vector3(1.12f, 1.35f, 1.12f), duration = 0.9f,
                        repeatMode = RepeatMode.REVERSE, repeatCount = SpatialAnimation.INFINITE, easeType = EaseType.EASE_INOUT,
                    )
                    runCatching { scene.pulses += body.playAnimation(AnimationResource.generate(tween)) }
                }

                attachments.entity("label-${p.record.id}")?.let { label ->
                    label.components.get<TransformComponent>()?.setPosition(Vector3(pos.x, 0.13f, pos.z))
                    label.components.set(LookAtComponent().apply { setViewerAsTarget() })
                    ward.addChild(label)
                }
            }
            content.addEntity(ward)

            // ---- chart windows on an arc around the user, each turned to face the user
            PanelId.entries.forEach { id ->
                val panel = attachments.entity(id) ?: return@forEach
                val r = Math.toRadians(id.angleDeg.toDouble())
                val radius = if (id == PanelId.ONBOARDING) ARC_RADIUS - 0.15f else ARC_RADIUS
                panel.components.get<TransformComponent>()?.apply {
                    setPosition(Vector3((radius * sin(r)).toFloat(), if (id == PanelId.ONBOARDING) ARC_BOTTOM_Y - 0.05f else ARC_TOP_Y, (-radius * cos(r)).toFloat()))
                    setEulerAngles(EulerAngles(yaw = -id.angleDeg))
                }
                panel.enabled = id == PanelId.ONBOARDING
                content.addEntity(panel)
                scene.panels[id] = panel
            }
            scene.ready = true
        },
    )
}

@Composable
private fun BedLabel(p: WardPatient, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(14.dp))
            .backgroundMaterial(style = if (selected) Material.Thick else Material.Thin)
            .spatialHoverEffect()
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Bed ${p.bed}, early-warning score ${p.news2.total}" }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Bed ${p.bed}", style = PicoTheme.typography.labelLarge, color = PicoTheme.colorScheme.labelPrimary,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${p.news2.total}", style = PicoTheme.typography.labelMedium, color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(RiskColors.of(p.band)).padding(horizontal = 8.dp),
            )
        }
    }
}
