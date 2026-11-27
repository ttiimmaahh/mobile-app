import UIKit

/// Makes the small JPEG that goes into the Live Activity content state. A Live Activity cannot
/// load network images and the state is limited to 4 KB, so the artwork is a few kilobytes
/// of JPEG inside the state itself.
enum ArtworkThumbnail {
    /// Edge lengths to try, largest first. A busy image does not fit 2.4 KB at 96 px.
    static let sizes: [CGFloat] = [96, 80, 64, 48]
    static let qualities: [CGFloat] = [0.7, 0.5, 0.35, 0.2, 0.1]

    /// A square JPEG of at most `maxBytes`, cropped at the center, or nil if even the smallest
    /// size at the lowest quality does not fit. The first size and quality that fit win, so a
    /// simple cover keeps its detail and a noisy one loses it.
    static func jpegData(
        from image: UIImage,
        maxBytes: Int = PlaybackActivityLimits.maxThumbnailBytes
    ) -> Data? {
        for size in sizes {
            guard let square = squareImage(from: image, edge: size) else { continue }
            for quality in qualities {
                if let data = square.jpegData(compressionQuality: quality), data.count <= maxBytes {
                    return data
                }
            }
        }
        return nil
    }

    private static func squareImage(from image: UIImage, edge: CGFloat) -> UIImage? {
        let source = image.size
        guard source.width > 0, source.height > 0 else { return nil }
        let side = min(source.width, source.height)
        let format = UIGraphicsImageRendererFormat()
        // Pixels, not points: the state has a byte budget, not a screen scale.
        format.scale = 1
        format.opaque = true
        let renderer = UIGraphicsImageRenderer(size: CGSize(width: edge, height: edge), format: format)
        return renderer.image { _ in
            let scale = edge / side
            let drawSize = CGSize(width: source.width * scale, height: source.height * scale)
            let origin = CGPoint(x: (edge - drawSize.width) / 2, y: (edge - drawSize.height) / 2)
            image.draw(in: CGRect(origin: origin, size: drawSize))
        }
    }
}
