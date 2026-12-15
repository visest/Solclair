import ARKit
import SceneKit
import SwiftUI
import BlindAssistShared

private enum PadTesterTab: Int, CaseIterable {
    case vision = 0
    case amap = 1
    case debug = 2

    var labelZh: String {
        switch self {
        case .vision: return "画面检视"
        case .amap: return "高德导航"
        case .debug: return "语音与调优"
        }
    }
}

private enum AppleLiquidDropletTone {
    case neutralFrost
    case dawnGoldActive
    case skyMintActive
    case coralAlert
}

/// Genuine Apple Optical Water-Droplet Liquid Glass modifier using `.ultraThinMaterial` + clear crystal
/// meniscus sheen + double specular refractive bevel (never opaque dark navy cards).
private struct OpticalLiquidGlassModifier: ViewModifier {
    let cornerRadius: CGFloat
    let tone: AppleLiquidDropletTone
    let borderWidth: CGFloat

    func body(content: Content) -> some View {
        content
            .background(.ultraThinMaterial)
            .background(bodyGradient)
            .overlay(alignment: .top) {
                RoundedRectangle(cornerRadius: cornerRadius)
                    .fill(
                        LinearGradient(
                            colors: [Color.white.opacity(0.46), Color.white.opacity(0.10), .clear],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    .frame(height: max(12, cornerRadius * 0.95))
                    .allowsHitTesting(false)
            }
            .overlay {
                RoundedRectangle(cornerRadius: cornerRadius)
                    .stroke(rimGradient, lineWidth: borderWidth)
                    .allowsHitTesting(false)
            }
            .overlay {
                RoundedRectangle(cornerRadius: max(2, cornerRadius - 2.2))
                    .inset(by: 2.2)
                    .stroke(Color.white.opacity(0.24), lineWidth: 0.8)
                    .allowsHitTesting(false)
            }
            .clipShape(RoundedRectangle(cornerRadius: cornerRadius))
            .shadow(color: Color.black.opacity(0.16), radius: 12, x: 0, y: 5)
    }

    private var bodyGradient: LinearGradient {
        switch tone {
        case .neutralFrost:
            return LinearGradient(
                colors: [
                    Color.white.opacity(0.24),
                    Color(red: 0.91, green: 0.95, blue: 1.0).opacity(0.12),
                    Color.white.opacity(0.18)
                ],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        case .dawnGoldActive:
            return LinearGradient(
                colors: [
                    Color(red: 1.0, green: 0.91, blue: 0.70).opacity(0.46),
                    Color(red: 1.0, green: 0.78, blue: 0.45).opacity(0.28)
                ],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        case .skyMintActive:
            return LinearGradient(
                colors: [
                    Color(red: 0.48, green: 0.97, blue: 0.88).opacity(0.40),
                    Color(red: 0.22, green: 0.87, blue: 0.77).opacity(0.24)
                ],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        case .coralAlert:
            return LinearGradient(
                colors: [
                    Color(red: 1.0, green: 0.60, blue: 0.68).opacity(0.44),
                    Color(red: 1.0, green: 0.39, blue: 0.51).opacity(0.28)
                ],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        }
    }

    private var rimGradient: LinearGradient {
        switch tone {
        case .dawnGoldActive:
            return LinearGradient(
                colors: [.white.opacity(0.96), Color(red: 1.0, green: 0.88, blue: 0.62).opacity(0.84), .white.opacity(0.88)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        case .skyMintActive:
            return LinearGradient(
                colors: [.white.opacity(0.96), Color(red: 0.52, green: 0.97, blue: 0.89).opacity(0.82), .white.opacity(0.88)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        case .coralAlert:
            return LinearGradient(
                colors: [.white.opacity(0.96), Color(red: 1.0, green: 0.60, blue: 0.68).opacity(0.86), .white.opacity(0.88)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        case .neutralFrost:
            return LinearGradient(
                colors: [.white.opacity(0.92), Color(red: 1.0, green: 0.95, blue: 0.86).opacity(0.50), Color(red: 0.74, green: 0.93, blue: 1.0).opacity(0.78)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        }
    }
}

private extension View {
    func opticalLiquidGlass(
        cornerRadius: CGFloat = 24,
        tone: AppleLiquidDropletTone = .neutralFrost,
        borderWidth: CGFloat = 1.4
    ) -> some View {
        modifier(OpticalLiquidGlassModifier(cornerRadius: cornerRadius, tone: tone, borderWidth: borderWidth))
    }
}

struct PadAssistMainView: View {
    @StateObject private var vm = PadAssistViewModel()
    @State private var tapOcrMode: Bool = true
    @State private var activeTab: PadTesterTab = .vision

    private var currentTier: AssistUserTier {
        vm.uiState?.userTier ?? .sighted
    }

    private var isFoamBlockMode: Bool {
        currentTier == .lowVision || currentTier == .severeDark
    }

    private var backgroundDarkenAlpha: Double {
        if currentTier == .severeDark || vm.uiState?.viewerMode == .severeDarkIsolation {
            return min(max(Double(vm.uiState?.enhancementConfig.backgroundDimAlpha ?? 0.88), 0.85), 0.94)
        } else if currentTier == .lowVision {
            return 0.74
        } else {
            return 0.0
        }
    }

    private var showTesterDrawer: Bool {
        !isFoamBlockMode && vm.drawerExpanded
    }

    var body: some View {
        ZStack {
            // 1. Full-Bleed Spatial Stage + Safe Corridor + Curb Elevation + Brackets / Regular Cloud-Foam Blocks
            fullBleedSpatialStage
                .ignoresSafeArea()
                .contentShape(Rectangle())
                // Eyes-free double-tap anywhere on screen triggers immediate Push-To-Talk voice command
                .onTapGesture(count: 2) {
                    vm.triggerVoicePushToTalk(source: .screenPtt)
                }

            // 2. Scheme 1 Optical Water-Droplet HUD Layer
            VStack(spacing: 0) {
                scheme1TopDynamicCapsule
                    .padding(.horizontal, 20)
                    .padding(.top, 12)

                Spacer()

                HStack(alignment: .center, spacing: 16) {
                    if shouldShowPointingCallout {
                        pointingMagnifierCalloutCard
                            .frame(maxWidth: 400)
                    }

                    Spacer()

                    if showTesterDrawer {
                        opticalTesterDrawer
                            .frame(width: 396, height: 500)
                            .transition(.move(edge: .trailing).combined(with: .opacity))
                    }
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 10)

                Spacer()

                scheme1WaterDropletDock
                    .padding(.horizontal, 18)
                    .padding(.bottom, 14)
            }

            if vm.fullScreenLightVisor {
                FullScreenLightVisorOverlay(
                    grid: vm.uiState?.lightPerceptionGrid,
                    brightPhase: vm.slowPulseBrightPhase,
                    announcement: vm.uiState?.lastRecognition?.summaryText ?? vm.uiState?.lastAnnouncement ?? "",
                    onExit: { vm.toggleFullScreenLightVisor() }
                )
            }
        }
        .animation(.easeInOut(duration: 0.22), value: showTesterDrawer)
        .sheet(isPresented: $vm.showCloudSettings) {
            CloudAndAmapSettingsSheet(vm: vm)
        }
        .onDisappear {
            vm.shutdown()
        }
    }

    private var shouldShowPointingCallout: Bool {
        vm.uiState?.pointingTarget != nil ||
            (vm.videoAutoPointAtSign && vm.uiState?.lastRecognition?.isError == false)
    }

    // MARK: - Full-Bleed Spatial Stage

    private var fullBleedSpatialStage: some View {
        ZStack {
            if vm.useLiveARKit {
                ARKitPreviewView(session: vm.arAdapter.session) { normalizedPt in
                    vm.handleArScreenTap(normalizedPoint: normalizedPt, requestOcr: tapOcrMode)
                }
            } else if let camImg = vm.cameraFrameImage {
                GeometryReader { geo in
                    Image(uiImage: camImg)
                        .resizable()
                        .scaledToFill()
                        .frame(width: geo.size.width, height: geo.size.height)
                        .clipped()
                }
            } else {
                LinearGradient(
                    colors: [Color(red: 0.14, green: 0.16, blue: 0.20), Color(red: 0.06, green: 0.07, blue: 0.09)],
                    startPoint: .top,
                    endPoint: .bottom
                )
            }

            // Darken non-essential surroundings in Low-Vision Foam (74%) & Severe Dark (88-92%) BEFORE foreground foam blocks
            if backgroundDarkenAlpha > 0.01 {
                Color(red: 0.024, green: 0.039, blue: 0.074)
                    .opacity(backgroundDarkenAlpha)
                    .allowsHitTesting(false)
            }

            // Translucent Safe Walkable Corridor Carpet + Ground Elevation Warning Strips
            if vm.uiState?.trackingHealth != .lost {
                WalkwayAndElevationSwiftOverlay(
                    walkableOverlay: vm.uiState?.walkableOverlay,
                    elevationMarkers: vm.uiState?.elevationMarkers ?? [],
                    boostForDarkenedScene: isFoamBlockMode
                )
                .allowsHitTesting(false)
            }

            // 3D Projected Obstacles: Regular Cloud-Foam Blocks (Low-Vision) vs Clean Corner-Brackets (Sighted)
            ProjectedTargetsSwiftOverlay(
                commands: vm.drawCommands,
                cameraTransform: vm.useLiveARKit ? vm.arAdapter.session.currentFrame?.camera.transform : nil,
                isFoamBlockMode: isFoamBlockMode,
                breathPhaseRad: vm.foamBreathPhaseRad
            )
            .allowsHitTesting(false)

            // 2D Traffic Signals & Safety Signs: Regular Cloud-Foam Blocks vs Clean Corner-Brackets
            if let detections = vm.uiState?.salient2DDetections, (!detections.isEmpty || vm.uiState?.pointingTarget != nil) {
                Salient2DSwiftOverlay(
                    detections: detections,
                    pointingRoi: vm.uiState?.pointingTarget?.roi,
                    isFoamBlockMode: isFoamBlockMode,
                    breathPhaseRad: vm.foamBreathPhaseRad
                )
                .allowsHitTesting(false)
            }
        }
    }

    // MARK: - Scheme 1 Top Dynamic Optical Liquid Glass Capsule

    private var scheme1TopDynamicCapsule: some View {
        let primary = vm.uiState?.primaryHazard
        let topSign = vm.uiState?.salient2DDetections.first
        let nav = vm.uiState?.navigationTelemetry
        let navActive = nav?.state == .amapRouting || nav?.state == .simulatedRouting
        let voiceState = vm.uiState?.voiceTelemetry.state ?? .wakeArmed
        let voiceListening = (voiceState == .pttActive || voiceState == .commandWindow)
        let lastVoiceAction = vm.uiState?.voiceTelemetry.lastActionSummaryZh

        let centerText: String = {
            switch currentTier {
            case .lowVision, .severeDark:
                if let h = primary {
                    let dir = SpatialMath.shared.describeDirectionZh(azimuthDeg: h.azimuthDeg)
                    return String(format: "✦ %@ %.1fm %@", dir, h.distanceM, h.label ?? h.semantic.displayNameZh)
                }
                if let s = topSign {
                    let d = s.estimatedDistanceM.map { String(format: " %.1fm", $0.floatValue) } ?? ""
                    return "✦ \(s.category.displayNameZh)\(d)"
                }
                if let w = vm.uiState?.walkableOverlay, w.isVisible {
                    return String(format: "✦ 安全步道畅通 %.1fm", w.safeClearanceM)
                }
                return "✦ 规则云雾高明度增强中"

            case .totallyBlind:
                let pitch = primary.map {
                    Int(FeedbackEvent.SpatialBeep.Companion.shared.defaultPitchForDistance(distanceM: $0.distanceM, risk: $0.risk))
                } ?? 440
                let lLv = Int(vm.uiState?.hapticTelemetry.leftLevel ?? 0)
                let rLv = Int(vm.uiState?.hapticTelemetry.rightLevel ?? 0)
                return "♪ 声呐 \(pitch)Hz · 触觉 L\(lLv)/R\(rLv) · “\(vm.uiState?.lastAnnouncement ?? "就绪")”"

            default:
                if let rf = vm.uiState?.rangefinder, rf.enabled,
                   let s = rf.slantDistanceM?.floatValue,
                   let c = rf.horizontalClearanceM?.floatValue {
                    if let span = rf.measuredSpanM?.floatValue {
                        let ok = rf.isSpanPassable?.boolValue == true
                        return String(format: "测距 %.2f m · 净空 %.1f m · 净宽 %.2f m(%@)", s, c, span, ok ? "可通行" : "窄道")
                    }
                    return String(format: "测距 %.2f m · 净空 %.1f m", s, c)
                }
                return "空间感知 · \(vm.uiState?.sourceName ?? vm.sourceMode.labelZh)"
            }
        }()

        return HStack(spacing: 14) {
            HStack(spacing: 6) {
                Circle()
                    .fill(Color(red: 1.0, green: 0.85, blue: 0.46))
                    .frame(width: 8, height: 8)
                Text("Solclair")
                    .font(.subheadline.bold())
                    .foregroundStyle(Color(red: 1.0, green: 0.93, blue: 0.75))
            }

            Rectangle()
                .fill(Color.white.opacity(0.28))
                .frame(width: 1, height: 16)

            Text(centerText)
                .font(.subheadline.bold())
                .foregroundStyle(.white)
                .lineLimit(1)

            if let nav, navActive {
                Text("\(nav.maneuver.arrowSymbol) \(nav.distanceToManeuverM)m \(nav.maneuver.labelZh)")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .opticalLiquidGlass(cornerRadius: 13, tone: .skyMintActive, borderWidth: 1.0)
            } else if let topSign, currentTier == .sighted {
                let d = topSign.estimatedDistanceM.map { String(format: " %.1fm", $0.floatValue) } ?? ""
                let isRed = topSign.category == .trafficLightRed || topSign.category == .signNoEntry
                Text("\(topSign.category.displayNameZh)\(d)")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .opticalLiquidGlass(cornerRadius: 13, tone: isRed ? .coralAlert : .dawnGoldActive, borderWidth: 1.0)
            }

            Button {
                vm.triggerVoicePushToTalk(source: .screenPtt)
            } label: {
                HStack(spacing: 5) {
                    Circle()
                        .fill(voiceListening ? Color(red: 1.0, green: 0.54, blue: 0.62) : Color(red: 0.42, green: 0.97, blue: 0.90))
                        .frame(width: 7, height: 7)
                    Text(voiceListening ? "🎙 聆听指令中..." : (lastVoiceAction.map { "🎙 \($0)" } ?? "🎙 “澄明”待命"))
                        .font(.caption.bold())
                        .foregroundStyle(.white)
                }
                .padding(.horizontal, 11)
                .padding(.vertical, 5)
                .opticalLiquidGlass(
                    cornerRadius: 15,
                    tone: voiceListening ? .coralAlert : (lastVoiceAction != nil ? .skyMintActive : .neutralFrost),
                    borderWidth: 1.1
                )
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .opticalLiquidGlass(cornerRadius: 23, tone: .neutralFrost, borderWidth: 1.45)
    }

    // MARK: - Scheme 1 Floating Water-Droplet Bottom Pill Dock

    private var scheme1WaterDropletDock: some View {
        let nav = vm.uiState?.navigationTelemetry
        let navActive = nav?.state == .amapRouting || nav?.state == .simulatedRouting
        let voiceState = vm.uiState?.voiceTelemetry.state ?? .wakeArmed
        let pttActive = (voiceState == .pttActive || voiceState == .commandWindow)

        let tiers: [(AssistUserTier, String)] = [
            (.sighted, "健全视界"),
            (.lowVision, "弱视泡沫"),
            (.severeDark, "重度压黑"),
            (.totallyBlind, "全盲听触")
        ]

        return HStack(spacing: 10) {
            // 4-Mode Sliding Water-Droplet Switcher
            HStack(spacing: 5) {
                ForEach(tiers, id: \.1) { item in
                    let selected = currentTier == item.0
                    let tone: AppleLiquidDropletTone = {
                        guard selected else { return .neutralFrost }
                        switch item.0 {
                        case .totallyBlind: return .skyMintActive
                        case .severeDark: return .coralAlert
                        default: return .dawnGoldActive
                        }
                    }()
                    dropletPill(label: item.1, selected: selected, tone: tone) {
                        vm.setUserTier(item.0)
                    }
                }
            }

            Rectangle()
                .fill(Color.white.opacity(0.28))
                .frame(width: 1, height: 22)

            // Push-To-Talk Voice Droplet (also triggered via double-tap anywhere on screen)
            dropletPill(
                label: pttActive ? "🎙 请说" : "🎙 语音",
                selected: pttActive,
                tone: pttActive ? .coralAlert : .neutralFrost
            ) {
                vm.triggerVoicePushToTalk(source: .screenPtt)
            }

            // Mode-specific ergonomic action droplets
            HStack(spacing: 6) {
                switch currentTier {
                case .sighted:
                    let rfOn = vm.uiState?.rangefinder.enabled == true
                    dropletPill(label: rfOn ? "◎ 测距" : "◎ 测距:关", selected: rfOn, tone: rfOn ? .skyMintActive : .neutralFrost) {
                        vm.toggleRangefinder()
                    }
                    if rfOn {
                        let spanLbl = (vm.uiState?.rangefinder.anchorA != nil && vm.uiState?.rangefinder.measuredSpanM == nil) ? "↔ 钉B点" : "↔ 测宽"
                        dropletPill(label: spanLbl, selected: vm.uiState?.rangefinder.anchorA != nil) {
                            vm.markRangefinderWidthPoint()
                        }
                    }
                    dropletPill(label: navActive ? "🧭 导航中" : "🧭 导航", selected: navActive, tone: navActive ? .skyMintActive : .neutralFrost) {
                        vm.toggleSimulatedAmapRoute()
                    }
                    dropletPill(label: "✦ 场景") {
                        vm.cycleVideoScene()
                    }
                    dropletPill(label: showTesterDrawer ? "收起 ×" : "≡ 检视", selected: showTesterDrawer) {
                        vm.toggleDrawer()
                    }

                case .lowVision:
                    dropletPill(
                        label: vm.videoAutoPointAtSign ? "🔍 放大识字:开" : "🔍 放大识字",
                        selected: vm.videoAutoPointAtSign,
                        tone: vm.videoAutoPointAtSign ? .skyMintActive : .neutralFrost
                    ) {
                        vm.toggleVideoAutoPoint()
                    }
                    dropletPill(label: navActive ? "🧭 导航中" : "🧭 导航", selected: navActive, tone: navActive ? .skyMintActive : .neutralFrost) {
                        vm.toggleSimulatedAmapRoute()
                    }
                    dropletPill(label: "✦ 场景") {
                        vm.cycleVideoScene()
                    }

                case .severeDark:
                    let lightOn = vm.uiState?.enhancementConfig.enableLightPerceptionBlocks == true
                    dropletPill(label: lightOn ? "☀ 微光翼:开" : "☀ 微光翼", selected: lightOn) {
                        vm.toggleLightBlocks()
                    }
                    dropletPill(label: "全屏微光屏") {
                        vm.toggleFullScreenLightVisor()
                    }
                    dropletPill(label: "✦ 场景") {
                        vm.cycleVideoScene()
                    }

                default:
                    dropletPill(label: "🔊 播报路况", selected: true, tone: .skyMintActive) {
                        vm.speakImmediateSceneBrief()
                    }
                    dropletPill(label: vm.videoAutoPointAtSign ? "📖 读字:开" : "📖 读字识物", selected: vm.videoAutoPointAtSign) {
                        vm.toggleVideoAutoPoint()
                    }
                    dropletPill(label: navActive ? "🧭 路线中" : "🧭 导航", selected: navActive, tone: navActive ? .skyMintActive : .neutralFrost) {
                        vm.toggleSimulatedAmapRoute()
                    }
                    dropletPill(label: "✦ 场景") {
                        vm.cycleVideoScene()
                    }
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .opticalLiquidGlass(cornerRadius: 28, tone: .neutralFrost, borderWidth: 1.55)
    }

    private func dropletPill(
        label: String,
        selected: Bool = false,
        tone: AppleLiquidDropletTone? = nil,
        action: @escaping () -> Void
    ) -> some View {
        let resolvedTone = tone ?? (selected ? .dawnGoldActive : .neutralFrost)
        return Button(action: action) {
            Text(label)
                .font(.caption.weight(selected ? .bold : .medium))
                .foregroundStyle(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 7)
                .opticalLiquidGlass(cornerRadius: 19, tone: resolvedTone, borderWidth: selected ? 1.65 : 1.1)
        }
        .buttonStyle(.plain)
    }

    // MARK: - Pointing / Sobel Magnifier Optical Glass Callout

    private var pointingMagnifierCalloutCard: some View {
        let subtitle = vm.uiState?.lastRecognition?.summaryText ?? vm.uiState?.lastAnnouncement ?? "指向目标识读中"
        return HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 5) {
                Text("✦ 指向识读与边缘增强")
                    .font(.subheadline.bold())
                    .foregroundStyle(Color(red: 1.0, green: 0.93, blue: 0.75))
                Text(subtitle)
                    .font(.footnote.bold())
                    .foregroundStyle(.white)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if let magImg = vm.magnifierImage,
               vm.uiState?.enhancementConfig.enableMagnifierViewport == true {
                Image(uiImage: magImg)
                    .resizable()
                    .interpolation(.none)
                    .scaledToFill()
                    .frame(width: 108, height: 80)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color.white.opacity(0.85), lineWidth: 1.5))
            }
        }
        .padding(12)
        .opticalLiquidGlass(cornerRadius: 22, tone: .skyMintActive, borderWidth: 1.45)
    }

    // MARK: - Collapsible Right Optical Liquid Glass Inspector Drawer

    private var opticalTesterDrawer: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("Solclair 空间检视窗")
                    .font(.subheadline.bold())
                    .foregroundStyle(Color(red: 1.0, green: 0.93, blue: 0.75))
                Spacer()
                Button("高德/云密钥") {
                    vm.showCloudSettings = true
                }
                .font(.caption2.bold())
                .buttonStyle(.bordered)
            }

            Picker("调试分页", selection: $activeTab) {
                ForEach(PadTesterTab.allCases, id: \.self) { tab in
                    Text(tab.labelZh).tag(tab)
                }
            }
            .pickerStyle(.segmented)

            switch activeTab {
            case .vision:
                testerVisionTab
            case .amap:
                testerAmapTab
            case .debug:
                testerDebugTab
            }
        }
        .padding(14)
        .opticalLiquidGlass(cornerRadius: 24, tone: .neutralFrost, borderWidth: 1.5)
    }

    private var testerVisionTab: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(vm.showColorAnnotatedPreview ? "框选检出与安全区验证" : "3×3 Sobel 局部边缘放大窗")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                Spacer()
                dropletPill(label: vm.showColorAnnotatedPreview ? "切Sobel镜" : "切框选图") {
                    vm.showColorAnnotatedPreview.toggle()
                }
            }

            ZStack {
                RoundedRectangle(cornerRadius: 14).fill(Color.black.opacity(0.32))
                if vm.showColorAnnotatedPreview, let camImg = vm.cameraFrameImage {
                    Image(uiImage: camImg)
                        .resizable()
                        .scaledToFit()
                        .overlay(
                            Salient2DSwiftOverlay(
                                detections: vm.uiState?.salient2DDetections ?? [],
                                pointingRoi: vm.uiState?.pointingTarget?.roi,
                                isFoamBlockMode: false,
                                breathPhaseRad: 0
                            )
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                } else if !vm.showColorAnnotatedPreview, let magImg = vm.magnifierImage {
                    Image(uiImage: magImg)
                        .resizable()
                        .interpolation(.none)
                        .scaledToFit()
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                } else {
                    Text("等待场景图像帧...")
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.75))
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 195)

            let elevText = vm.uiState?.elevationMarkers.first?.labelZh ?? "路面平整"
            let clearM = vm.uiState?.walkableOverlay.safeClearanceM ?? 0
            Text(String(format: "安全走廊 %.1fm · %@ · 播报：“%@”", clearM, elevText, vm.uiState?.lastAnnouncement ?? "就绪"))
                .font(.caption.bold())
                .foregroundStyle(Color(red: 0.45, green: 0.97, blue: 0.90))

            LightMatrixGridView(
                grid: vm.uiState?.lightPerceptionGrid,
                enabled: vm.uiState?.enhancementConfig.enableLightPerceptionBlocks == true,
                brightPhase: vm.slowPulseBrightPhase
            )
            .frame(height: 92)
        }
    }

    private var testerAmapTab: some View {
        let nav = vm.uiState?.navigationTelemetry
        return VStack(alignment: .leading, spacing: 10) {
            Text("高德 Web 步行导航 + MapKit 回退（支持语音直达）")
                .font(.caption.bold())
                .foregroundStyle(.white)

            HStack(spacing: 8) {
                TextField("输入目的地 (如：中关村地铁站A口)", text: $vm.destinationInput)
                    .textFieldStyle(.roundedBorder)
                    .font(.caption)
                dropletPill(label: "实景算路", selected: true, tone: .skyMintActive) {
                    vm.startLiveWalkingNavigation()
                }
            }

            VStack(alignment: .leading, spacing: 5) {
                Text("状态：\(nav?.state.labelZh ?? "未启动")")
                    .font(.caption.bold())
                    .foregroundStyle(Color(red: 1.0, green: 0.90, blue: 0.62))
                Text("动作：\(nav?.maneuver.arrowSymbol ?? "↑") \(nav?.distanceToManeuverM ?? 0)m \(nav?.maneuver.labelZh ?? "直行") · 总剩余 \(nav?.remainingTotalM ?? 0)m")
                    .font(.caption)
                    .foregroundStyle(Color(red: 0.45, green: 0.97, blue: 0.90))
                Text("支持直接说：“澄明 导航去地铁站” 或 双击屏幕免唤醒直说。")
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.84))
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .opticalLiquidGlass(cornerRadius: 14, tone: .neutralFrost, borderWidth: 1.1)

            Spacer()

            HStack(spacing: 8) {
                dropletPill(label: "模拟高德路线回放", selected: true) {
                    vm.toggleSimulatedAmapRoute()
                }
                dropletPill(label: "停止导航") {
                    vm.stopNavigation()
                }
            }
        }
    }

    private var testerDebugTab: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text("全语音操控（唤醒词“澄明” + 屏幕任意位置双击直说）")
                    .font(.caption.bold())
                    .foregroundStyle(Color(red: 1.0, green: 0.93, blue: 0.75))

                HStack(spacing: 6) {
                    dropletPill(label: "🎙 按键直说", selected: true, tone: .coralAlert) {
                        vm.triggerVoicePushToTalk(source: .screenPtt)
                    }
                    dropletPill(label: "“澄明 弱视泡沫”") {
                        vm.submitSimulatedVoiceCommand("澄明切换到弱视泡沫")
                    }
                    dropletPill(label: "“澄明 路况”") {
                        vm.submitSimulatedVoiceCommand("澄明前方什么情况")
                    }
                }

                HStack(spacing: 6) {
                    dropletPill(label: "“澄明 读一下字”") {
                        vm.submitSimulatedVoiceCommand("澄明读一下文字")
                    }
                    dropletPill(label: "“澄明 去地铁站”") {
                        vm.submitSimulatedVoiceCommand("澄明导航去中关村地铁站")
                    }
                }

                Text("数据源切换")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                HStack(spacing: 6) {
                    ForEach(PadSensorSourceMode.allCases, id: \.self) { mode in
                        dropletPill(label: mode.labelZh, selected: vm.sourceMode == mode) {
                            vm.selectSourceMode(mode)
                        }
                    }
                }

                if vm.useLiveARKit {
                    HStack(spacing: 6) {
                        dropletPill(label: tapOcrMode ? "触屏：读字OCR" : "触屏：识物", selected: true) {
                            tapOcrMode.toggle()
                        }
                        dropletPill(label: "恢复自动追踪") {
                            vm.clearArScreenTap()
                        }
                    }
                }

                HStack(spacing: 6) {
                    dropletPill(label: "声学:\(vm.uiState?.acousticProfile.displayNameZh ?? "安静防扰")") {
                        vm.cycleAcousticProfile()
                    }
                    dropletPill(label: vm.uiState?.voiceMuted == true ? "已静音" : "声音开", selected: vm.uiState?.voiceMuted != true) {
                        vm.toggleVoiceMute()
                    }
                    let isCloud = vm.uiState?.recognitionMode == .hybridCloud
                    dropletPill(label: isCloud ? "AI:云增强" : "AI:离线Vision") {
                        vm.toggleRecognitionMode()
                    }
                }

                Text("17字节LED阵列协议帧：\(vm.ledPacketHex)")
                    .font(.system(size: 10, design: .monospaced))
                    .foregroundStyle(.white.opacity(0.65))
                    .lineLimit(1)
            }
        }
    }
}

// MARK: - Translucent Safe Walkable Corridor Carpet & Curb Elevation Warning Strips

private struct WalkwayAndElevationSwiftOverlay: View {
    let walkableOverlay: WalkableGroundOverlay?
    let elevationMarkers: [ElevationHazardMarker]
    let boostForDarkenedScene: Bool

    var body: some View {
        GeometryReader { geo in
            ZStack {
                if let poly = walkableOverlay?.polygon, poly.count >= 4 {
                    let path = Path { p in
                        p.move(to: CGPoint(x: CGFloat(poly[0].u) * geo.size.width, y: CGFloat(poly[0].v) * geo.size.height))
                        for pt in poly.dropFirst() {
                            p.addLine(to: CGPoint(x: CGFloat(pt.u) * geo.size.width, y: CGFloat(pt.v) * geo.size.height))
                        }
                        p.closeSubpath()
                    }
                    let boost = boostForDarkenedScene ? 1.25 : 1.0
                    path.fill(
                        LinearGradient(
                            colors: [
                                Color(red: 0.17, green: 0.91, blue: 0.68).opacity(0.11 * boost),
                                Color(red: 0.21, green: 0.95, blue: 0.72).opacity(0.24 * boost),
                                Color(red: 0.24, green: 0.97, blue: 0.76).opacity(0.36 * boost)
                            ],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    path.stroke(Color(red: 0.49, green: 1.0, blue: 0.83).opacity(0.55), lineWidth: 2.0)
                }

                ForEach(Array(elevationMarkers.prefix(2).enumerated()), id: \.offset) { _, em in
                    let p0 = CGPoint(x: CGFloat(em.leftPoint.u) * geo.size.width, y: CGFloat(em.leftPoint.v) * geo.size.height)
                    let p1 = CGPoint(x: CGFloat(em.rightPoint.u) * geo.size.width, y: CGFloat(em.rightPoint.v) * geo.size.height)
                    let line = Path { p in
                        p.move(to: p0)
                        p.addLine(to: p1)
                    }
                    line.stroke(Color(red: 1.0, green: 0.68, blue: 0.14).opacity(0.38), style: StrokeStyle(lineWidth: 14, lineCap: .round))
                    line.stroke(Color(red: 1.0, green: 0.89, blue: 0.54), style: StrokeStyle(lineWidth: 2.6, lineCap: .round))

                    Text("↑↓ \(em.labelZh)")
                        .font(.caption2.bold())
                        .foregroundStyle(.white)
                        .padding(.horizontal, 10)
                        .padding(.vertical, 4)
                        .opticalLiquidGlass(cornerRadius: 12, tone: .dawnGoldActive, borderWidth: 1.05)
                        .position(x: (p0.x + p1.x) * 0.5, y: max(68, (p0.y + p1.y) * 0.5 - 22))
                }
            }
        }
    }
}

// MARK: - Regular Cloud-Foam Geometric Block vs Clean Corner-Bracket Selection View

private struct TargetSelectionOrFoamBoxView: View {
    let rect: CGRect
    let accentColor: Color
    let label: String?
    let isFoamBlockMode: Bool
    let breathPhaseRad: Double

    private let puffSeeds: [(CGFloat, CGFloat, CGFloat)] = [
        (0.16, 0.18, 0.44), (0.50, 0.14, 0.48), (0.84, 0.18, 0.44),
        (0.14, 0.50, 0.46), (0.50, 0.48, 0.56), (0.86, 0.50, 0.46),
        (0.18, 0.82, 0.44), (0.50, 0.86, 0.48), (0.82, 0.82, 0.44),
        (0.34, 0.34, 0.50), (0.66, 0.66, 0.50)
    ]

    var body: some View {
        let cornerR = min(22, max(10, min(rect.width, rect.height) * 0.20))

        ZStack(alignment: .top) {
            if isFoamBlockMode {
                // Regular Rounded-Rectangle Geometric Block filled inside with high-luminance cloud-mist & foam puffs
                Canvas { ctx, size in
                    let baseRect = CGRect(origin: .zero, size: size)
                    ctx.fill(
                        Path(roundedRect: baseRect, cornerRadius: cornerR),
                        with: .linearGradient(
                            Gradient(colors: [
                                Color.white.opacity(0.62),
                                accentColor.opacity(0.50),
                                accentColor.opacity(0.60)
                            ]),
                            startPoint: .zero,
                            endPoint: CGPoint(x: 0, y: size.height)
                        )
                    )
                    let span = max(size.width, size.height)
                    for (idx, seed) in puffSeeds.enumerated() {
                        let phase = breathPhaseRad + Double(idx) * 0.55
                        let cx = size.width * seed.0 + CGFloat(cos(phase)) * (size.width * 0.02)
                        let cy = size.height * seed.1 + CGFloat(sin(phase)) * (size.height * 0.02)
                        let rad = max(16, span * seed.2)
                        let puffRect = CGRect(x: cx - rad, y: cy - rad, width: rad * 2, height: rad * 2)
                        ctx.fill(
                            Path(ellipseIn: puffRect),
                            with: .radialGradient(
                                Gradient(colors: [
                                    Color.white.opacity(0.68),
                                    accentColor.opacity(0.36),
                                    .clear
                                ]),
                                center: CGPoint(x: cx, y: cy),
                                startRadius: 0,
                                endRadius: rad
                            )
                        )
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: cornerR))
                .overlay(
                    RoundedRectangle(cornerRadius: cornerR)
                        .stroke(accentColor.opacity(0.68), lineWidth: 4.0)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerR)
                        .stroke(Color.white.opacity(0.96), lineWidth: 2.0)
                )
                .shadow(color: accentColor.opacity(0.45), radius: 10)
            } else {
                // Sighted Mode: Clean Rounded L-Corner Bracket Selection Frame
                RoundedRectangle(cornerRadius: cornerR * 0.75)
                    .stroke(Color.white.opacity(0.24), lineWidth: 1.0)
                    .overlay(
                        CornerBracketShape(cornerRadius: cornerR * 0.75)
                            .stroke(accentColor.opacity(0.42), style: StrokeStyle(lineWidth: 5.5, lineCap: .round, lineJoin: .round))
                    )
                    .overlay(
                        CornerBracketShape(cornerRadius: cornerR * 0.75)
                            .stroke(Color.white.opacity(0.96), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                    )
            }

            if let label {
                Text(label)
                    .font(.caption2.bold())
                    .foregroundStyle(.white)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 3.5)
                    .opticalLiquidGlass(cornerRadius: 12, tone: .neutralFrost, borderWidth: 1.05)
                    .offset(y: -26)
            }
        }
        .frame(width: rect.width, height: rect.height)
        .position(x: rect.midX, y: rect.midY)
    }
}

private struct CornerBracketShape: Shape {
    let cornerRadius: CGFloat

    func path(in rect: CGRect) -> Path {
        let r = min(cornerRadius, min(rect.width, rect.height) * 0.25)
        let arm = min(28, max(12, min(rect.width, rect.height) * 0.27))
        var p = Path()

        // Top-Left
        p.move(to: CGPoint(x: rect.minX, y: rect.minY + arm))
        p.addLine(to: CGPoint(x: rect.minX, y: rect.minY + r))
        p.addQuadCurve(to: CGPoint(x: rect.minX + r, y: rect.minY), control: CGPoint(x: rect.minX, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.minX + arm, y: rect.minY))

        // Top-Right
        p.move(to: CGPoint(x: rect.maxX - arm, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.maxX - r, y: rect.minY))
        p.addQuadCurve(to: CGPoint(x: rect.maxX, y: rect.minY + r), control: CGPoint(x: rect.maxX, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.maxX, y: rect.minY + arm))

        // Bottom-Right
        p.move(to: CGPoint(x: rect.maxX, y: rect.maxY - arm))
        p.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY - r))
        p.addQuadCurve(to: CGPoint(x: rect.maxX - r, y: rect.maxY), control: CGPoint(x: rect.maxX, y: rect.maxY))
        p.addLine(to: CGPoint(x: rect.maxX - arm, y: rect.maxY))

        // Bottom-Left
        p.move(to: CGPoint(x: rect.minX + arm, y: rect.maxY))
        p.addLine(to: CGPoint(x: rect.minX + r, y: rect.maxY))
        p.addQuadCurve(to: CGPoint(x: rect.minX, y: rect.maxY - r), control: CGPoint(x: rect.minX, y: rect.maxY))
        p.addLine(to: CGPoint(x: rect.minX, y: rect.maxY - arm))

        return p
    }
}

// MARK: - 2D Sign & Traffic-Light Overlay

private struct Salient2DSwiftOverlay: View {
    let detections: [Salient2DDetection]
    let pointingRoi: Roi?
    let isFoamBlockMode: Bool
    let breathPhaseRad: Double

    var body: some View {
        GeometryReader { geo in
            ZStack {
                if let roi = pointingRoi {
                    let rect = rectFrom(roi: roi, in: geo.size)
                    TargetSelectionOrFoamBoxView(
                        rect: rect,
                        accentColor: Color(red: 0.44, green: 0.96, blue: 0.90),
                        label: "✦ 指向识读区",
                        isFoamBlockMode: isFoamBlockMode,
                        breathPhaseRad: breathPhaseRad
                    )
                }

                ForEach(Array(detections.prefix(3).enumerated()), id: \.offset) { _, det in
                    let rect = rectFrom(roi: det.roi, in: geo.size)
                    let distTag = det.estimatedDistanceM.map { String(format: " · %.1fm", $0.floatValue) } ?? ""
                    TargetSelectionOrFoamBoxView(
                        rect: rect,
                        accentColor: colorFor(det.category),
                        label: "\(det.category.displayNameZh)\(distTag)",
                        isFoamBlockMode: isFoamBlockMode,
                        breathPhaseRad: breathPhaseRad
                    )
                }
            }
        }
    }

    private func rectFrom(roi: Roi, in size: CGSize) -> CGRect {
        let x = CGFloat(roi.left) * size.width
        let y = CGFloat(roi.top) * size.height
        let w = max(24, CGFloat(roi.right - roi.left) * size.width)
        let h = max(24, CGFloat(roi.bottom - roi.top) * size.height)
        return CGRect(x: x, y: y, width: w, height: h)
    }

    private func colorFor(_ cat: VisualSignCategory) -> Color {
        switch cat {
        case .trafficLightRed, .signNoEntry: return Color(red: 1.0, green: 0.58, blue: 0.65)
        case .trafficLightYellow, .signCautionHazard: return Color(red: 1.0, green: 0.85, blue: 0.46)
        case .trafficLightGreen, .signEmergencyExit, .signAccessible, .zebraCrossing:
            return Color(red: 0.44, green: 0.96, blue: 0.90)
        default: return Color(red: 1.0, green: 0.85, blue: 0.46)
        }
    }
}

// MARK: - Projected 3D Obstacles Overlay

private struct ProjectedTargetsSwiftOverlay: View {
    let commands: [DrawCommand]
    let cameraTransform: simd_float4x4?
    let isFoamBlockMode: Bool
    let breathPhaseRad: Double

    var body: some View {
        GeometryReader { geo in
            ZStack {
                ForEach(Array(commands.enumerated()), id: \.offset) { _, cmd in
                    if let box = cmd as? DrawCommandHighlightBox {
                        if let rect = projectedRect(center: box.center, size: box.size, in: geo.size) {
                            TargetSelectionOrFoamBoxView(
                                rect: rect,
                                accentColor: swiftColor(box.color),
                                label: box.label,
                                isFoamBlockMode: isFoamBlockMode,
                                breathPhaseRad: breathPhaseRad
                            )
                        }
                    } else if let planar = cmd as? DrawCommandPlanarTargetHighlight {
                        if let rect = projectedRect(center: planar.center, size: planar.size, in: geo.size) {
                            TargetSelectionOrFoamBoxView(
                                rect: rect,
                                accentColor: swiftColor(planar.color),
                                label: planar.label,
                                isFoamBlockMode: isFoamBlockMode,
                                breathPhaseRad: breathPhaseRad
                            )
                        }
                    }
                }
            }
        }
    }

    private func swiftColor(_ color: RgbaColor) -> Color {
        Color(
            red: min(1.0, Double(color.r) * 0.65 + 0.35),
            green: min(1.0, Double(color.g) * 0.65 + 0.35),
            blue: min(1.0, Double(color.b) * 0.65 + 0.35)
        )
    }

    private func projectedRect(center: Vec3, size: Vec3, in canvas: CGSize) -> CGRect? {
        let local = toCameraSpace(center)
        guard local.z < -0.35 else { return nil }
        let depth = CGFloat(-local.z)
        guard let pt = projectCameraPoint(local, in: canvas) else { return nil }
        let w = max(54, CGFloat(size.x) * canvas.width * 0.46 / depth)
        let h = max(46, CGFloat(size.y) * canvas.height * 0.52 / depth)
        return CGRect(x: pt.x - w * 0.5, y: pt.y - h * 0.5, width: w, height: h)
    }

    private func toCameraSpace(_ v: Vec3) -> SIMD3<Float> {
        if let camT = cameraTransform {
            let inv = simd_inverse(camT)
            let p4 = inv * SIMD4<Float>(v.x, v.y, v.z, 1.0)
            return SIMD3<Float>(p4.x, p4.y, p4.z)
        } else {
            return SIMD3<Float>(v.x, v.y - 1.15, v.z)
        }
    }

    private func projectCameraPoint(_ local: SIMD3<Float>, in canvas: CGSize) -> CGPoint? {
        let depth = max(0.35, Double(-local.z))
        let nx = 0.5 + (Double(local.x) / depth) * 0.55
        let ny = 0.52 - (Double(local.y) / depth) * 0.55
        return CGPoint(
            x: min(max(0.06, nx), 0.94) * canvas.width,
            y: min(max(0.10, ny), 0.92) * canvas.height
        )
    }
}

// MARK: - 5x3 Light Perception Matrix & Full-Screen Visor

struct LightMatrixGridView: View {
    let grid: LightPerceptionGrid?
    let enabled: Bool
    let brightPhase: Bool

    private let rows = ["上", "中", "地"]
    private let cols = ["左远", "左前", "正前", "右前", "右远"]

    var body: some View {
        if !enabled {
            ZStack {
                RoundedRectangle(cornerRadius: 10).fill(Color.black.opacity(0.42))
                Text("5×3 微光色块待机（可在重度压黑态启用）")
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.65))
            }
        } else {
            VStack(spacing: 4) {
                ForEach(0..<3, id: \.self) { row in
                    HStack(spacing: 4) {
                        Text(rows[row])
                            .font(.caption2)
                            .foregroundStyle(.gray)
                            .frame(width: 18)

                        ForEach(0..<5, id: \.self) { col in
                            let cell = grid?.cellAt(col: Int32(col), row: Int32(row))
                            let lum = Double(cell?.luminance ?? 0)
                            let pulse = cell?.pulseSlow3Hz == true
                            let alpha = lum <= 0.01 ? 0.07 : (pulse ? (brightPhase ? 1.0 : 0.26) : max(0.55, lum))
                            let fill: Color = (cell?.risk == .critical)
                                ? Color.white.opacity(alpha)
                                : ((cell?.risk == .warn) ? Color.yellow.opacity(alpha) : Color.white.opacity(0.06))

                            ZStack {
                                RoundedRectangle(cornerRadius: 5).fill(fill)
                                RoundedRectangle(cornerRadius: 5)
                                    .stroke(lum > 0.01 ? Color.yellow : Color.white.opacity(0.15), lineWidth: 1)
                                Text(cols[col])
                                    .font(.system(size: 9, weight: .bold))
                                    .foregroundStyle(lum > 0.45 && (!pulse || brightPhase) ? .black : .gray)
                            }
                        }
                    }
                }
            }
            .padding(5)
            .background(Color.black.opacity(0.78))
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
    }
}

private struct FullScreenLightVisorOverlay: View {
    let grid: LightPerceptionGrid?
    let brightPhase: Bool
    let announcement: String
    let onExit: () -> Void

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.black.ignoresSafeArea()

            VStack(spacing: 14) {
                LightMatrixGridView(grid: grid, enabled: true, brightPhase: brightPhase)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)

                Text(announcement)
                    .font(.title2.bold())
                    .foregroundStyle(.yellow)
                    .padding(.bottom, 10)
            }
            .padding(20)

            Button("退出全屏微光屏", action: onExit)
                .buttonStyle(.borderedProminent)
                .tint(.gray)
                .padding(24)
        }
    }
}

private struct ARKitPreviewView: UIViewRepresentable {
    let session: ARSession
    let onTapNormalized: (CGPoint) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onTapNormalized: onTapNormalized)
    }

    func makeUIView(context: Context) -> ARSCNView {
        let view = ARSCNView(frame: .zero)
        view.session = session
        view.automaticallyUpdatesLighting = true
        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.handleTap(_:)))
        view.addGestureRecognizer(tap)
        return view
    }

    func updateUIView(_ uiView: ARSCNView, context: Context) {}

    final class Coordinator: NSObject {
        let onTapNormalized: (CGPoint) -> Void

        init(onTapNormalized: @escaping (CGPoint) -> Void) {
            self.onTapNormalized = onTapNormalized
        }

        @objc func handleTap(_ recognizer: UITapGestureRecognizer) {
            guard let view = recognizer.view, view.bounds.width > 1, view.bounds.height > 1 else { return }
            let loc = recognizer.location(in: view)
            let norm = CGPoint(
                x: min(1.0, max(0.0, loc.x / view.bounds.width)),
                y: min(1.0, max(0.0, loc.y / view.bounds.height))
            )
            onTapNormalized(norm)
        }
    }
}

private struct CloudAndAmapSettingsSheet: View {
    @ObservedObject var vm: PadAssistViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var baseURL: String = ""
    @State private var apiKey: String = ""
    @State private var model: String = ""
    @State private var amapKey: String = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("高德开放平台 Web 服务密钥（可选，加密存于本机 Keychain）") {
                    SecureField("AMap Web Service Key (留空自动使用 Apple MapKit)", text: $amapKey)
                }
                Section("OpenAI 兼容多模态 VLM 配置（加密存于本机 Keychain）") {
                    TextField("Base URL (例如 https://api.openai.com/v1)", text: $baseURL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("VLM API Key", text: $apiKey)
                    TextField("模型名称 (默认 gpt-4o-mini)", text: $model)
                        .textInputAutocapitalization(.never)
                }
                Section {
                    Text("提示：未填写密钥时，系统自动使用 iPad 原生 Apple MapKit 步行导航与 Apple Vision 离线中文 OCR/物体识别。")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("导航与云端模型配置")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        vm.saveCloudAndAmapConfig(baseURL: baseURL, apiKey: apiKey, model: model, amapKey: amapKey)
                        dismiss()
                    }
                }
            }
            .onAppear {
                baseURL = vm.cloudBackend.config.baseURL
                apiKey = vm.cloudBackend.config.apiKey
                model = vm.cloudBackend.config.model
                amapKey = vm.navigationAdapter.loadAmapKey()
            }
        }
    }
}
