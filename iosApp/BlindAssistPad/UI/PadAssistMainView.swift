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
        case .vision: return "画面核对"
        case .amap: return "高德导航"
        case .debug: return "场景与调试"
        }
    }
}

struct PadAssistMainView: View {
    @StateObject private var vm = PadAssistViewModel()
    @State private var tapOcrMode: Bool = true
    @State private var activeTab: PadTesterTab = .vision

    private var viewerMode: DisplayViewerMode {
        vm.uiState?.viewerMode ?? .testerTranslucent
    }

    private var isSevereDark: Bool {
        viewerMode == .severeDarkIsolation
    }

    private var showTesterDrawer: Bool {
        viewerMode == .testerTranslucent && vm.drawerExpanded
    }

    var body: some View {
        ZStack {
            // 1. Full-Bleed Passthrough / 3D Rendered Video / Simulated Room Stage
            fullBleedSpatialStage
                .ignoresSafeArea()

            // 2. Floating Top Status & In-Place Low-Vision Callout Layer
            VStack(spacing: 0) {
                if viewerMode == .testerTranslucent {
                    topHeaderBar
                        .padding(.horizontal, 18)
                        .padding(.top, 12)
                }

                Spacer()

                if viewerMode == .testerTranslucent,
                   let rf = vm.uiState?.rangefinder,
                   rf.enabled {
                    rangefinderCenterOverlay(rf)
                        .padding(.bottom, 12)
                }

                Spacer()

                HStack(alignment: .bottom, spacing: 14) {
                    // Floating In-Scene Target / Traffic-Light Callout Card (Clean Wearer Modes or Traffic Signal)
                    if shouldShowFloatingCallout {
                        floatingWearerCalloutCard
                            .frame(maxWidth: 460)
                    }

                    Spacer()

                    // Detachable Right Translucent Testing Sub-Panel (Automatically hidden in Low-Vision modes)
                    if showTesterDrawer {
                        translucentTesterDrawer
                            .frame(width: 410, height: 500)
                            .transition(.move(edge: .trailing).combined(with: .opacity))
                    }
                }
                .padding(.horizontal, 18)
                .padding(.bottom, 10)

                // 3. Scheme 2 Narrow Translucent Bottom AR-HUD Strip
                translucentBottomArHud
                    .padding(.horizontal, 18)
                    .padding(.bottom, 14)
            }

            // Optional Full-Screen Ultra-Low-Vision 5x3 High-Luminance Visor Mode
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

    private var shouldShowFloatingCallout: Bool {
        if vm.uiState?.pointingTarget != nil { return true }
        if vm.uiState?.primaryHazard?.risk == .critical { return true }
        if let topSign = vm.uiState?.salient2DDetections.first, topSign.category.isTrafficSignal {
            return true
        }
        return false
    }

    private func rangefinderCenterOverlay(_ rf: RangefinderReading) -> some View {
        let slant = rf.slantDistanceM?.floatValue
        let clr = rf.horizontalClearanceM?.floatValue
        let accent: Color = {
            guard let s = slant else { return .gray }
            if s < 1.25 { return .red }
            if s < 2.30 { return .yellow }
            return .green
        }()

        let mainText: String = {
            if let s = slant, let c = clr {
                let tag = rf.targetLabel.map { " · \($0)" } ?? ""
                return String(format: "◎ 测距 %.2f m  |  水平净空 %.1f m%@", s, c, tag)
            }
            return "◎ 无深度回波"
        }()

        return VStack(spacing: 4) {
            Text(mainText)
                .font(.subheadline.bold())
                .foregroundStyle(accent)
            if let span = rf.measuredSpanM?.floatValue {
                let ok = rf.isSpanPassable?.boolValue == true
                Text(String(format: "通道净宽 %.2f m · %@", span, ok ? "可通行" : "窄道禁行"))
                    .font(.caption2.bold())
                    .foregroundStyle(ok ? .green : .red)
            } else if rf.anchorA != nil {
                Text("已钉 A 点 -> 移至右侧边界再按 [测宽]")
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.9))
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .background(Color.black.opacity(0.46))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(accent, lineWidth: 1.5))
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }

    // MARK: - Full-Bleed Spatial Stage + 88% Severe Dark-Isolation Layer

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

            // Severe Low-Vision Background Darkening Overlay (~88% dark isolation BEFORE foreground high-luminance contours!)
            if isSevereDark {
                let dimAlpha = Double(vm.uiState?.enhancementConfig.backgroundDimAlpha ?? 0.88)
                Color.black.opacity(min(max(dimAlpha, 0.70), 0.96))
                    .allowsHitTesting(false)
            }

            // Foreground 3D/Planar Obstacle Contours (Rendered UN-DIMMED at 100% full luminance!)
            ProjectedContoursOverlay(
                commands: vm.drawCommands,
                cameraTransform: vm.useLiveARKit ? vm.arAdapter.session.currentFrame?.camera.transform : nil,
                severeSolidIsolation: isSevereDark
            )
            .allowsHitTesting(false)

            // Foreground 2D Traffic-Light & Public-Sign Bounding Boxes (Rendered UN-DIMMED!)
            if let detections = vm.uiState?.salient2DDetections, !detections.isEmpty {
                Salient2DBoundingBoxesOverlay(
                    detections: detections,
                    pointingRoi: vm.uiState?.pointingTarget?.roi
                )
                .allowsHitTesting(false)
            }
        }
    }

    // MARK: - Top Minimal Status Bar

    private var topHeaderBar: some View {
        HStack(spacing: 10) {
            Text(vm.uiState?.sourceName ?? vm.sourceMode.labelZh)
                .font(.subheadline.bold())
                .foregroundStyle(.white)
                .padding(.horizontal, 12)
                .padding(.vertical, 6)
                .background(.ultraThinMaterial)
                .background(Color.black.opacity(0.45))
                .clipShape(Capsule())

            if let health = vm.uiState?.trackingHealth {
                Text(trackingLabel(health))
                    .font(.caption.bold())
                    .foregroundStyle(health == .tracking ? Color.green : Color.yellow)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(Color.black.opacity(0.62))
                    .clipShape(Capsule())
            }

            if isSevereDark {
                let pct = Int(((vm.uiState?.enhancementConfig.backgroundDimAlpha ?? 0.88) * 100).rounded())
                Text("重度弱视背景压暗 \(pct)% · 仅前景障碍与标识高光")
                    .font(.caption.bold())
                    .foregroundStyle(.yellow)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Color.black.opacity(0.86))
                    .overlay(Capsule().stroke(Color.yellow, lineWidth: 1.5))
                    .clipShape(Capsule())
            }

            Spacer()

            if vm.useLiveARKit {
                Button(tapOcrMode ? "点选：读字OCR" : "点选：识物") {
                    tapOcrMode.toggle()
                }
                .buttonStyle(.borderedProminent)
                .tint(tapOcrMode ? .orange : .blue)

                Button("恢复自动追踪") {
                    vm.clearArScreenTap()
                }
                .buttonStyle(.bordered)
            }
        }
    }

    // MARK: - Floating Wearer In-Scene Target Callout Card

    private var floatingWearerCalloutCard: some View {
        let topSign = vm.uiState?.salient2DDetections.first
        let hazard = vm.uiState?.primaryHazard
        let accent: Color = {
            if hazard?.risk == .critical || topSign?.category == .trafficLightRed || topSign?.category == .signNoEntry {
                return .red
            }
            if hazard?.risk == .warn {
                return .yellow
            }
            if topSign?.category == .trafficLightGreen || topSign?.category == .signEmergencyExit {
                return .green
            }
            return .yellow
        }()

        let title: String = {
            if let h = hazard, h.risk == .critical {
                return String(format: "紧急避障：%@ · %.1fm", h.label ?? h.semantic.displayNameZh, h.distanceM)
            }
            if let s = topSign {
                let dStr = s.estimatedDistanceM.map { String(format: " %.1fm", $0.floatValue) } ?? ""
                return "\(s.category.displayNameZh)\(dStr) (\(Int((s.confidence * 100).rounded()))%)"
            }
            if let rec = vm.uiState?.lastRecognition, !rec.isError {
                return "指向目标已锁定"
            }
            if let h = hazard {
                return String(format: "%@ · %.1fm", h.label ?? h.semantic.displayNameZh, h.distanceM)
            }
            return isSevereDark ? "重度弱视压暗高光隔离态" : "弱视无干扰轮廓增强态"
        }()

        let subtitle: String = {
            if hazard?.risk == .critical { return vm.uiState?.lastAnnouncement ?? "前方近身障碍，请立即停步" }
            if let s = topSign { return s.formatAnnouncementZh() }
            if let rec = vm.uiState?.lastRecognition, !rec.isError { return rec.summaryText }
            return vm.uiState?.lastAnnouncement ?? "前方通行畅通"
        }()

        return HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 6) {
                Text(title)
                    .font(.title3.bold())
                    .foregroundStyle(isSevereDark ? .yellow : .white)
                Text(subtitle)
                    .font(.subheadline.bold())
                    .foregroundStyle(.white)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let magImg = vm.magnifierImage,
               vm.uiState?.enhancementConfig.enableMagnifierViewport == true {
                Image(uiImage: magImg)
                    .resizable()
                    .interpolation(.none)
                    .scaledToFill()
                    .frame(width: 112, height: 84)
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                    .overlay(RoundedRectangle(cornerRadius: 10).stroke(Color.yellow, lineWidth: 2))
            }
        }
        .padding(14)
        .background(Color.black.opacity(isSevereDark ? 0.92 : 0.64))
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(accent, lineWidth: 3))
        .clipShape(RoundedRectangle(cornerRadius: 18))
    }

    // MARK: - Scheme 2 Narrow Translucent Bottom AR-HUD Strip

    private var translucentBottomArHud: some View {
        let nav = vm.uiState?.navigationTelemetry
        let navActive = nav?.state == .amapRouting || nav?.state == .simulatedRouting
        let topSign = vm.uiState?.salient2DDetections.first

        return HStack(spacing: 12) {
            // Left Haptic Indicator
            hapticPill(label: "L", level: Int(vm.uiState?.hapticTelemetry.leftLevel ?? 0))

            // AMap Navigation Turn Capsule
            VStack(alignment: .leading, spacing: 4) {
                if let nav, navActive {
                    Text("\(nav.maneuver.arrowSymbol) \(nav.distanceToManeuverM)m \(nav.maneuver.labelZh)")
                        .font(.headline.bold())
                        .foregroundStyle(.yellow)
                    Text("\(nav.roadName ?? "步行路线") · 终:\(nav.destinationName ?? "目的地")")
                        .font(.caption)
                        .foregroundStyle(.white.opacity(0.88))
                        .lineLimit(1)
                } else {
                    Text("高德步行导航：\(nav?.state.labelZh ?? "待机")")
                        .font(.caption.bold())
                        .foregroundStyle(.white)
                    Button("一键体验高德路线") {
                        vm.toggleSimulatedAmapRoute()
                    }
                    .font(.caption.bold())
                    .buttonStyle(.borderedProminent)
                    .tint(.blue)
                }
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .frame(width: 215, alignment: .leading)
            .background(Color.white.opacity(0.08))
            .clipShape(RoundedRectangle(cornerRadius: 14))

            // Center Hazard + 2D Sign/Traffic-Light + Spoken Summary (Hazard-First Safety Priority)
            VStack(alignment: .leading, spacing: 4) {
                if let hazard = vm.uiState?.primaryHazard, hazard.risk == .critical {
                    let dist = String(format: "%.1fm", hazard.distanceM)
                    Text("紧急避障 [CRITICAL]：\(hazard.label ?? hazard.semantic.displayNameZh) · \(dist)")
                        .font(.subheadline.bold())
                        .foregroundStyle(.red)
                        .lineLimit(1)
                } else if let topSign {
                    let dStr = topSign.estimatedDistanceM.map { String(format: " %.1fm", $0.floatValue) } ?? ""
                    Text("2D标识 [\(topSign.category.displayNameZh)\(dStr) \(Int((topSign.confidence * 100).rounded()))%] · \(topSign.formatAnnouncementZh())")
                        .font(.subheadline.bold())
                        .foregroundStyle(.yellow)
                        .lineLimit(1)
                } else if vm.uiState?.hasFreshEnvironmentFrame != true {
                    Text("空间环境扫描预热中，请缓步移动")
                        .font(.subheadline.bold())
                        .foregroundStyle(.yellow)
                } else if let hazard = vm.uiState?.primaryHazard {
                    let dist = String(format: "%.1fm", hazard.distanceM)
                    Text("避障 [\(hazard.risk.name)]：\(hazard.label ?? hazard.semantic.displayNameZh) · \(dist)")
                        .font(.subheadline.bold())
                        .foregroundStyle(primaryBorderColor)
                        .lineLimit(1)
                } else {
                    Text("前方 4.5m 内无风险障碍")
                        .font(.subheadline.bold())
                        .foregroundStyle(.green)
                }

                let subLine = vm.uiState?.lastRecognition.map { "识别 [\($0.backendId)]：\($0.summaryText)" }
                    ?? "播报(\(vm.uiState?.acousticProfile.displayNameZh ?? "安静防扰"))：\(vm.uiState?.lastAnnouncement ?? "系统就绪")"
                Text(subLine)
                    .font(.caption)
                    .foregroundStyle(.white.opacity(0.90))
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            // Right Haptic Indicator
            hapticPill(label: "R", level: Int(vm.uiState?.hapticTelemetry.rightLevel ?? 0))

            // Right Mode & Sub-Panel Controls
            VStack(spacing: 6) {
                Button(viewerModeButtonTitle) {
                    vm.cycleViewerMode()
                }
                .font(.caption.bold())
                .buttonStyle(.borderedProminent)
                .tint(isSevereDark ? .yellow : .indigo)
                .foregroundStyle(isSevereDark ? .black : .white)

                HStack(spacing: 6) {
                    if viewerMode == .testerTranslucent {
                        Button(vm.uiState?.rangefinder.enabled == true ? "测距:开" : "测距:关") {
                            vm.toggleRangefinder()
                        }
                        .font(.caption2.bold())
                        .buttonStyle(.bordered)

                        if vm.uiState?.rangefinder.enabled == true {
                            Button(vm.uiState?.rangefinder.anchorA != nil && vm.uiState?.rangefinder.measuredSpanM == nil ? "钉B点" : "测宽") {
                                vm.markRangefinderWidthPoint()
                            }
                            .font(.caption2.bold())
                            .buttonStyle(.bordered)
                        }
                    }

                    if isSevereDark {
                        let pct = Int(((vm.uiState?.enhancementConfig.backgroundDimAlpha ?? 0.88) * 100).rounded())
                        Button("压暗\(pct)%") {
                            vm.cycleBackgroundDarkness()
                        }
                        .font(.caption2.bold())
                        .buttonStyle(.bordered)
                    }

                    Button(showTesterDrawer ? "收起 ×" : "调试 >") {
                        vm.toggleDrawerOrReturnTester()
                    }
                    .font(.caption2.bold())
                    .buttonStyle(.bordered)
                }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(.ultraThinMaterial)
        .background(Color.black.opacity(isSevereDark ? 0.86 : 0.46))
        .overlay(
            RoundedRectangle(cornerRadius: 22)
                .stroke(primaryBorderColor, lineWidth: isSevereDark ? 3 : 2)
        )
        .clipShape(RoundedRectangle(cornerRadius: 22))
    }

    private var viewerModeButtonTitle: String {
        switch viewerMode {
        case .testerTranslucent: return "态1:测试半透明"
        case .lowVisionContour: return "态2:弱视无副屏"
        case .severeDarkIsolation: return "态3:重度88%压暗"
        default: return "切换视角态"
        }
    }

    private func hapticPill(label: String, level: Int) -> some View {
        let active = level > 0
        let col: Color = level >= 190 ? .red : (active ? .orange : .gray.opacity(0.35))
        return VStack(spacing: 3) {
            Text(label).font(.caption2.bold()).foregroundStyle(.white)
            RoundedRectangle(cornerRadius: 4)
                .fill(col)
                .frame(width: 10, height: 34)
            Text("\(level)").font(.system(size: 9, weight: .bold)).foregroundStyle(active ? .yellow : .gray)
        }
        .padding(.vertical, 4)
        .frame(width: 26)
        .background(Color.white.opacity(0.06))
        .clipShape(RoundedRectangle(cornerRadius: 8))
    }

    // MARK: - Detachable Right Translucent Testing Drawer (Tester Mode Only)

    private var translucentTesterDrawer: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("测试核对副屏 (弱视态自动收起)")
                    .font(.subheadline.bold())
                    .foregroundStyle(.white)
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
        .background(.ultraThinMaterial)
        .background(Color.black.opacity(0.54))
        .overlay(RoundedRectangle(cornerRadius: 20).stroke(Color.white.opacity(0.24), lineWidth: 1.5))
        .clipShape(RoundedRectangle(cornerRadius: 20))
    }

    private var testerVisionTab: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(vm.showColorAnnotatedPreview ? "彩色原图 + 2D红绿灯/标识框" : "3×3 Sobel 局部边缘放大窗")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                Spacer()
                Button(vm.showColorAnnotatedPreview ? "切Sobel窗" : "切彩色原图") {
                    vm.showColorAnnotatedPreview.toggle()
                }
                .font(.caption2.bold())
                .buttonStyle(.bordered)
            }

            ZStack {
                RoundedRectangle(cornerRadius: 12).fill(Color.black.opacity(0.82))
                if vm.showColorAnnotatedPreview, let camImg = vm.cameraFrameImage {
                    Image(uiImage: camImg)
                        .resizable()
                        .scaledToFit()
                        .overlay(
                            Salient2DBoundingBoxesOverlay(
                                detections: vm.uiState?.salient2DDetections ?? [],
                                pointingRoi: vm.uiState?.pointingTarget?.roi
                            )
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                } else if !vm.showColorAnnotatedPreview, let magImg = vm.magnifierImage {
                    Image(uiImage: magImg)
                        .resizable()
                        .interpolation(.none)
                        .scaledToFit()
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                } else {
                    Text("等待场景图像帧...")
                        .font(.caption)
                        .foregroundStyle(.gray)
                }
            }
            .frame(maxWidth: .infinity)
            .frame(height: 195)

            HStack {
                Button(vm.sourceMode == .rendered3DVideo ? "切换下一段3D场景视频" : "播放3D建模渲染视频") {
                    vm.cycleVideoScene()
                }
                .font(.caption.bold())
                .buttonStyle(.borderedProminent)

                if vm.sourceMode == .rendered3DVideo {
                    Button(vm.videoAutoPointAtSign ? "指向OCR:开" : "指向OCR:关") {
                        vm.toggleVideoAutoPoint()
                    }
                    .font(.caption.bold())
                    .buttonStyle(.bordered)
                }
            }

            let detections = vm.uiState?.salient2DDetections ?? []
            if detections.isEmpty {
                Text("2D检出：当前帧无交通灯/标识（点击上方播放 3D 场景视频核验红绿灯、施工禁行与无障碍出口）")
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.75))
            } else {
                let text = detections.map { d in
                    let dStr = d.estimatedDistanceM.map { String(format: " %.1fm", $0.floatValue) } ?? ""
                    return "\(d.category.displayNameZh)\(dStr)(\(Int((d.confidence * 100).rounded()))%)"
                }.joined(separator: " | ")
                Text("2D检出：\(text)")
                    .font(.caption.bold())
                    .foregroundStyle(.green)
            }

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
            Text("方案 A：高德 Web 步行导航 + Apple MapKit 无密钥自动回退")
                .font(.caption.bold())
                .foregroundStyle(.white)

            HStack(spacing: 8) {
                TextField("输入目的地 (如：中关村地铁站A口)", text: $vm.destinationInput)
                    .textFieldStyle(.roundedBorder)
                    .font(.caption)
                Button("实景算路") {
                    vm.startLiveWalkingNavigation()
                }
                .font(.caption.bold())
                .buttonStyle(.borderedProminent)
            }

            VStack(alignment: .leading, spacing: 5) {
                Text("状态：\(nav?.state.labelZh ?? "未启动")")
                    .font(.caption.bold())
                    .foregroundStyle(.yellow)
                Text("动作：\(nav?.maneuver.arrowSymbol ?? "↑") \(nav?.distanceToManeuverM ?? 0)m \(nav?.maneuver.labelZh ?? "直行") · 总剩余 \(nav?.remainingTotalM ?? 0)m")
                    .font(.caption)
                    .foregroundStyle(.green)
                Text("播报节制：仅在起步、30m、10m 转向与到达节点播报，绝不压制近身 3D 避障告警；GPS > 22m 自动挂起。")
                    .font(.caption2)
                    .foregroundStyle(.white.opacity(0.76))
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.black.opacity(0.50))
            .clipShape(RoundedRectangle(cornerRadius: 12))

            Spacer()

            HStack(spacing: 8) {
                Button("室内模拟高德步行回放") {
                    vm.toggleSimulatedAmapRoute()
                }
                .font(.caption.bold())
                .buttonStyle(.borderedProminent)
                .tint(.orange)

                Button("停止导航") {
                    vm.stopNavigation()
                }
                .font(.caption.bold())
                .buttonStyle(.bordered)
            }
        }
    }

    private var testerDebugTab: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Text("三态人群视觉切换（弱视态自动隐藏副屏）")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                HStack(spacing: 6) {
                    Button("测试半透明") { vm.setViewerMode(.testerTranslucent) }
                        .font(.caption2.bold()).buttonStyle(.bordered)
                    Button("弱视轮廓") { vm.setViewerMode(.lowVisionContour) }
                        .font(.caption2.bold()).buttonStyle(.bordered)
                    Button("重度88%压暗") { vm.setViewerMode(.severeDarkIsolation) }
                        .font(.caption2.bold()).buttonStyle(.borderedProminent).tint(.yellow).foregroundStyle(.black)
                }

                Text("数据源切换")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                HStack(spacing: 6) {
                    ForEach(PadSensorSourceMode.allCases, id: \.self) { mode in
                        Button(vm.sourceMode == mode ? "● \(mode.labelZh)" : mode.labelZh) {
                            vm.selectSourceMode(mode)
                        }
                        .font(.caption2.bold())
                        .buttonStyle(.bordered)
                    }
                }

                if vm.sourceMode == .rendered3DVideo {
                    HStack(spacing: 6) {
                        Button(vm.activeVideoScene.titleZh) { vm.cycleVideoScene() }
                            .font(.caption2.bold()).buttonStyle(.borderedProminent)
                        Button(vm.videoAutoPointAtSign ? "指向OCR:开" : "指向OCR:关") { vm.toggleVideoAutoPoint() }
                            .font(.caption2.bold()).buttonStyle(.bordered)
                    }
                } else if vm.sourceMode == .simulatedRoom {
                    HStack(spacing: 6) {
                        Button("模拟指物/读字") { vm.cycleSimulatedPointing() }
                            .font(.caption2.bold()).buttonStyle(.bordered)
                        Button("手柄模式") { vm.cycleSimulatedController() }
                            .font(.caption2.bold()).buttonStyle(.bordered)
                        Button("高危逼近") { vm.toggleSimulatedApproach() }
                            .font(.caption2.bold()).buttonStyle(.borderedProminent).tint(.red)
                    }
                }

                Text("声学防噪与微光外设")
                    .font(.caption.bold())
                    .foregroundStyle(.white)
                HStack(spacing: 6) {
                    Button("声学:\(vm.uiState?.acousticProfile.displayNameZh ?? "安静防扰")") {
                        vm.cycleAcousticProfile()
                    }
                    .font(.caption2.bold())
                    .buttonStyle(.borderedProminent)

                    Button(vm.uiState?.voiceMuted == true ? "已静音" : "语音开") {
                        vm.toggleVoiceMute()
                    }
                    .font(.caption2.bold())
                    .buttonStyle(.bordered)
                }

                HStack(spacing: 6) {
                    Button(vm.uiState?.enhancementConfig.enableLightPerceptionBlocks == true ? "5×3微光:开" : "5×3微光:关") {
                        vm.toggleLightBlocks()
                    }
                    .font(.caption2.bold()).buttonStyle(.bordered)

                    Button("全屏微光屏") { vm.toggleFullScreenLightVisor() }
                        .font(.caption2.bold()).buttonStyle(.bordered)

                    let isCloud = vm.uiState?.recognitionMode == .hybridCloud
                    Button(isCloud ? "AI:云增强" : "AI:离线Vision") { vm.toggleRecognitionMode() }
                        .font(.caption2.bold()).buttonStyle(.bordered)
                }

                Text("17字节LED阵列协议帧：\(vm.ledPacketHex)")
                    .font(.system(size: 10, design: .monospaced))
                    .foregroundStyle(.gray)
                    .lineLimit(1)
            }
        }
    }

    private var primaryBorderColor: Color {
        if vm.uiState?.primaryHazard?.risk == .critical { return .red }
        if let topSign = vm.uiState?.salient2DDetections.first {
            if topSign.category == .trafficLightRed || topSign.category == .signNoEntry { return .red }
            if vm.uiState?.primaryHazard?.risk == .warn || topSign.category == .trafficLightYellow || topSign.category == .signCautionHazard {
                return .yellow
            }
            return .green
        }
        if vm.uiState?.hasFreshEnvironmentFrame != true { return .yellow }
        guard let risk = vm.uiState?.primaryHazard?.risk else { return .green.opacity(0.65) }
        switch risk {
        case .critical: return .red
        case .warn, .unknown: return .yellow
        default: return .green.opacity(0.65)
        }
    }

    private func trackingLabel(_ health: TrackingHealth) -> String {
        switch health {
        case .tracking: return "追踪正常"
        case .limited: return "感知受限"
        default: return "追踪丢失(安全静默)"
        }
    }
}

// MARK: - 2D Sign & Traffic-Light Bounding Box Overlay

private struct Salient2DBoundingBoxesOverlay: View {
    let detections: [Salient2DDetection]
    let pointingRoi: Roi?

    var body: some View {
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                if let roi = pointingRoi {
                    let rect = CGRect(
                        x: CGFloat(roi.left) * geo.size.width,
                        y: CGFloat(roi.top) * geo.size.height,
                        width: CGFloat(max(0.02, roi.right - roi.left)) * geo.size.width,
                        height: CGFloat(max(0.02, roi.bottom - roi.top)) * geo.size.height
                    )
                    RoundedRectangle(cornerRadius: 5)
                        .stroke(Color.cyan, style: StrokeStyle(lineWidth: 2, dash: [6, 4]))
                        .frame(width: rect.width, height: rect.height)
                        .position(x: rect.midX, y: rect.midY)
                }

                ForEach(Array(detections.enumerated()), id: \.offset) { _, det in
                    let rect = CGRect(
                        x: CGFloat(det.roi.left) * geo.size.width,
                        y: CGFloat(det.roi.top) * geo.size.height,
                        width: CGFloat(max(0.02, det.roi.right - det.roi.left)) * geo.size.width,
                        height: CGFloat(max(0.02, det.roi.bottom - det.roi.top)) * geo.size.height
                    )
                    let col = colorFor(det.category)
                    ZStack(alignment: .topLeading) {
                        RoundedRectangle(cornerRadius: 6)
                            .stroke(col, lineWidth: 3)
                            .frame(width: rect.width, height: rect.height)
                        let distTag = det.estimatedDistanceM.map { String(format: " %.1fm", $0.floatValue) } ?? ""
                        Text("\(det.category.displayNameZh)\(distTag) \(Int((det.confidence * 100).rounded()))%")
                            .font(.system(size: 11, weight: .bold))
                            .foregroundStyle(col)
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(Color.black.opacity(0.85))
                            .clipShape(RoundedRectangle(cornerRadius: 4))
                            .offset(y: rect.minY > 22 ? -20 : 2)
                    }
                    .position(x: rect.midX, y: rect.midY)
                }
            }
        }
    }

    private func colorFor(_ cat: VisualSignCategory) -> Color {
        switch cat {
        case .trafficLightRed, .signNoEntry: return .red
        case .trafficLightYellow, .signCautionHazard: return .yellow
        case .trafficLightGreen, .signEmergencyExit: return .green
        case .signAccessible: return .blue
        case .zebraCrossing: return .cyan
        default: return .yellow
        }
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
                RoundedRectangle(cornerRadius: 10).fill(Color.black.opacity(0.75))
                Text("5×3 微光色块待机（可在调试页启用）")
                    .font(.caption2)
                    .foregroundStyle(.gray)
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
            .background(Color.black)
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

// MARK: - Projected 3D Obstacle Contours & Solid Dark-Isolation Silhouettes

private struct ProjectedContoursOverlay: View {
    let commands: [DrawCommand]
    let cameraTransform: simd_float4x4?
    let severeSolidIsolation: Bool

    var body: some View {
        GeometryReader { geo in
            ZStack {
                ForEach(Array(commands.enumerated()), id: \.offset) { _, cmd in
                    if let box = cmd as? DrawCommandHighlightBox {
                        if let rect = projectedRect(center: box.center, size: box.size, in: geo.size) {
                            contourView(
                                rect: rect,
                                color: box.color,
                                label: box.label,
                                solidFill: severeSolidIsolation || !box.wireframe
                            )
                        }
                    } else if let planar = cmd as? DrawCommandPlanarTargetHighlight {
                        if let rect = projectedRect(center: planar.center, size: planar.size, in: geo.size) {
                            contourView(
                                rect: rect,
                                color: planar.color,
                                label: planar.label,
                                solidFill: severeSolidIsolation
                            )
                        }
                    } else if let reticle = cmd as? DrawCommandPointingReticle {
                        if let pt = project(reticle.position, in: geo.size) {
                            Circle()
                                .stroke(reticle.isLocked ? Color.green : Color.yellow, lineWidth: 3)
                                .frame(width: reticle.isLocked ? 34 : 24, height: reticle.isLocked ? 34 : 24)
                                .position(pt)
                        }
                    }
                }
            }
        }
    }

    private func contourView(rect: CGRect, color: RgbaColor, label: String?, solidFill: Bool) -> some View {
        let accentColor = Color(
            red: Double(color.r),
            green: Double(color.g),
            blue: Double(color.b),
            opacity: 1.0
        )
        return ZStack(alignment: .topLeading) {
            if solidFill {
                RoundedRectangle(cornerRadius: 8)
                    .fill(accentColor.opacity(0.86))
                    .frame(width: rect.width, height: rect.height)
                RoundedRectangle(cornerRadius: 8)
                    .stroke(Color.white, lineWidth: 3.5)
                    .frame(width: rect.width, height: rect.height)
            } else {
                RoundedRectangle(cornerRadius: 6)
                    .stroke(accentColor.opacity(Double(color.a)), lineWidth: 3)
                    .frame(width: rect.width, height: rect.height)
            }
            if let label {
                Text(label)
                    .font(.caption.bold())
                    .padding(.horizontal, 7)
                    .padding(.vertical, 3)
                    .background(Color.black.opacity(0.88))
                    .foregroundStyle(solidFill ? .white : accentColor)
                    .clipShape(RoundedRectangle(cornerRadius: 5))
            }
        }
        .position(x: rect.midX, y: rect.midY)
    }

    private func projectedRect(center: Vec3, size: Vec3, in canvas: CGSize) -> CGRect? {
        let local = toCameraSpace(center)
        guard local.z < -0.35 else { return nil }
        let depth = CGFloat(-local.z)
        guard let pt = projectCameraPoint(local, in: canvas) else { return nil }
        let w = max(48, CGFloat(size.x) * canvas.width * 0.44 / depth)
        let h = max(40, CGFloat(size.y) * canvas.height * 0.50 / depth)
        return CGRect(x: pt.x - w * 0.5, y: pt.y - h * 0.5, width: w, height: h)
    }

    private func project(_ v: Vec3, in canvas: CGSize) -> CGPoint? {
        let local = toCameraSpace(v)
        guard local.z < -0.25 else { return nil }
        return projectCameraPoint(local, in: canvas)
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
