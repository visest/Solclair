import AVFoundation
import CoreHaptics
import Foundation
import UIKit
import BlindAssistShared

final class IOSAudioHapticAdapter: NSObject, IosPlatformFeedbackListener, IosPeripheralLightArrayListener {

    private let speechSynthesizer = AVSpeechSynthesizer()
    private var hapticEngine: CHHapticEngine?
    private let fallbackImpact = UIImpactFeedbackGenerator(style: .heavy)
    private let audioQueue = DispatchQueue(label: "com.blindassist.pad.audio")

    private(set) var latestLedPacketHex: String = "未启用"
    var onLedPacketUpdated: ((String) -> Void)?

    override init() {
        super.init()
        configureAudioSession()
        configureCoreHaptics()
    }

    func triggerHaptic(event: FeedbackEventHapticPulse) {
        let intensity = Float(event.level) / 255.0
        let sharpness = min(1.0, max(0.05, Float(event.frequencyHz - 40) / 460.0))
        let durationSec = max(0.04, Double(event.durationMs) / 1000.0)

        if let engine = hapticEngine {
            do {
                let hIntensity = CHHapticEventParameter(parameterID: .hapticIntensity, value: intensity)
                let hSharpness = CHHapticEventParameter(parameterID: .hapticSharpness, value: sharpness)
                let hapticEvent = CHHapticEvent(
                    eventType: .hapticContinuous,
                    parameters: [hIntensity, hSharpness],
                    relativeTime: 0,
                    duration: durationSec
                )
                let pattern = try CHHapticPattern(events: [hapticEvent], parameters: [])
                let player = try engine.makePlayer(with: pattern)
                try player.start(atTime: CHHapticTimeImmediate)
                return
            } catch {
                // Fall back to UIImpactFeedbackGenerator on iPads without CoreHaptics hardware
            }
        }

        DispatchQueue.main.async { [fallbackImpact] in
            fallbackImpact.impactOccurred(intensity: CGFloat(max(0.25, intensity)))
        }
    }

    func playSpatialBeep(event: FeedbackEventSpatialBeep) {
        audioQueue.async {
            let systemSound: SystemSoundID = (event.risk == .critical) ? 1052 : 1057
            AudioServicesPlaySystemSound(systemSound)
        }
    }

    func speak(event: FeedbackEventVoiceAnnouncement, interruptCurrent: Bool) {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            if interruptCurrent && self.speechSynthesizer.isSpeaking {
                self.speechSynthesizer.stopSpeaking(at: .immediate)
            }
            let utterance = AVSpeechUtterance(string: event.text)
            utterance.voice = AVSpeechSynthesisVoice(language: "zh-CN")
                ?? AVSpeechSynthesisVoice(language: "en-US")
            utterance.rate = 0.53
            utterance.volume = 1.0
            self.speechSynthesizer.speak(utterance)
        }
    }

    func stopSpeech() {
        DispatchQueue.main.async { [weak self] in
            self?.speechSynthesizer.stopSpeaking(at: .immediate)
        }
    }

    // MARK: - 17-byte External 5x3 LED Array Visor Protocol (Byte-for-Byte identical to PICO Adapter)

    func pushGrid(grid: LightPerceptionGrid) {
        var packet = [UInt8](repeating: 0, count: 17)
        packet[0] = 0xA5
        var xorValue: UInt8 = 0
        for row in 0..<3 {
            for col in 0..<5 {
                let cell = grid.cellAt(col: Int32(col), row: Int32(row))
                let lum = min(1.0, max(0.0, cell?.luminance ?? 0.0))
                let pwm = UInt8(min(100, max(0, Int((lum * 100.0).rounded()))))
                let pulseBit: UInt8 = (cell?.pulseSlow3Hz == true) ? 0x80 : 0x00
                let encoded = pulseBit | pwm
                packet[1 + row * 5 + col] = encoded
                xorValue ^= encoded
            }
        }
        packet[16] = xorValue
        let hex = packet.map { String(format: "%02X", $0) }.joined(separator: " ")
        latestLedPacketHex = hex
        DispatchQueue.main.async { [weak self] in
            self?.onLedPacketUpdated?(hex)
        }
    }

    func clear() {
        latestLedPacketHex = "已清零 (全黑安全态)"
        DispatchQueue.main.async { [weak self] in
            self?.onLedPacketUpdated?("已清零 (全黑安全态)")
        }
    }

    private func configureAudioSession() {
        try? AVAudioSession.sharedInstance().setCategory(
            .playback,
            mode: .spokenAudio,
            options: [.duckOthers, .mixWithOthers]
        )
        try? AVAudioSession.sharedInstance().setActive(true)
    }

    private func configureCoreHaptics() {
        guard CHHapticEngine.capabilitiesForHardware().supportsHaptics else { return }
        do {
            let engine = try CHHapticEngine()
            try engine.start()
            hapticEngine = engine
        } catch {
            hapticEngine = nil
        }
    }
}
