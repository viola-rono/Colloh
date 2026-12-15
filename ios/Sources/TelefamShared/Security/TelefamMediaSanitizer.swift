import Foundation
import CoreGraphics
import ImageIO
import UniformTypeIdentifiers
import TelefamCoreCxx

public struct AppleSanitizedMedia {
    public let fileURL: URL
    public let width: Int
    public let height: Int
    public let byteSize: Int
}

public enum TelefamMediaSanitizer {
    private static let maxRawBytes = 15 * 1024 * 1024
    private static let maxDimension = 8192

    public static func inspectMagicAndSanitize(
        rawData: Data,
        isAvatar: Bool,
        scale: CGFloat = 1.0,
        offsetXFraction: CGFloat = 0.0,
        offsetYFraction: CGFloat = 0.0
    ) -> AppleSanitizedMedia? {
        guard rawData.count >= 12, rawData.count <= maxRawBytes else { return nil }

        let kind = rawData.prefix(16).withUnsafeBytes { buf -> telefam::core::ImageMagicKind in
            guard let ptr = buf.baseAddress?.assumingMemoryBound(to: UInt8.self) else {
                return telefam::core::ImageMagicKind::UNKNOWN
            }
            return telefam::core::inspect_image_magic_bytes(ptr, buf.count)
        }
        guard kind != telefam::core::ImageMagicKind::UNKNOWN else { return nil }

        guard let source = CGImageSourceCreateWithData(rawData as CFData, [
            kCGImageSourceShouldCache: false,
            kCGImageSourceShouldAllowFloat: false
        ] as CFDictionary) else { return nil }

        guard let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any],
              let pixelW = props[kCGImagePropertyPixelWidth] as? Int,
              let pixelH = props[kCGImagePropertyPixelHeight] as? Int,
              pixelW > 0, pixelH > 0, pixelW <= maxDimension, pixelH <= maxDimension,
              Int64(pixelW) * Int64(pixelH) <= 36_000_000 else {
            return nil
        }

        let maxDecodeDim = isAvatar ? 1200 : 1920
        guard let decoded = CGImageSourceCreateThumbnailAtIndex(source, 0, [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: maxDecodeDim,
            kCGImageSourceShouldCacheImmediately: true
        ] as CFDictionary) else { return nil }

        let targetW = isAvatar ? 512 : 1280
        let targetH = isAvatar ? 512 : 720

        guard let cropped = renderCroppedCGImage(
            source: decoded,
            targetW: targetW,
            targetH: targetH,
            scale: scale,
            offsetXFraction: offsetXFraction,
            offsetYFraction: offsetYFraction
        ) else { return nil }

        // Fresh JPEG encoding without metadata strips all EXIF/XMP/GPS/ICC tags
        let maxBudget = isAvatar ? 350 * 1024 : 750 * 1024
        var encoded: Data? = nil
        var quality: CGFloat = 0.84
        while quality >= 0.56 {
            let mutable = NSMutableData()
            if let dest = CGImageDestinationCreateWithData(mutable, UTType.jpeg.identifier as CFString, 1, nil) {
                CGImageDestinationAddImage(dest, cropped, [
                    kCGImageDestinationLossyCompressionQuality: quality
                ] as CFDictionary)
                if CGImageDestinationFinalize(dest) {
                    encoded = mutable as Data
                    if mutable.length <= maxBudget { break }
                }
            }
            quality -= 0.08
        }

        guard let finalBytes = encoded, !finalBytes.isEmpty else { return nil }
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("sanitized_uploads", isDirectory: true)
            ?? FileManager.default.temporaryDirectory.appendingPathComponent("sanitized_uploads", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)

        let prefix = isAvatar ? "avatar" : "bg"
        let destURL = dir.appendingPathComponent("\(prefix)_\(UUID().uuidString.lowercased()).jpg")
        do {
            try finalBytes.write(to: destURL, options: [.atomic, .completeFileProtection])
            return AppleSanitizedMedia(fileURL: destURL, width: targetW, height: targetH, byteSize: finalBytes.count)
        } catch {
            return nil
        }
    }

    public static func validateDobAge13Plus(_ dob: String) -> Bool {
        let parts = dob.split(separator: "-").compactMap { Int32($0) }
        guard parts.count == 3 else { return false }
        let cal = Calendar(identifier: .gregorian)
        let now = Date()
        let comps = cal.dateComponents(in: TimeZone(secondsFromGMT: 0)!, from: now)
        guard let cy = comps.year, let cm = comps.month, let cd = comps.day else { return false }
        return telefam::core::validate_dob_min_age_13(parts[0], parts[1], parts[2], Int32(cy), Int32(cm), Int32(cd))
    }

    public static func sanitizeUsername(_ raw: String) -> String? {
        let out = String(telefam::core::sanitize_username(std::string(raw.utf8)))
        return out.isEmpty ? nil : out
    }

    private static func renderCroppedCGImage(
        source: CGImage,
        targetW: Int,
        targetH: Int,
        scale: CGFloat,
        offsetXFraction: CGFloat,
        offsetYFraction: CGFloat
    ) -> CGImage? {
        let srcW = CGFloat(source.width)
        let srcH = CGFloat(source.height)
        let targetAspect = CGFloat(targetW) / CGFloat(targetH)
        let srcAspect = srcW / srcH

        let baseW: CGFloat
        let baseH: CGFloat
        if srcAspect > targetAspect {
            baseH = srcH
            baseW = srcH * targetAspect
        } else {
            baseW = srcW
            baseH = srcW / targetAspect
        }

        let clampedScale = max(1.0, min(4.0, scale))
        let cropW = max(32.0, min(srcW, baseW / clampedScale))
        let cropH = max(32.0, min(srcH, baseH / clampedScale))
        let maxShiftX = max(0.0, (srcW - cropW) / 2.0)
        let maxShiftY = max(0.0, (srcH - cropH) / 2.0)

        let centerX = (srcW / 2.0) - max(-1.0, min(1.0, offsetXFraction)) * maxShiftX
        let centerY = (srcH / 2.0) - max(-1.0, min(1.0, offsetYFraction)) * maxShiftY
        let rect = CGRect(
            x: max(0.0, min(srcW - cropW, centerX - cropW / 2.0)),
            y: max(0.0, min(srcH - cropH, centerY - cropH / 2.0)),
            width: cropW,
            height: cropH
        )

        guard let croppedSlice = source.cropping(to: rect),
              let ctx = CGContext(
                data: nil,
                width: targetW,
                height: targetH,
                bitsPerComponent: 8,
                bytesPerRow: 0,
                space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
              )
        else { return nil }

        ctx.interpolationQuality = .high
        ctx.draw(croppedSlice, in: CGRect(x: 0, y: 0, width: targetW, height: targetH))
        return ctx.makeImage()
    }
}
