import Combine
import Foundation
import SwiftUI
import UIKit
import BlindAssistShared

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
    @Published private(set) var magnifierImage: UIImage?
    @Published private(set) var useLiveARKit: Bool = false
    @Published private(set) var fullScreenLightVisor: Bool = false
    @Published private(set) var slowPulseBrightPhase: Bool = true
    @Published private(set) var ledPacketHex: String = "待机"
    @Published var showCloudSettings: Bool = false

    let arAdapter = ARKitSensingAdapter()
    let cloudBackend = IOSCloudVLMBackend()

    private let facade = IosAssistFacade()
    private let localVisionBackend = IOSVisionLocalBackend()
    private let audioHapticAdapter = IOSAudioHapticAdapter()
    private let renderBridge = RenderListenerBridge()
    private let stateBridge = StateListenerBridge()
    private var pulseTimer: Timer?
    private var lastMagnifierStampId: Int64 = -1

    init() {
        audioHapticAdapter.onLedPacketUpdated = { [weak self] hex in
            self?.ledPacketHex = hex
        }
        renderBridge.onCommands = { [weak self] cmds in
            self?.drawCommands = cmds
        }
        stateBridge.onState = { [weak self] state in
            self?.applyNewState(state)
        }
        arAdapter.onSensorFrame = { [weak self] frame in
            self?.facade.pushExternalSensorFrame(frame: frame)
        }
        arAdapter.onInterrupted = { [weak self] in
            self?.facade.notifySensorInterrupted()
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

        if useLiveARKit {
            arAdapter.start()
            facade.startExternalSensorMode()
        } else {
            arAdapter.stop()
            facade.startSimulatedMode()
        }
    }

    private func applyNewState(_ state: AssistUiState) {
        uiState = state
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

    func toggleSensorSource() {
        useLiveARKit.toggle()
        if useLiveARKit {
            arAdapter.start()
            facade.startExternalSensorMode()
        } else {
            arAdapter.stop()
            facade.startSimulatedMode()
        }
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

    func saveCloudConfig(baseURL: String, apiKey: String, model: String) {
        let updated = IOSCloudVLMBackend.Config(baseURL: baseURL, apiKey: apiKey, model: model)
        updated.saveSecure()
        cloudBackend.config = updated
    }

    func shutdown() {
        pulseTimer?.invalidate()
        pulseTimer = nil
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
