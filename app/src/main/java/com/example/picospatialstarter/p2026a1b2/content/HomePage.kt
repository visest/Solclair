package com.example.picospatialstarter.p2026a1b2.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.blindassist.adapter.pico.AndroidAudioFeedbackAdapter
import com.blindassist.adapter.pico.PicoEnhancementRenderer
import com.blindassist.adapter.pico.PicoSensingAdapter
import com.blindassist.contracts.Pose
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RiskLevel
import com.blindassist.contracts.TrackingHealth
import com.blindassist.contracts.Vec3
import com.blindassist.feature.enhancement.DefaultEnhancementPlanner
import com.blindassist.feature.feedback.DefaultFeedbackArbiter
import com.blindassist.feature.input.DefaultSensorInputNormalizer
import com.blindassist.feature.obstacle.DefaultObstaclePerceptionEngine
import com.blindassist.feature.pointing.DefaultPointingLocatorEngine
import com.blindassist.feature.recognition.DefaultRecognitionRouter
import com.blindassist.geometry.SpatialMath
import com.blindassist.orchestrator.AssistUiState
import com.blindassist.orchestrator.BlindAssistOrchestrator
import com.blindassist.testing.fakes.SimulatedPointingMode
import com.blindassist.testing.fakes.SimulatedRoomSensorInput
import com.blindassist.testing.fakes.StubRecognitionBackend
import com.pico.spatial.core.ecs.AnchorEntity
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.content.panelSize
import kotlin.math.roundToInt

/**
 * Full Space Mixed-Reality Stage entry for the Blind & Low-Vision Assist Prototype.
 * - Mounts 3D high-contrast obstacle contour overlays & pointing reticle via [PicoEnhancementRenderer].
 * - Mounts a SpatialUI-only floating control & telemetry HUD panel for emulator and device testing.
 */
@Composable
fun HomePage() {
    val context = LocalContext.current

    val simulatedInput = remember { SimulatedRoomSensorInput() }
    val picoSensing = remember { PicoSensingAdapter(context.applicationContext) }
    val renderer = remember { PicoEnhancementRenderer() }
    val audioOutput = remember { AndroidAudioFeedbackAdapter(context.applicationContext) }

    val orchestrator = remember {
        BlindAssistOrchestrator(
            inputNormalizer = DefaultSensorInputNormalizer(),
            obstacleEngine = DefaultObstaclePerceptionEngine(),
            enhancementPlanner = DefaultEnhancementPlanner(),
            pointingEngine = DefaultPointingLocatorEngine(dwellThresholdMs = 400L),
            recognitionRouter = DefaultRecognitionRouter(listOf(StubRecognitionBackend())),
            feedbackArbiter = DefaultFeedbackArbiter(audioOutput),
            sceneRenderer = renderer,
        )
    }

    var usePicoHardwareSource by remember { mutableStateOf(false) }
    var simPointingMode by remember { mutableStateOf(SimulatedPointingMode.OFF) }
    var simApproachActive by remember { mutableStateOf(false) }

    val uiState by orchestrator.uiState.collectAsState()

    LaunchedEffect(usePicoHardwareSource) {
        if (usePicoHardwareSource) {
            requestSpatialPermissionsIfNeeded(context)
            picoSensing.startSensors()
            orchestrator.start(this, picoSensing)
        } else {
            picoSensing.stopSensors()
            orchestrator.start(this, simulatedInput)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            orchestrator.stop()
            picoSensing.release()
            audioOutput.release()
        }
    }

    val hudPanelComponent = attachmentPanelComponent(size = panelSize(820.dp, 560.dp)) {
        PicoTheme {
            AssistHudPanel(
                state = uiState,
                usePicoSource = usePicoHardwareSource,
                simPointingMode = simPointingMode,
                simApproachActive = simApproachActive,
                onToggleSource = { usePicoHardwareSource = !usePicoHardwareSource },
                onToggleEnhancement = {
                    orchestrator.updateEnhancementConfig { it.copy(enabled = !it.enabled) }
                },
                onCycleContrast = { orchestrator.cycleContrastPreset() },
                onCycleSimPointing = {
                    val entries = SimulatedPointingMode.entries
                    val next = entries[(entries.indexOf(simPointingMode) + 1) % entries.size]
                    simPointingMode = next
                    simulatedInput.setPointingMode(next)
                },
                onToggleSimApproach = {
                    simApproachActive = !simApproachActive
                    simulatedInput.setCriticalApproach(simApproachActive)
                },
                onToggleMute = { orchestrator.setVoiceMuted(!uiState.voiceMuted) },
            )
        }
    }

    val cameraAnchor = remember { AnchorEntity(AnchorTarget.createCameraTarget()) }
    val hudAnchorEntity = remember { Entity() }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        update = { _, _ ->
            // Forward live HMD world pose to PICO sensing adapter
            val t = cameraAnchor.components[TransformComponent::class.java]
            if (t != null) {
                val p = t.position
                val q = t.quaternion
                picoSensing.updateHeadPose(
                    Pose(
                        position = Vec3(p.x, p.y, p.z),
                        rotation = Quat(q.x, q.y, q.z, q.w),
                    ),
                )
            }
        },
    ) { content, _ ->
        content.addEntity(cameraAnchor)
        content.addEntity(renderer.rootEntity)

        hudAnchorEntity.components[TransformComponent::class.java]?.setPosition(
            Vector3(0f, 1.18f, -1.20f),
        )
        hudAnchorEntity.components.set(hudPanelComponent)
        content.addEntity(hudAnchorEntity)
    }
}

@Composable
private fun AssistHudPanel(
    state: AssistUiState,
    usePicoSource: Boolean,
    simPointingMode: SimulatedPointingMode,
    simApproachActive: Boolean,
    onToggleSource: () -> Unit,
    onToggleEnhancement: () -> Unit,
    onCycleContrast: () -> Unit,
    onCycleSimPointing: () -> Unit,
    onToggleSimApproach: () -> Unit,
    onToggleMute: () -> Unit,
) {
    val colors = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    val riskColor = when (state.primaryHazard?.risk) {
        RiskLevel.CRITICAL -> colors.error
        RiskLevel.WARN -> colors.alert
        RiskLevel.UNKNOWN -> colors.alert
        else -> colors.passable
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.labelPrimary.copy(alpha = 0.88f), RoundedCornerShape(24.dp))
            .border(2.dp, colors.dividerLine, RoundedCornerShape(24.dp))
            .padding(24.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = "PICO MR 视障导盲与弱视增强原型",
                        style = typo.titleLarge,
                        color = colors.labelPrimaryLight,
                    )
                    Text(
                        text = "Full Space Stage (Mixed) · 数据源：${state.sourceName}",
                        style = typo.bodySmall,
                        color = colors.labelPrimaryLight.copy(alpha = 0.78f),
                    )
                }
                Text(
                    text = when (state.trackingHealth) {
                        TrackingHealth.TRACKING -> "追踪正常"
                        TrackingHealth.LIMITED -> "感知受限"
                        TrackingHealth.LOST -> "追踪丢失"
                    },
                    style = typo.labelLarge,
                    color = if (state.trackingHealth == TrackingHealth.TRACKING) colors.passable else colors.alert,
                )
            }

            // Telemetry card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.fillSecondary.copy(alpha = 0.30f), RoundedCornerShape(16.dp))
                    .border(2.dp, riskColor, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val primary = state.primaryHazard
                val hazardSummary = if (primary == null) {
                    "前方 4.5 米内暂无障碍物"
                } else if (primary.risk == RiskLevel.UNKNOWN) {
                    "风险状态：UNKNOWN · ${primary.label ?: "空间未就绪"}"
                } else {
                    val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
                    val dist = "${(primary.distanceM * 10f).roundToInt() / 10f}m"
                    val ttcStr = primary.ttcSec?.let { " · TTC ${(it * 10f).roundToInt() / 10f}s" } ?: ""
                    "[${primary.risk.name}] $dir $dist · ${primary.label ?: primary.semantic.displayNameZh}$ttcStr"
                }

                Text(
                    text = "主风险障碍：$hazardSummary",
                    style = typo.titleMedium,
                    color = riskColor,
                )

                val pointingText = state.pointingTarget?.let { target ->
                    val lockLabel = if (target.isLocked) "已锁定" else "稳定中(${target.dwellMs}ms)"
                    val modeLabel = if (target.requestTextOcr) "OCR读字" else "物体识别"
                    "$lockLabel · 目标：${target.targetLabelHint ?: target.targetId} · 模式：$modeLabel"
                } ?: "未检测到指向目标"

                Text(
                    text = "手指指向：$pointingText",
                    style = typo.bodyMedium,
                    color = colors.labelPrimaryLight,
                )

                Text(
                    text = "最新语音/识别：${state.lastAnnouncement}",
                    style = typo.bodyMedium,
                    color = colors.labelPrimaryLight,
                )

                Text(
                    text = "弱视轮廓：${if (state.enhancementConfig.enabled) "开启" else "关闭"}（${state.enhancementConfig.preset.displayNameZh}，当前 3D 实体 ${state.drawCommandCount} 个）· 识别引擎：Stub占位",
                    style = typo.bodySmall,
                    color = colors.labelPrimaryLight.copy(alpha = 0.78f),
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            // Controls row 1: Source + Enhancement + Contrast
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(onClick = onToggleSource, modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (usePicoSource) "切回模拟场景" else "切到 PICO 实机感知",
                        style = typo.labelLarge,
                    )
                }
                Button(onClick = onToggleEnhancement, modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.enhancementConfig.enabled) "关闭轮廓增强" else "开启轮廓增强",
                        style = typo.labelLarge,
                    )
                }
                Button(onClick = onCycleContrast, modifier = Modifier.weight(1f)) {
                    Text(
                        text = "配色：${state.enhancementConfig.preset.displayNameZh}",
                        style = typo.labelLarge,
                    )
                }
            }

            // Controls row 2: Simulator triggers + Mute
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(onClick = onCycleSimPointing, modifier = Modifier.weight(1f)) {
                    Text(
                        text = simPointingMode.labelZh,
                        style = typo.labelLarge,
                    )
                }
                Button(onClick = onToggleSimApproach, modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (simApproachActive) "停止障碍逼近" else "模拟高危障碍逼近",
                        style = typo.labelLarge,
                    )
                }
                Button(onClick = onToggleMute, modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.voiceMuted) "取消语音静音" else "语音静音",
                        style = typo.labelLarge,
                    )
                }
            }
        }
    }
}

private fun requestSpatialPermissionsIfNeeded(context: Context) {
    val activity = context.findActivity() ?: return
    val needed = listOf(
        PicoSensingAdapter.PERMISSION_SPATIAL_DATA,
        PicoSensingAdapter.PERMISSION_HAND_TRACKING,
    ).filter {
        ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
    }
    if (needed.isNotEmpty()) {
        ActivityCompat.requestPermissions(activity, needed.toTypedArray(), 2026)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
