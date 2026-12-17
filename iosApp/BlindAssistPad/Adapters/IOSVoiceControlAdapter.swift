import AVFoundation
import Foundation
import Speech
import BlindAssistShared

/// A single on-demand command. System shortcuts own wake-word activation.
final class IOSVoiceControlAdapter: NSObject, IosVoiceControlListener {
    var onStateChanged: ((VoiceListeningState) -> Void)?
    var onUtterance: ((String, VoiceTriggerSource) -> Void)?

    private let speechRecognizer = SFSpeechRecognizer(locale: Locale(identifier: "zh-CN"))
    private let audioEngine = AVAudioEngine()
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    private var pauseTimer: Timer?
    private var timeout: Timer?
    private var generation: UInt64 = 0
    private var installedTap = false
    private var latestPartialText = ""
    private var activeSource: VoiceTriggerSource = .screenPtt
    private static let selfEchoPhrases: Set<String> = ["在请说", "请说指令", "语音待命"]

    func onStartAlwaysOnWake() {
        DispatchQueue.main.async { [weak self] in
            self?.teardown()
            self?.onStateChanged?(.wakeArmed)
        }
    }

    func onStopListening() {
        DispatchQueue.main.async { [weak self] in
            self?.teardown()
            self?.onStateChanged?(.unavailable)
        }
    }

    func onTriggerPushToTalk(source: VoiceTriggerSource) {
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.teardown()
            self.activeSource = source
            self.onStateChanged?(.pttActive)
            self.requestPermissions(session: self.generation)
        }
    }

    private func requestPermissions(session: UInt64) {
        SFSpeechRecognizer.requestAuthorization { [weak self] status in
            DispatchQueue.main.async {
                guard let self, self.generation == session else { return }
                guard status == .authorized else {
                    self.unavailable()
                    return
                }
                AVAudioApplication.requestRecordPermission { [weak self] granted in
                    DispatchQueue.main.async {
                        guard let self, self.generation == session else { return }
                        if granted {
                            self.startRecognition(session: session)
                        } else {
                            self.unavailable()
                        }
                    }
                }
            }
        }
    }

    private func startRecognition(session: UInt64) {
        guard let recognizer = speechRecognizer, recognizer.isAvailable else {
            unavailable()
            return
        }
        do {
            let audio = AVAudioSession.sharedInstance()
            try audio.setCategory(.playAndRecord, mode: .measurement, options: [.defaultToSpeaker, .allowBluetooth, .duckOthers])
            try audio.setActive(true)
            let request = SFSpeechAudioBufferRecognitionRequest()
            request.shouldReportPartialResults = true
            recognitionRequest = request

            let input = audioEngine.inputNode
            let format = input.outputFormat(forBus: 0)
            guard format.sampleRate > 0 && format.channelCount > 0 else {
                unavailable()
                return
            }
            input.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak request] buffer, _ in
                request?.append(buffer)
            }
            installedTap = true
            audioEngine.prepare()
            try audioEngine.start()

            recognitionTask = recognizer.recognitionTask(with: request) { [weak self] result, error in
                DispatchQueue.main.async {
                    guard let self, self.generation == session else { return }
                    if let result {
                        let words = result.bestTranscription.formattedString.trimmingCharacters(in: .whitespacesAndNewlines)
                        if !words.isEmpty {
                            self.latestPartialText = words
                            self.pauseTimer?.invalidate()
                            self.pauseTimer = self.finalizer(after: 1.05, session: session)
                        }
                        if result.isFinal {
                            self.finish(session: session)
                            return
                        }
                    }
                    if error != nil { self.unavailable() }
                }
            }
            timeout = finalizer(after: 8.5, session: session)
        } catch {
            unavailable()
        }
    }

    private func finalizer(after seconds: TimeInterval, session: UInt64) -> Timer {
        Timer.scheduledTimer(withTimeInterval: seconds, repeats: false) { [weak self] _ in
            self?.finish(session: session)
        }
    }

    private func finish(session: UInt64) {
        guard generation == session else { return }
        let text = latestPartialText
        let source = activeSource
        teardown()
        let compact = text.replacingOccurrences(of: "，", with: "")
            .replacingOccurrences(of: "。", with: "")
            .replacingOccurrences(of: " ", with: "")
        onStateChanged?(.wakeArmed)
        onUtterance?(Self.selfEchoPhrases.contains(compact) ? "" : text, source)
    }

    private func unavailable() {
        teardown()
        onStateChanged?(.unavailable)
    }

    private func teardown() {
        // Invalidate callbacks queued by authorisation, the last utterance or an old timer.
        generation &+= 1
        pauseTimer?.invalidate()
        pauseTimer = nil
        timeout?.invalidate()
        timeout = nil
        if audioEngine.isRunning { audioEngine.stop() }
        if installedTap {
            audioEngine.inputNode.removeTap(onBus: 0)
            installedTap = false
        }
        recognitionRequest?.endAudio()
        recognitionRequest = nil
        recognitionTask?.cancel()
        recognitionTask = nil
        latestPartialText = ""
        let audio = AVAudioSession.sharedInstance()
        if audio.category == .playAndRecord {
            try? audio.setCategory(.playback, mode: .spokenAudio, options: [.duckOthers, .mixWithOthers])
        }
    }
}
