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
    private let toneEngine = AVAudioEngine()
    private let tonePlayer = AVAudioPlayerNode()
    private let toneFormat = AVAudioFormat(standardFormatWithSampleRate: 24_000, channels: 1)
    private var toneEngineReady = false

    private(set) var latestLedPacketHex: String = "未启用"
    var onLedPacketUpdated: ((String) -> Void)?

    override init() {
        super.init()
        configureAudioSession()
        configureToneEngine()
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
        audioQueue.async { [weak self] in
            guard let self else { return }
            if self.toneEngineReady, let format = self.toneFormat,
               let buffer = Self.synthesizeWarmHarmonicBuffer(
                   format: format,
                   freqHz: Double(event.pitchHz),
                   durationMs: Int(event.durationMs),
                   doublePulse: event.doublePulse,
                   gain: Double(event.gain)
               ) {
                if !self.toneEngine.isRunning {
                    try? self.toneEngine.start()
                }
                let forwardDist = max(0.25, Double(-event.worldPosition.z))
                let pan = Float(atan2(Double(event.worldPosition.x), forwardDist) / (.pi * 0.5))
                self.tonePlayer.pan = max(-0.85, min(0.85, pan))
                self.tonePlayer.scheduleBuffer(buffer, at: nil, options: .interrupts, completionHandler: nil)
                if !self.tonePlayer.isPlaying {
                    self.tonePlayer.play()
                }
                return
            }
            let systemSound: SystemSoundID = (event.risk == .critical) ? 1052 : 1057
            AudioServicesPlaySystemSound(systemSound)
        }
    }

    func speak(event: FeedbackEventVoiceAnnouncement, interruptCurrent: Bool) {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            if UIAccessibility.isVoiceOverRunning {
                if self.speechSynthesizer.isSpeaking {
                    self.speechSynthesizer.stopSpeaking(at: .immediate)
                }
                let urgent = interruptCurrent || event.priority == .critical
                let attributed = NSAttributedString(
                    string: event.text,
                    attributes: [
                        .accessibilitySpeechQueueAnnouncement: NSNumber(value: !urgent),
                        .accessibilitySpeechLanguage: "zh-CN"
                    ]
                )
                UIAccessibility.post(notification: .announcement, argument: attributed)
                return
            }
            if interruptCurrent && self.speechSynthesizer.isSpeaking {
                self.speechSynthesizer.stopSpeaking(at: .immediate)
            }
            let utterance = AVSpeechUtterance(string: event.text)
            utterance.voice = AVSpeechSynthesisVoice(language: "zh-CN")
                ?? AVSpeechSynthesisVoice(language: "en-US")
            let rate = AVSpeechUtteranceDefaultSpeechRate * Float(event.speechRatePercent) / 100
            utterance.rate = min(AVSpeechUtteranceMaximumSpeechRate, max(AVSpeechUtteranceMinimumSpeechRate, rate))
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

    private func configureToneEngine() {
        guard let format = toneFormat else { return }
        toneEngine.attach(tonePlayer)
        toneEngine.connect(tonePlayer, to: toneEngine.mainMixerNode, format: format)
        do {
            try toneEngine.start()
            toneEngineReady = true
        } catch {
            toneEngineReady = false
        }
    }

    private static func synthesizeWarmHarmonicBuffer(
        format: AVAudioFormat,
        freqHz: Double,
        durationMs: Int,
        doublePulse: Bool,
        gain: Double
    ) -> AVAudioPCMBuffer? {
        let sr = format.sampleRate
        let count = max(64, Int((sr * Double(durationMs)) / 1000.0))
        guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(count)),
              let channel = buffer.floatChannelData?[0] else {
            return nil
        }
        buffer.frameLength = AVAudioFrameCount(count)
        let attack = max(1, Int(sr * 0.008))
        let release = max(1, Int(sr * 0.010))
        let amp = Float(max(0.05, min(1.0, gain)) * 0.68)
        var phase = 0.0

        for i in 0..<count {
            let norm = Double(i) / Double(count)
            let localProgress: Double
            let localCount: Int
            let localIdx: Int
            let freqMul: Double

            if !doublePulse {
                localProgress = norm
                localCount = count
                localIdx = i
                freqMul = 1.0
            } else if norm < 0.44 {
                localCount = max(1, Int(Double(count) * 0.44))
                localIdx = i
                localProgress = Double(i) / Double(localCount)
                freqMul = 1.0
            } else if norm < 0.56 {
                channel[i] = 0
                continue
            } else {
                let startIdx = Int(Double(count) * 0.56)
                localCount = max(1, count - startIdx)
                localIdx = max(0, i - startIdx)
                localProgress = Double(localIdx) / Double(localCount)
                freqMul = 1.035
            }

            phase += (2.0 * .pi * freqHz * freqMul) / sr
            let att = (localIdx < attack) ? (Double(localIdx) / Double(attack)) : 1.0
            let rel = (localIdx > localCount - release) ? (Double(localCount - localIdx) / Double(release)) : 1.0
            let env = max(0.0, min(1.0, att * rel * exp(-2.4 * localProgress)))
            let wave = (sin(phase) + 0.26 * sin(2.0 * phase) + 0.09 * sin(3.0 * phase)) / 1.35
            channel[i] = Float(wave * env) * amp
        }
        return buffer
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
