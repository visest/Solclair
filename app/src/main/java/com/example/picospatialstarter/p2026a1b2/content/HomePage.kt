package com.example.picospatialstarter.p2026a1b2.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.blindassist.adapter.ai.AndroidRenderedSimSensorInput
import com.blindassist.adapter.ai.CloudVlmConfig
import com.blindassist.adapter.ai.ImageFrameBitmapConverter
import com.blindassist.adapter.ai.MlKitOfflineChineseOcrBackend
import com.blindassist.adapter.ai.OfflineSceneObjectBackend
import com.blindassist.adapter.ai.OpenAiCompatibleCloudVlmBackend
import com.blindassist.adapter.pico.AndroidAudioFeedbackAdapter
import com.blindassist.adapter.pico.PeripheralLedArrayTelemetryAdapter
import com.blindassist.adapter.pico.PicoEnhancementRenderer
import com.blindassist.adapter.pico.PicoSensingAdapter
import com.blindassist.contracts.ControllerMode
import com.blindassist.contracts.HapticTarget
import com.blindassist.contracts.LightPerceptionGrid
import com.blindassist.contracts.Pose
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.Quat
import com.blindassist.contracts.RecognitionMode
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
import com.blindassist.testing.fakes.SimulatedImageQuality
import com.blindassist.testing.fakes.SimulatedPointingMode
import com.blindassist.testing.fakes.SimulatedRoomSensorInput
import com.pico.spatial.core.ecs.AnchorEntity
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.anchor.AnchorTarget
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.attachmentPanelComponent
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.ui.platform.HandController
import com.pico.spatial.ui.platform.HandControllerHapticType
import com.pico.spatial.ui.platform.LocalHandControllerHaptic
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Full Space Mixed-Reality Stage entry for the Blind & Low-Vision Assist System.
 * - Mounts 3D real-mesh surface wireframes (Path B), planar target frames, obstacle contours,
 *   pointing reticle, and 3D ObjectAudioComponent positional radar beacon.
 * - Bridges directional controller haptic pulses (`LocalHandControllerHaptic`) and external
 *   5x3 LED array packets (`PeripheralLedArrayTelemetryAdapter`).
 * - Renders a strictly SpatialUI-compliant two-zone MR console with live Sobel electronic magnifier
 *   and 5x3 high-luminance light-perception block matrix.
 */
@Composable
fun HomePage() {
    val context = LocalContext.current
    val handControllerHaptic = LocalHandControllerHaptic.current
    val launchPreset = remember(context) {
        context.findActivity()?.intent?.getStringExtra("blind_assist_preset").orEmpty()
    }
    val startWithOcrAndLed = launchPreset == "ocr_led"

    var usePicoHardwareSource by remember { mutableStateOf(false) }
    var simPointingMode by remember {
        mutableStateOf(
            if (startWithOcrAndLed) SimulatedPointingMode.POINT_TEXT_OCR else SimulatedPointingMode.OFF,
        )
    }
    var simControllerMode by remember { mutableStateOf(ControllerMode.DUAL) }
    var simApproachActive by remember { mutableStateOf(false) }
    var simImageQuality by remember { mutableStateOf(SimulatedImageQuality.NORMAL) }

    val simulatedInput = remember {
        SimulatedRoomSensorInput().apply {
            setControllerMode(ControllerMode.DUAL)
            if (startWithOcrAndLed) {
                setPointingMode(SimulatedPointingMode.POINT_TEXT_OCR)
            }
        }
    }
    val renderedSimInput = remember {
        AndroidRenderedSimSensorInput(simulatedInput) {
            simImageQuality == SimulatedImageQuality.NORMAL
        }
    }
    val renderer = remember { PicoEnhancementRenderer() }
    val picoSensing = remember {
        PicoSensingAdapter(context.applicationContext).apply {
            meshAnchorListener = renderer
        }
    }
    val audioOutput = remember { AndroidAudioFeedbackAdapter(context.applicationContext) }
    val ledArrayOutput = remember { PeripheralLedArrayTelemetryAdapter() }

    val mlKitOcrBackend = remember { MlKitOfflineChineseOcrBackend() }
    val offlineObjectBackend = remember { OfflineSceneObjectBackend() }
    val cloudVlmBackend = remember {
        OpenAiCompatibleCloudVlmBackend(CloudVlmConfig.loadOptional(context.applicationContext))
    }

    val orchestrator = remember {
        BlindAssistOrchestrator(
            inputNormalizer = DefaultSensorInputNormalizer(),
            obstacleEngine = DefaultObstaclePerceptionEngine(),
            enhancementPlanner = DefaultEnhancementPlanner(),
            pointingEngine = DefaultPointingLocatorEngine(dwellThresholdMs = 400L),
            recognitionRouter = DefaultRecognitionRouter(
                listOf(cloudVlmBackend, mlKitOcrBackend, offlineObjectBackend),
            ),
            feedbackArbiter = DefaultFeedbackArbiter(audioOutput),
            sceneRenderer = renderer,
            privacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY,
            peripheralLightArray = ledArrayOutput,
        ).also { orch ->
            if (startWithOcrAndLed) {
                orch.updateEnhancementConfig { it.copy(enableLightPerceptionBlocks = true) }
            }
        }
    }

    // Bind Compose controller haptic service to the feedback output adapter
    DisposableEffect(handControllerHaptic, audioOutput) {
        audioOutput.hapticHandler = { pulse ->
            val hapticType = HandControllerHapticType(
                level = pulse.level,
                frequency = pulse.frequencyHz,
                duration = pulse.durationMs,
            )
            when (pulse.target) {
                HapticTarget.LEFT -> handControllerHaptic.feedback(
                    type = hapticType,
                    handController = HandController.Left,
                )
                HapticTarget.RIGHT -> handControllerHaptic.feedback(
                    type = hapticType,
                    handController = HandController.Right,
                )
                HapticTarget.BOTH -> {
                    handControllerHaptic.feedback(
                        type = hapticType,
                        handController = HandController.Left,
                    )
                    handControllerHaptic.feedback(
                        type = hapticType,
                        handController = HandController.Right,
                    )
                }
            }
        }
        onDispose {
            audioOutput.hapticHandler = null
        }
    }

    val uiState by orchestrator.uiState.collectAsState()

    // Safe 3 Hz slow pulse phase (166 ms half-cycle) for CRITICAL ultra-low-vision blocks
    var slowPulseBrightPhase by remember { mutableStateOf(true) }
    LaunchedEffect(uiState.enhancementConfig.enableLightPerceptionBlocks) {
        if (!uiState.enhancementConfig.enableLightPerceptionBlocks) {
            slowPulseBrightPhase = true
            return@LaunchedEffect
        }
        while (true) {
            delay(166L)
            slowPulseBrightPhase = !slowPulseBrightPhase
        }
    }

    LaunchedEffect(usePicoHardwareSource) {
        if (usePicoHardwareSource) {
            requestSpatialPermissionsIfNeeded(context)
            picoSensing.startSensors()
            orchestrator.start(this, picoSensing)
        } else {
            picoSensing.stopSensors()
            orchestrator.start(this, renderedSimInput)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            orchestrator.stop()
            picoSensing.release()
            renderer.release()
            audioOutput.release()
            mlKitOcrBackend.close()
        }
    }

    val magnifierBitmap: ImageBitmap? = remember(uiState.magnifierFrame) {
        uiState.magnifierFrame?.let { frame ->
            ImageFrameBitmapConverter.toBitmap(frame).asImageBitmap()
        }
    }

    val hudPanelComponent = attachmentPanelComponent(size = panelSize(1080.dp, 620.dp)) {
        PicoTheme {
            AssistSpatialConsole(
                state = uiState,
                magnifierBitmap = magnifierBitmap,
                slowPulseBrightPhase = slowPulseBrightPhase,
                usePicoSource = usePicoHardwareSource,
                simPointingMode = simPointingMode,
                simControllerMode = simControllerMode,
                simApproachActive = simApproachActive,
                simImageQuality = simImageQuality,
                cloudConfigured = cloudVlmBackend.config.isConfigured,
                onToggleSource = { usePicoHardwareSource = !usePicoHardwareSource },
                onToggleContours = {
                    orchestrator.updateEnhancementConfig { it.copy(enabled = !it.enabled) }
                },
                onToggleMagnifier = { orchestrator.toggleMagnifierViewport() },
                onToggleLightBlocks = { orchestrator.toggleLightPerceptionMode() },
                onCycleContrast = { orchestrator.cycleContrastPreset() },
                onToggleRecognitionMode = {
                    val next = if (uiState.recognitionMode == RecognitionMode.OFFLINE_ONLY) {
                        RecognitionMode.HYBRID_CLOUD
                    } else {
                        RecognitionMode.OFFLINE_ONLY
                    }
                    orchestrator.setRecognitionMode(next)
                },
                onToggleMute = { orchestrator.setVoiceMuted(!uiState.voiceMuted) },
                onCycleSimPointing = {
                    val entries = SimulatedPointingMode.entries
                    val next = entries[(entries.indexOf(simPointingMode) + 1) % entries.size]
                    simPointingMode = next
                    simulatedInput.setPointingMode(next)
                },
                onCycleSimController = {
                    simulatedInput.cycleControllerMode()
                    simControllerMode = simulatedInput.getControllerMode()
                },
                onToggleSimApproach = {
                    simApproachActive = !simApproachActive
                    simulatedInput.setCriticalApproach(simApproachActive)
                },
                onCycleSimQuality = {
                    val entries = SimulatedImageQuality.entries
                    val next = entries[(entries.indexOf(simImageQuality) + 1) % entries.size]
                    simImageQuality = next
                    simulatedInput.setImageQuality(next)
                },
            )
        }
    }

    val cameraAnchor = remember { AnchorEntity(AnchorTarget.createCameraTarget()) }
    val hudAnchorEntity = remember { Entity() }

    SpatialView(
        modifier = Modifier.fillMaxSize(),
        update = { _, _ ->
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
        content.addEntity(audioOutput.audioBeaconEntity)
        audioOutput.attachSpatialAudioBeacon()

        hudAnchorEntity.components[TransformComponent::class.java]?.setPosition(
            Vector3(0f, 1.14f, -1.24f),
        )
        hudAnchorEntity.components.set(hudPanelComponent)
        content.addEntity(hudAnchorEntity)
    }
}

@Composable
private fun AssistSpatialConsole(
    state: AssistUiState,
    magnifierBitmap: ImageBitmap?,
    slowPulseBrightPhase: Boolean,
    usePicoSource: Boolean,
    simPointingMode: SimulatedPointingMode,
    simControllerMode: ControllerMode,
    simApproachActive: Boolean,
    simImageQuality: SimulatedImageQuality,
    cloudConfigured: Boolean,
    onToggleSource: () -> Unit,
    onToggleContours: () -> Unit,
    onToggleMagnifier: () -> Unit,
    onToggleLightBlocks: () -> Unit,
    onCycleContrast: () -> Unit,
    onToggleRecognitionMode: () -> Unit,
    onToggleMute: () -> Unit,
    onCycleSimPointing: () -> Unit,
    onCycleSimController: () -> Unit,
    onToggleSimApproach: () -> Unit,
    onCycleSimQuality: () -> Unit,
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
            .padding(20.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // LEFT ZONE (60%): Telemetry, Haptics, OCR Readout & Controls
            Column(
                modifier = Modifier
                    .weight(0.60f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "PICO MR 视障导盲与多级弱视增强系统",
                            style = typo.titleMedium,
                            color = colors.labelPrimaryLight,
                        )
                        Text(
                            text = "数据源：${state.sourceName} · 交互：${state.controllerMode.displayNameZh} / ${state.pointingSource.displayNameZh}",
                            style = typo.bodySmall,
                            color = colors.labelPrimaryLight.copy(alpha = 0.78f),
                        )
                    }
                    Text(
                        text = when (state.trackingHealth) {
                            TrackingHealth.TRACKING -> "空间追踪正常"
                            TrackingHealth.LIMITED -> "感知受限"
                            TrackingHealth.LOST -> "追踪丢失(安全静默)"
                        },
                        style = typo.labelLarge,
                        color = if (state.trackingHealth == TrackingHealth.TRACKING) colors.passable else colors.alert,
                    )
                }

                // Telemetry & Directional Haptic Card
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.fillSecondary.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .border(2.dp, riskColor, RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val primary = state.primaryHazard
                    val hazardSummary = when {
                        !state.hasFreshEnvironmentFrame -> "空间扫描未就绪，请谨慎缓行"
                        primary == null -> "前方 4.5m 内无风险障碍"
                        primary.risk == RiskLevel.UNKNOWN -> "风险状态：UNKNOWN · ${primary.label ?: "空间未就绪"}"
                        else -> {
                            val dir = SpatialMath.describeDirectionZh(primary.azimuthDeg)
                            val dist = "${(primary.distanceM * 10f).roundToInt() / 10f}m"
                            val ttcStr = primary.ttcSec?.let { " · TTC ${(it * 10f).roundToInt() / 10f}s" } ?: ""
                            "[${primary.risk.name}] $dir $dist · ${primary.label ?: primary.semantic.displayNameZh}$ttcStr"
                        }
                    }

                    Text(
                        text = "避障感知：$hazardSummary",
                        style = typo.titleSmall,
                        color = riskColor,
                    )

                    val hap = state.hapticTelemetry
                    val hapActive = hap.leftLevel > 0 || hap.rightLevel > 0
                    Text(
                        text = "手柄触觉脉冲：左 L=${hap.leftLevel} | ${hap.patternLabel}(${hap.frequencyHz}Hz/${hap.durationMs}ms) | 右 R=${hap.rightLevel}",
                        style = typo.bodySmall,
                        color = if (hapActive) colors.alert else colors.labelPrimaryLight.copy(alpha = 0.82f),
                    )

                    val pointingText = state.pointingTarget?.let { target ->
                        val lockLabel = if (target.isLocked) "已锁定" else "驻留(${target.dwellMs}ms)"
                        val modeLabel = if (target.requestTextOcr) "OCR读字" else "识物"
                        "$lockLabel · ${target.targetLabelHint ?: target.targetId} · $modeLabel"
                    } ?: "未指向目标（裸手驻留/捏合，或手柄扳机/侧握键即按即识）"

                    Text(
                        text = "指向状态：$pointingText",
                        style = typo.bodySmall,
                        color = colors.labelPrimaryLight,
                    )

                    val backendBadge = state.lastRecognition?.backendId ?: "待触发"
                    val recognitionSummary = state.lastRecognition?.summaryText ?: "指向物体或文字标签后自动识别"
                    Text(
                        text = "指向识别 [$backendBadge]：$recognitionSummary",
                        style = typo.bodyMedium,
                        color = colors.labelPrimaryLight,
                    )
                    Text(
                        text = "实时播报：${state.lastAnnouncement}",
                        style = typo.bodySmall,
                        color = colors.labelPrimaryLight.copy(alpha = 0.80f),
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // Row 1: Visual Assist Modes
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = onToggleSource, modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (usePicoSource) "切回模拟" else "PICO实机",
                            style = typo.labelMedium,
                        )
                    }
                    Button(onClick = onToggleContours, modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.enhancementConfig.enabled) "3D轮廓:开" else "3D轮廓:关",
                            style = typo.labelMedium,
                        )
                    }
                    Button(onClick = onToggleMagnifier, modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.enhancementConfig.enableMagnifierViewport) "放大窗:开" else "放大窗:关",
                            style = typo.labelMedium,
                        )
                    }
                    Button(onClick = onToggleLightBlocks, modifier = Modifier.weight(1.15f)) {
                        Text(
                            text = if (state.enhancementConfig.enableLightPerceptionBlocks) "微光LED:开" else "微光LED:关",
                            style = typo.labelMedium,
                        )
                    }
                }

                // Row 2: Contrast, AI Offline/Cloud Mode, Audio Mute
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = onCycleContrast, modifier = Modifier.weight(1f)) {
                        Text(
                            text = "配色:${state.enhancementConfig.preset.displayNameZh}",
                            style = typo.labelMedium,
                        )
                    }
                    Button(onClick = onToggleRecognitionMode, modifier = Modifier.weight(1.25f)) {
                        val cloudTag = if (cloudConfigured) "云已配" else "无密钥自动回退"
                        val modeLabel = if (state.recognitionMode == RecognitionMode.OFFLINE_ONLY) {
                            "AI:纯离线MLKit"
                        } else {
                            "AI:云增强($cloudTag)"
                        }
                        Text(text = modeLabel, style = typo.labelMedium)
                    }
                    Button(onClick = onToggleMute, modifier = Modifier.weight(0.85f)) {
                        Text(
                            text = if (state.voiceMuted) "语音:静音" else "语音:开启",
                            style = typo.labelMedium,
                        )
                    }
                }

                // Row 3: Simulator End-to-End Validation Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(onClick = onCycleSimPointing, modifier = Modifier.weight(1.15f)) {
                        Text(text = simPointingMode.labelZh, style = typo.labelMedium)
                    }
                    Button(onClick = onCycleSimController, modifier = Modifier.weight(1f)) {
                        val shortCtrl = when (simControllerMode) {
                            ControllerMode.NONE -> "模拟:裸手"
                            ControllerMode.DUAL -> "模拟:双手柄"
                            else -> "模拟:单手柄"
                        }
                        Text(text = shortCtrl, style = typo.labelMedium)
                    }
                    Button(onClick = onToggleSimApproach, modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (simApproachActive) "停止逼近" else "高危逼近",
                            style = typo.labelMedium,
                        )
                    }
                    Button(onClick = onCycleSimQuality, modifier = Modifier.weight(0.95f)) {
                        val qLabel = when (simImageQuality) {
                            SimulatedImageQuality.NORMAL -> "画质:正常"
                            SimulatedImageQuality.GLARE -> "画质:强反光"
                            SimulatedImageQuality.BLURRY -> "画质:模糊"
                        }
                        Text(text = qLabel, style = typo.labelMedium)
                    }
                }
            }

            // RIGHT ZONE (40%): Localized Sobel Electronic Magnifier + 5x3 Light-Perception LED Matrix
            Column(
                modifier = Modifier
                    .weight(0.40f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 1. Localized Sobel Edge-Enhanced Electronic Magnifier
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.54f)
                        .background(colors.fillSecondary.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .border(1.dp, colors.dividerLine, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "局部边缘强化电子放大窗 (Sobel防眩晕局部视窗)",
                        style = typo.labelMedium,
                        color = colors.labelPrimaryLight,
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.labelPrimary),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (magnifierBitmap != null && state.enhancementConfig.enableMagnifierViewport && state.enhancementConfig.enabled) {
                            Image(
                                bitmap = magnifierBitmap,
                                contentDescription = "局部边缘强化放大画面",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = if (!state.enhancementConfig.enabled || !state.enhancementConfig.enableMagnifierViewport) {
                                    "局部电子放大窗已关闭"
                                } else {
                                    "等待相机/模拟画面输入..."
                                },
                                style = typo.bodySmall,
                                color = colors.labelPrimaryLight.copy(alpha = 0.72f),
                            )
                        }
                    }
                }

                // 2. 5x3 Ultra-Low-Vision Light-Perception Block Matrix & External LED Array Mirror
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.46f)
                        .background(colors.fillSecondary.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                        .border(1.dp, colors.dividerLine, RoundedCornerShape(14.dp))
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "微光色块标定 / 5×3 外接LED阵列镜像",
                            style = typo.labelMedium,
                            color = colors.labelPrimaryLight,
                        )
                        Text(
                            text = if (state.enhancementConfig.enableLightPerceptionBlocks) "3Hz安全慢闪" else "待机",
                            style = typo.bodySmall,
                            color = if (state.enhancementConfig.enableLightPerceptionBlocks) colors.passable else colors.labelPrimaryLight.copy(alpha = 0.65f),
                        )
                    }

                    LightPerceptionMatrixView(
                        grid = state.lightPerceptionGrid,
                        enabled = state.enhancementConfig.enableLightPerceptionBlocks,
                        brightPhase = slowPulseBrightPhase,
                    )
                }
            }
        }
    }
}

@Composable
private fun LightPerceptionMatrixView(
    grid: LightPerceptionGrid?,
    enabled: Boolean,
    brightPhase: Boolean,
) {
    val colors = PicoTheme.colorScheme
    val typo = PicoTheme.typography

    if (!enabled) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.labelPrimary.copy(alpha = 0.92f), RoundedCornerShape(10.dp))
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "面向微弱光感人群：开启“微光LED”后，以 5×3 高亮区块标定左/前/右与上/中/地面障碍，并同步输出 17 字节外接 LED 阵列协议帧。",
                style = typo.bodySmall,
                color = colors.labelPrimaryLight.copy(alpha = 0.74f),
            )
        }
        return
    }

    val rowLabels = listOf("上方", "躯干", "地面")
    val colLabels = listOf("左远", "左前", "正前", "右前", "右远")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.labelPrimary.copy(alpha = 0.96f), RoundedCornerShape(10.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        for (row in 0 until 3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = rowLabels[row],
                    style = typo.bodySmall,
                    color = colors.labelPrimaryLight.copy(alpha = 0.70f),
                    modifier = Modifier.width(34.dp),
                )
                for (col in 0 until 5) {
                    val cell = grid?.cellAt(col, row)
                    val lum = cell?.luminance ?: 0f
                    val pulsing = cell?.pulseSlow3Hz == true
                    val effectiveAlpha = when {
                        lum <= 0.01f -> 0.06f
                        pulsing -> if (brightPhase) 1.0f else 0.28f
                        else -> lum.coerceIn(0.45f, 0.92f)
                    }
                    val blockColor = when (cell?.risk) {
                        RiskLevel.CRITICAL -> colors.labelPrimaryLight.copy(alpha = effectiveAlpha)
                        RiskLevel.WARN -> colors.alert.copy(alpha = effectiveAlpha)
                        else -> colors.fillSecondary.copy(alpha = 0.12f)
                    }
                    val borderColor = when (cell?.risk) {
                        RiskLevel.CRITICAL -> colors.error
                        RiskLevel.WARN -> colors.alert
                        else -> colors.dividerLine.copy(alpha = 0.35f)
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .background(blockColor, RoundedCornerShape(6.dp))
                            .border(1.dp, borderColor, RoundedCornerShape(6.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (row == 1 || lum > 0.01f) {
                            Text(
                                text = colLabels[col],
                                style = typo.bodySmall,
                                color = if (lum > 0.5f && (!pulsing || brightPhase)) {
                                    colors.labelPrimary
                                } else {
                                    colors.labelPrimaryLight.copy(alpha = 0.55f)
                                },
                            )
                        }
                    }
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
        PicoSensingAdapter.PERMISSION_CAMERA,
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
