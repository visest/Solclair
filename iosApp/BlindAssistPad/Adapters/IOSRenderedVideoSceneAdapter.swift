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

    var resourceName: String {
        switch self {
        case .crosswalkSignal: return "scene1_crosswalk_traffic_light"
        case .workzoneNoEntry: return "scene2_workzone_no_entry"
        case .indoorPublicSigns: return "scene3_indoor_public_signs"
        case .real2DObjects: return "scene4_real_2d_objects"
        }
    }

    var titleZh: String {
        switch self {
        case .crosswalkSignal: return "3D视频1：斑马线与红绿灯切换"
        case .workzoneNoEntry: return "3D视频2：施工警示与禁止通行"
        case .indoorPublicSigns: return "3D视频3：无障碍与安全出口牌"
        case .real2DObjects: return "实景2D视频4：桌椅门廊与街景识别"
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
    private var decodedCache: [IOSRenderedVideoScene: [CGImage]] = [:]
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
            DispatchQueue.main.async {
                guard self.playbackGeneration == expectedGen else { return }
                self.beginPlaybackLoop(scene: targetScene, images: images)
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
    }

    private func beginPlaybackLoop(scene: IOSRenderedVideoScene, images: [CGImage]) {
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 0.16, repeats: true) { [weak self] _ in
            guard let self else { return }
            self.frameId += 1
            let timeNs = self.frameId * 160_000_000
            let stamp = Stamp(frameId: self.frameId, timeNs: timeNs, worldEpoch: self.worldEpoch)

            var captured: CapturedImageFrame?
            if !images.isEmpty {
                let cg = images[self.cursor % images.count]
                self.cursor = (self.cursor + 1) % images.count
                captured = KmpImageConverter.fromCGImage(cg, stamp: stamp, targetWidth: 480, targetHeight: 360)
            }

            let boxes = self.buildBoxes(for: scene)
            let pointReady = self.autoPointAtSign &&
                (scene != .indoorPublicSigns || images.isEmpty || self.cursor >= images.count / 3)
            let ray = pointReady ? self.buildRay(for: scene) : nil

            let frame = SensorFrame(
                stamp: stamp,
                headPose: Pose(position: Vec3(x: 0, y: 1.60, z: 0), rotation: Quat.companion.IDENTITY),
                velocityHint: nil,
                meshSnapshot: MeshSnapshot(stamp: stamp, boxes: boxes),
                depthFrame: nil,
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
                capturedImage: captured
            )
            self.onSensorFrame?(frame)
        }
    }

    private func loadOrDecodeOnSerialQueue(scene: IOSRenderedVideoScene) -> [CGImage] {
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
        generator.maximumSize = CGSize(width: 480, height: 360)

        var frames: [CGImage] = []
        var t = 0.0
        while t < durationSec {
            let cmTime = CMTime(seconds: t, preferredTimescale: 600)
            if let cg = try? generator.copyCGImage(at: cmTime, actualTime: nil) {
                frames.append(cg)
            }
            t += 0.20
        }
        if !frames.isEmpty {
            decodedCache[scene] = frames
        }
        return frames
    }

    private func buildBoxes(for scene: IOSRenderedVideoScene) -> [MeshBoxSummary] {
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
                    imageRoi: Roi(left: 0.54, top: 0.02, right: 0.94, bottom: 0.56)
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
                    imageRoi: Roi(left: 0.08, top: 0.42, right: 0.48, bottom: 0.96)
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
                    imageRoi: Roi(left: 0.52, top: 0.22, right: 0.88, bottom: 0.68)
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
                    imageRoi: Roi(left: 0.16, top: 0.34, right: 0.42, bottom: 0.66)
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
                    imageRoi: Roi(left: 0.36, top: 0.18, right: 0.64, bottom: 0.36)
                )
            ]
        case .real2DObjects:
            let slot = (self.cursor / 10) % 4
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
                    imageRoi: Roi(left: 0.14, top: 0.14, right: 0.86, bottom: 0.88)
                )
            ]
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
        }
    }
}
