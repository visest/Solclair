import AppIntents
import Foundation

/// Thread-safe bridge delivering Siri / Shortcuts commands to the active `PadAssistViewModel`
/// (including cold-start intent launches before the SwiftUI view finishes mounting).
final class SolclairSiriCommandCenter: @unchecked Sendable {
    static let shared = SolclairSiriCommandCenter()
    static let commandNotification = Notification.Name("com.solclair.pad.siriCommand")

    private let lock = NSLock()
    private var pendingTranscript: String?

    func dispatch(transcript: String) {
        lock.lock()
        pendingTranscript = transcript
        lock.unlock()
        DispatchQueue.main.async {
            NotificationCenter.default.post(
                name: Self.commandNotification,
                object: nil,
                userInfo: ["transcript": transcript]
            )
        }
    }

    func consumePending() -> String? {
        lock.lock()
        defer { lock.unlock() }
        let value = pendingTranscript
        pendingTranscript = nil
        return value
    }
}

struct SolclairSevereDarkIntent: AppIntent {
    static var title: LocalizedStringResource = "打开压黑模式"
    static var description = IntentDescription("切换到见晴重度压黑高光隔离模式。")
    static var openAppWhenRun: Bool = true

    func perform() async throws -> some IntentResult & ProvidesDialog {
        SolclairSiriCommandCenter.shared.dispatch(transcript: "切换到重度压黑")
        return .result(dialog: "已切换到见晴重度压黑模式")
    }
}

struct SolclairLowVisionIntent: AppIntent {
    static var title: LocalizedStringResource = "打开弱视增强模式"
    static var description = IntentDescription("切换到见晴弱视云壳增强模式。")
    static var openAppWhenRun: Bool = true

    func perform() async throws -> some IntentResult & ProvidesDialog {
        SolclairSiriCommandCenter.shared.dispatch(transcript: "切换到弱视泡沫")
        return .result(dialog: "已切换到见晴弱视增强模式")
    }
}

struct SolclairBlindGuidanceIntent: AppIntent {
    static var title: LocalizedStringResource = "打开全盲导盲模式"
    static var description = IntentDescription("切换到见晴全盲声呐与语音导盲模式。")
    static var openAppWhenRun: Bool = true

    func perform() async throws -> some IntentResult & ProvidesDialog {
        SolclairSiriCommandCenter.shared.dispatch(transcript: "切换到全盲模式")
        return .result(dialog: "已切换到见晴全盲导盲模式")
    }
}

struct SolclairRoadBriefIntent: AppIntent {
    static var title: LocalizedStringResource = "播报前方路况"
    static var description = IntentDescription("打开见晴并立即播报前方障碍物、信号灯与高差。")
    static var openAppWhenRun: Bool = true

    func perform() async throws -> some IntentResult & ProvidesDialog {
        SolclairSiriCommandCenter.shared.dispatch(transcript: "播报路况")
        return .result(dialog: "正在用见晴播报前方路况")
    }
}

struct SolclairAppShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: SolclairSevereDarkIntent(),
            phrases: [
                "用\(.applicationName)打开压黑模式",
                "打开\(.applicationName)压黑模式"
            ],
            shortTitle: "压黑模式",
            systemImageName: "circle.lefthalf.filled"
        )
        AppShortcut(
            intent: SolclairLowVisionIntent(),
            phrases: [
                "用\(.applicationName)打开弱视模式",
                "打开\(.applicationName)弱视增强"
            ],
            shortTitle: "弱视模式",
            systemImageName: "eye"
        )
        AppShortcut(
            intent: SolclairBlindGuidanceIntent(),
            phrases: [
                "用\(.applicationName)打开全盲模式",
                "用\(.applicationName)开始导盲"
            ],
            shortTitle: "全盲导盲",
            systemImageName: "waveform"
        )
        AppShortcut(
            intent: SolclairRoadBriefIntent(),
            phrases: [
                "用\(.applicationName)播报路况",
                "让\(.applicationName)看看前面有什么"
            ],
            shortTitle: "播报路况",
            systemImageName: "speaker.wave.2.fill"
        )
    }
}
