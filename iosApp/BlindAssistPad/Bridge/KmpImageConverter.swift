import CoreGraphics
import CoreVideo
import Foundation
import UIKit
import BlindAssistShared

enum KmpImageConverter {

    static func toUIImage(_ frame: CapturedImageFrame) -> UIImage? {
        guard let cgImage = toCGImage(frame) else { return nil }
        return UIImage(cgImage: cgImage)
    }

    static func toCGImage(_ frame: CapturedImageFrame) -> CGImage? {
        let width = Int(frame.width)
        let height = Int(frame.height)
        let expectedCount = width * height * 4
        let kotlinBytes = frame.rgbaBytes
        guard width > 0, height > 0, Int(kotlinBytes.size) == expectedCount else {
            return nil
        }

        var rawData = Data(count: expectedCount)
        rawData.withUnsafeMutableBytes { rawPtr in
            guard let base = rawPtr.baseAddress?.assumingMemoryBound(to: UInt8.self) else { return }
            for i in 0..<expectedCount {
                base[i] = UInt8(bitPattern: kotlinBytes.get(index: Int32(i)))
            }
        }

        guard let provider = CGDataProvider(data: rawData as CFData) else { return nil }
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        let bitmapInfo = CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue)
            .union(.byteOrder32Big)

        return CGImage(
            width: width,
            height: height,
            bitsPerComponent: 8,
            bitsPerPixel: 32,
            bytesPerRow: width * 4,
            space: colorSpace,
            bitmapInfo: bitmapInfo,
            provider: provider,
            decode: nil,
            shouldInterpolate: true,
            intent: .defaultIntent
        )
    }

    static func fromPixelBuffer(
        _ pixelBuffer: CVPixelBuffer,
        stamp: Stamp,
        targetWidth: Int = 480,
        targetHeight: Int = 360
    ) -> CapturedImageFrame? {
        let ciImage = CIImage(cvPixelBuffer: pixelBuffer)
        let context = sharedCIContext
        guard let cgImage = context.createCGImage(ciImage, from: ciImage.extent) else {
            return nil
        }
        return fromCGImage(cgImage, stamp: stamp, targetWidth: targetWidth, targetHeight: targetHeight)
    }

    static func fromCGImage(
        _ cgImage: CGImage,
        stamp: Stamp,
        targetWidth: Int = 480,
        targetHeight: Int = 360
    ) -> CapturedImageFrame? {
        let width = max(16, targetWidth)
        let height = max(16, targetHeight)
        let byteCount = width * height * 4
        var rgba = [UInt8](repeating: 0, count: byteCount)

        let colorSpace = CGColorSpaceCreateDeviceRGB()
        let bitmapInfo = CGImageAlphaInfo.premultipliedLast.rawValue | CGBitmapInfo.byteOrder32Big.rawValue

        let drew = rgba.withUnsafeMutableBytes { ptr -> Bool in
            guard let ctx = CGContext(
                data: ptr.baseAddress,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: width * 4,
                space: colorSpace,
                bitmapInfo: bitmapInfo
            ) else {
                return false
            }
            ctx.interpolationQuality = .medium
            ctx.draw(cgImage, in: CGRect(x: 0, y: 0, width: width, height: height))
            return true
        }
        guard drew else { return nil }

        let kotlinArray = KotlinByteArray(size: Int32(byteCount))
        for i in 0..<byteCount {
            kotlinArray.set(index: Int32(i), value: Int8(bitPattern: rgba[i]))
        }
        return CapturedImageFrame(
            stamp: stamp,
            width: Int32(width),
            height: Int32(height),
            rgbaBytes: kotlinArray
        )
    }

    private static let sharedCIContext = CIContext(options: [.useSoftwareRenderer: false])
}
