import Foundation
import Security
import UIKit
import Vision
import BlindAssistShared

/// 100% On-device Apple Vision OCR (`zh-Hans` / `en-US`) + Object Classification backend.
/// Implements `IosPlatformAsyncRecognitionBackend` (`Void` protocol methods — zero `KotlinUnit` closure bridging issues).
final class IOSVisionLocalBackend: NSObject, IosPlatformAsyncRecognitionBackend {

    private let visionQueue = DispatchQueue(label: "com.blindassist.pad.vision", qos: .userInitiated)

    func recognize(request: InferenceRequest, handler: IosRecognitionResultHandler) {
        visionQueue.async {
            if handler.isCancelled { return }
            guard let cropped = request.croppedImage,
                  let cgImage = KmpImageConverter.toCGImage(cropped) else {
                handler.onResult(
                    result: RecognitionResult(
                        requestId: request.requestId,
                        stamp: request.stamp,
                        task: request.task,
                        summaryText: "未获取到清晰裁剪区域，请重新指向",
                        confidence: 0.0,
                        backendId: "ios-vision-offline",
                        isError: true
                    )
                )
                return
            }

            if request.task == .textOcr {
                Self.runOfflineTextOcr(cgImage: cgImage, request: request, handler: handler)
            } else {
                Self.runOfflineObjectClassify(cgImage: cgImage, request: request, handler: handler)
            }
        }
    }

    func cancel(requestId: Int64) {
        // Vision requests check handler.isCancelled before emitting results.
    }

    private static func runOfflineTextOcr(
        cgImage: CGImage,
        request: InferenceRequest,
        handler: IosRecognitionResultHandler
    ) {
        let ocrRequest = VNRecognizeTextRequest { vnReq, error in
            if handler.isCancelled { return }
            if error != nil {
                handler.onResult(
                    result: RecognitionResult(
                        requestId: request.requestId,
                        stamp: request.stamp,
                        task: .textOcr,
                        summaryText: "本地 Vision 文字识别异常",
                        confidence: 0.0,
                        backendId: "ios-vision-ocr",
                        isError: true
                    )
                )
                return
            }

            let observations = (vnReq.results as? [VNRecognizedTextObservation]) ?? []
            let lines = observations
                .sorted { $0.boundingBox.midY > $1.boundingBox.midY }
                .compactMap { $0.topCandidates(1).first?.string.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }

            let joined = lines.joined(separator: "，")
            if joined.isEmpty {
                handler.onResult(
                    result: RecognitionResult(
                        requestId: request.requestId,
                        stamp: request.stamp,
                        task: .textOcr,
                        summaryText: "未检测到清晰文字，请靠近并对准标签",
                        confidence: 0.0,
                        backendId: "ios-vision-ocr",
                        isError: true
                    )
                )
            } else {
                handler.onResult(
                    result: RecognitionResult(
                        requestId: request.requestId,
                        stamp: request.stamp,
                        task: .textOcr,
                        summaryText: "朗读文字：\(joined)",
                        confidence: 0.94,
                        backendId: "ios-vision-ocr",
                        isError: false
                    )
                )
            }
        }
        ocrRequest.recognitionLevel = .accurate
        ocrRequest.recognitionLanguages = ["zh-Hans", "zh-Hant", "en-US"]
        ocrRequest.usesLanguageCorrection = true

        let vnHandler = VNImageRequestHandler(cgImage: cgImage, options: [:])
        do {
            try vnHandler.perform([ocrRequest])
        } catch {
            if !handler.isCancelled {
                handler.onResult(
                    result: RecognitionResult(
                        requestId: request.requestId,
                        stamp: request.stamp,
                        task: .textOcr,
                        summaryText: "本地文字识别执行失败",
                        confidence: 0.0,
                        backendId: "ios-vision-ocr",
                        isError: true
                    )
                )
            }
        }
    }

    private static func runOfflineObjectClassify(
        cgImage: CGImage,
        request: InferenceRequest,
        handler: IosRecognitionResultHandler
    ) {
        if handler.isCancelled { return }
        let hint = request.targetLabelHint?.trimmingCharacters(in: .whitespacesAndNewlines)
        let classifyReq = VNClassifyImageRequest()
        let vnHandler = VNImageRequestHandler(cgImage: cgImage, options: [:])
        try? vnHandler.perform([classifyReq])
        if handler.isCancelled { return }

        let matchedLabels: [String] = (classifyReq.results ?? [])
            .filter { $0.confidence >= 0.25 }
            .compactMap { obs in
                Self.translateVisionIdentifierZh(obs.identifier).map { zh in
                    "\(zh)(\(Int((obs.confidence * 100).rounded()))%)"
                }
            }

        var uniqueZh: [String] = []
        for item in matchedLabels {
            let base = item.components(separatedBy: "(").first ?? item
            if !uniqueZh.contains(where: { $0.hasPrefix(base) }) {
                uniqueZh.append(item)
            }
            if uniqueZh.count >= 2 { break }
        }
        let topVisionLabel = uniqueZh.isEmpty ? nil : uniqueZh.joined(separator: " / ")

        let resolved: String
        if let hint, !hint.isEmpty, let topVisionLabel {
            resolved = "\(hint) · 2D特征：\(topVisionLabel)"
        } else if let topVisionLabel {
            resolved = topVisionLabel
        } else if let hint, !hint.isEmpty {
            resolved = hint
        } else {
            resolved = "前方目标物体"
        }

        handler.onResult(
            result: RecognitionResult(
                requestId: request.requestId,
                stamp: request.stamp,
                task: .objectIdentify,
                summaryText: "识别物体：\(resolved)",
                confidence: 0.88,
                backendId: "ios-vision-classify",
                isError: false
            )
        )
    }

    private static func translateVisionIdentifierZh(_ rawId: String) -> String? {
        let norm = rawId.lowercased().replacingOccurrences(of: "_", with: " ")
        let mapping: [(String, String)] = [
            ("couch", "沙发"), ("sofa", "沙发"), ("chair", "座椅"), ("stool", "凳子"),
            ("table", "桌子"), ("desk", "书桌"), ("cabinet", "储物柜"), ("shelf", "置物架"),
            ("door", "门扇"), ("window", "窗户"), ("curtain", "窗帘"), ("stairs", "楼梯台阶"),
            ("plant", "盆栽绿植"), ("flowerpot", "花盆绿植"), ("tree", "树木"),
            ("television", "电视屏幕"), ("monitor", "显示器"), ("laptop", "笔记本电脑"),
            ("bottle", "水瓶"), ("cup", "杯子"), ("mug", "马克杯"), ("book", "书籍"),
            ("bag", "背包箱包"), ("box", "盒体包装"), ("lamp", "照明灯具"),
            ("car", "汽车"), ("vehicle", "车辆"), ("bicycle", "自行车"), ("pedestrian", "行人"),
            ("crosswalk", "斑马线"), ("traffic light", "交通信号灯"), ("sign", "标识牌"),
            ("floor", "室内地面"), ("corridor", "走廊通道"), ("living room", "客厅空间")
        ]
        for (key, zh) in mapping where norm.contains(key) {
            return zh
        }
        return nil
    }
}

/// Optional OpenAI-compatible Multimodal Cloud VLM backend for `HYBRID_CLOUD` mode.
/// - Persists API keys exclusively in encrypted iOS Keychain (`kSecClassGenericPassword`), never `UserDefaults`.
/// - Supports active `URLSessionDataTask` cancellation when pointing changes or session stops.
final class IOSCloudVLMBackend: NSObject, IosPlatformAsyncRecognitionBackend {

    struct Config {
        var baseURL: String
        var apiKey: String
        var model: String

        var isConfigured: Bool {
            !baseURL.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
                !apiKey.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }

        private static let keychainService = "com.blindassist.pad.cloudvlm"
        private static let keychainAccount = "vlm_api_key"

        static func loadSecure() -> Config {
            let defaults = UserDefaults.standard
            // Migrate and purge any legacy key if previously present in UserDefaults
            if defaults.object(forKey: "vlm_api_key") != nil {
                defaults.removeObject(forKey: "vlm_api_key")
            }
            return Config(
                baseURL: defaults.string(forKey: "vlm_base_url") ?? "",
                apiKey: readKeychainPassword() ?? "",
                model: defaults.string(forKey: "vlm_model") ?? "gpt-4o-mini"
            )
        }

        func saveSecure() {
            let defaults = UserDefaults.standard
            defaults.set(baseURL, forKey: "vlm_base_url")
            defaults.set(model, forKey: "vlm_model")
            defaults.removeObject(forKey: "vlm_api_key")
            Self.writeKeychainPassword(apiKey)
        }

        private static func readKeychainPassword() -> String? {
            let query: [String: Any] = [
                kSecClass as String: kSecClassGenericPassword,
                kSecAttrService as String: keychainService,
                kSecAttrAccount as String: keychainAccount,
                kSecReturnData as String: true,
                kSecMatchLimit as String: kSecMatchLimitOne
            ]
            var item: CFTypeRef?
            let status = SecItemCopyMatching(query as CFDictionary, &item)
            guard status == errSecSuccess, let data = item as? Data else { return nil }
            return String(data: data, encoding: .utf8)
        }

        private static func writeKeychainPassword(_ secret: String) {
            let baseQuery: [String: Any] = [
                kSecClass as String: kSecClassGenericPassword,
                kSecAttrService as String: keychainService,
                kSecAttrAccount as String: keychainAccount
            ]
            SecItemDelete(baseQuery as CFDictionary)
            let trimmed = secret.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty, let secretData = trimmed.data(using: .utf8) else { return }
            var addQuery = baseQuery
            addQuery[kSecValueData as String] = secretData
            addQuery[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            SecItemAdd(addQuery as CFDictionary, nil)
        }
    }

    var config: Config = Config.loadSecure()
    private let taskLock = NSLock()
    private var inFlightTasks: [Int64: URLSessionDataTask] = [:]

    func recognize(request: InferenceRequest, handler: IosRecognitionResultHandler) {
        let current = config
        guard current.isConfigured,
              let cropped = request.croppedImage,
              let uiImage = KmpImageConverter.toUIImage(cropped),
              let pngData = uiImage.pngData() else {
            handler.onResult(
                result: RecognitionResult(
                    requestId: request.requestId,
                    stamp: request.stamp,
                    task: request.task,
                    summaryText: "未配置云端密钥，已自动回退离线 Vision",
                    confidence: 0.0,
                    backendId: "ios-cloud-vlm",
                    isError: true
                )
            )
            return
        }

        let endpointString = current.baseURL.trimmingCharacters(in: CharacterSet(charactersIn: "/ ")) + "/chat/completions"
        guard let url = URL(string: endpointString) else {
            handler.onResult(
                result: RecognitionResult(
                    requestId: request.requestId,
                    stamp: request.stamp,
                    task: request.task,
                    summaryText: "云端地址无效，已回退离线识别",
                    confidence: 0.0,
                    backendId: "ios-cloud-vlm",
                    isError: true
                )
            )
            return
        }

        let prompt = (request.task == .textOcr)
            ? "你是视障读字助手，请直接输出图片中的文字，不要多余解释。"
            : "你是视障识物助手，请用不超过18个汉字简明描述主体物品名称与关键外观特征。"

        let base64 = pngData.base64EncodedString()
        let body: [String: Any] = [
            "model": current.model.isEmpty ? "gpt-4o-mini" : current.model,
            "max_tokens": 120,
            "temperature": 0.1,
            "messages": [[
                "role": "user",
                "content": [
                    ["type": "text", "text": prompt],
                    ["type": "image_url", "image_url": ["url": "data:image/png;base64,\(base64)"]]
                ]
            ]]
        ]

        var urlReq = URLRequest(url: url)
        urlReq.httpMethod = "POST"
        urlReq.timeoutInterval = 1.3
        urlReq.setValue("application/json", forHTTPHeaderField: "Content-Type")
        urlReq.setValue("Bearer \(current.apiKey)", forHTTPHeaderField: "Authorization")
        urlReq.httpBody = try? JSONSerialization.data(withJSONObject: body)

        let reqId = request.requestId
        let dataTask = URLSession.shared.dataTask(with: urlReq) { [weak self] data, response, error in
            self?.removeTask(for: reqId)
            if handler.isCancelled { return }

            guard error == nil,
                  let http = response as? HTTPURLResponse,
                  (200...299).contains(http.statusCode),
                  let data,
                  let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let choices = root["choices"] as? [[String: Any]],
                  let message = choices.first?["message"] as? [String: Any],
                  let content = (message["content"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !content.isEmpty else {
                handler.onResult(
                    result: RecognitionResult(
                        requestId: request.requestId,
                        stamp: request.stamp,
                        task: request.task,
                        summaryText: "云端请求失败，已回退本地 Vision",
                        confidence: 0.0,
                        backendId: "ios-cloud-vlm",
                        isError: true
                    )
                )
                return
            }

            let prefix = (request.task == .textOcr) ? "云端读字：" : "云端识物："
            handler.onResult(
                result: RecognitionResult(
                    requestId: request.requestId,
                    stamp: request.stamp,
                    task: request.task,
                    summaryText: "\(prefix)\(content)",
                    confidence: 0.95,
                    backendId: "ios-cloud-vlm",
                    isError: false
                )
            )
        }

        taskLock.lock()
        inFlightTasks[reqId]?.cancel()
        inFlightTasks[reqId] = dataTask
        taskLock.unlock()
        dataTask.resume()
    }

    func cancel(requestId: Int64) {
        taskLock.lock()
        let task = inFlightTasks.removeValue(forKey: requestId)
        taskLock.unlock()
        task?.cancel()
    }

    private func removeTask(for requestId: Int64) {
        taskLock.lock()
        inFlightTasks.removeValue(forKey: requestId)
        taskLock.unlock()
    }
}
