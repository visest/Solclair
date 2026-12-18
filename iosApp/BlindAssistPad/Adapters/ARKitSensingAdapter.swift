import ARKit
import Foundation
import simd
import UIKit
import Vision
import BlindAssistShared

/// Real iPadOS ARKit + Vision hand-pose sensing adapter feeding KMP `SensorFrame`s into `IosAssistFacade`.
/// - Processes ARFrames on a background `delegateQueue` so `CIContext` conversion never blocks the UI thread.
/// - Preserves Fail-Closed `meshSnapshot = nil` (`RiskLevel.UNKNOWN`) until real spatial geometry is detected.
/// - Computes rotated world-space AABBs and projected camera ROIs, with safe unaligned 12-byte vertex reads.
final class ARKitSensingAdapter: NSObject, ARSessionDelegate {

    let session = ARSession()
    var onSensorFrame: ((SensorFrame) -> Void)?
    var onInterrupted: (() -> Void)?

    private let arDelegateQueue = DispatchQueue(label: "com.blindassist.pad.arsession", qos: .userInitiated)
    private let handPoseQueue = DispatchQueue(label: "com.blindassist.pad.handpose", qos: .userInteractive)
    private let stateLock = NSLock()

    private var isRunning: Bool = false
    private var sessionGeneration: UInt64 = 0
    private var frameCounter: Int64 = 0
    private var worldEpoch: Int64 = 10
    private var lastProcessedTimestamp: TimeInterval = 0

    // Transient screen tap-to-point / tap-to-OCR state (auto-expires after lock so bare-hand pointing resumes)
    private var activeTapNormalizedPoint: CGPoint?
    private var activeTapRequestOcr: Bool = false
    private var activeTapRemainingFrames: Int = 0

    private struct SingleHandSample {
        let tip: CGPoint
        let pinch: Float?
        let localPos: Vec3
    }

    private struct DualHandSample {
        let timestamp: TimeInterval
        let left: SingleHandSample?
        let right: SingleHandSample?

        var pointingHand: SingleHandSample? {
            if let r = right, (r.pinch ?? 0) < 0.53 { return r }
            if let l = left, (l.pinch ?? 0) < 0.53 { return l }
            return nil
        }

        var assistantHands: AssistantHands? {
            if left == nil && right == nil { return nil }
            return AssistantHands(
                left: left?.pinch.map { KotlinFloat(value: $0) },
                right: right?.pinch.map { KotlinFloat(value: $0) },
                leftLocalPos: left?.localPos,
                rightLocalPos: right?.localPos
            )
        }
    }

    private var detectedHands: DualHandSample?
    private var handBusy: Bool = false

    override init() {
        super.init()
        session.delegate = self
        session.delegateQueue = arDelegateQueue
    }

    func start() {
        let config = ARWorldTrackingConfiguration()
        config.planeDetection = [.horizontal, .vertical]
        if ARWorldTrackingConfiguration.supportsSceneReconstruction(.meshWithClassification) {
            config.sceneReconstruction = .meshWithClassification
        } else if ARWorldTrackingConfiguration.supportsSceneReconstruction(.mesh) {
            config.sceneReconstruction = .mesh
        }
        if ARWorldTrackingConfiguration.supportsFrameSemantics(.sceneDepth) {
            config.frameSemantics.insert(.sceneDepth)
        }

        stateLock.lock()
        isRunning = true
        sessionGeneration &+= 1
        worldEpoch += 1
        lastProcessedTimestamp = 0
        activeTapNormalizedPoint = nil
        activeTapRemainingFrames = 0
        detectedHands = nil
        handBusy = false
        stateLock.unlock()

        session.run(config, options: [.resetTracking, .removeExistingAnchors])
    }

    func stop() {
        stateLock.lock()
        isRunning = false
        sessionGeneration &+= 1
        activeTapNormalizedPoint = nil
        activeTapRemainingFrames = 0
        detectedHands = nil
        handBusy = false
        stateLock.unlock()

        session.pause()
    }

    func setScreenTapPoint(_ normalizedPoint: CGPoint?, requestOcr: Bool) {
        stateLock.lock()
        activeTapNormalizedPoint = normalizedPoint
        activeTapRequestOcr = requestOcr
        activeTapRemainingFrames = (normalizedPoint != nil) ? 4 : 0
        stateLock.unlock()
    }

    func sessionWasInterrupted(_ session: ARSession) {
        DispatchQueue.main.async { [weak self] in
            self?.onInterrupted?()
        }
    }

    func session(_ session: ARSession, didFailWithError error: Error) {
        DispatchQueue.main.async { [weak self] in
            self?.onInterrupted?()
        }
    }

    func session(_ session: ARSession, didUpdate frame: ARFrame) {
        stateLock.lock()
        guard isRunning else {
            stateLock.unlock()
            return
        }
        guard frame.timestamp - lastProcessedTimestamp >= 0.08 else {
            stateLock.unlock()
            return
        }
        lastProcessedTimestamp = frame.timestamp
        frameCounter += 1
        let currentFrameId = frameCounter
        let currentEpoch = worldEpoch
        let currentGen = sessionGeneration

        let tapPt = activeTapNormalizedPoint
        let tapOcr = activeTapRequestOcr
        if activeTapRemainingFrames > 0 {
            activeTapRemainingFrames -= 1
            if activeTapRemainingFrames == 0 {
                activeTapNormalizedPoint = nil
            }
        }
        let handsSample = detectedHands.flatMap { sample -> DualHandSample? in
            let age = frame.timestamp - sample.timestamp
            return age >= 0 && age <= 0.24 ? sample : nil
        }
        stateLock.unlock()

        let timeNs = Int64(frame.timestamp * 1_000_000_000.0)
        let stamp = Stamp(frameId: currentFrameId, timeNs: timeNs, worldEpoch: currentEpoch)

        let camTransform = frame.camera.transform
        let camPos = Vec3(
            x: camTransform.columns.3.x,
            y: camTransform.columns.3.y,
            z: camTransform.columns.3.z
        )
        let simdQuat = simd_quatf(camTransform)
        let headPose = Pose(
            position: camPos,
            rotation: Quat(
                x: simdQuat.imag.x,
                y: simdQuat.imag.y,
                z: simdQuat.imag.z,
                w: simdQuat.real
            )
        )

        let health: TrackingHealth = {
            switch frame.camera.trackingState {
            case .normal: return .tracking
            case .limited: return .limited
            case .notAvailable: return .lost
            }
        }()

        scheduleHandDetectionIfIdle(pixelBuffer: frame.capturedImage, generation: currentGen, timestamp: frame.timestamp)

        let boxes = extractSpatialBoxes(
            from: frame.anchors,
            camera: frame.camera,
            tapPoint: tapPt
        )
        // Fail-Closed rule: emit nil snapshot when no surfaces/meshes are scanned yet so ObstacleEngine reports UNKNOWN
        let meshSnapshot: MeshSnapshot? = boxes.isEmpty ? nil : MeshSnapshot(stamp: stamp, boxes: boxes)

        let captured = KmpImageConverter.fromPixelBuffer(frame.capturedImage, stamp: stamp)
        let imageRef = captured.map {
            FrameRef(
                id: "arkit_\(currentFrameId)",
                stamp: stamp,
                width: $0.width,
                height: $0.height,
                accessDomain: .readbackAllowed,
                hintObjectId: nil
            )
        }

        var pointingRay: Ray?
        var pointingSource: PointingSource = .none
        var primaryTrigger = false
        var secondaryTrigger = false

        if let tapPt {
            pointingRay = buildCameraRay(normalizedScreenPoint: tapPt, camera: frame.camera)
            pointingSource = .touchRay
            primaryTrigger = !tapOcr
            secondaryTrigger = tapOcr
        } else if let pointingHand = handsSample?.pointingHand {
            pointingRay = buildCameraRay(normalizedScreenPoint: pointingHand.tip, camera: frame.camera)
            pointingSource = .bareHand
        }

        // Extract real 80x60 LiDAR metric depth map (millimeters) when available on iPad Pro
        let depthFrame = extractLiDARDepthFrame(from: frame.sceneDepth, stamp: stamp, camera: frame.camera)

        // Enable single-device tactile cadence on physical iPad (`singleRight`) so CoreHaptics / Impact feedback pulses live
        let sensorFrame = SensorFrame(
            stamp: stamp,
            headPose: headPose,
            velocityHint: nil,
            meshSnapshot: meshSnapshot,
            depthFrame: depthFrame,
            pointingRay: pointingRay,
            pinchActive: false,
            imageRef: imageRef,
            health: health,
            pointingSource: pointingSource,
            controllerMode: .singleRight,
            primaryTriggerActive: primaryTrigger,
            secondaryTriggerActive: secondaryTrigger,
            voicePttButtonActive: false,
            capturedImage: captured,
            registration: nil,
            assistantHands: tapPt == nil && health == .tracking ? handsSample?.assistantHands : nil
        )

        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.stateLock.lock()
            let stillActive = self.isRunning && self.sessionGeneration == currentGen
            self.stateLock.unlock()
            if stillActive {
                self.onSensorFrame?(sensorFrame)
            }
        }
    }

    private func extractSpatialBoxes(
        from anchors: [ARAnchor],
        camera: ARCamera,
        tapPoint: CGPoint?
    ) -> [MeshBoxSummary] {
        var summaries: [MeshBoxSummary] = []
        let cameraTransform = camera.transform
        let viewport = CGSize(width: 480, height: 360)

        for anchor in anchors {
            if let plane = anchor as? ARPlaneAnchor {
                let semantic: SemanticClass = {
                    switch plane.classification {
                    case .floor: return .floor
                    case .ceiling: return .ceiling
                    case .wall: return .wall
                    case .door: return .door
                    case .window: return .window
                    case .table: return .table
                    case .seat: return .chair
                    default:
                        return plane.alignment == .vertical ? .wall : .table
                    }
                }()
                if semantic == .floor || semantic == .ceiling { continue }

                let hx = max(0.09, plane.planeExtent.width * 0.5)
                let hz = max(0.09, plane.planeExtent.height * 0.5)
                let hy: Float = (plane.alignment == .vertical) ? 0.06 : 0.36
                let localCenter = SIMD3<Float>(plane.center.x, plane.center.y, plane.center.z)
                let localHalf = SIMD3<Float>(hx, hy, hz)

                // Compute true world-space AABB accounting for full anchor 3D rotation
                let (worldCenter, worldSize) = computeWorldAabb(
                    transform: anchor.transform,
                    localCenter: localCenter,
                    localHalfExtents: localHalf
                )
                let projectedRoi = projectWorldBoxToRoi(
                    center: worldCenter,
                    size: worldSize,
                    camera: camera,
                    viewport: viewport
                )

                let isPlanarTarget = (plane.alignment == .vertical && plane.planeExtent.width < 1.2 && plane.planeExtent.height < 1.0)
                summaries.append(
                    MeshBoxSummary(
                        id: anchor.identifier.uuidString,
                        center: Vec3(x: worldCenter.x, y: worldCenter.y, z: worldCenter.z),
                        size: Vec3(x: worldSize.x, y: worldSize.y, z: worldSize.z),
                        semantic: semantic,
                        label: semantic.displayNameZh,
                        hasReadableText: isPlanarTarget,
                        isDynamic: false,
                        isPlanarSurfaceTarget: isPlanarTarget,
                        imageRoi: projectedRoi,
                        contourPolygon: []
                    )
                )
            } else if #available(iOS 13.4, *), let meshAnchor = anchor as? ARMeshAnchor {
                let vertices = meshAnchor.geometry.vertices
                guard vertices.count >= 8, vertices.componentsPerVector >= 3 else { continue }
                var minV = SIMD3<Float>(repeating: Float.greatestFiniteMagnitude)
                var maxV = SIMD3<Float>(repeating: -Float.greatestFiniteMagnitude)
                let step = max(1, vertices.count / 96)
                let rawBase = vertices.buffer.contents()

                // Safe float-pointer reads (vertices.stride is typically 12 bytes, NOT 16-byte SIMD3 aligned!)
                for idx in stride(from: 0, to: vertices.count, by: step) {
                    let byteOffset = vertices.offset + idx * vertices.stride
                    let floatPtr = rawBase.advanced(by: byteOffset).assumingMemoryBound(to: Float.self)
                    let lx = floatPtr[0]
                    let ly = floatPtr[1]
                    let lz = floatPtr[2]
                    let world4 = meshAnchor.transform * SIMD4<Float>(lx, ly, lz, 1.0)
                    let world3 = SIMD3<Float>(world4.x, world4.y, world4.z)
                    minV = simd_min(minV, world3)
                    maxV = simd_max(maxV, world3)
                }
                let center = (minV + maxV) * 0.5
                let extent = maxV - minV
                if extent.y < 0.18 && center.y < (cameraTransform.columns.3.y - 1.1) { continue }
                let clampedSize = SIMD3<Float>(
                    max(0.18, min(2.2, extent.x)),
                    max(0.18, min(2.2, extent.y)),
                    max(0.18, min(2.2, extent.z))
                )
                let projectedRoi = projectWorldBoxToRoi(
                    center: center,
                    size: clampedSize,
                    camera: camera,
                    viewport: viewport
                )
                summaries.append(
                    MeshBoxSummary(
                        id: meshAnchor.identifier.uuidString,
                        center: Vec3(x: center.x, y: center.y, z: center.z),
                        size: Vec3(x: clampedSize.x, y: clampedSize.y, z: clampedSize.z),
                        semantic: .obstacleGeneric,
                        label: "LiDAR实景障碍",
                        hasReadableText: false,
                        isDynamic: false,
                        isPlanarSurfaceTarget: false,
                        imageRoi: projectedRoi,
                        contourPolygon: []
                    )
                )
            }
        }

        // When user explicitly taps a handheld label/object on screen, create a ray-aligned focal target
        // with an ROI centered directly around the tapped screen coordinates!
        if let tapPoint {
            let ray = buildCameraRay(normalizedScreenPoint: tapPoint, camera: camera)
            let focalCenter = SIMD3<Float>(
                ray.origin.x + ray.direction.x * 0.75,
                ray.origin.y + ray.direction.y * 0.75,
                ray.origin.z + ray.direction.z * 0.75
            )
            let tapRoi = roiAroundScreenPoint(tapPoint, halfWidth: 0.20, halfHeight: 0.16)
            summaries.append(
                MeshBoxSummary(
                    id: "camera_tap_target",
                    center: Vec3(x: focalCenter.x, y: focalCenter.y, z: focalCenter.z),
                    size: Vec3(x: 0.28, y: 0.24, z: 0.18),
                    semantic: .screen,
                    label: "点选目标区域",
                    hasReadableText: true,
                    isDynamic: false,
                    isPlanarSurfaceTarget: true,
                    imageRoi: tapRoi,
                    contourPolygon: []
                )
            )
        }

        return summaries
    }

    private func computeWorldAabb(
        transform: simd_float4x4,
        localCenter: SIMD3<Float>,
        localHalfExtents: SIMD3<Float>
    ) -> (SIMD3<Float>, SIMD3<Float>) {
        let signs: [Float] = [-1.0, 1.0]
        var minW = SIMD3<Float>(repeating: Float.greatestFiniteMagnitude)
        var maxW = SIMD3<Float>(repeating: -Float.greatestFiniteMagnitude)
        for sx in signs {
            for sy in signs {
                for sz in signs {
                    let corner = localCenter + SIMD3<Float>(
                        sx * localHalfExtents.x,
                        sy * localHalfExtents.y,
                        sz * localHalfExtents.z
                    )
                    let w4 = transform * SIMD4<Float>(corner.x, corner.y, corner.z, 1.0)
                    let w3 = SIMD3<Float>(w4.x, w4.y, w4.z)
                    minW = simd_min(minW, w3)
                    maxW = simd_max(maxW, w3)
                }
            }
        }
        let center = (minW + maxW) * 0.5
        let size = simd_max(maxW - minW, SIMD3<Float>(repeating: 0.12))
        return (center, size)
    }

    private func projectWorldBoxToRoi(
        center: SIMD3<Float>,
        size: SIMD3<Float>,
        camera: ARCamera,
        viewport: CGSize
    ) -> Roi? {
        let half = size * 0.5
        let signs: [Float] = [-1.0, 1.0]
        var minX: Float = 1.0
        var minY: Float = 1.0
        var maxX: Float = 0.0
        var maxY: Float = 0.0
        var validCount = 0

        let invCam = simd_inverse(camera.transform)
        for sx in signs {
            for sy in signs {
                for sz in signs {
                    let corner = center + SIMD3<Float>(sx * half.x, sy * half.y, sz * half.z)
                    let camSpace = invCam * SIMD4<Float>(corner.x, corner.y, corner.z, 1.0)
                    guard camSpace.z < -0.15 else { continue }
                    let projected = camera.projectPoint(
                        corner,
                        orientation: .landscapeRight,
                        viewportSize: viewport
                    )
                    let nx = Float(projected.x / viewport.width)
                    let ny = Float(projected.y / viewport.height)
                    minX = min(minX, nx)
                    minY = min(minY, ny)
                    maxX = max(maxX, nx)
                    maxY = max(maxY, ny)
                    validCount += 1
                }
            }
        }
        guard validCount >= 2 else { return nil }
        let left = min(0.92, max(0.0, minX))
        let top = min(0.92, max(0.0, minY))
        let right = min(1.0, max(left + 0.08, maxX))
        let bottom = min(1.0, max(top + 0.08, maxY))
        return Roi(left: left, top: top, right: right, bottom: bottom)
    }

    private func roiAroundScreenPoint(_ pt: CGPoint, halfWidth: Float, halfHeight: Float) -> Roi {
        let cx = Float(min(1.0, max(0.0, pt.x)))
        let cy = Float(min(1.0, max(0.0, pt.y)))
        let left = max(0.0, min(0.90, cx - halfWidth))
        let top = max(0.0, min(0.90, cy - halfHeight))
        let right = min(1.0, max(left + 0.10, cx + halfWidth))
        let bottom = min(1.0, max(top + 0.10, cy + halfHeight))
        return Roi(left: left, top: top, right: right, bottom: bottom)
    }

    private func extractLiDARDepthFrame(
        from sceneDepth: ARDepthData?,
        stamp: Stamp,
        camera: ARCamera
    ) -> DepthFrame? {
        guard let depthMap = sceneDepth?.depthMap else { return nil }
        guard CVPixelBufferGetPixelFormatType(depthMap) == kCVPixelFormatType_DepthFloat32 else { return nil }
        CVPixelBufferLockBaseAddress(depthMap, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(depthMap, .readOnly) }

        let srcW = CVPixelBufferGetWidth(depthMap)
        let srcH = CVPixelBufferGetHeight(depthMap)
        let bytesPerRow = CVPixelBufferGetBytesPerRow(depthMap)
        guard srcW >= 16, srcH >= 16, let baseAddr = CVPixelBufferGetBaseAddress(depthMap) else { return nil }

        let dstW = 80
        let dstH = 60
        let samples = KotlinShortArray(size: Int32(dstW * dstH))
        for v in 0..<dstH {
            let sy = min(srcH - 1, (v * srcH) / dstH)
            let rowPtr = baseAddr.advanced(by: sy * bytesPerRow).assumingMemoryBound(to: Float32.self)
            for u in 0..<dstW {
                let sx = min(srcW - 1, (u * srcW) / dstW)
                let meters = rowPtr[sx]
                let mm: UInt16
                if meters.isFinite && meters >= 0.25 && meters <= 12.0 {
                    mm = UInt16(min(65535.0, (meters * 1000.0).rounded()))
                } else {
                    mm = 0
                }
                samples.set(index: Int32(v * dstW + u), value: Int16(bitPattern: mm))
            }
        }

        let res = camera.imageResolution
        let fx = max(1.0, camera.intrinsics.columns.0.x)
        let fy = max(1.0, camera.intrinsics.columns.1.y)
        let hfovDeg = Float(2.0 * atan(Double(res.width) * 0.5 / Double(fx)) * 180.0 / .pi)
        let vfovDeg = Float(2.0 * atan(Double(res.height) * 0.5 / Double(fy)) * 180.0 / .pi)

        return DepthFrame(
            stamp: stamp,
            width: Int32(dstW),
            height: Int32(dstH),
            minRangeM: 0.30,
            maxRangeM: 8.0,
            depthMillimeters: samples,
            hfovDeg: hfovDeg.isFinite ? hfovDeg : 64.0,
            vfovDeg: vfovDeg.isFinite ? vfovDeg : 50.0
        )
    }

    private func buildCameraRay(normalizedScreenPoint: CGPoint, camera: ARCamera) -> Ray {
        let camT = camera.transform
        let origin = Vec3(x: camT.columns.3.x, y: camT.columns.3.y, z: camT.columns.3.z)
        let ndcX = Float(normalizedScreenPoint.x * 2.0 - 1.0) * 0.55
        let ndcY = Float((1.0 - normalizedScreenPoint.y) * 2.0 - 1.0) * 0.42
        let localDir = simd_normalize(SIMD3<Float>(ndcX, ndcY, -1.0))
        let worldDir4 = camT * SIMD4<Float>(localDir.x, localDir.y, localDir.z, 0.0)
        let worldDir = simd_normalize(SIMD3<Float>(worldDir4.x, worldDir4.y, worldDir4.z))
        return Ray(origin: origin, direction: Vec3(x: worldDir.x, y: worldDir.y, z: worldDir.z))
    }

    // Use palm-relative separation, so moving an open hand farther away does not simulate a pinch.
    private static func pinchStrength(_ observation: VNHumanHandPoseObservation, index: VNRecognizedPoint,
                                      aspect: CGFloat) -> Float? {
        guard index.confidence >= 0.55,
              let thumb = try? observation.recognizedPoint(.thumbTip), thumb.confidence >= 0.55,
              let wrist = try? observation.recognizedPoint(.wrist), wrist.confidence >= 0.55,
              let base = try? observation.recognizedPoint(.middleMCP), base.confidence >= 0.55 else { return nil }
        func span(_ a: CGPoint, _ b: CGPoint) -> CGFloat {
            hypot((a.x - b.x) * aspect, a.y - b.y)
        }
        let palm = span(wrist.location, base.location)
        guard palm >= 0.10 else { return nil }
        let gap = span(index.location, thumb.location) / palm
        return Float(min(1, max(0, (0.68 - gap) / 0.52)))
    }

    private func scheduleHandDetectionIfIdle(pixelBuffer: CVPixelBuffer, generation: UInt64, timestamp: TimeInterval) {
        stateLock.lock()
        if !isRunning || handBusy {
            stateLock.unlock()
            return
        }
        handBusy = true
        stateLock.unlock()

        handPoseQueue.async { [weak self] in
            guard let self else { return }
            let req = VNDetectHumanHandPoseRequest()
            req.maximumHandCount = 2
            let handler = VNImageRequestHandler(cvPixelBuffer: pixelBuffer, options: [:])
            try? handler.perform([req])

            let aspect = CGFloat(CVPixelBufferGetWidth(pixelBuffer)) / CGFloat(CVPixelBufferGetHeight(pixelBuffer))
            var leftHand: SingleHandSample?
            var rightHand: SingleHandSample?
            for obs in (req.results ?? []) {
                guard let indexTip = try? obs.recognizedPoint(.indexTip), indexTip.confidence > 0.45 else { continue }
                let tip = CGPoint(x: indexTip.location.x, y: 1.0 - indexTip.location.y)
                let pinch = Self.pinchStrength(obs, index: indexTip, aspect: aspect)
                // Approximate camera-local meters (~0.45 m arm's length): +X right, +Y up, -Z forward
                let localX = Float((tip.x - 0.5) * 0.56)
                let localY = Float((0.5 - tip.y) * 0.42)
                let single = SingleHandSample(
                    tip: tip,
                    pinch: pinch,
                    localPos: Vec3(x: localX, y: localY, z: -0.45)
                )
                switch obs.chirality {
                case .left where leftHand == nil:
                    leftHand = single
                case .right where rightHand == nil:
                    rightHand = single
                default:
                    if rightHand == nil { rightHand = single } else if leftHand == nil { leftHand = single }
                }
            }
            let combined: DualHandSample? = (leftHand != nil || rightHand != nil)
                ? DualHandSample(timestamp: timestamp, left: leftHand, right: rightHand)
                : nil

            self.stateLock.lock()
            if self.isRunning && self.sessionGeneration == generation {
                self.handBusy = false
                self.detectedHands = combined
            }
            self.stateLock.unlock()
        }
    }
}
