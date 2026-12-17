import ARKit
import SceneKit
import SwiftUI
import BlindAssistShared

private extension ElevationHazardMarker {
    var heightText: String {
        let estimate = id == "elev_curb_crosswalk" ? "约 " : ""
        return "\(estimate)\(abs(heightDeltaCm)) cm"
    }
}

private enum PadTesterTab: Int, CaseIterable {
    case vision = 0
    case amap = 1
    case debug = 2

    var labelZh: String {
        switch self {
        case .vision: return "画面检视"
        case .amap: return "高德导航"
        case .debug: return "语音调优"
        }
    }
}

private enum Ios26LiquidGlassStyle {
    case regular
    case regularInteractive
    case deepContrastSmoke
    case tintMint
    case tintCoral
    case voice
}

/// Apple iOS 26 `GlassEffectContainer(spacing:)` wrapper:
/// Uses native SwiftUI `GlassEffectContainer` when compiled against the iOS 26 SDK (`compiler(>=6.2)`),
/// with seamless sibling-island rendering on iOS 17–18.
private struct Ios26GlassEffectContainer<Content: View>: View {
    let spacing: CGFloat
    @ViewBuilder let content: () -> Content

    init(spacing: CGFloat = 12, @ViewBuilder content: @escaping () -> Content) {
        self.spacing = spacing
        self.content = content
    }

    var body: some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            GlassEffectContainer(spacing: spacing) {
                content()
            }
        } else {
            content()
        }
        #else
        content()
        #endif
    }
}

/// Native Liquid Glass on iPadOS 26. Older systems keep the same shape and hit region.
private struct Ios26LiquidGlassModifier: ViewModifier {
    let cornerRadius: CGFloat
    let style: Ios26LiquidGlassStyle

    private var tint: Color {
        switch style {
        case .regular, .regularInteractive: return .clear
        case .deepContrastSmoke: return .black.opacity(0.09)
        case .tintMint: return .mint.opacity(0.13)
        case .tintCoral: return .pink.opacity(0.39)
        case .voice: return .clear
        }
    }

    @ViewBuilder
    func body(content: Content) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            switch style {
            case .regular:
                content.glassEffect(.regular, in: shape)
            case .regularInteractive:
                content.glassEffect(.regular.interactive(), in: shape)
            case .deepContrastSmoke, .tintMint:
                content.glassEffect(.regular.tint(tint), in: shape)
            case .voice:
                content.glassEffect(.regular.interactive(), in: Circle())
            case .tintCoral:
                content.glassEffect(.regular.tint(tint).interactive(), in: Circle())
            }
        } else {
            fallback(content)
        }
        #else
        fallback(content)
        #endif
    }

    private var shape: RoundedRectangle {
        RoundedRectangle(cornerRadius: cornerRadius, style: cornerRadius >= 100 ? .circular : .continuous)
    }

    private func fallback(_ content: Content) -> some View {
        content
            .background(tint, in: shape)
            .background(.ultraThinMaterial, in: shape)
            .overlay {
                shape.strokeBorder(
                    LinearGradient(
                        colors: [.white.opacity(0.74), .white.opacity(0.07), .cyan.opacity(0.06), .white.opacity(0.52)],
                        startPoint: .topLeading, endPoint: .bottomTrailing
                    ),
                    lineWidth: 0.6
                )
                .allowsHitTesting(false)
            }
            .shadow(color: .black.opacity(0.12), radius: 9, y: 4)
    }
}

private extension View {
    func ios26LiquidGlass(
        cornerRadius: CGFloat = 24,
        style: Ios26LiquidGlassStyle = .regular
    ) -> some View {
        modifier(Ios26LiquidGlassModifier(cornerRadius: cornerRadius, style: style))
    }
}

struct PadAssistMainView: View {
    @StateObject private var vm = PadAssistViewModel()
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme
    @Namespace private var tierSelection
    @State private var tapOcrMode: Bool = true
    @State private var activeTab: PadTesterTab = .vision

    private var currentTier: AssistUserTier {
        vm.uiState?.userTier ?? .lowVision
    }

    private var isFoamBlockMode: Bool {
        currentTier == .lowVision || currentTier == .severeDark
    }

    private var barGlassStyle: Ios26LiquidGlassStyle {
        isFoamBlockMode ? .regular : .regularInteractive
    }

    private var backgroundDarkenAlpha: Double {
        if currentTier == .severeDark || vm.uiState?.viewerMode == .severeDarkIsolation {
            return min(max(Double(vm.uiState?.enhancementConfig.backgroundDimAlpha ?? 0.90), 0.88), 0.92)
        } else if currentTier == .lowVision {
            return 0.75
        } else if vm.uiState?.targetSearchCategory != nil {
            return 0.76
        } else {
            return 0.0
        }
    }

    private var showTesterDrawer: Bool {
        !isFoamBlockMode && vm.drawerExpanded
    }

    var body: some View {
        ZStack {
            // 1. Full-Bleed Spatial Stage
            fullBleedSpatialStage
                .ignoresSafeArea()
                .contentShape(Rectangle())
                .onTapGesture(count: 2) {
                    vm.triggerVoicePushToTalk(source: .screenPtt)
                }

            // 2. iOS 26 `GlassEffectContainer` HUD Layer (Sibling Floating Islands, Zero Nested Glass Cards)
            VStack(spacing: 0) {
                ios26TopBar
                    .padding(.horizontal, 20)
                    .padding(.top, 12)

                if isFoamBlockMode && (vm.biopticLensOpen || vm.uiState?.pointingTarget != nil),
                   vm.uiState?.enhancementConfig.lowVisionSubType != .tunnelVisionMinify {
                    biopticFloatingWindow
                        .padding(.top, 10)
                        .offset(x: vm.uiState?.enhancementConfig.lowVisionSubType == .centralScotomaAmd ? 160 : 0)
                }

                Spacer()

                HStack(alignment: .center, spacing: 16) {
                    if shouldShowPointingCallout {
                        pointingMagnifierCalloutCard
                            .frame(maxWidth: 380)
                    }

                    Spacer()

                    if showTesterDrawer {
                        singleLayerInspectorSheet
                            .frame(width: 376, height: 492)
                            .transition(.move(edge: .trailing).combined(with: .opacity))
                    }
                }
                .padding(.horizontal, 20)
                .padding(.bottom, 10)

                Spacer()

                ios26BottomToolbar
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
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.22), value: showTesterDrawer)
        .sheet(isPresented: $vm.showCloudSettings) {
            CloudAndAmapSettingsSheet(vm: vm)
        }
        .onDisappear {
            vm.shutdown()
        }
    }

    private var shouldShowPointingCallout: Bool {
        !isFoamBlockMode && (
            vm.uiState?.pointingTarget != nil ||
                (vm.videoAutoPointAtSign && vm.uiState?.lastRecognition?.isError == false)
        )
    }

    private var biopticFloatingWindow: some View {
        let zoom = Int(vm.uiState?.enhancementConfig.biopticZoomFactor ?? 2)
        let vorSuppressed = vm.uiState?.vorMotionSuppressed == true
        let subType = vm.uiState?.enhancementConfig.lowVisionSubType ?? .contrastGlare
        let profile = vm.uiState?.enhancementConfig.clinicalProfile ?? .yellowOnBlack

        return Group {
            if vorSuppressed {
                Text("步速 > 0.55m/s · 已暂收 \(zoom)× 双焦点镜防眩晕")
                    .font(.caption.bold())
                    .foregroundStyle(Color(red: 1.0, green: 0.94, blue: 0.68))
                    .padding(.horizontal, 16)
                    .padding(.vertical, 9)
                    .ios26LiquidGlass(cornerRadius: 20, style: .deepContrastSmoke)
            } else if let bioImg = vm.biopticImage {
                VStack(spacing: 7) {
                    HStack {
                        Text("\(zoom)× 双焦点阅读镜\(subType == .centralScotomaAmd ? " · PRL偏心" : "")")
                            .font(.caption.bold())
                            .foregroundStyle(.white)
                        Spacer()
                        Text(profile.shortTagZh)
                            .font(.caption2.bold())
                            .foregroundStyle(Color(red: 1.0, green: 0.94, blue: 0.68))
                    }
                    .padding(.horizontal, 6)

                    Image(uiImage: bioImg)
                        .resizable()
                        .interpolation(.none)
                        .scaledToFill()
                        .frame(width: 294, height: 138)
                        .clipShape(RoundedRectangle(cornerRadius: 17, style: .continuous))
                }
                .padding(11)
                .frame(width: 316)
                .ios26LiquidGlass(cornerRadius: 26, style: .deepContrastSmoke)
            }
        }
    }

    // MARK: - Full-Bleed Spatial Stage

    private var interfaceOrientation: UIInterfaceOrientation {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }?.interfaceOrientation ?? .landscapeRight
    }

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

            GeometryReader { proxy in
                let profile = vm.uiState?.enhancementConfig.clinicalProfile ?? .yellowOnBlack
                let lost = vm.uiState?.trackingHealth == .lost
                let frame = vm.useLiveARKit ? vm.arAdapter.session.currentFrame : nil
                let viewport = PadViewport(
                    size: proxy.size, imageSize: vm.cameraFrameImage?.size,
                    frame: frame, orientation: interfaceOrientation
                )
                PadSpatialPresentation(
                    viewport: viewport,
                    commands: lost ? [] : vm.drawCommands,
                    hazards: lost || vm.uiState?.enhancementConfig.enabled == false ? [] : vm.uiState?.hazards ?? [],
                    detections: lost ? [] : vm.uiState?.salient2DDetections ?? [],
                    pointing: lost ? nil : vm.uiState?.pointingTarget?.roi,
                    walkway: lost ? nil : vm.uiState?.walkableOverlay,
                    elevations: lost ? [] : vm.uiState?.elevationMarkers ?? [],
                    dim: backgroundDarkenAlpha,
                    crystalline: isFoamBlockMode,
                    profile: profile,
                    inspector: showTesterDrawer,
                    lens: isFoamBlockMode && (vm.biopticLensOpen || vm.uiState?.pointingTarget != nil)
                )
            }
            .allowsHitTesting(false)

            if isFoamBlockMode && vm.uiState?.enhancementConfig.lowVisionSubType == .tunnelVisionMinify {
                TunnelVisionKeyholeSwiftView(
                    cameraImage: vm.cameraFrameImage,
                    hazards: vm.uiState?.hazards ?? []
                )
                .allowsHitTesting(false)
            }

            if let sim = vm.uiState?.visionImpairmentSim, sim != .off {
                ClinicalImpairmentSimSwiftOverlay(simMode: sim)
                    .allowsHitTesting(false)
            }
        }
    }

    // MARK: - Minimalist Single Spatial Cue Pill (Zero Vanity Brand Bar!)

    private var ios26TopBar: some View {
        let primary = vm.uiState?.primaryHazard
        let trackingLost = vm.uiState?.trackingHealth == .lost
        let signs = vm.uiState?.salient2DDetections ?? []
        let topSign = signs.first(where: { $0.category == .trafficLightRed }) ?? signs.first
        let nav = vm.uiState?.navigationTelemetry
        let navActive = nav?.state == .amapRouting || nav?.state == .simulatedRouting
        let voiceState = vm.uiState?.voiceTelemetry.state ?? .wakeArmed
        let voiceListening = (voiceState == .pttActive || voiceState == .commandWindow)

        let leftCue: String = {
            if voiceListening { return "正在聆听指令" }
            if trackingLost { return "追踪丢失" }
            if let notice = vm.uiState?.speechRateNotice, primary?.risk != .critical,
               vm.uiState?.elevationMarkers.isEmpty != false { return notice }
            switch currentTier {
            case .sighted:
                if let rf = vm.uiState?.rangefinder, let span = rf.measuredSpanM?.floatValue {
                    return String(format: "净宽 %.2f m", span)
                }
                if let rf = vm.uiState?.rangefinder, rf.enabled, let s = rf.slantDistanceM?.floatValue {
                    return String(format: "中心距 %.1f m", s)
                }
                return "空间感知"
            case .totallyBlind:
                let pitch = primary.map {
                    Int(FeedbackEvent.SpatialBeep.Companion.shared.defaultPitchForDistance(distanceM: $0.distanceM, risk: $0.risk))
                } ?? 440
                return "\(pitch) Hz"
            default:
                if let cat = vm.uiState?.targetSearchCategory { return "寻物 · \(cat.labelZh)" }
                if let h = primary {
                    let dir = SpatialMath.shared.describeDirectionZh(azimuthDeg: h.azimuthDeg)
                    return String(format: "%@ %.1fm %@", dir, h.distanceM, h.label ?? h.semantic.displayNameZh)
                }
                return "感知环境中"
            }
        }()

        let rightCue: String? = {
            if voiceListening { return nil }
            if trackingLost { return "暂停感知" }
            if currentTier == .totallyBlind { return vm.uiState?.lastAnnouncement }
            if isFoamBlockMode && topSign?.category == .trafficLightRed { return "红灯" }
            if let nav, navActive { return "\(nav.maneuver.arrowSymbol) \(nav.distanceToManeuverM)m \(nav.maneuver.labelZh)" }
            if isFoamBlockMode, let elev = vm.uiState?.elevationMarkers.first { return "高差 \(elev.heightText)" }
            if let s = topSign {
                let d = s.estimatedDistanceM.map { String(format: " %.1fm", $0.floatValue) } ?? ""
                return "\(s.category.displayNameZh)\(d)"
            }
            return nil
        }()

        return Button {
            vm.triggerVoicePushToTalk(source: .screenPtt)
        } label: {
            HStack(spacing: 8) {
                Circle()
                    .fill(voiceListening || topSign?.category == .trafficLightRed ? Color.pink : (isFoamBlockMode || trackingLost ? Color.yellow : Color.mint))
                    .frame(width: 5.5, height: 5.5)
                Text(leftCue)
                    .font(.subheadline.weight(isFoamBlockMode ? .bold : .semibold))
                    .monospacedDigit()
                    .foregroundStyle(.white)
                    .lineLimit(1)
                if let rightCue, !rightCue.isEmpty {
                    Rectangle().fill(Color.white.opacity(0.22)).frame(width: 0.75, height: 11)
                    Text(rightCue)
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(isFoamBlockMode ? Color(red: 1.0, green: 0.94, blue: 0.68) : .white.opacity(0.9))
                        .lineLimit(1)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 6)
            .ios26LiquidGlass(cornerRadius: 100, style: isFoamBlockMode ? .deepContrastSmoke : .regularInteractive)
            .environment(\.colorScheme, .dark)
            .frame(minHeight: 44)
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityHint("按下说出语音指令")
    }

    // MARK: - iOS 26 `GlassEffectContainer` Bottom Sibling Islands (Mode Capsule + Tool Union Capsule + PTT Droplet)

    private var ios26BottomToolbar: some View {
        let nav = vm.uiState?.navigationTelemetry
        let navActive = nav?.state == .amapRouting || nav?.state == .simulatedRouting
        let voiceState = vm.uiState?.voiceTelemetry.state ?? .wakeArmed
        let pttActive = (voiceState == .pttActive || voiceState == .commandWindow)
        let profile = vm.uiState?.enhancementConfig.clinicalProfile ?? .yellowOnBlack

        let tiers: [(AssistUserTier, String)] = [
            (.sighted, "健全"),
            (.lowVision, "弱视"),
            (.severeDark, "压黑"),
            (.totallyBlind, "全盲")
        ]

        let darkBar = isFoamBlockMode || colorScheme == .dark
        let modes = HStack(spacing: 0) {
            ForEach(tiers, id: \.1) { item in
                let selected = currentTier == item.0
                Button {
                    vm.setUserTier(item.0)
                } label: {
                    Text(item.1)
                        .font(.body.weight(selected ? .semibold : .medium))
                        .lineLimit(1)
                        .foregroundStyle(selected && !darkBar ? Color(red: 0, green: 0.29, blue: 0.66) : Color.primary)
                        .frame(minWidth: 52, minHeight: 44)
                        .background {
                            if selected {
                                Capsule().fill(Color.white.opacity(darkBar ? 0.22 : 0.56))
                                    .matchedGeometryEffect(id: "tier", in: tierSelection)
                            }
                        }
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(selected ? .isSelected : [])
            }
        }
        .padding(4)
        .ios26LiquidGlass(cornerRadius: 100, style: barGlassStyle)
        .animation(reduceMotion ? nil : .spring(duration: 0.30, bounce: 0.08), value: currentTier)

        let tools = HStack(spacing: 0) {
            if currentTier == .sighted {
                unifiedToolItem(systemName: "ruler", caption: "测距", selected: vm.uiState?.rangefinder.enabled == true) {
                    vm.toggleRangefinder()
                }
                unifiedToolItem(systemName: "location.north", caption: "导航", selected: navActive) {
                    vm.toggleSimulatedAmapRoute()
                }
                unifiedToolItem(systemName: "circle.hexagongrid", caption: vm.uiState?.visionImpairmentSim == .off ? "仿真" : "视障", selected: vm.uiState?.visionImpairmentSim != .off) {
                    vm.cycleVisionImpairmentSim()
                }
                unifiedToolItem(systemName: "sidebar.right", caption: showTesterDrawer ? "收起" : "检视", selected: showTesterDrawer) {
                    vm.toggleDrawer()
                }
            } else if isFoamBlockMode {
                let magText = vm.biopticLensOpen ? "\(vm.uiState?.enhancementConfig.biopticZoomFactor ?? 2)×镜" : "放大"
                unifiedToolItem(systemName: "magnifyingglass", caption: magText, selected: vm.biopticLensOpen, warmTint: true) {
                    vm.toggleOrCycleBioptic()
                }
                unifiedToolItem(systemName: "circle.lefthalf.filled", caption: profile.shortTagZh, selected: profile != .yellowOnBlack, warmTint: true) {
                    vm.cycleClinicalColor()
                }
                unifiedToolItem(systemName: "eye", caption: vm.uiState?.enhancementConfig.lowVisionSubType.shortTagZh ?? "轮廓", selected: vm.uiState?.enhancementConfig.lowVisionSubType != .contrastGlare, warmTint: true) {
                    vm.cycleLowVisionSubType()
                }
                unifiedToolItem(systemName: "sparkles", caption: vm.uiState?.targetSearchCategory?.labelZh ?? "寻物", selected: vm.uiState?.targetSearchCategory != nil, warmTint: true) {
                    vm.cycleTargetSearch()
                }
            } else {
                unifiedToolItem(systemName: "speaker.wave.2.fill", caption: "播报", selected: true) {
                    vm.speakImmediateSceneBrief()
                }
                unifiedToolItem(systemName: "doc.text.viewfinder", caption: vm.videoAutoPointAtSign ? "读字开" : "读字", selected: vm.videoAutoPointAtSign) {
                    vm.toggleVideoAutoPoint()
                }
                unifiedToolItem(systemName: "location.north.fill", caption: "导航", selected: navActive) {
                    vm.toggleSimulatedAmapRoute()
                }
            }
        }
        .padding(4)
        .ios26LiquidGlass(cornerRadius: 100, style: barGlassStyle)

        let voice = Button {
            vm.triggerVoicePushToTalk(source: .screenPtt)
        } label: {
            Image(systemName: pttActive ? "waveform" : "mic.fill")
                .font(.title3.weight(.semibold))
                .foregroundStyle(pttActive ? Color.white : Color.primary)
                .frame(width: 52, height: 52)
                .contentShape(Circle())
                .ios26LiquidGlass(cornerRadius: 100, style: pttActive ? .tintCoral : .voice)
        }
        .buttonStyle(.plain)
        .accessibilityLabel(pttActive ? "正在聆听指令" : "语音指令")

        return Ios26GlassEffectContainer(spacing: 6) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 12) {
                    modes
                    tools
                    voice
                }
                    .fixedSize(horizontal: true, vertical: false)
                VStack(spacing: 10) {
                    modes
                    HStack(spacing: 12) {
                        tools
                        voice
                    }
                }
            }
        }
        .environment(\.colorScheme, isFoamBlockMode ? .dark : colorScheme)
    }

    private func unifiedToolItem(
        systemName: String,
        caption: String,
        selected: Bool,
        warmTint: Bool = false,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Image(systemName: systemName)
                .font(.system(size: 19, weight: .medium))
                .foregroundStyle(.primary)
                .frame(width: 44, height: 44)
                .contentShape(Circle())
                .overlay(alignment: .bottom) {
                    if selected {
                        Circle()
                            .fill(warmTint ? Color.yellow : (colorScheme == .dark ? .mint : .teal))
                            .frame(width: 4, height: 4)
                            .padding(.bottom, 3)
                    }
                }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(caption)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func sheetInlineChip(
        label: String,
        selected: Bool = false,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            Text(label)
                .font(.footnote.weight(selected ? .semibold : .medium))
                .foregroundStyle(selected ? Color(red: 0.05, green: 0.15, blue: 0.24) : .white)
                .padding(.horizontal, 10)
                .frame(minHeight: 36)
                .background(selected ? Color.white.opacity(0.92) : Color.white.opacity(0.08), in: Capsule())
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    // MARK: - Single-Layer Pointing / Sobel Magnifier Liquid Glass Callout

    private var pointingMagnifierCalloutCard: some View {
        let subtitle = vm.uiState?.lastRecognition?.summaryText ?? vm.uiState?.lastAnnouncement ?? "指向目标识读中"
        return HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 5) {
                Text("指向识读与边缘增强")
                    .font(.subheadline.bold())
                    .foregroundStyle(Color(red: 1.0, green: 0.94, blue: 0.68))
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
                    .frame(width: 106, height: 80)
                    .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
            }
        }
        .padding(13)
        .ios26LiquidGlass(cornerRadius: 24, style: .tintMint)
    }

    // MARK: - Single-Layer Non-Nested Floating Liquid Glass Inspector Sheet

    private var singleLayerInspectorSheet: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("空间感知检视")
                    .font(.subheadline.bold())
                    .foregroundStyle(.white)
                Spacer()
                sheetInlineChip(label: "导航/云密钥") {
                    vm.showCloudSettings = true
                }
            }

            HStack(spacing: 4) {
                ForEach(PadTesterTab.allCases, id: \.self) { tab in
                    sheetInlineChip(label: tab.labelZh, selected: activeTab == tab) {
                        activeTab = tab
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(3)
            .background(Color.primary.opacity(0.04), in: Capsule())

            Rectangle().fill(Color.white.opacity(0.18)).frame(height: 0.75)

            switch activeTab {
            case .vision:
                testerVisionTab
            case .amap:
                testerAmapTab
            case .debug:
                testerDebugTab
            }
        }
        .padding(16)
        .ios26LiquidGlass(cornerRadius: 28, style: .regular)
        .environment(\.colorScheme, .dark)
    }

    private var testerVisionTab: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(vm.showColorAnnotatedPreview ? "实景检出与测距" : "3×3 Sobel 边缘镜")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                Spacer()
                sheetInlineChip(label: vm.showColorAnnotatedPreview ? "切Sobel" : "切检出图") {
                    vm.showColorAnnotatedPreview.toggle()
                }
            }

            ZStack {
                RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Color.primary.opacity(0.04))
                if vm.showColorAnnotatedPreview, let camImg = vm.cameraFrameImage {
                    Image(uiImage: camImg)
                        .resizable()
                        .scaledToFit()
                        .overlay(
                            PadDetectionInset(
                                detections: vm.uiState?.salient2DDetections ?? [],
                                pointingRoi: vm.uiState?.pointingTarget?.roi
                            )
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                } else if !vm.showColorAnnotatedPreview, let magImg = vm.magnifierImage {
                    Image(uiImage: magImg)
                        .resizable()
                        .interpolation(.none)
                        .scaledToFit()
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                } else {
                    Text("等待场景图像帧...")
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.75))
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 195)

            let elevText = vm.uiState?.elevationMarkers.first?.labelZh ?? "暂无高差数据"
            let clearM = vm.uiState?.walkableOverlay.safeClearanceM ?? 0
            Text(String(format: "安全走廊 %.1fm · %@ · 播报：“%@”", clearM, elevText, vm.uiState?.lastAnnouncement ?? "就绪"))
                .font(.caption.bold())
                .foregroundStyle(.white)

            LightMatrixGridView(
                grid: vm.uiState?.lightPerceptionGrid,
                enabled: vm.uiState?.enhancementConfig.enableLightPerceptionBlocks == true,
                brightPhase: vm.slowPulseBrightPhase
            )
            .frame(height: 90)
        }
    }

    private var testerAmapTab: some View {
        let nav = vm.uiState?.navigationTelemetry
        return VStack(alignment: .leading, spacing: 10) {
            Text("步行目的地")
                .font(.caption.bold())
                .foregroundStyle(.white)

            HStack(spacing: 8) {
                TextField("输入目的地", text: $vm.destinationInput)
                    .textFieldStyle(.roundedBorder)
                    .font(.caption)
                sheetInlineChip(label: "算路", selected: true) {
                    vm.startLiveWalkingNavigation()
                }
            }

            Rectangle().fill(Color.white.opacity(0.18)).frame(height: 0.75)

            VStack(alignment: .leading, spacing: 6) {
                Text(nav?.state.labelZh ?? "未启动")
                    .font(.caption.bold())
                    .foregroundStyle(Color(red: 0.26, green: 0.96, blue: 0.77))
                if let nav, nav.state == .amapRouting || nav.state == .simulatedRouting {
                    Text("\(nav.maneuver.arrowSymbol) \(nav.distanceToManeuverM) m \(nav.maneuver.labelZh) · 剩余 \(nav.remainingTotalM) m")
                        .font(.subheadline.bold())
                        .monospacedDigit()
                        .foregroundStyle(Color(red: 1, green: 0.94, blue: 0.68))
                }
                Text("点按麦克风或双击画面，说“导航去地铁站”。")
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.82))
            }

            Spacer()

            HStack(spacing: 8) {
                sheetInlineChip(label: "模拟路线回放", selected: true) {
                    vm.toggleSimulatedAmapRoute()
                }
                sheetInlineChip(label: "停止导航") {
                    vm.stopNavigation()
                }
            }
        }
    }

    private var testerDebugTab: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text("按键语音操控 + Siri 快捷指令联动")
                    .font(.caption.bold())
                    .foregroundStyle(.white)

                HStack(spacing: 6) {
                    sheetInlineChip(label: "按键直说", selected: true) {
                        vm.triggerVoicePushToTalk(source: .screenPtt)
                    }
                    sheetInlineChip(label: "弱视泡沫") {
                        vm.submitSimulatedVoiceCommand("切换到弱视泡沫")
                    }
                    sheetInlineChip(label: "播报路况") {
                        vm.submitSimulatedVoiceCommand("前方什么情况")
                    }
                }

                HStack(spacing: 6) {
                    sheetInlineChip(label: "找楼梯") {
                        vm.submitSimulatedVoiceCommand("找一下楼梯")
                    }
                    sheetInlineChip(label: "放大四倍") {
                        vm.submitSimulatedVoiceCommand("放大四倍")
                    }
                }

                Rectangle().fill(Color.white.opacity(0.18)).frame(height: 0.75)

                HStack(spacing: 6) {
                    ForEach(PadSensorSourceMode.allCases, id: \.self) { mode in
                        sheetInlineChip(label: mode.labelZh, selected: vm.sourceMode == mode) {
                            vm.selectSourceMode(mode)
                        }
                    }
                }

                if vm.useLiveARKit {
                    HStack(spacing: 6) {
                        sheetInlineChip(label: tapOcrMode ? "触屏：读字OCR" : "触屏：识物", selected: true) {
                            tapOcrMode.toggle()
                        }
                        sheetInlineChip(label: "恢复追踪") {
                            vm.clearArScreenTap()
                        }
                    }
                }

                HStack {
                    Text("播报语速")
                    Spacer()
                    Text("\(vm.uiState?.speechRatePercent ?? 100)%").monospacedDigit()
                }
                .font(.headline)
                .accessibilityElement(children: .combine)
                .accessibilityAdjustableAction { direction in
                    switch direction {
                    case .increment: vm.adjustSpeechRate(1)
                    case .decrement: vm.adjustSpeechRate(-1)
                    @unknown default: break
                    }
                }
                HStack(spacing: 6) {
                    sheetInlineChip(label: "慢一点") { vm.adjustSpeechRate(-1) }
                    sheetInlineChip(label: "恢复原速") { vm.adjustSpeechRate(0) }
                    sheetInlineChip(label: "快一点") { vm.adjustSpeechRate(1) }
                }
                HStack(spacing: 6) {
                    sheetInlineChip(label: vm.uiState?.acousticProfile.displayNameZh ?? "安静防扰") {
                        vm.cycleAcousticProfile()
                    }
                    sheetInlineChip(label: vm.uiState?.voiceMuted == true ? "已静音" : "声音开", selected: vm.uiState?.voiceMuted != true) {
                        vm.toggleVoiceMute()
                    }
                    let isCloud = vm.uiState?.recognitionMode == .hybridCloud
                    sheetInlineChip(label: isCloud ? "AI:云增强" : "AI:离线Vision") {
                        vm.toggleRecognitionMode()
                    }
                }

                Text("17字节LED协议帧：\(vm.ledPacketHex)")
                    .font(.system(size: 10, design: .monospaced))
                    .foregroundStyle(.white.opacity(0.65))
                    .lineLimit(1)
            }
        }
    }
}

// MARK: - Camera projection shared by the exposure mask, the floor and object outlines

private struct PadViewport {
    let size: CGSize
    let imageTransform: CGAffineTransform
    let camera: ARCamera?
    let orientation: UIInterfaceOrientation

    init(size: CGSize, imageSize: CGSize?, frame: ARFrame?, orientation: UIInterfaceOrientation) {
        self.size = size
        self.camera = frame?.camera
        self.orientation = orientation
        if let frame, size.width > 0, size.height > 0 {
            imageTransform = frame.displayTransform(for: orientation, viewportSize: size)
                .concatenating(CGAffineTransform(scaleX: size.width, y: size.height))
        } else {
            let source = imageSize ?? CGSize(width: 4, height: 3)
            let scale = max(size.width / max(1, source.width), size.height / max(1, source.height))
            let w = source.width * scale
            let h = source.height * scale
            imageTransform = CGAffineTransform(a: w, b: 0, c: 0, d: h,
                                              tx: (size.width - w) / 2, ty: (size.height - h) / 2)
        }
    }

    func point(_ p: BlindAssistShared.NormalizedPoint) -> CGPoint {
        CGPoint(x: CGFloat(p.u), y: CGFloat(p.v)).applying(imageTransform)
    }

    func rect(_ r: Roi) -> CGRect {
        CGRect(x: CGFloat(r.left), y: CGFloat(r.top),
               width: CGFloat(r.right - r.left), height: CGFloat(r.bottom - r.top))
            .applying(imageTransform).standardized
    }

    private func project(_ p: SIMD3<Float>) -> CGPoint? {
        if let camera {
            let local = simd_inverse(camera.transform) * SIMD4<Float>(p, 1)
            guard local.z < -0.12 else { return nil }
            return camera.projectPoint(p, orientation: orientation, viewportSize: size)
        }
        guard p.z < -0.12 else { return nil }
        // Replay uses the same pinhole field of view as the recorded image.
        let u = 0.5 + CGFloat(p.x / -p.z) / (2 * tan(CGFloat.pi * 33 / 180))
        let v = 0.5 - CGFloat((p.y - 1.60) / -p.z) / (2 * tan(CGFloat.pi * 25.925 / 180))
        return CGPoint(x: u, y: v).applying(imageTransform)
    }

    func corners(_ center: Vec3, _ extent: Vec3, _ roi: Roi?) -> [CGPoint] {
        let c = SIMD3<Float>(center.x, center.y, center.z)
        let x = max(0.035, extent.x / 2)
        let y = max(0.035, extent.y / 2)
        let z = max(0.035, extent.z / 2)
        let eye = camera?.transform.columns.3
        let front = (eye?.z ?? 0) >= center.z ? z : -z
        var points = [CGPoint]()
        for dz in [front, -front] {
            for dx in [SIMD2<Float>(-x, y), .init(x, y), .init(x, -y), .init(-x, -y)] {
                guard let p = project(c + SIMD3<Float>(dx, dz)) else { return [] }
                points.append(p)
            }
        }
        // Recorded videos may have an IMU pitch offset. Fit the projected vertices to the
        // observed bounds while preserving the relative depths of the two faces.
        if camera == nil, let roi {
            let b = padPath(points).boundingRect
            let r = rect(roi)
            guard b.width > 0, b.height > 0, r.width > 0, r.height > 0 else { return [] }
            return points.map { p in
                CGPoint(x: r.minX + (p.x - b.minX) * r.width / b.width,
                        y: r.minY + (p.y - b.minY) * r.height / b.height)
            }
        }
        return points
    }
}

private func padPath(_ points: [CGPoint], closed: Bool = true) -> Path {
    Path { path in
        guard let first = points.first else { return }
        path.move(to: first)
        for pt in points.dropFirst() { path.addLine(to: pt) }
        if closed { path.closeSubpath() }
    }
}

private struct PadMark {
    let corners: [CGPoint]
    let bounds: CGRect
    let aperture: Path
    let accent: Color
    let label: String
    let critical: Bool

    init(_ rect: CGRect, _ color: Color, _ title: String,
         corners: [CGPoint] = [], contour: [CGPoint] = [], critical: Bool = false) {
        self.critical = critical
        self.corners = corners
        bounds = rect
        accent = color
        label = title
        if contour.count >= 3 {
            aperture = padPath(contour)
        } else if corners.count == 8 {
            aperture = padPath(Array(corners.prefix(4)))
        } else {
            aperture = Path(roundedRect: rect, cornerRadius: min(rect.width, rect.height) * 0.24)
        }
    }
}

private struct PadSpatialPresentation: View {
    let viewport: PadViewport
    let commands: [DrawCommand]
    let hazards: [Hazard]
    let detections: [Salient2DDetection]
    let pointing: Roi?
    let walkway: WalkableGroundOverlay?
    let elevations: [ElevationHazardMarker]
    let dim: Double
    let crystalline: Bool
    let profile: ClinicalColorProfile
    let inspector: Bool
    let lens: Bool

    private var veil: Color {
        if crystalline && profile == .blackOnWhite { return Color(white: 0.95) }
        if crystalline && profile == .yellowOnNavy { return Color(red: 0.016, green: 0.055, blue: 0.14) }
        return Color(red: 0.016, green: 0.031, blue: 0.067)
    }

    private func accent(_ critical: Bool) -> Color {
        if crystalline && profile != .yellowOnBlack {
            let c = critical ? profile.criticalPrimaryRgba : profile.warnRgba
            return Color(red: Double(c.r), green: Double(c.g), blue: Double(c.b))
        }
        if critical { return Color(red: 1, green: 0.48, blue: 0.38) }
        return crystalline ? Color(red: 0.90, green: 0.95, blue: 1) : Color(red: 0.59, green: 0.90, blue: 1)
    }

    private func collectMarks() -> [PadMark] {
        let frame = CGRect(origin: .zero, size: viewport.size)
        var result: [PadMark] = []
        // Filter before limiting the count. Background and mesh commands have no label.
        for cmd in commands {
            guard let box = cmd as? DrawCommandHighlightBox else { continue }
            let hazard = hazards.first { h in
                abs(h.worldPosition.x - box.center.x) < 0.01 &&
                abs(h.worldPosition.y - box.center.y) < 0.01 &&
                abs(h.worldPosition.z - box.center.z) < 0.01
            }
            let points = viewport.corners(box.center, box.size, hazard?.imageRoi)
            guard points.count == 8 else { continue }
            let rect = padPath(points).boundingRect
            guard rect.intersects(frame) else { continue }
            let color = accent(box.risk == .critical)
            let name = hazard?.semantic == .human ? "行人" : (box.label ?? "障碍物")
            let range = hazard.map { String(format: "  %.1f m", $0.distanceM) } ?? ""
            let outline = hazard?.contourPolygon.map(viewport.point) ?? []
            result.append(PadMark(rect, color, name + range, corners: points, contour: outline, critical: box.risk == .critical))
            if result.count == 3 { break }
        }
        // Nearby low-risk pedestrians can have image-space bounds without a mesh command.
        for h in hazards where h.semantic == .human && h.risk == .low && h.distanceM <= 4.6 {
            guard result.count < 3, let roi = h.imageRoi else { continue }
            let points = viewport.corners(h.worldPosition, h.size, roi)
            guard points.count == 8 else { continue }
            let bounds = padPath(points).boundingRect
            let center = CGPoint(x: bounds.midX, y: bounds.midY)
            guard bounds.intersects(frame), !result.contains(where: { $0.bounds.contains(center) }) else { continue }
            result.append(PadMark(bounds, accent(false), String(format: "行人  %.1f m", h.distanceM),
                                  corners: points, contour: h.contourPolygon.map(viewport.point)))
        }
        func insertPlane(_ rect: CGRect, _ color: Color, _ name: String) {
            guard !rect.isEmpty, rect.intersects(frame), !result.contains(where: {
                $0.corners.isEmpty && $0.bounds.intersects(rect)
            }) else { return }
            result.append(PadMark(rect, color, name))
        }
        if let pointing { insertPlane(viewport.rect(pointing), .mint, "指向识读") }
        for signal in detections.lazy.filter({ $0.category != .zebraCrossing }).prefix(2) {
            let color: Color
            switch signal.category {
            case .trafficLightRed, .signNoEntry: color = .pink
            case .trafficLightYellow, .signCautionHazard: color = .yellow
            default: color = .mint
            }
            let distance = signal.estimatedDistanceM.map { String(format: "  %.1f m", $0.floatValue) } ?? ""
            insertPlane(viewport.rect(signal.roi).insetBy(dx: -4, dy: -4),
                        color, signal.category.displayNameZh + distance)
        }
        for cmd in commands {
            guard let plane = cmd as? DrawCommandPlanarTargetHighlight else { continue }
            let rect = plane.roi.map(viewport.rect) ?? padPath(viewport.corners(plane.center, plane.size, nil)).boundingRect
            insertPlane(rect, .mint, plane.label ?? "标识")
        }
        return result
    }

    var body: some View {
        let marks = collectMarks()
        let labels = placeLabels(marks)
        ZStack(alignment: .topLeading) {
            Canvas { context, size in
                if dim > 0.01 {
                    context.fill(Path(CGRect(origin: .zero, size: size)), with: .color(veil.opacity(dim)))
                }
                drawFloor(in: &context)
                // Punch through this canvas only. The ARKit camera and video remain sharp.
                var cutout = context
                cutout.blendMode = .destinationOut
                cutout.addFilter(.blur(radius: crystalline ? 4 : 1))
                for mark in marks {
                    cutout.fill(mark.aperture, with: .color(.white))
                }
                for mark in marks.reversed() {
                    if mark.corners.count == 8 {
                        drawVolume(mark, in: &context)
                    } else {
                        let shape = CornerBracketShape(cornerRadius: 10).path(in: mark.bounds)
                        var glow = context
                        glow.addFilter(.blur(radius: 5))
                        glow.stroke(shape, with: .color(mark.accent.opacity(0.68)), lineWidth: 5)
                        context.stroke(shape, with: .color(mark.accent), lineWidth: crystalline ? 2.4 : 1.5)
                    }
                }
            }
            ForEach(Array(labels.enumerated()), id: \.offset) { _, item in
                HStack(spacing: 6) {
                    Circle().fill(item.accent).frame(width: 5, height: 5)
                    Text(item.title)
                        .font(.subheadline.weight(.semibold))
                        .monospacedDigit()
                        .lineLimit(1)
                        .foregroundStyle(.white)
                }
                .frame(width: item.frame.width, height: item.frame.height)
                .ios26LiquidGlass(cornerRadius: 100, style: crystalline ? .deepContrastSmoke : .regular)
                .environment(\.colorScheme, .dark)
                .position(x: item.frame.midX, y: item.frame.midY)
            }
        }
        .clipped()
    }

    // The texture never changes with the frame clock. One tiny premultiplied tile
    // supplies crystal facets for all visible faces, with no camera readback.
    private static let grains: CGImage? = {
        let n = 128
        var seed: UInt32 = 0xC1A4D8
        var pixels = [UInt8](repeating: 0, count: n * n * 4)
        for i in stride(from: 0, to: pixels.count, by: 4) {
            seed = 1_664_525 &* seed &+ 1_013_904_223
            let value = UInt8(truncatingIfNeeded: seed >> 24)
            let light = value > 75
            let alpha: UInt8 = light ? (value > 242 ? 44 : value / 10) : value / 5
            let v = light ? alpha : 0
            pixels[i] = v
            pixels[i + 1] = v
            pixels[i + 2] = v
            pixels[i + 3] = alpha
        }
        guard let provider = CGDataProvider(data: Data(pixels) as CFData) else { return nil }
        return CGImage(width: n, height: n, bitsPerComponent: 8, bitsPerPixel: 32,
                       bytesPerRow: n * 4, space: CGColorSpaceCreateDeviceRGB(),
                       bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: true, intent: .defaultIntent)
    }()

    // Round the silhouette of the eight projected corners. The face vertices
    // themselves retain their world-space depth and share all common edges.
    private func roundedHull(_ vertices: [CGPoint], radius: CGFloat) -> Path {
        let ordered = vertices.sorted { $0.x == $1.x ? $0.y < $1.y : $0.x < $1.x }
        func chain(_ points: [CGPoint]) -> [CGPoint] {
            var output = [CGPoint]()
            for p in points {
                while output.count >= 2 {
                    let a = output[output.count - 2], b = output[output.count - 1]
                    let cross = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
                    if cross > 0 { break }
                    output.removeLast()
                }
                output.append(p)
            }
            return Array(output.dropLast())
        }
        let hull = chain(ordered) + chain(Array(ordered.reversed()))
        guard hull.count >= 3 else { return Path() }
        var path = Path()
        for i in hull.indices {
            let corner = hull[i]
            func along(_ target: CGPoint) -> CGPoint {
                let dx = target.x - corner.x, dy = target.y - corner.y
                let t = min(0.38, radius / max(0.1, hypot(dx, dy)))
                return CGPoint(x: corner.x + t * dx, y: corner.y + t * dy)
            }
            let before = along(hull[(i + hull.count - 1) % hull.count])
            let after = along(hull[(i + 1) % hull.count])
            if i == 0 { path.move(to: before) } else { path.addLine(to: before) }
            path.addQuadCurve(to: after, control: corner)
        }
        path.closeSubpath()
        return path
    }

    private func drawCrystal(_ mark: PadMark, in context: GraphicsContext) {
        let p = mark.corners, bounds = mark.bounds
        let radius = min(22, 0.115 * min(bounds.width, bounds.height))
        let shape = roundedHull(p, radius: radius)
        let custom = profile != .yellowOnBlack
        let bright: Color = custom ? mark.accent : .white
        let base = mark.accent
        let sideColor: Color = custom || mark.critical ? base : Color(red: 0.63, green: 0.76, blue: 0.86)
        let top = CGPoint(x: bounds.minX, y: bounds.minY)
        let bottom = CGPoint(x: bounds.maxX, y: bounds.maxY)
        var body = context
        body.clip(to: shape)
        func gradient(_ colors: [Color]) -> GraphicsContext.Shading {
            .linearGradient(Gradient(colors: colors), startPoint: top, endPoint: bottom)
        }
        body.fill(shape, with: gradient([bright.opacity(0.42), base.opacity(0.20), base.opacity(0.26)]))
        // Frost all the negative space in the volume, preserving detail at the target.
        var frost = body
        frost.clip(to: mark.aperture, options: .inverse)
        frost.fill(shape, with: gradient([bright.opacity(0.76), base.opacity(0.58), sideColor.opacity(0.61)]))

        // A face contributes only when oriented towards the camera.
        func winding(_ indices: [Int]) -> CGFloat {
            var area: CGFloat = 0
            for i in indices.indices {
                let a = p[indices[i]], b = p[indices[(i + 1) % indices.count]]
                area += a.x * b.y - b.x * a.y
            }
            return area
        }
        let facing = winding([0, 1, 2, 3])
        func face(_ indices: [Int], _ colors: [Color]) {
            guard winding(indices) * facing > 0 else { return }
            let polygon = padPath(indices.map { p[$0] })
            body.fill(polygon, with: gradient(colors))
            var bevel = body
            bevel.addFilter(.blur(radius: max(0.6, radius * 0.29)))
            bevel.stroke(polygon, with: .color(bright.opacity(0.31)),
                         style: StrokeStyle(lineWidth: radius * 0.76, lineJoin: .round))
        }
        let side = [bright.opacity(0.36), sideColor.opacity(0.72), sideColor.opacity(0.77)]
        face([0, 3, 7, 4], side)
        face([1, 5, 6, 2], side)
        face([0, 4, 5, 1], [bright.opacity(0.87), base.opacity(0.51)])
        face([2, 6, 7, 3], [base.opacity(0.41), sideColor.opacity(0.69)])
        if let grain = Self.grains {
            let tile = max(48, min(106, 0.55 * bounds.width))
            body.withCGContext { cg in
                cg.translateBy(x: p[0].x, y: p[0].y)
                cg.rotate(by: atan2(p[1].y - p[0].y, p[1].x - p[0].x))
                cg.draw(grain, in: CGRect(x: 0, y: 0, width: tile, height: tile), byTiling: true)
            }
        }
    }

    private func drawVolume(_ mark: PadMark, in ctx: inout GraphicsContext) {
        if crystalline {
            drawCrystal(mark, in: ctx)
            return
        }
        let points = mark.corners
        let color = mark.accent
        let ink = Color.white
        let right = points[5].x > points[1].x
        let side = right ? [1, 5, 6, 2] : [0, 4, 7, 3]
        let foot = padPath([2, 3, 7, 6].map { points[$0] })
        var contact = ctx
        contact.addFilter(.blur(radius: 8))
        contact.fill(foot, with: .color(color.opacity(0.17)))

        ctx.fill(padPath(side.map { points[$0] }), with: .color(color.opacity(0.11)))
        ctx.fill(padPath([0, 1, 5, 4].map { points[$0] }), with: .color(.white.opacity(0.11)))

        func edge(_ a: CGPoint, _ b: CGPoint, opacity: Double) {
            let line = padPath([a, b], closed: false)
            let length = hypot(b.x - a.x, b.y - a.y)
            guard length > 0.5 else { return }
            ctx.stroke(line, with: .color(color.opacity(opacity)), lineWidth: 1.05)
            let t = min(0.24, 12 / length)
            for (start, end) in [(a, b), (b, a)] {
                let tip = CGPoint(x: start.x + (end.x - start.x) * t, y: start.y + (end.y - start.y) * t)
                ctx.stroke(padPath([start, tip], closed: false), with: .color(ink.opacity(opacity)),
                           style: StrokeStyle(lineWidth: 1.75, lineCap: .round))
            }
        }
        for i in 0..<4 {
            let j = (i + 1) % 4
            edge(points[i + 4], points[j + 4], opacity: i == (right ? 1 : 3) ? 0.65 : 0.23)
            edge(points[i], points[i + 4], opacity: 0.63)
            edge(points[i], points[j], opacity: 0.91)
        }
    }

    private func drawFloor(in ctx: inout GraphicsContext) {
        if let walkway, walkway.polygon.count == 6 {
            let p = walkway.polygon.map(viewport.point)
            let stop = walkway.isStopBeforeRedOrDrop || elevations.contains(where: { $0.isDropOff }) ||
                detections.contains(where: { $0.category == .trafficLightRed })
            let color = stop ? Color.cyan : Color.mint
            let base = CGPoint(x: (p[0].x + p[5].x)/2, y: (p[0].y + p[5].y)/2)
            let far = CGPoint(x: (p[2].x + p[3].x)/2, y: (p[2].y + p[3].y)/2)
            let wash = GraphicsContext.Shading.linearGradient(
                Gradient(colors: [.clear, color.opacity(crystalline ? 0.34 : 0.19), .clear]),
                startPoint: far, endPoint: base
            )
            var floor = ctx
            floor.addFilter(.blur(radius: 12))
            floor.fill(padPath(p), with: wash)
            var rims = ctx
            rims.addFilter(.blur(radius: 2.5))
            for flank in [Array(p[0...2]), Array(p[3...5])] {
                rims.stroke(padPath(flank, closed: false), with: wash, lineWidth: 4)
            }
        }
        for marker in elevations.prefix(2) {
            let a = viewport.point(marker.leftPoint)
            let b = viewport.point(marker.rightPoint)
            let height = min(19, max(5, CGFloat(abs(marker.heightDeltaCm)) * 0.7))
            let sign: CGFloat = marker.isDropOff ? 1 : -1
            let c = CGPoint(x: b.x, y: b.y + sign * height)
            let d = CGPoint(x: a.x, y: a.y + sign * height)
            let light = Color(red: 1, green: 0.79, blue: 0.34)
            let line = padPath([a, b], closed: false)
            let start = CGPoint(x: (a.x + b.x)/2, y: (a.y + b.y)/2)
            let end = CGPoint(x: start.x, y: start.y + sign * height)
            ctx.fill(padPath([a, b, c, d]), with: .linearGradient(
                Gradient(colors: [light.opacity(0.38), .clear]), startPoint: start, endPoint: end
            ))
            var glow = ctx
            glow.addFilter(.blur(radius: 6))
            glow.stroke(line, with: .color(light.opacity(0.56)), lineWidth: 6)
            ctx.stroke(line, with: .color(Color(red: 1, green: 0.92, blue: 0.65)), lineWidth: crystalline ? 2.3 : 1.5)
        }
    }

    private struct LabelPlacement {
        let frame: CGRect
        let title: String
        let accent: Color
    }

    private func placeLabels(_ marks: [PadMark]) -> [LabelPlacement] {
        let size = viewport.size
        let rightMargin: CGFloat = inspector ? 410 : 16
        let safe = CGRect(x: 16, y: 86, width: size.width - rightMargin - 16, height: size.height - 198)
        guard size.width > rightMargin + 100, size.height > 238 else { return [] }
        var reserved = marks.map(\.bounds)
        if lens {
            reserved.append(CGRect(x: size.width / 2 - 318, y: 50, width: 636, height: 222))
        }
        var labels = [LabelPlacement]()
        func place(_ text: String, _ color: Color, _ bounds: CGRect) {
            let anchor = bounds.intersection(safe)
            guard !anchor.isNull else { return }
            let font = UIFont.preferredFont(forTextStyle: .subheadline)
            let width = min(safe.width, ceil((text as NSString).size(withAttributes: [.font: font]).width) + 41)
            let height = max(31, font.lineHeight + 9)
            let x = min(safe.maxX - width, max(safe.minX, anchor.midX - width/2))
            let y = min(safe.maxY - height, max(safe.minY, anchor.midY - height/2))
            let options = [
                CGPoint(x: x, y: anchor.minY - height - 10),
                CGPoint(x: anchor.maxX + 10, y: y),
                CGPoint(x: anchor.minX - width - 10, y: y),
                CGPoint(x: x, y: anchor.maxY + 10)
            ]
            for origin in options {
                let r = CGRect(origin: origin, size: CGSize(width: width, height: height))
                if safe.contains(r) && !reserved.contains(where: { $0.intersects(r) }) {
                    labels.append(LabelPlacement(frame: r, title: text, accent: color))
                    reserved.append(r.insetBy(dx: -4, dy: -4))
                    break
                }
            }
        }
        for m in marks { place(m.label, m.accent, m.bounds) }
        for marker in elevations.prefix(2) {
            let p = viewport.point(marker.leftPoint), q = viewport.point(marker.rightPoint)
            let line = padPath([p, q], closed: false).boundingRect.insetBy(dx: 0, dy: -5)
            let tag = (marker.isDropOff ? "落差 " : "台阶 ") + marker.heightText
            place(tag, .yellow, line)
        }
        return labels
    }
}

private struct TunnelVisionKeyholeSwiftView: View {
    let cameraImage: UIImage?
    let hazards: [Hazard]

    var body: some View {
        ZStack(alignment: .top) {
            if let img = cameraImage {
                Image(uiImage: img)
                    .resizable()
                    .scaledToFit()
                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .padding(8)
            }
            Text("0.42× 管状广角微缩窗 (±65°周边汇入)")
                .font(.caption2.bold())
                .foregroundStyle(.white)
                .padding(.horizontal, 10)
                .padding(.vertical, 3)
                .shadow(color: .black.opacity(0.78), radius: 3, y: 1)
                .clipShape(Capsule())
                .padding(.top, 12)
        }
        .frame(width: 332, height: 194)
        .ios26LiquidGlass(cornerRadius: 26, style: .deepContrastSmoke)
    }
}

private struct ClinicalImpairmentSimSwiftOverlay: View {
    let simMode: VisionImpairmentSimMode

    var body: some View {
        GeometryReader { geo in
            let r = min(geo.size.width, geo.size.height) * 0.24
            switch simMode {
            case .macularScotomaAmd:
                RadialGradient(
                    colors: [Color.black.opacity(0.96), Color.black.opacity(0.84), .clear],
                    center: .center,
                    startRadius: 0,
                    endRadius: r
                )
            case .tunnelGlaucoma:
                RadialGradient(
                    colors: [.clear, Color.black.opacity(0.92), Color.black.opacity(0.98)],
                    center: .center,
                    startRadius: r * 0.85,
                    endRadius: max(geo.size.width, geo.size.height) * 0.62
                )
            case .cataractHazeBlueLoss:
                Color(red: 0.56, green: 0.48, blue: 0.32).opacity(0.45)
            case .achromatopsiaGray:
                Color.white.opacity(0.32)
            default:
                EmptyView()
            }
        }
    }
}

private struct CornerBracketShape: Shape {
    let cornerRadius: CGFloat

    func path(in rect: CGRect) -> Path {
        let r = min(cornerRadius, min(rect.width, rect.height) * 0.25)
        let arm = min(28, max(12, min(rect.width, rect.height) * 0.27))
        var p = Path()

        p.move(to: CGPoint(x: rect.minX, y: rect.minY + arm))
        p.addLine(to: CGPoint(x: rect.minX, y: rect.minY + r))
        p.addQuadCurve(to: CGPoint(x: rect.minX + r, y: rect.minY), control: CGPoint(x: rect.minX, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.minX + arm, y: rect.minY))

        p.move(to: CGPoint(x: rect.maxX - arm, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.maxX - r, y: rect.minY))
        p.addQuadCurve(to: CGPoint(x: rect.maxX, y: rect.minY + r), control: CGPoint(x: rect.maxX, y: rect.minY))
        p.addLine(to: CGPoint(x: rect.maxX, y: rect.minY + arm))

        p.move(to: CGPoint(x: rect.maxX, y: rect.maxY - arm))
        p.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY - r))
        p.addQuadCurve(to: CGPoint(x: rect.maxX - r, y: rect.maxY), control: CGPoint(x: rect.maxX, y: rect.maxY))
        p.addLine(to: CGPoint(x: rect.maxX - arm, y: rect.maxY))

        p.move(to: CGPoint(x: rect.minX + arm, y: rect.maxY))
        p.addLine(to: CGPoint(x: rect.minX + r, y: rect.maxY))
        p.addQuadCurve(to: CGPoint(x: rect.minX, y: rect.maxY - r), control: CGPoint(x: rect.minX, y: rect.maxY))
        p.addLine(to: CGPoint(x: rect.minX, y: rect.maxY - arm))

        return p
    }
}

// The inspector already has a glass surface. The inset only needs image-space strokes.
private struct PadDetectionInset: View {
    let detections: [Salient2DDetection]
    let pointingRoi: Roi?

    var body: some View {
        Canvas { ctx, size in
            let viewport = PadViewport(size: size, imageSize: size, frame: nil, orientation: .landscapeRight)
            for detection in detections.prefix(3) {
                let rect = viewport.rect(detection.roi)
                let stroke = CornerBracketShape(cornerRadius: 4).path(in: rect)
                ctx.stroke(stroke, with: .color(detection.category == .trafficLightRed ? .pink : .mint), lineWidth: 1.3)
            }
            if let pointingRoi {
                let path = CornerBracketShape(cornerRadius: 5).path(in: viewport.rect(pointingRoi))
                ctx.stroke(path, with: .color(.white), lineWidth: 1.5)
            }
        }
        .allowsHitTesting(false)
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
                RoundedRectangle(cornerRadius: 10).fill(Color.black.opacity(0.24))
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
            .background(Color.primary.opacity(0.05))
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
