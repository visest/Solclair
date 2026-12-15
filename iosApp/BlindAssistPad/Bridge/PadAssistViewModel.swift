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
        case .rendered3DVideo: return "3D渲染视频"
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

@MainActor
final class PadAssistViewModel: ObservableObject {

    @Published private(set) var uiState: AssistUiState?
    @Published private(set) var drawCommands: [DrawCommand] = []
    @Published private(set) var cameraFrameImage: UIImage?
    @Published private(set) var magnifierImage: UIImage?
    @Published private(set) var sourceMode: PadSensorSourceMode = .rendered3DVideo
    @Published private(set) var activeVideoScene: IOSRenderedVideoScene = .blenderPhotorealStreet
    @Published private(set) var videoAutoPointAtSign: Bool = false
    @Published var drawerExpanded: Bool = false
    @Published var showColorAnnotatedPreview: Bool = true
    @Published private(set) var fullScreenLightVisor: Bool = false
    @Published private(set) var slowPulseBrightPhase: Bool = true
    @Published private(set) var ledPacketHex: String = "待机"
    @Published var showCloudSettings: Bool = false
    @Published var destinationInput: String = "中关村地铁站A口"

    var useLiveARKit: Bool { sourceMode == .liveARKit }

    let arAdapter = ARKitSensingAdapter()
    let videoAdapter = IOSRenderedVideoSceneAdapter()
    let navigationAdapter = IOSNavigationAdapter()
    let cloudBackend = IOSCloudVLMBackend()

    private let facade = IosAssistFacade()
    private let localVisionBackend = IOSVisionLocalBackend()
    private let audioHapticAdapter = IOSAudioHapticAdapter()
    private let renderBridge = RenderListenerBridge()
    private let stateBridge = StateListenerBridge()
    private var pulseTimer: Timer?
    private var lastCameraStampId: Int64 = -1
    private var lastMagnifierStampId: Int64 = -1
    private var lastNonEmptyDrawTime: TimeInterval = 0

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
        startSession()
    }

    func startSession() {
        facade.registerAsyncRecognitionBackend(backend: localVisionBackend)
        facade.registerAsyncCloudRecognitionBackend(backend: cloudBackend)
        facade.setFeedbackListener(listener: audioHapticAdapter)
        facade.setRenderListener(listener: renderBridge)
        facade.setLightArrayListener(listener: audioHapticAdapter)
        facade.addStateListener(listener: stateBridge)

        applySourceMode(sourceMode)
    }

    private func applyNewState(_ state: AssistUiState) {
        uiState = state

        if let camFrame = state.latestCameraFrame {
            if camFrame.stamp.frameId != lastCameraStampId {
                lastCameraStampId = camFrame.stamp.frameId
                cameraFrameImage = KmpImageConverter.toUIImage(camFrame)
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
        syncSlowPulseTimer(active: state.enhancementConfig.enableLightPerceptionBlocks)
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

    func setViewerMode(_ mode: DisplayViewerMode) {
        facade.setViewerMode(mode: mode)
        if mode == .testerTranslucent {
            drawerExpanded = true
        }
    }

    func cycleViewerMode() {
        facade.cycleViewerMode()
        drawerExpanded = true
    }

    func toggleDrawerOrReturnTester() {
        if uiState?.viewerMode != .testerTranslucent {
            facade.setViewerMode(mode: .testerTranslucent)
            drawerExpanded = true
        } else {
            drawerExpanded.toggle()
        }
    }

    func cycleBackgroundDarkness() {
        let cur = uiState?.enhancementConfig.backgroundDimAlpha ?? 0.88
        let next: Float
        if cur < 0.83 {
            next = 0.88
        } else if cur < 0.93 {
            next = 0.95
        } else {
            next = 0.78
        }
        facade.setBackgroundDimAlpha(alpha: next)
    }

    func cycleAcousticProfile() {
        facade.cycleAcousticProfile()
    }

    func toggleSimulatedAmapRoute() {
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

    func toggleContours() {
        facade.toggleEnhancement()
    }

    func cycleContrast() {
        facade.cycleContrastPreset()
    }

    func toggleMagnifier() {
        facade.toggleMagnifierViewport()
    }

    func toggleLightBlocks() {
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
        facade.toggleRangefinder()
    }

    func markRangefinderWidthPoint() {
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
        pulseTimer?.invalidate()
        pulseTimer = nil
        navigationAdapter.stop()
        videoAdapter.stop()
        arAdapter.stop()
        facade.stop()
    }

    private func syncSlowPulseTimer(active: Bool) {
        if active && pulseTimer == nil {
            // Safe 3 Hz (0.166 s half-period) slow luminance oscillation — never 10-25 Hz strobe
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
