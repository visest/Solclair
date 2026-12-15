import ARKit
import SceneKit
import SwiftUI
import BlindAssistShared

struct PadAssistMainView: View {
    @StateObject private var vm = PadAssistViewModel()
    @State private var tapOcrMode: Bool = true

    var body: some View {
        ZStack {
            Color(red: 0.06, green: 0.07, blue: 0.09).ignoresSafeArea()

            HStack(spacing: 16) {
                // LEFT: Live ARKit Camera / Simulated Spatial Viewport + Contour Overlay + Magnifier
                ZStack(alignment: .topLeading) {
                    if vm.useLiveARKit {
                        ARKitPreviewView(session: vm.arAdapter.session) { normalizedPt in
                            vm.handleArScreenTap(normalizedPoint: normalizedPt, requestOcr: tapOcrMode)
                        }
                        // Render 3D/2D projected low-vision contours on top of live ARKit camera feed as well
                        ProjectedContoursOverlay(
                            commands: vm.drawCommands,
                            cameraTransform: vm.arAdapter.session.currentFrame?.camera.transform
                        )
                        .allowsHitTesting(false)
                    } else {
                        ZStack {
                            LinearGradient(
                                colors: [Color(red: 0.14, green: 0.16, blue: 0.20), Color(red: 0.07, green: 0.08, blue: 0.10)],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                            ProjectedContoursOverlay(commands: vm.drawCommands, cameraTransform: nil)
                        }
                    }

                    // Status Pill Overlay
                    HStack(spacing: 10) {
                        Text(vm.useLiveARKit ? "iPad ARKit 实景感知" : "KMP 模拟室内场景")
                            .font(.headline)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 6)
                            .background(Color.black.opacity(0.75))
                            .clipShape(Capsule())

                        if let health = vm.uiState?.trackingHealth {
                            Text(trackingLabel(health))
                                .font(.subheadline.bold())
                                .foregroundStyle(health == .tracking ? Color.green : Color.yellow)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 6)
                                .background(Color.black.opacity(0.75))
                                .clipShape(Capsule())
                        }

                        if vm.useLiveARKit {
                            Button(tapOcrMode ? "点选模式：读字OCR" : "点选模式：识物") {
                                tapOcrMode.toggle()
                            }
                            .buttonStyle(.borderedProminent)
                            .tint(tapOcrMode ? .orange : .blue)

                            Button("恢复裸手追踪") {
                                vm.clearArScreenTap()
                            }
                            .buttonStyle(.bordered)
                        }
                    }
                    .padding(14)

                    // Localized Sobel Edge-Enhanced Magnifier Floating Window (Bottom-Right of Stage)
                    if let magImage = vm.magnifierImage,
                       vm.uiState?.enhancementConfig.enabled == true,
                       vm.uiState?.enhancementConfig.enableMagnifierViewport == true {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("局部边缘增强电子放大窗 (Sobel)")
                                .font(.caption.bold())
                                .foregroundStyle(.yellow)
                            Image(uiImage: magImage)
                                .resizable()
                                .interpolation(.none)
                                .scaledToFit()
                                .frame(width: 250, height: 188)
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 10)
                                        .stroke(Color.yellow, lineWidth: 2)
                                )
                        }
                        .padding(10)
                        .background(Color.black.opacity(0.84))
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottomTrailing)
                        .padding(14)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 20))
                .overlay(
                    RoundedRectangle(cornerRadius: 20)
                        .stroke(primaryBorderColor, lineWidth: 2)
                )

                // RIGHT: Telemetry, OCR Readout, 5x3 Light-Perception LED Matrix & Controls
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        telemetrySection
                        lightPerceptionSection
                        controlsSection
                    }
                    .padding(16)
                }
                .frame(width: 410)
                .background(Color(red: 0.11, green: 0.12, blue: 0.16))
                .clipShape(RoundedRectangle(cornerRadius: 20))
            }
            .padding(16)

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
        .sheet(isPresented: $vm.showCloudSettings) {
            CloudVlmSettingsSheet(vm: vm)
        }
        .onDisappear {
            vm.shutdown()
        }
    }

    private var primaryBorderColor: Color {
        if vm.uiState?.hasFreshEnvironmentFrame != true {
            return .yellow
        }
        guard let risk = vm.uiState?.primaryHazard?.risk else { return .green.opacity(0.6) }
        switch risk {
        case .critical: return .red
        case .warn, .unknown: return .yellow
        default: return .green.opacity(0.6)
        }
    }

    private var telemetrySection: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("避障与指向识别状态 (KMP 共享内核)")
                .font(.headline)
                .foregroundStyle(.white)

            if vm.uiState?.hasFreshEnvironmentFrame != true {
                Text("主风险：空间环境扫描未就绪，请缓慢移动设备")
                    .font(.subheadline.bold())
                    .foregroundStyle(.yellow)
            } else if let hazard = vm.uiState?.primaryHazard {
                let dist = String(format: "%.1fm", hazard.distanceM)
                Text("主风险：[\(hazard.risk.name)] \(hazard.label ?? hazard.semantic.displayNameZh) · \(dist)")
                    .font(.subheadline.bold())
                    .foregroundStyle(primaryBorderColor)
            } else {
                Text("主风险：前方 4.5m 内畅通")
                    .font(.subheadline.bold())
                    .foregroundStyle(.green)
            }

            if let hap = vm.uiState?.hapticTelemetry {
                Text("触觉脉冲：L=\(hap.leftLevel) | \(hap.patternLabel)(\(hap.frequencyHz)Hz) | R=\(hap.rightLevel)")
                    .font(.caption)
                    .foregroundStyle(.orange)
            }

            if let rec = vm.uiState?.lastRecognition {
                Text("指向识别 [\(rec.backendId)]：\(rec.summaryText)")
                    .font(.subheadline.bold())
                    .foregroundStyle(.white)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text("指向识别：手指驻留/捏合或点选画面目标触发")
                    .font(.subheadline)
                    .foregroundStyle(.gray)
            }

            Text("实时播报：\(vm.uiState?.lastAnnouncement ?? "系统就绪")")
                .font(.caption)
                .foregroundStyle(.white.opacity(0.82))
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.black.opacity(0.45))
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }

    private var lightPerceptionSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("5×3 微光色块 / 外接LED阵列镜像")
                    .font(.subheadline.bold())
                    .foregroundStyle(.white)
                Spacer()
                Button("全屏微光屏") {
                    vm.toggleFullScreenLightVisor()
                }
                .font(.caption.bold())
                .buttonStyle(.bordered)
            }

            LightMatrixGridView(
                grid: vm.uiState?.lightPerceptionGrid,
                enabled: vm.uiState?.enhancementConfig.enableLightPerceptionBlocks == true,
                brightPhase: vm.slowPulseBrightPhase
            )
            .frame(height: 126)

            Text("17字节BLE/串口帧：\(vm.ledPacketHex)")
                .font(.system(size: 10, design: .monospaced))
                .foregroundStyle(.gray)
                .lineLimit(1)
        }
        .padding(12)
        .background(Color.black.opacity(0.45))
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }

    private var controlsSection: some View {
        VStack(spacing: 10) {
            HStack(spacing: 8) {
                Button(vm.useLiveARKit ? "切回模拟房间" : "开启ARKit实景") {
                    vm.toggleSensorSource()
                }
                .buttonStyle(.borderedProminent)

                Button(vm.uiState?.enhancementConfig.enabled == true ? "轮廓:开" : "轮廓:关") {
                    vm.toggleContours()
                }
                .buttonStyle(.bordered)

                Button(vm.uiState?.enhancementConfig.enableMagnifierViewport == true ? "放大窗:开" : "放大窗:关") {
                    vm.toggleMagnifier()
                }
                .buttonStyle(.bordered)
            }

            HStack(spacing: 8) {
                Button(vm.uiState?.enhancementConfig.enableLightPerceptionBlocks == true ? "微光LED:开" : "微光LED:关") {
                    vm.toggleLightBlocks()
                }
                .buttonStyle(.borderedProminent)
                .tint(.yellow)
                .foregroundStyle(.black)

                Button("对比配色") {
                    vm.cycleContrast()
                }
                .buttonStyle(.bordered)

                Button(vm.uiState?.voiceMuted == true ? "语音:静音" : "语音:开启") {
                    vm.toggleVoiceMute()
                }
                .buttonStyle(.bordered)
            }

            HStack(spacing: 8) {
                let isCloud = vm.uiState?.recognitionMode == .hybridCloud
                Button(isCloud ? "AI:云+本地回退" : "AI:纯离线Vision") {
                    vm.toggleRecognitionMode()
                }
                .buttonStyle(.bordered)

                Button("配置云端VLM") {
                    vm.showCloudSettings = true
                }
                .buttonStyle(.bordered)
            }

            if !vm.useLiveARKit {
                Divider().background(Color.gray)
                HStack(spacing: 8) {
                    Button("切换模拟指向/读字") {
                        vm.cycleSimulatedPointing()
                    }
                    .buttonStyle(.bordered)

                    Button("模拟手柄模式") {
                        vm.cycleSimulatedController()
                    }
                    .buttonStyle(.bordered)

                    Button("模拟高危逼近") {
                        vm.toggleSimulatedApproach()
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(.red)
                }
            }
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

struct LightMatrixGridView: View {
    let grid: LightPerceptionGrid?
    let enabled: Bool
    let brightPhase: Bool

    private let rows = ["上方", "躯干", "地面"]
    private let cols = ["左远", "左前", "正前", "右前", "右远"]

    var body: some View {
        if !enabled {
            ZStack {
                RoundedRectangle(cornerRadius: 10).fill(Color.black.opacity(0.85))
                Text("未开启微光色块模式（点击下方“微光LED”启用 5×3 方位光感标定）")
                    .font(.caption)
                    .foregroundStyle(.gray)
                    .multilineTextAlignment(.center)
                    .padding(8)
            }
        } else {
            VStack(spacing: 5) {
                ForEach(0..<3, id: \.self) { row in
                    HStack(spacing: 5) {
                        Text(rows[row])
                            .font(.caption2)
                            .foregroundStyle(.gray)
                            .frame(width: 28)

                        ForEach(0..<5, id: \.self) { col in
                            let cell = grid?.cellAt(col: Int32(col), row: Int32(row))
                            let lum = Double(cell?.luminance ?? 0)
                            let pulse = cell?.pulseSlow3Hz == true
                            let alpha = lum <= 0.01 ? 0.07 : (pulse ? (brightPhase ? 1.0 : 0.26) : max(0.55, lum))
                            let fill: Color = (cell?.risk == .critical)
                                ? Color.white.opacity(alpha)
                                : ((cell?.risk == .warn) ? Color.yellow.opacity(alpha) : Color.white.opacity(0.06))

                            ZStack {
                                RoundedRectangle(cornerRadius: 6)
                                    .fill(fill)
                                RoundedRectangle(cornerRadius: 6)
                                    .stroke(lum > 0.01 ? Color.yellow : Color.white.opacity(0.15), lineWidth: 1)
                                Text(cols[col])
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundStyle(lum > 0.45 && (!pulse || brightPhase) ? .black : .gray)
                            }
                        }
                    }
                }
            }
            .padding(6)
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

private struct ProjectedContoursOverlay: View {
    let commands: [DrawCommand]
    let cameraTransform: simd_float4x4?

    var body: some View {
        GeometryReader { geo in
            ZStack {
                ForEach(Array(commands.enumerated()), id: \.offset) { _, cmd in
                    if let box = cmd as? DrawCommandHighlightBox {
                        if let rect = projectedRect(center: box.center, size: box.size, in: geo.size) {
                            contourView(rect: rect, color: box.color, label: box.label)
                        }
                    } else if let planar = cmd as? DrawCommandPlanarTargetHighlight {
                        if let rect = projectedRect(center: planar.center, size: planar.size, in: geo.size) {
                            contourView(rect: rect, color: planar.color, label: planar.label)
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

    private func contourView(rect: CGRect, color: RgbaColor, label: String?) -> some View {
        let strokeColor = Color(
            red: Double(color.r),
            green: Double(color.g),
            blue: Double(color.b),
            opacity: Double(color.a)
        )
        return ZStack(alignment: .topLeading) {
            RoundedRectangle(cornerRadius: 6)
                .stroke(strokeColor, lineWidth: 3)
                .frame(width: rect.width, height: rect.height)
            if let label {
                Text(label)
                    .font(.caption.bold())
                    .padding(.horizontal, 6)
                    .padding(.vertical, 2)
                    .background(Color.black.opacity(0.8))
                    .foregroundStyle(strokeColor)
            }
        }
        .position(x: rect.midX, y: rect.midY)
    }

    private func projectedRect(center: Vec3, size: Vec3, in canvas: CGSize) -> CGRect? {
        let local = toCameraSpace(center)
        guard local.z < -0.35 else { return nil }
        let depth = CGFloat(-local.z)
        guard let pt = projectCameraPoint(local, in: canvas) else { return nil }
        let w = max(44, CGFloat(size.x) * canvas.width * 0.44 / depth)
        let h = max(36, CGFloat(size.y) * canvas.height * 0.50 / depth)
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

private struct CloudVlmSettingsSheet: View {
    @ObservedObject var vm: PadAssistViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var baseURL: String = ""
    @State private var apiKey: String = ""
    @State private var model: String = ""

    var body: some View {
        NavigationStack {
            Form {
                Section("OpenAI 兼容多模态 VLM 配置（API Key 加密存储于 iOS Keychain）") {
                    TextField("Base URL (例如 https://api.openai.com/v1)", text: $baseURL)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("API Key (仅保存至本机 Keychain)", text: $apiKey)
                    TextField("模型名称 (默认 gpt-4o-mini)", text: $model)
                        .textInputAutocapitalization(.never)
                }
                Section {
                    Text("提示：未填写密钥时，系统会自动无感回退至 iPad 本地 Apple Vision 离线中文 OCR 与物体识别。")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
            }
            .navigationTitle("云端 VLM 配置")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("取消") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") {
                        vm.saveCloudConfig(baseURL: baseURL, apiKey: apiKey, model: model)
                        dismiss()
                    }
                }
            }
            .onAppear {
                baseURL = vm.cloudBackend.config.baseURL
                apiKey = vm.cloudBackend.config.apiKey
                model = vm.cloudBackend.config.model
            }
        }
    }
}
