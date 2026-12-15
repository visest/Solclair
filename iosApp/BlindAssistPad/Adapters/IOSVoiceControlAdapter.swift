import AVFoundation
import Foundation
import Speech
import BlindAssistShared

/// Hands-free iPadOS voice control adapter using `SFSpeechRecognizer` (`zh-CN`) + `AVAudioEngine`.
///
/// Synchronized 1:1 with PICO Android (`AndroidSpeechVoiceControlAdapter`):
/// 1. **Always-On Wake Word (`"见晴"` / `"你好见晴"` / `"小晴"` / `"Solclair"`)**: Automatically arms upon app entry,
///    streaming microphone audio with a 1.15 s pause finalizer and seamless 50 s session rotation.
/// 2. **Instant Push-To-Talk**: Triggered via the Liquid Glass `🎙 语音` droplet or a two-finger blind
///    double-tap anywhere on screen — listens immediately without requiring a wake word.
final class IOSVoiceControlAdapter: NSObject, IosVoiceControlListener {

    var onStateChanged: ((VoiceListeningState) -> Void)?
    var onUtterance: ((String, VoiceTriggerSource) -> Void)?

    private let speechRecognizer = SFSpeechRecognizer(locale: Locale(identifier: "zh-CN"))
    private let audioEngine = AVAudioEngine()
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    private var pauseFinalizeTimer: Timer?
    private var rotationTimer: Timer?

    private var alwaysOnArmed: Bool = false
    private var activeSource: VoiceTriggerSource = .wakeWord
    private var latestPartialText: String = ""
    private var permissionsGranted: Bool = false

    private static let selfEchoPhrases: Set<String> = [
        "在请说", "在，请说", "请说指令", "语音待命"
    ]

    func onStartAlwaysOnWake() {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.alwaysOnArmed = true
            self.activeSource = .wakeWord
            self.onStateChanged?(.wakeArmed)
            self.ensurePermissionsAndStart(source: .wakeWord)
        }
    }

    func onTriggerPushToTalk(source: VoiceTriggerSource) {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.activeSource = source
            self.onStateChanged?(.pttActive)
            self.ensurePermissionsAndStart(source: source)
        }
    }

    func onStopListening() {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.alwaysOnArmed = false
            self.teardownRecognitionSession()
            self.onStateChanged?(.unavailable)
        }
    }

    private func ensurePermissionsAndStart(source: VoiceTriggerSource) {
        if permissionsGranted {
            restartRecognitionStream(source: source)
            return
        }
        SFSpeechRecognizer.requestAuthorization { [weak self] authStatus in
            guard authStatus == .authorized else {
                DispatchQueue.main.async {
                    // Keep parser armed for UI/simulated test utterances even if mic permission is declined
                    self?.onStateChanged?(source == .wakeWord ? .wakeArmed : .pttActive)
                }
                return
            }
            AVAudioApplication.requestRecordPermission { [weak self] micGranted in
                DispatchQueue.main.async {
                    guard let self else { return }
                    self.permissionsGranted = micGranted
                    if micGranted {
                        self.restartRecognitionStream(source: source)
                    } else {
                        self.onStateChanged?(source == .wakeWord ? .wakeArmed : .pttActive)
                    }
                }
            }
        }
    }

    private func restartRecognitionStream(source: VoiceTriggerSource) {
        teardownRecognitionSession()
        guard let recognizer = speechRecognizer, recognizer.isAvailable else {
            onStateChanged?(source == .wakeWord ? .wakeArmed : .pttActive)
            return
        }

        do {
            let audioSession = AVAudioSession.sharedInstance()
            try audioSession.setCategory(.playAndRecord, mode: .measurement, options: [.defaultToSpeaker, .allowBluetooth, .duckOthers])
            try audioSession.setActive(true, options: .notifyOthersOnDeactivation)

            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = true
            if recognizer.supportsOnDeviceRecognition {
                request.requiresOnDeviceRecognition = false
            }
            self.recognitionRequest = request
            self.latestPartialText = ""
            self.activeSource = source
            self.onStateChanged?(source == .wakeWord ? .wakeArmed : .pttActive)

            let inputNode = audioEngine.inputNode
            let recordingFormat = inputNode.outputFormat(forBus: 0)
            inputNode.removeTap(onBus: 0)
            inputNode.installTap(onBus: 0, bufferSize: 1024, format: recordingFormat) { [weak self] buffer, _ in
                self?.recognitionRequest?.append(buffer)
            }

            audioEngine.prepare()
            try audioEngine.start()

            recognitionTask = recognizer.recognitionTask(with: request) { [weak self] result, error in
                DispatchQueue.main.async {
                    guard let self else { return }
                    if let result {
                        let transcript = result.bestTranscription.formattedString.trimmingCharacters(in: .whitespacesAndNewlines)
                        if !transcript.isEmpty {
                            self.latestPartialText = transcript
                            self.armPauseFinalizer()
                        }
                        if result.isFinal {
                            self.commitCurrentTranscriptAndRecycle()
                            return
                        }
                    }
                    if error != nil {
                        self.commitCurrentTranscriptAndRecycle()
                    }
                }
            }

            // Rotate before Apple's 60-second streaming buffer ceiling
            rotationTimer = Timer.scheduledTimer(withTimeInterval: 50.0, repeats: false) { [weak self] _ in
                DispatchQueue.main.async {
                    self?.commitCurrentTranscriptAndRecycle()
                }
            }
        } catch {
            teardownRecognitionSession()
            onStateChanged?(alwaysOnArmed ? .wakeArmed : .unavailable)
        }
    }

    private func armPauseFinalizer() {
        pauseFinalizeTimer?.invalidate()
        let waitSec: TimeInterval = (activeSource == .wakeWord) ? 1.15 : 1.05
        pauseFinalizeTimer = Timer.scheduledTimer(withTimeInterval: waitSec, repeats: false) { [weak self] _ in
            DispatchQueue.main.async {
                self?.commitCurrentTranscriptAndRecycle()
            }
        }
    }

    private func commitCurrentTranscriptAndRecycle() {
        let text = latestPartialText.trimmingCharacters(in: .whitespacesAndNewlines)
        let source = activeSource
        latestPartialText = ""
        activeSource = .wakeWord
        teardownRecognitionSession()

        let compact = text.replacingOccurrences(of: "，", with: "")
            .replacingOccurrences(of: "。", with: "")
            .replacingOccurrences(of: " ", with: "")
        if !text.isEmpty && !Self.selfEchoPhrases.contains(compact) {
            onUtterance?(text, source)
        }

        if alwaysOnArmed {
            onStateChanged?(.wakeArmed)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.32) { [weak self] in
                guard let self, self.alwaysOnArmed, self.recognitionTask == nil else { return }
                self.restartRecognitionStream(source: .wakeWord)
            }
        } else {
            onStateChanged?(.unavailable)
        }
    }

    private func teardownRecognitionSession() {
        pauseFinalizeTimer?.invalidate()
        pauseFinalizeTimer = nil
        rotationTimer?.invalidate()
        rotationTimer = nil
        if audioEngine.isRunning {
            audioEngine.stop()
            audioEngine.inputNode.removeTap(onBus: 0)
        }
        recognitionRequest?.endAudio()
        recognitionRequest = nil
        recognitionTask?.cancel()
        recognitionTask = nil
    }
}
