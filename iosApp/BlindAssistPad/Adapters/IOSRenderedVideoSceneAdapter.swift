import AVFoundation
import CoreGraphics
import Foundation
import UIKit
import BlindAssistShared

enum IOSRenderedVideoScene: Int, CaseIterable {
    case crosswalkSignal = 0
    case workzoneNoEntry = 1
    case indoorPublicSigns = 2
    case real2DObjects = 3
    case dynamicDistractors = 4
    case dynamicCrowd = 5
    case blenderPhotorealStreet = 6
    case blenderPhotorealCrowd = 7
    case solclairEntry = 8

    var resourceName: String {
        switch self {
        case .crosswalkSignal: return "scene1_crosswalk_traffic_light"
        case .workzoneNoEntry: return "scene2_workzone_no_entry"
        case .indoorPublicSigns: return "scene3_indoor_public_signs"
        case .real2DObjects: return "scene4_real_2d_objects"
        case .dynamicDistractors: return "scene5_dynamic_street_distractors"
        case .dynamicCrowd: return "scene6_dynamic_crowd_flow"
        case .blenderPhotorealStreet: return "scene7_blender_photoreal_street"
        case .blenderPhotorealCrowd: return "scene8_blender_photoreal_crowd"
        case .solclairEntry: return "scene9_solclair_entry"
        }
    }

    var hasDepthStream: Bool {
        self == .blenderPhotorealStreet || self == .blenderPhotorealCrowd || self == .solclairEntry
    }

    var titleZh: String {
        switch self {
        case .crosswalkSignal: return "3D视频1：斑马线与红绿灯切换"
        case .workzoneNoEntry: return "3D视频2：施工警示与禁止通行"
        case .indoorPublicSigns: return "3D视频3：无障碍与安全出口牌"
        case .real2DObjects: return "实景2D视频4：桌椅门廊与街景识别"
        case .dynamicDistractors: return "3D动态5：强干扰街景(车尾灯/倒影/红绿灯)"
        case .dynamicCrowd: return "3D动态6：双向穿行人群避障与抗干扰"
        case .blenderPhotorealStreet: return "见晴 · 林荫路口"
        case .blenderPhotorealCrowd: return "Blender实景8：真实人群穿行与深度避障"
        case .solclairEntry: return "见晴 · 门牌与行人"
        }
    }
}

/// Decodes bundled 3D-modeled `.mp4` scene videos on iPadOS via `AVAssetImageGenerator`
/// and feeds synchronized `SensorFrame`s into KMP `IosAssistFacade` for 2D sign/signal & Vision OCR validation.
final class IOSRenderedVideoSceneAdapter {

    var onSensorFrame: ((SensorFrame) -> Void)?

    private let decodeQueue = DispatchQueue(label: "com.blindassist.pad.videoDecode", qos: .userInitiated)
    private var timer: Timer?
    private var frameId: Int64 = 0
    private var worldEpoch: Int64 = 200
    private var cursor: Int = 0
    private var playbackGeneration: Int = 0
    private struct RecordedDepthSample {
        let headPose: Pose
        let width: Int32
        let height: Int32
        let millimeters: KotlinShortArray
    }

    private struct VideoSample {
        let index: Int
        let image: CGImage
    }
    private var decodedCache: [IOSRenderedVideoScene: [VideoSample]] = [:]
    private var previewFrames: [Int64: CGImage] = [:]

    func previewImage(for stamp: Stamp) -> UIImage? {
        guard stamp.worldEpoch == worldEpoch, let image = previewFrames[stamp.frameId] else { return nil }
        return UIImage(cgImage: image)
    }
    private var depthCache: [IOSRenderedVideoScene: [RecordedDepthSample]] = [:]
    private(set) var activeScene: IOSRenderedVideoScene = .crosswalkSignal
    var autoPointAtSign: Bool = false

    func start(scene: IOSRenderedVideoScene? = nil) {
        if let scene { activeScene = scene }
        stop()
        playbackGeneration += 1
        let expectedGen = playbackGeneration
        worldEpoch += 1
        cursor = 0
        let targetScene = activeScene
        decodeQueue.async { [weak self] in
            guard let self else { return }
            let images = self.loadOrDecodeOnSerialQueue(scene: targetScene)
            let depths = self.loadDepthStreamOnSerialQueue(scene: targetScene)
            DispatchQueue.main.async {
                guard self.playbackGeneration == expectedGen else { return }
                self.beginPlaybackLoop(scene: targetScene, images: images, depths: depths)
            }
        }
    }

    func cycleScene() -> IOSRenderedVideoScene {
        let all = IOSRenderedVideoScene.allCases
        let next = all[(activeScene.rawValue + 1) % all.count]
        start(scene: next)
        return next
    }

    func stop() {
        playbackGeneration += 1
        timer?.invalidate()
        timer = nil
        previewFrames.removeAll()
    }

    private func beginPlaybackLoop(scene: IOSRenderedVideoScene, images: [VideoSample], depths: [RecordedDepthSample]) {
        timer?.invalidate()
        let stepSec: TimeInterval = (scene == .dynamicDistractors || scene == .dynamicCrowd || scene.hasDepthStream) ? 0.20 : 0.16
        let stepNs = Int64(stepSec * 1_000_000_000)
        var simTimeNs: Int64 = 2_000_000_000
        timer = Timer.scheduledTimer(withTimeInterval: stepSec, repeats: true) { [weak self] _ in
            guard let self else { return }
            self.frameId += 1
            simTimeNs += stepNs
            let stamp = Stamp(frameId: self.frameId, timeNs: simTimeNs, worldEpoch: self.worldEpoch)

            var currentIdx = 0
            var captured: CapturedImageFrame?
            if !images.isEmpty {
                let sample = images[self.cursor % images.count]
                currentIdx = sample.index
                self.cursor = (self.cursor + 1) % images.count
                self.previewFrames[self.frameId] = sample.image
                self.previewFrames.removeValue(forKey: self.frameId - 4)
                captured = KmpImageConverter.fromCGImage(sample.image, stamp: stamp, targetWidth: 480, targetHeight: 360)
            }

            let depthSample = captured != nil && depths.indices.contains(currentIdx) ? depths[currentIdx] : nil
            let depthFrame: DepthFrame? = depthSample.map { rec in
                DepthFrame(
                    stamp: stamp,
                    width: rec.width,
                    height: rec.height,
                    minRangeM: 0.35,
                    maxRangeM: 11.5,
                    depthMillimeters: rec.millimeters,
                    hfovDeg: 66.0,
                    vfovDeg: 51.85
                )
            }
            let effectivePose: Pose = depthSample.map {
                Pose(position: Vec3(x: 0, y: $0.headPose.position.y, z: 0), rotation: $0.headPose.rotation)
            } ?? Pose(position: Vec3(x: 0, y: 1.60, z: 0), rotation: Quat.companion.IDENTITY)

            let boxes = self.buildBoxes(for: scene, frameIdx: currentIdx)
            let meshSnap: MeshSnapshot? = (depthFrame != nil && boxes.isEmpty) ? nil : MeshSnapshot(stamp: stamp, boxes: boxes)
            let pointReady = self.autoPointAtSign &&
                (scene != .indoorPublicSigns || images.isEmpty || self.cursor >= images.count / 3)
            let ray = pointReady ? self.buildRay(for: scene) : nil

            let frame = SensorFrame(
                stamp: stamp,
                headPose: effectivePose,
                velocityHint: depthFrame != nil ? Vec3.companion.ZERO : nil,
                meshSnapshot: meshSnap,
                depthFrame: depthFrame,
                pointingRay: ray,
                pinchActive: pointReady && scene == .indoorPublicSigns,
                imageRef: captured.map {
                    FrameRef(
                        id: "ios_vid_\(self.frameId)",
                        stamp: stamp,
                        width: $0.width,
                        height: $0.height,
                        accessDomain: .readbackAllowed,
                        hintObjectId: nil
                    )
                },
                health: .tracking,
                pointingSource: pointReady ? .touchRay : .none,
                controllerMode: .singleRight,
                primaryTriggerActive: pointReady && scene != .indoorPublicSigns,
                secondaryTriggerActive: pointReady && scene == .indoorPublicSigns,
                voicePttButtonActive: false,
                capturedImage: captured,
                registration: nil,
                assistantHands: nil
            )
            self.onSensorFrame?(frame)
        }
    }

    private func loadOrDecodeOnSerialQueue(scene: IOSRenderedVideoScene) -> [VideoSample] {
        if let cached = decodedCache[scene] { return cached }
        let url = Bundle.main.url(forResource: scene.resourceName, withExtension: "mp4", subdirectory: "TestVideos")
            ?? Bundle.main.url(forResource: scene.resourceName, withExtension: "mp4", subdirectory: "Resources/TestVideos")
            ?? Bundle.main.url(forResource: scene.resourceName, withExtension: "mp4")
        guard let url else { return [] }

        let asset = AVURLAsset(url: url)
        let durationSec = CMTimeGetSeconds(asset.duration)
        guard durationSec.isFinite && durationSec > 0.2 else { return [] }

        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        generator.requestedTimeToleranceBefore = CMTime(value: 1, timescale: 20)
        generator.requestedTimeToleranceAfter = CMTime(value: 1, timescale: 20)
        generator.maximumSize = scene.hasDepthStream ? CGSize(width: 960, height: 720) : CGSize(width: 480, height: 360)

        var frames: [VideoSample] = []
        for index in 0..<Int(ceil(durationSec * 5)) {
            let cmTime = CMTime(value: Int64(index), timescale: 5)
            if let cg = try? generator.copyCGImage(at: cmTime, actualTime: nil) {
                frames.append(VideoSample(index: index, image: cg))
            }
        }
        if !frames.isEmpty {
            decodedCache[scene] = frames
        }
        return frames
    }

    private func loadDepthStreamOnSerialQueue(scene: IOSRenderedVideoScene) -> [RecordedDepthSample] {
        guard scene.hasDepthStream else { return [] }
        if let cached = depthCache[scene] { return cached }
        let url = Bundle.main.url(forResource: scene.resourceName, withExtension: "depth", subdirectory: "TestVideos")
            ?? Bundle.main.url(forResource: scene.resourceName, withExtension: "depth", subdirectory: "Resources/TestVideos")
            ?? Bundle.main.url(forResource: scene.resourceName, withExtension: "depth")
        guard let url, let data = try? Data(contentsOf: url), data.count >= 16 else { return [] }

        func readInt32(_ offset: Int) -> Int32 {
            var val: Int32 = 0
            _ = withUnsafeMutableBytes(of: &val) { data.copyBytes(to: $0, from: offset..<(offset + 4)) }
            return Int32(littleEndian: val)
        }
        func readFloat32(_ offset: Int) -> Float {
            var bits: UInt32 = 0
            _ = withUnsafeMutableBytes(of: &bits) { data.copyBytes(to: $0, from: offset..<(offset + 4)) }
            return Float(bitPattern: UInt32(littleEndian: bits))
        }

        let magic = readInt32(0)
        let count = Int(readInt32(4))
        let w = Int(readInt32(8))
        let h = Int(readInt32(12))
        guard magic == 0x42445031, count > 0, w > 0, h > 0 else { return [] }

        let pixels = w * h
        let recordBytes = 28 + pixels * 2
        var samples: [RecordedDepthSample] = []
        var cursor = 16
        for _ in 0..<count {
            guard cursor + recordBytes <= data.count else { break }
            let hx = readFloat32(cursor)
            let hy = readFloat32(cursor + 4)
            let hz = readFloat32(cursor + 8)
            let qx = readFloat32(cursor + 12)
            let qy = readFloat32(cursor + 16)
            let qz = readFloat32(cursor + 20)
            let qw = readFloat32(cursor + 24)
            cursor += 28

            let arr = KotlinShortArray(size: Int32(pixels))
            data.withUnsafeBytes { rawPtr in
                let base = rawPtr.baseAddress!.advanced(by: cursor)
                for p in 0..<pixels {
                    let lo = UInt16(base.advanced(by: p * 2).load(as: UInt8.self))
                    let hi = UInt16(base.advanced(by: p * 2 + 1).load(as: UInt8.self))
                    let u16 = lo | (hi << 8)
                    arr.set(index: Int32(p), value: Int16(bitPattern: u16))
                }
            }
            cursor += pixels * 2
            samples.append(
                RecordedDepthSample(
                    headPose: Pose(position: Vec3(x: hx, y: hy, z: hz), rotation: Quat(x: qx, y: qy, z: qz, w: qw)),
                    width: Int32(w),
                    height: Int32(h),
                    millimeters: arr
                )
            )
        }
        if !samples.isEmpty {
            depthCache[scene] = samples
        }
        return samples
    }

    private func buildBoxes(for scene: IOSRenderedVideoScene, frameIdx: Int) -> [MeshBoxSummary] {
        switch scene {
        case .crosswalkSignal:
            return [
                MeshBoxSummary(
                    id: "vid_signal_pole",
                    center: Vec3(x: 0.85, y: 1.85, z: -3.2),
                    size: Vec3(x: 0.55, y: 1.35, z: 0.35),
                    semantic: .column,
                    label: "路口信号灯杆",
                    hasReadableText: false,
                    isDynamic: false,
                    isPlanarSurfaceTarget: true,
                    imageRoi: Roi(left: 0.54, top: 0.02, right: 0.94, bottom: 0.56),
                    contourPolygon: []
                )
            ]
        case .workzoneNoEntry:
            return [
                MeshBoxSummary(
                    id: "vid_caution_board",
                    center: Vec3(x: -0.62, y: 0.86, z: -1.95),
                    size: Vec3(x: 0.75, y: 1.02, z: 0.45),
                    semantic: .obstacleGeneric,
                    label: "施工警示围挡",
                    hasReadableText: false,
                    isDynamic: false,
                    isPlanarSurfaceTarget: false,
                    imageRoi: Roi(left: 0.08, top: 0.42, right: 0.48, bottom: 0.96),
                    contourPolygon: []
                ),
                MeshBoxSummary(
                    id: "vid_no_entry_sign",
                    center: Vec3(x: 0.68, y: 1.55, z: -2.25),
                    size: Vec3(x: 0.62, y: 0.62, z: 0.15),
                    semantic: .screen,
                    label: "禁止通行牌",
                    hasReadableText: false,
                    isDynamic: false,
                    isPlanarSurfaceTarget: true,
                    imageRoi: Roi(left: 0.52, top: 0.22, right: 0.88, bottom: 0.68),
                    contourPolygon: []
                )
            ]
        case .indoorPublicSigns:
            return [
                MeshBoxSummary(
                    id: "vid_accessible_plaque",
                    center: Vec3(x: -1.05, y: 1.50, z: -2.85),
                    size: Vec3(x: 0.58, y: 0.58, z: 0.08),
                    semantic: .screen,
                    label: "无障碍通道牌",
                    hasReadableText: false,
                    isDynamic: false,
                    isPlanarSurfaceTarget: true,
                    imageRoi: Roi(left: 0.16, top: 0.34, right: 0.42, bottom: 0.66),
                    contourPolygon: []
                ),
                MeshBoxSummary(
                    id: "vid_exit_lightbox",
                    center: Vec3(x: 0.0, y: 2.25, z: -2.80),
                    size: Vec3(x: 1.10, y: 0.44, z: 0.10),
                    semantic: .screen,
                    label: "安全出口灯箱",
                    hasReadableText: true,
                    isDynamic: false,
                    isPlanarSurfaceTarget: true,
                    imageRoi: Roi(left: 0.36, top: 0.18, right: 0.64, bottom: 0.36),
                    contourPolygon: []
                )
            ]
        case .real2DObjects:
            let slot = (frameIdx / 10) % 4
            return [
                MeshBoxSummary(
                    id: "pure2d_slot_\(slot)",
                    center: Vec3(x: 0.0, y: 1.35, z: -2.10),
                    size: Vec3(x: 0.85, y: 0.85, z: 0.25),
                    semantic: .obstacleGeneric,
                    label: nil,
                    hasReadableText: false,
                    isDynamic: false,
                    isPlanarSurfaceTarget: true,
                    imageRoi: Roi(left: 0.14, top: 0.14, right: 0.86, bottom: 0.88),
                    contourPolygon: []
                )
            ]
        case .dynamicDistractors:
            let t = Float(frameIdx % 45) * 0.20
            var list: [MeshBoxSummary] = [
                MeshBoxSummary(
                    id: "vid5_caution_curb",
                    center: Vec3(x: -1.08, y: 0.78, z: -2.45),
                    size: Vec3(x: 0.62, y: 0.90, z: 0.20),
                    semantic: .obstacleGeneric,
                    label: "人行道警示围挡",
                    hasReadableText: false,
                    isDynamic: false,
                    isPlanarSurfaceTarget: false,
                    imageRoi: Roi(left: 0.03, top: 0.56, right: 0.30, bottom: 0.98),
                    contourPolygon: []
                ),
                MeshBoxSummary(
                    id: "vid5_signal_pole",
                    center: Vec3(x: 1.18, y: 2.38, z: -3.55),
                    size: Vec3(x: 0.46, y: 1.12, z: 0.30),
                    semantic: .column,
                    label: "路口信号灯杆",
                    hasReadableText: false,
                    isDynamic: false,
                    isPlanarSurfaceTarget: true,
                    imageRoi: Roi(left: 0.68, top: 0.04, right: 0.95, bottom: 0.48),
                    contourPolygon: []
                )
            ]
            if t >= 3.2 && t <= 8.4 {
                let u = (t - 3.2) / 5.2
                let pedX = -2.1 + u * 4.2
                list.append(
                    MeshBoxSummary(
                        id: "vid5_crosswalk_walker",
                        center: Vec3(x: pedX, y: 0.88, z: -3.25),
                        size: Vec3(x: 0.48, y: 1.72, z: 0.42),
                        semantic: .human,
                        label: nil,
                        hasReadableText: false,
                        isDynamic: true,
                        isPlanarSurfaceTarget: false,
                        imageRoi: nil,
                        contourPolygon: []
                    )
                )
            }
            return list
        case .dynamicCrowd:
            let t = Float(frameIdx % 45) * 0.20
            let humanSize = Vec3(x: 0.48, y: 1.72, z: 0.42)
            let zAhead = -1.95 - 0.30 * t
            let zLeft = -5.2 + (t * 1.15).truncatingRemainder(dividingBy: 5.4)
            let zRight = -5.8 + ((t + 1.8) * 1.10).truncatingRemainder(dividingBy: 5.6)

            let cx1: Float
            let cz1: Float
            if t <= 4.6 {
                let u = t / 4.6
                cx1 = -1.55 + u * 1.35
                cz1 = -2.45 + u * 0.65
            } else {
                let u = (t - 4.6) / 4.4
                cx1 = -0.20 + u * 2.10
                cz1 = -1.80 - u * 0.50
            }

            let cx2: Float
            let cz2: Float
            if t <= 4.4 {
                let u = t / 4.4
                cx2 = -0.92 + u * 0.30
                cz2 = -2.15 + u * 0.35
            } else {
                let u = (t - 4.4) / 4.6
                cx2 = -0.62 - u * 1.15
                cz2 = -1.80 + u * 1.10
            }

            let ox: Float
            let oz: Float
            if t < 3.0 {
                ox = 0.12
                oz = -5.4 + t * 0.45
            } else if t <= 6.0 {
                let u = (t - 3.0) / 3.0
                ox = 0.12 - u * 0.06
                oz = -4.05 + u * 3.23
            } else {
                let u = (t - 6.0) / 3.0
                ox = 0.06 + u * 1.35
                oz = -0.82 - u * 0.35
            }

            func humanBox(_ id: String, _ x: Float, _ z: Float) -> MeshBoxSummary {
                MeshBoxSummary(
                    id: id,
                    center: Vec3(x: x, y: 0.86, z: z),
                    size: humanSize,
                    semantic: .human,
                    label: nil,
                    hasReadableText: false,
                    isDynamic: true,
                    isPlanarSurfaceTarget: false,
                    imageRoi: nil,
                    contourPolygon: []
                )
            }

            return [
                humanBox("ped_ahead", -0.18, zAhead),
                humanBox("ped_left_lane", -1.48, zLeft),
                humanBox("ped_right_lane", 1.50, zRight),
                humanBox("ped_cross_1", cx1, cz1),
                humanBox("ped_cross_2", cx2, cz2),
                humanBox("ped_oncoming", ox, oz),
                MeshBoxSummary(
                    id: "vid6_concourse_exit",
                    center: Vec3(x: 0.0, y: 2.72, z: -4.30),
                    size: Vec3(x: 1.16, y: 0.42, z: 0.12),
                    semantic: .screen,
                    label: "安全出口指示灯箱",
                    hasReadableText: true,
                    isDynamic: false,
                    isPlanarSurfaceTarget: true,
                    imageRoi: Roi(left: 0.35, top: 0.14, right: 0.65, bottom: 0.30),
                    contourPolygon: []
                )
            ]
        case .blenderPhotorealStreet, .blenderPhotorealCrowd, .solclairEntry:
            // Pure metric Z-depth + RGB stream: zero hardcoded obstacle cheat boxes
            return []
        }
    }

    private func buildRay(for scene: IOSRenderedVideoScene) -> Ray {
        switch scene {
        case .crosswalkSignal:
            return Ray(origin: Vec3(x: 0.1, y: 1.3, z: -0.2), direction: Vec3(x: 0.75, y: 0.55, z: -3.0))
        case .workzoneNoEntry:
            return Ray(origin: Vec3(x: 0.1, y: 1.3, z: -0.2), direction: Vec3(x: 0.58, y: 0.25, z: -2.05))
        case .indoorPublicSigns:
            return Ray(origin: Vec3(x: 0.0, y: 1.35, z: -0.2), direction: Vec3(x: 0.0, y: 0.90, z: -2.60))
        case .real2DObjects:
            return Ray(origin: Vec3(x: 0.0, y: 1.35, z: -0.2), direction: Vec3(x: 0.0, y: 0.0, z: -1.90))
        case .dynamicDistractors:
            return Ray(origin: Vec3(x: 0.1, y: 1.35, z: -0.2), direction: Vec3(x: 1.08, y: 1.03, z: -3.35))
        case .dynamicCrowd:
            return Ray(origin: Vec3(x: 0.0, y: 1.35, z: -0.2), direction: Vec3(x: 0.0, y: 1.37, z: -4.10))
        case .blenderPhotorealStreet:
            return Ray(origin: Vec3(x: 0.1, y: 1.35, z: -0.2), direction: Vec3(x: 0.85, y: -0.35, z: -3.20))
        case .blenderPhotorealCrowd:
            return Ray(origin: Vec3(x: 0.0, y: 1.35, z: -0.2), direction: Vec3(x: 0.0, y: 1.25, z: -4.50))
        case .solclairEntry:
            return Ray(origin: Vec3(x: 0.0, y: 1.4, z: -0.2), direction: Vec3(x: 0.96, y: 0.20, z: -2.56))
        }
    }
}
