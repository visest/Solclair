import Combine
import Foundation
import SwiftUI
import UIKit
import BlindAssistShared

enum PadSensorSourceMode: Int, CaseIterable {
    case simulatedRoom = 0
    case rendered3DVideo = 1
    case liveARKit = 2

    var labelZh: String {
        switch self {
        case .simulatedRoom: return "虚拟室内"
        case .rendered3DVideo: return "实景深度流"
        case .liveARKit: return "ARKit实景"
        }
    }
}

private final class RenderListenerBridge: NSObject, IosPlatformRenderListener {
    var onCommands: (([DrawCommand]) -> Void)?

    func render(commands: [DrawCommand]) {
        DispatchQueue.main.async { [weak self] in
            self?.onCommands?(commands)
        }
    }

    func clear() {
        DispatchQueue.main.async { [weak self] in
            self?.onCommands?([])
        }
    }
}

private final class StateListenerBridge: NSObject, IosStateListener {
    var onState: ((AssistUiState) -> Void)?

    func onStateChanged(state: AssistUiState) {
        DispatchQueue.main.async { [weak self] in
            self?.onState?(state)
        }
    }
}

enum PadEyesFreeRotorCategory: Int, CaseIterable, Identifiable {
    case mode = 0
    case sensitivity = 1
    case dimming = 2
    case palette = 3
    case bioptic = 4
    case speechRate = 5
    case roadNav = 6
    case voice = 7

    var id: Int { rawValue }

    var titleZh: String {
        switch self {
        case .mode: return "工作模式"
        case .sensitivity: return "避障灵敏度"
        case .dimming: return "压暗与防眩"
        case .palette: return "高对比配色"
        case .bioptic: return "双焦点放大"
        case .speechRate: return "播报语速"
        case .roadNav: return "路况与导航"
        case .voice: return "系统语音"
        }
    }
}

private final class HandMenuListenerBridge: NSObject, IosHandMenuListener {
    var onAction: ((HandMenuAction) -> Void)?

    func onHandMenuAction(action: HandMenuAction) {
        DispatchQueue.main.async { [weak self] in
            self?.onAction?(action)
        }
    }
}

private final class NavigationCommandBridge: NSObject, IosNavigationCommandListener {
    var onStartDestination: ((String) -> Void)?
    var onStop: (() -> Void)?

    func onStartDestination(destinationName: String) {
        DispatchQueue.main.async { [weak self] in
            self?.onStartDestination?(destinationName)
        }
    }

    func onStopNavigation() {
        DispatchQueue.main.async { [weak self] in
            self?.onStop?()
        }
    }
}

@MainActor
final class PadAssistViewModel: ObservableObject {

    private static let dockAutoHideSeconds: TimeInterval = 15.0
    private static let speechRateKey = "solclair.speechRatePercent"
    private static let startupHintEnabledKey = "solclair.startupHintEnabled"
    private static let startupHintSeenKey = "solclair.startupHintSeen"

    @Published private(set) var uiState: AssistUiState?
    @Published private(set) var drawCommands: [DrawCommand] = []
    @Published private(set) var cameraFrameImage: UIImage?
    @Published private(set) var magnifierImage: UIImage?
    @Published private(set) var biopticImage: UIImage?
    @Published var biopticLensOpen: Bool = false
    @Published private(set) var sourceMode: PadSensorSourceMode = .rendered3DVideo
    @Published private(set) var activeVideoScene: IOSRenderedVideoScene = .blenderPhotorealStreet
    @Published private(set) var videoAutoPointAtSign: Bool = false
    @Published var drawerExpanded: Bool = false
    @Published var showColorAnnotatedPreview: Bool = true
    @Published private(set) var fullScreenLightVisor: Bool = false
    @Published private(set) var slowPulseBrightPhase: Bool = true
    @Published private(set) var foamBreathPhaseRad: Double = 0.0
    @Published private(set) var ledPacketHex: String = "待机"
    @Published var showCloudSettings: Bool = false
    @Published var destinationInput: String = "中关村地铁站A口"

    @Published private(set) var isVoiceOverRunning: Bool = UIAccessibility.isVoiceOverRunning
    @Published var foamDockRevealed: Bool = false
    @Published var eyesFreeMenuOpen: Bool = false
    @Published var focusedRotorCategory: PadEyesFreeRotorCategory = .mode
    @Published private(set) var startupVoiceHintEnabled: Bool = {
        if UserDefaults.standard.object(forKey: PadAssistViewModel.startupHintEnabledKey) == nil {
            return true
        }
        return UserDefaults.standard.bool(forKey: PadAssistViewModel.startupHintEnabledKey)
    }()
    @Published private(set) var blindBeatActive: Bool = false

    var useLiveARKit: Bool { sourceMode == .liveARKit }

    let arAdapter = ARKitSensingAdapter()
    let videoAdapter = IOSRenderedVideoSceneAdapter()
    let navigationAdapter = IOSNavigationAdapter()
    let voiceAdapter = IOSVoiceControlAdapter()
    let cloudBackend = IOSCloudVLMBackend()

    private let facade = IosAssistFacade()
    private let localVisionBackend = IOSVisionLocalBackend()
    private let audioHapticAdapter = IOSAudioHapticAdapter()
    private let renderBridge = RenderListenerBridge()
    private let stateBridge = StateListenerBridge()
    private let navCmdBridge = NavigationCommandBridge()
    private let handMenuBridge = HandMenuListenerBridge()
    private var savedSystemBrightness: CGFloat = UIScreen.main.brightness
    private var brightnessOverridden: Bool = false
    private var pulseTimer: Timer?
    private var breathTimer: Timer?
    private var dockHideTimer: Timer?
    private var beatResetTask: Task<Void, Never>?
    private var startupHintTask: Task<Void, Never>?
    private var notificationObservers: [NSObjectProtocol] = []
    private var lastCameraStampId: Int64 = -1
    private var lastMagnifierStampId: Int64 = -1
    private var lastBiopticStampId: Int64 = -1
    private var lastNonEmptyDrawTime: TimeInterval = 0
    private var observedSceneCycleCounter: Int64 = 0
    private var observedMenuEpoch: Int64 = 0
    private var lastObservedBeepNs: Int64 = 0

    init() {
        audioHapticAdapter.onLedPacketUpdated = { [weak self] hex in
            self?.ledPacketHex = hex
        }
        renderBridge.onCommands = { [weak self] cmds in
            guard let self else { return }
            let now = ProcessInfo.processInfo.systemUptime
            let boxes = cmds.filter { $0 is DrawCommandHighlightBox || $0 is DrawCommandPlanarTargetHighlight }
            if !boxes.isEmpty {
                self.lastNonEmptyDrawTime = now
                self.drawCommands = cmds
            } else if self.uiState?.trackingHealth == .lost || self.uiState?.enhancementConfig.enabled == false {
                self.lastNonEmptyDrawTime = 0
                self.drawCommands = []
            } else if now - self.lastNonEmptyDrawTime > 0.85 {
                self.drawCommands = cmds
            }
        }
        stateBridge.onState = { [weak self] state in
            self?.applyNewState(state)
        }
        navCmdBridge.onStartDestination = { [weak self] dest in
            guard let self else { return }
            let clean = dest.trimmingCharacters(in: .whitespacesAndNewlines)
            if !clean.isEmpty {
                self.destinationInput = clean
            }
            if self.useLiveARKit {
                self.navigationAdapter.startLiveWalkingNavigation(destinationQuery: self.destinationInput)
            } else {
                self.navigationAdapter.startSimulatedWalkingReplay(destination: self.destinationInput)
            }
        }
        navCmdBridge.onStop = { [weak self] in
            self?.navigationAdapter.stop()
        }
        handMenuBridge.onAction = { [weak self] action in
            self?.handleHandMenuAction(action)
        }
        voiceAdapter.onStateChanged = { [weak self] state in
            self?.facade.pushVoiceListeningState(state: state)
        }
        voiceAdapter.onUtterance = { [weak self] transcript, source in
            self?.facade.pushMicrophoneResult(transcript: transcript, source: source)
        }
        arAdapter.onSensorFrame = { [weak self] frame in
            guard self?.sourceMode == .liveARKit else { return }
            self?.facade.pushExternalSensorFrame(frame: frame)
        }
        arAdapter.onInterrupted = { [weak self] in
            guard self?.sourceMode == .liveARKit else { return }
            self?.facade.notifySensorInterrupted()
        }
        videoAdapter.onSensorFrame = { [weak self] frame in
            guard self?.sourceMode == .rendered3DVideo else { return }
            self?.facade.pushExternalSensorFrame(frame: frame)
        }
        navigationAdapter.onTelemetry = { [weak self] telemetry in
            self?.facade.pushNavigationTelemetry(telemetry: telemetry)
        }

        let voObserver = NotificationCenter.default.addObserver(
            forName: UIAccessibility.voiceOverStatusDidChangeNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.isVoiceOverRunning = UIAccessibility.isVoiceOverRunning
            }
        }
        let siriObserver = NotificationCenter.default.addObserver(
            forName: SolclairSiriCommandCenter.commandNotification,
            object: nil,
            queue: .main
        ) { [weak self] note in
            guard let cmd = note.userInfo?["transcript"] as? String else { return }
            Task { @MainActor in
                _ = SolclairSiriCommandCenter.shared.consumePending()
                self?.submitSimulatedVoiceCommand(cmd)
            }
        }
        let resignObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.willResignActiveNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                self?.restoreSystemScreenBrightness()
            }
        }
        let activeObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.didBecomeActiveNotification,
            object: nil,
            queue: .main
        ) { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                if !self.brightnessOverridden {
                    self.savedSystemBrightness = UIScreen.main.brightness
                }
                if let state = self.uiState {
                    self.syncScreenBrightness(for: state)
                }
            }
        }
        notificationObservers = [voObserver, siriObserver, resignObserver, activeObserver]

        startSession()
        startFoamBreathTimer()
        scheduleStartupGuidanceHintIfNeeded()
    }

    func startSession() {
        facade.registerAsyncRecognitionBackend(backend: localVisionBackend)
        facade.registerAsyncCloudRecognitionBackend(backend: cloudBackend)
        facade.setFeedbackListener(listener: audioHapticAdapter)
        facade.setRenderListener(listener: renderBridge)
        facade.setLightArrayListener(listener: audioHapticAdapter)
        facade.setNavigationCommandListener(listener: navCmdBridge)
        facade.setVoiceControlListener(listener: voiceAdapter)
        facade.setHandMenuListener(listener: handMenuBridge)
        if let rate = UserDefaults.standard.object(forKey: Self.speechRateKey) as? Int {
            facade.restoreSpeechRate(percent: Int32(clamping: rate))
        }
        facade.addStateListener(listener: stateBridge)
        var initialTier = AssistUserTier.lowVision
        #if targetEnvironment(simulator)
        if ProcessInfo.processInfo.arguments.contains("-SolclairSighted") {
            initialTier = .sighted
        }
        if ProcessInfo.processInfo.arguments.contains("-SolclairEntry") {
            activeVideoScene = .solclairEntry
        }
        if ProcessInfo.processInfo.arguments.contains("-SolclairShowDock") {
            foamDockRevealed = true
            eyesFreeMenuOpen = true
        }
        #endif
        facade.setUserTier(tier: initialTier)
        applySourceMode(sourceMode)

        if let pendingSiri = SolclairSiriCommandCenter.shared.consumePending() {
            Task { @MainActor [weak self] in
                try? await Task.sleep(nanoseconds: 450_000_000)
                self?.submitSimulatedVoiceCommand(pendingSiri)
            }
        }
    }

    private func scheduleStartupGuidanceHintIfNeeded() {
        #if targetEnvironment(simulator)
        if ProcessInfo.processInfo.arguments.contains("-SolclairLandscape") {
            return
        }
        #endif
        guard startupVoiceHintEnabled else { return }
        startupHintTask?.cancel()
        startupHintTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 1_300_000_000)
            guard let self, !Task.isCancelled, self.startupVoiceHintEnabled else { return }
            let seen = UserDefaults.standard.bool(forKey: Self.startupHintSeenKey)
            if !seen {
                UserDefaults.standard.set(true, forKey: Self.startupHintSeenKey)
            }
            let prompt: String
            if self.isVoiceOverRunning {
                prompt = seen ? "双指双击说话" : "双指连点两下说话，转子调节参数"
            } else {
                prompt = seen ? "双指轻点菜单，双击说话" : "双指轻点打开菜单，左右划选项目，上下划调档"
            }
            self.facade.announceUiControlFeedback(text: prompt, hapticConfirm: false)
        }
    }

    private func applyNewState(_ state: AssistUiState) {
        if uiState?.speechRatePercent != state.speechRatePercent {
            UserDefaults.standard.set(Int(state.speechRatePercent), forKey: Self.speechRateKey)
        }
        uiState = state

        if let requestedOpen = state.voiceRequestedDrawerOpen?.boolValue {
            drawerExpanded = requestedOpen
        }
        if state.voiceMenuRequestEpoch > observedMenuEpoch {
            observedMenuEpoch = state.voiceMenuRequestEpoch
            let open = state.voiceRequestedMenuOpen?.boolValue == true
            eyesFreeMenuOpen = open
            foamDockRevealed = open
            facade.setEyesFreeMenuOpen(open: open)
            if open {
                armFoamDockAutoHide()
            } else {
                dockHideTimer?.invalidate()
                dockHideTimer = nil
            }
        }
        syncScreenBrightness(for: state)
        if state.voiceSceneCycleCounter > observedSceneCycleCounter {
            observedSceneCycleCounter = state.voiceSceneCycleCounter
            cycleVideoScene()
        }
        if state.lastSpatialBeepStampNs > 0 && state.lastSpatialBeepStampNs != lastObservedBeepNs {
            lastObservedBeepNs = state.lastSpatialBeepStampNs
            if state.userTier == .totallyBlind {
                triggerBlindBeatPulse()
            }
        }

        if let camFrame = state.latestCameraFrame {
            if camFrame.stamp.frameId != lastCameraStampId {
                lastCameraStampId = camFrame.stamp.frameId
                let replayImage = sourceMode == .rendered3DVideo ? videoAdapter.previewImage(for: camFrame.stamp) : nil
                cameraFrameImage = replayImage ?? KmpImageConverter.toUIImage(camFrame)
            }
        } else {
            lastCameraStampId = -1
            cameraFrameImage = nil
        }

        if let magFrame = state.magnifierFrame {
            if magFrame.stamp.frameId != lastMagnifierStampId {
                lastMagnifierStampId = magFrame.stamp.frameId
                magnifierImage = KmpImageConverter.toUIImage(magFrame)
            }
        } else {
            lastMagnifierStampId = -1
            magnifierImage = nil
        }
        if let bioFrame = state.biopticFrame {
            if bioFrame.stamp.frameId != lastBiopticStampId {
                lastBiopticStampId = bioFrame.stamp.frameId
                biopticImage = KmpImageConverter.toUIImage(bioFrame)
            }
        } else {
            lastBiopticStampId = -1
            biopticImage = nil
        }

        let needsPulse = state.userTier == .lowVision ||
            state.userTier == .severeDark ||
            state.enhancementConfig.enableLightPerceptionBlocks
        syncSlowPulseTimer(active: needsPulse)
    }

    private func triggerBlindBeatPulse() {
        blindBeatActive = true
        beatResetTask?.cancel()
        beatResetTask = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 260_000_000)
            guard !Task.isCancelled else { return }
            self?.blindBeatActive = false
        }
    }

    func toggleFoamDock() {
        toggleEyesFreeMenu()
    }

    func toggleEyesFreeMenu() {
        let nextOpen = !eyesFreeMenuOpen
        eyesFreeMenuOpen = nextOpen
        foamDockRevealed = nextOpen
        facade.setEyesFreeMenuOpen(open: nextOpen)
        if nextOpen {
            armFoamDockAutoHide()
            let label = rotorSpokenSummary(for: focusedRotorCategory)
            facade.announceUiControlFeedback(text: "控制已打开，\(label)", hapticConfirm: true)
        } else {
            dockHideTimer?.invalidate()
            dockHideTimer = nil
            facade.announceUiControlFeedback(text: "控制已收起", hapticConfirm: true)
        }
    }

    func stepEyesFreeMenuCategory(delta: Int) {
        guard delta != 0 else { return }
        let all = PadEyesFreeRotorCategory.allCases
        let idx = all.firstIndex(of: focusedRotorCategory) ?? 0
        let nextIdx = ((idx + delta) % all.count + all.count) % all.count
        focusedRotorCategory = all[nextIdx]
        keepFoamDockAlive()
        facade.announceUiControlFeedback(
            text: rotorSpokenSummary(for: focusedRotorCategory),
            hapticConfirm: true
        )
    }

    func stepEyesFreeMenuValue(delta: Int) {
        guard delta != 0 else { return }
        keepFoamDockAlive()
        let step = delta > 0 ? 1 : -1
        let announcement = applyRotorAdjustment(category: focusedRotorCategory, stepDelta: step, isConfirm: false)
        facade.announceUiControlFeedback(text: announcement ?? "", hapticConfirm: true)
    }

    func confirmEyesFreeMenuItem() {
        keepFoamDockAlive()
        let announcement = applyRotorAdjustment(category: focusedRotorCategory, stepDelta: 1, isConfirm: true)
        facade.announceUiControlFeedback(text: announcement ?? "", hapticConfirm: true)
    }

    func rotorValueLabel(for category: PadEyesFreeRotorCategory) -> String {
        switch category {
        case .mode:
            return (uiState?.userTier ?? .lowVision).labelZh
        case .sensitivity:
            return (uiState?.obstacleSensitivity ?? .standard).labelZh
        case .dimming:
            return effectiveDimmingPreset().labelZh
        case .palette:
            return (uiState?.enhancementConfig.clinicalProfile ?? .yellowOnBlack).labelZh
        case .bioptic:
            return biopticLensOpen ? "\(uiState?.enhancementConfig.biopticZoomFactor ?? 2)倍" : "已关闭"
        case .speechRate:
            return "\(uiState?.speechRatePercent ?? 100)%"
        case .roadNav:
            let navState = uiState?.navigationTelemetry.state ?? .disconnected
            let active = navState == .amapRouting || navState == .simulatedRouting
            return active ? "步行导航中" : "播报前方路况"
        case .voice:
            return "说出指令"
        }
    }

    func rotorSpokenSummary(for category: PadEyesFreeRotorCategory) -> String {
        "\(category.titleZh)，\(rotorValueLabel(for: category))"
    }

    func effectiveDimmingPreset() -> DimmingGlarePreset {
        if let explicit = uiState?.enhancementConfig.dimmingPreset {
            return explicit
        }
        return (uiState?.userTier == .severeDark) ? .extreme95 : .standard78
    }

    private func handleHandMenuAction(_ action: HandMenuAction) {
        switch action.kind {
        case .toggle:
            toggleEyesFreeMenu()
        case .stepItem:
            if eyesFreeMenuOpen { stepEyesFreeMenuCategory(delta: Int(action.delta)) }
        case .stepValue:
            if eyesFreeMenuOpen { stepEyesFreeMenuValue(delta: Int(action.delta)) }
        case .confirm:
            if eyesFreeMenuOpen { confirmEyesFreeMenuItem() }
        default:
            break
        }
    }

    private func applyRotorAdjustment(category: PadEyesFreeRotorCategory, stepDelta: Int, isConfirm: Bool) -> String? {
        switch category {
        case .mode:
            let all: [AssistUserTier] = [.sighted, .lowVision, .severeDark, .totallyBlind]
            let cur = all.firstIndex(of: uiState?.userTier ?? .lowVision) ?? 1
            let next = all[((cur + stepDelta) % all.count + all.count) % all.count]
            setUserTier(next, keepMenuOpen: eyesFreeMenuOpen)
            return next == .totallyBlind ? nil : "已切到\(next.labelZh)"

        case .sensitivity:
            let all: [ObstacleSensitivityTier] = [.indoorCompact, .standard, .outdoorEarly]
            let cur = all.firstIndex(of: uiState?.obstacleSensitivity ?? .standard) ?? 1
            let nextIdx = isConfirm ? ((cur + 1) % all.count) : min(max(cur + stepDelta, 0), all.count - 1)
            let next = all[nextIdx]
            facade.setObstacleSensitivity(tier: next)
            return "避障灵敏度，\(next.labelZh)"

        case .dimming:
            let all: [DimmingGlarePreset] = [.light70, .standard78, .deep88, .extreme95, .antiGlareSoft]
            let cur = all.firstIndex(of: effectiveDimmingPreset()) ?? 1
            let nextIdx = isConfirm ? ((cur + 1) % all.count) : min(max(cur + stepDelta, 0), all.count - 1)
            let next = all[nextIdx]
            facade.setDimmingGlarePreset(preset: next)
            return "压暗与防眩，\(next.labelZh)"

        case .palette:
            let all: [ClinicalColorProfile] = [.yellowOnBlack, .whiteOnBlack, .neonGreenOnBlack, .blackOnWhite, .yellowOnNavy]
            let cur = all.firstIndex(of: uiState?.enhancementConfig.clinicalProfile ?? .yellowOnBlack) ?? 0
            let next = all[((cur + stepDelta) % all.count + all.count) % all.count]
            facade.setClinicalColorProfile(profile: next)
            return next.labelZh

        case .bioptic:
            if isConfirm {
                toggleOrCycleBioptic()
                return biopticLensOpen ? "双焦点放大\(uiState?.enhancementConfig.biopticZoomFactor ?? 2)倍" : "放大窗已关"
            }
            let levels = [0, 2, 4, 6]
            let curZ = Int(uiState?.enhancementConfig.biopticZoomFactor ?? 2)
            let curLevel = !biopticLensOpen ? 0 : (curZ >= 5 ? 6 : (curZ >= 3 ? 4 : 2))
            let curIdx = levels.firstIndex(of: curLevel) ?? 0
            let nextLevel = levels[min(max(curIdx + stepDelta, 0), levels.count - 1)]
            if nextLevel == 0 {
                biopticLensOpen = false
                videoAutoPointAtSign = false
                videoAdapter.autoPointAtSign = false
                return "放大窗已关"
            } else {
                facade.setBiopticZoomFactor(zoomFactor: Int32(nextLevel))
                biopticLensOpen = true
                videoAutoPointAtSign = true
                videoAdapter.autoPointAtSign = true
                return "双焦点放大\(nextLevel)倍"
            }

        case .speechRate:
            facade.adjustSpeechRate(direction: isConfirm ? 0 : Int32(stepDelta))
            return nil

        case .roadNav:
            if isConfirm {
                speakImmediateSceneBrief()
                return nil
            } else {
                let state = uiState?.navigationTelemetry.state ?? .disconnected
                let wasActive = state == .amapRouting || state == .simulatedRouting
                toggleSimulatedAmapRoute()
                return wasActive ? "步行导航已停" : "模拟导航已开"
            }

        case .voice:
            triggerVoicePushToTalk(source: .screenPtt)
            return nil
        }
    }

    private func syncScreenBrightness(for state: AssistUiState) {
        let tier = state.userTier
        let profile = state.enhancementConfig.clinicalProfile
        let soft = state.enhancementConfig.antiGlareSoftDisplay
        if (tier == .lowVision || tier == .severeDark) && !profile.isLightBackdrop && !soft {
            if !brightnessOverridden {
                savedSystemBrightness = UIScreen.main.brightness
                brightnessOverridden = true
            }
            if abs(UIScreen.main.brightness - 1.0) > 0.01 {
                UIScreen.main.brightness = 1.0
            }
        } else if tier == .totallyBlind {
            if !brightnessOverridden {
                savedSystemBrightness = UIScreen.main.brightness
                brightnessOverridden = true
            }
            if abs(UIScreen.main.brightness - 0.15) > 0.01 {
                UIScreen.main.brightness = 0.15
            }
        } else {
            restoreSystemScreenBrightness()
        }
    }

    private func restoreSystemScreenBrightness() {
        if brightnessOverridden {
            UIScreen.main.brightness = savedSystemBrightness
            brightnessOverridden = false
        }
    }

    func keepFoamDockAlive() {
        guard foamDockRevealed || eyesFreeMenuOpen else { return }
        armFoamDockAutoHide()
    }

    private func armFoamDockAutoHide() {
        dockHideTimer?.invalidate()
        dockHideTimer = Timer.scheduledTimer(withTimeInterval: Self.dockAutoHideSeconds, repeats: false) { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                let voiceState = self.uiState?.voiceTelemetry.state ?? .wakeArmed
                if voiceState == .pttActive || voiceState == .commandWindow {
                    self.armFoamDockAutoHide()
                } else {
                    self.foamDockRevealed = false
                    self.eyesFreeMenuOpen = false
                    self.facade.setEyesFreeMenuOpen(open: false)
                }
            }
        }
    }

    func toggleStartupVoiceHint() {
        startupVoiceHintEnabled.toggle()
        UserDefaults.standard.set(startupVoiceHintEnabled, forKey: Self.startupHintEnabledKey)
    }

    @discardableResult
    func handleAccessibilityEscape() -> Bool {
        if showCloudSettings {
            showCloudSettings = false
            return true
        }
        if fullScreenLightVisor {
            toggleFullScreenLightVisor()
            return true
        }
        if drawerExpanded {
            drawerExpanded = false
            facade.announceUiControlFeedback(text: "检视已收起", hapticConfirm: false)
            return true
        }
        if biopticLensOpen {
            biopticLensOpen = false
            videoAutoPointAtSign = false
            videoAdapter.autoPointAtSign = false
            facade.announceUiControlFeedback(text: "放大窗已关", hapticConfirm: false)
            return true
        }
        let tier = uiState?.userTier ?? .lowVision
        if (eyesFreeMenuOpen || ((tier == .lowVision || tier == .severeDark) && foamDockRevealed)) && !isVoiceOverRunning {
            foamDockRevealed = false
            eyesFreeMenuOpen = false
            facade.setEyesFreeMenuOpen(open: false)
            dockHideTimer?.invalidate()
            dockHideTimer = nil
            facade.announceUiControlFeedback(text: "控制已收起", hapticConfirm: false)
            return true
        }
        audioHapticAdapter.stopSpeech()
        submitSimulatedVoiceCommand("停止")
        return true
    }

    func selectSourceMode(_ mode: PadSensorSourceMode) {
        guard sourceMode != mode else { return }
        sourceMode = mode
        applySourceMode(mode)
    }

    private func applySourceMode(_ mode: PadSensorSourceMode) {
        lastCameraStampId = -1
        lastMagnifierStampId = -1
        switch mode {
        case .simulatedRoom:
            arAdapter.stop()
            videoAdapter.stop()
            facade.startSimulatedMode()
        case .rendered3DVideo:
            arAdapter.stop()
            facade.setExternalSourceName(name: activeVideoScene.titleZh)
            facade.startExternalSensorMode()
            videoAdapter.autoPointAtSign = videoAutoPointAtSign
            videoAdapter.start(scene: activeVideoScene)
        case .liveARKit:
            videoAdapter.stop()
            arAdapter.start()
            facade.setExternalSourceName(name: "iPad ARKit 实景感知")
            facade.startExternalSensorMode()
        }
    }

    func cycleVideoScene() {
        if sourceMode != .rendered3DVideo {
            selectSourceMode(.rendered3DVideo)
            return
        }
        activeVideoScene = videoAdapter.cycleScene()
        facade.setExternalSourceName(name: activeVideoScene.titleZh)
    }

    func toggleVideoAutoPoint() {
        videoAutoPointAtSign.toggle()
        videoAdapter.autoPointAtSign = videoAutoPointAtSign
    }

    func setUserTier(_ tier: AssistUserTier, keepMenuOpen: Bool = false) {
        keepFoamDockAlive()
        facade.setUserTier(tier: tier)
        if tier == .lowVision || tier == .severeDark {
            drawerExpanded = false
            if keepMenuOpen {
                foamDockRevealed = true
            }
        } else {
            if !keepMenuOpen {
                foamDockRevealed = false
                eyesFreeMenuOpen = false
                facade.setEyesFreeMenuOpen(open: false)
                dockHideTimer?.invalidate()
                dockHideTimer = nil
            }
            if tier == .sighted {
                biopticLensOpen = false
            }
        }
    }

    func cycleUserTier() {
        keepFoamDockAlive()
        facade.cycleUserTier()
    }

    func triggerVoicePushToTalk(source: VoiceTriggerSource = .screenPtt) {
        keepFoamDockAlive()
        facade.triggerVoicePushToTalk(source: source)
    }

    func submitSimulatedVoiceCommand(_ transcript: String) {
        facade.submitVoiceTranscript(transcript: transcript, source: .screenPtt)
    }

    func speakImmediateSceneBrief() {
        keepFoamDockAlive()
        facade.speakImmediateSceneBrief()
    }

    func toggleDrawer() {
        keepFoamDockAlive()
        drawerExpanded.toggle()
    }

    func adjustSpeechRate(_ direction: Int32) {
        facade.adjustSpeechRate(direction: direction)
    }

    func cycleAcousticProfile() {
        facade.cycleAcousticProfile()
    }

    func toggleSimulatedAmapRoute() {
        keepFoamDockAlive()
        let state = uiState?.navigationTelemetry.state ?? .disconnected
        if state == .simulatedRouting || state == .amapRouting {
            navigationAdapter.stop()
        } else {
            navigationAdapter.startSimulatedWalkingReplay(destination: destinationInput)
        }
    }

    func startLiveWalkingNavigation() {
        navigationAdapter.startLiveWalkingNavigation(destinationQuery: destinationInput)
    }

    func stopNavigation() {
        navigationAdapter.stop()
    }

    func cycleContrast() {
        keepFoamDockAlive()
        facade.cycleClinicalColorProfile()
    }

    func cycleClinicalColor() {
        keepFoamDockAlive()
        facade.cycleClinicalColorProfile()
    }

    func cycleLowVisionSubType() {
        keepFoamDockAlive()
        facade.cycleLowVisionSubType()
    }

    func cycleTargetSearch() {
        keepFoamDockAlive()
        facade.cycleTargetSearchCategory()
    }

    func cycleVisionImpairmentSim() {
        keepFoamDockAlive()
        facade.cycleVisionImpairmentSim()
    }

    func toggleOrCycleBioptic() {
        keepFoamDockAlive()
        if !biopticLensOpen {
            biopticLensOpen = true
            if !videoAutoPointAtSign {
                videoAutoPointAtSign = true
                videoAdapter.autoPointAtSign = true
            }
        } else {
            let z = Int(uiState?.enhancementConfig.biopticZoomFactor ?? 2)
            if z < 6 {
                facade.cycleBiopticZoomFactor()
            } else {
                facade.cycleBiopticZoomFactor()
                biopticLensOpen = false
                videoAutoPointAtSign = false
                videoAdapter.autoPointAtSign = false
            }
        }
    }

    func toggleMagnifier() {
        keepFoamDockAlive()
        facade.toggleMagnifierViewport()
    }

    func toggleLightBlocks() {
        keepFoamDockAlive()
        facade.toggleLightPerceptionMode()
    }

    func toggleFullScreenLightVisor() {
        fullScreenLightVisor.toggle()
        if fullScreenLightVisor && uiState?.enhancementConfig.enableLightPerceptionBlocks != true {
            facade.toggleLightPerceptionMode()
        }
    }

    func toggleRecognitionMode() {
        facade.cycleRecognitionMode()
    }

    func toggleVoiceMute() {
        let currentlyMuted = uiState?.voiceMuted ?? false
        facade.setVoiceMuted(muted: !currentlyMuted)
    }

    func toggleRangefinder() {
        keepFoamDockAlive()
        facade.toggleRangefinder()
    }

    func markRangefinderWidthPoint() {
        keepFoamDockAlive()
        facade.markRangefinderWidthPoint()
    }

    func cycleSimulatedPointing() {
        facade.cycleSimulatedPointing()
    }

    func cycleSimulatedController() {
        facade.cycleSimulatedControllerMode()
    }

    func toggleSimulatedApproach() {
        facade.toggleSimulatedApproach()
    }

    func handleArScreenTap(normalizedPoint: CGPoint, requestOcr: Bool) {
        guard useLiveARKit else { return }
        arAdapter.setScreenTapPoint(normalizedPoint, requestOcr: requestOcr)
    }

    func clearArScreenTap() {
        arAdapter.setScreenTapPoint(nil, requestOcr: false)
    }

    func saveCloudAndAmapConfig(baseURL: String, apiKey: String, model: String, amapKey: String) {
        let updated = IOSCloudVLMBackend.Config(baseURL: baseURL, apiKey: apiKey, model: model)
        updated.saveSecure()
        cloudBackend.config = updated
        navigationAdapter.saveAmapKey(amapKey)
    }

    func shutdown() {
        restoreSystemScreenBrightness()
        pulseTimer?.invalidate()
        pulseTimer = nil
        breathTimer?.invalidate()
        breathTimer = nil
        dockHideTimer?.invalidate()
        dockHideTimer = nil
        beatResetTask?.cancel()
        startupHintTask?.cancel()
        for obs in notificationObservers {
            NotificationCenter.default.removeObserver(obs)
        }
        notificationObservers.removeAll()
        voiceAdapter.onStopListening()
        navigationAdapter.stop()
        videoAdapter.stop()
        arAdapter.stop()
        facade.stop()
    }

    private func startFoamBreathTimer() {
        breathTimer?.invalidate()
        breathTimer = Timer.scheduledTimer(withTimeInterval: 0.18, repeats: true) { [weak self] _ in
            Task { @MainActor in
                guard let self else { return }
                self.foamBreathPhaseRad = (self.foamBreathPhaseRad + (Double.pi / 18.0))
                    .truncatingRemainder(dividingBy: Double.pi * 2.0)
            }
        }
    }

    private func syncSlowPulseTimer(active: Bool) {
        if active && pulseTimer == nil {
            pulseTimer = Timer.scheduledTimer(withTimeInterval: 0.166, repeats: true) { [weak self] _ in
                Task { @MainActor in
                    self?.slowPulseBrightPhase.toggle()
                }
            }
        } else if !active, let pulseTimer {
            pulseTimer.invalidate()
            self.pulseTimer = nil
            slowPulseBrightPhase = true
        }
    }
}
