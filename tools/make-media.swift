import AppKit
import Foundation
import ImageIO
import UniformTypeIdentifiers

// Makes the pictures and the PDFs Kamiro's previews are checked with, in the folder given.
let out = URL(fileURLWithPath: CommandLine.arguments[1])

/// A picture that shows which way is up: a numbered grid, "UP" at the top, a red corner at the top left.
func picture(_ width: Int, _ height: Int, _ name: String, hue: CGFloat = 0.6) -> CGImage {
    let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
                            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    NSGraphicsContext.current = NSGraphicsContext(cgContext: context, flipped: false)
    let w = CGFloat(width), h = CGFloat(height), step = min(w, h) / 8
    for row in 0..<Int(ceil(h / step)) {
        for column in 0..<Int(ceil(w / step)) {
            NSColor(hue: hue + CGFloat(column) * 0.02, saturation: 0.6, brightness: 0.35 + 0.06 * CGFloat(row % 8), alpha: 1).setFill()
            NSRect(x: CGFloat(column) * step, y: h - CGFloat(row + 1) * step, width: step, height: step).fill()
            NSAttributedString(string: "\(row).\(column)", attributes: [.font: NSFont.systemFont(ofSize: step / 6), .foregroundColor: NSColor.white])
                .draw(at: NSPoint(x: CGFloat(column) * step + step / 10, y: h - CGFloat(row + 1) * step + step / 10))
        }
    }
    NSColor.red.setFill()
    NSRect(x: 0, y: h - step / 2, width: step / 2, height: step / 2).fill()
    let big = NSAttributedString(string: "UP \(name)", attributes: [.font: NSFont.boldSystemFont(ofSize: step), .foregroundColor: NSColor.white])
    big.draw(at: NSPoint(x: (w - big.size().width) / 2, y: h - step * 1.6))
    return context.makeImage()!
}

/// The same picture as a camera held another way would store it: turned, with a note that says how to turn it back.
func turned(_ image: CGImage) -> CGImage {
    let context = CGContext(data: nil, width: image.height, height: image.width, bitsPerComponent: 8, bytesPerRow: 0,
                            space: image.colorSpace!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    context.translateBy(x: CGFloat(image.height), y: 0)
    context.rotate(by: .pi / 2)
    context.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
    return context.makeImage()!
}

func save(_ image: CGImage, _ name: String, _ type: UTType, orientation: Int = 1, camera: Bool = true) {
    let to = CGImageDestinationCreateWithURL(out.appendingPathComponent(name) as CFURL, type.identifier as CFString, 1, nil)!
    var facts: [CFString: Any] = [kCGImageDestinationLossyCompressionQuality: 0.85, kCGImagePropertyOrientation: orientation]
    if camera {
        facts[kCGImagePropertyTIFFDictionary] = [kCGImagePropertyTIFFMake: "Google", kCGImagePropertyTIFFModel: "Pixel 7 Pro", kCGImagePropertyTIFFOrientation: orientation] as CFDictionary
        facts[kCGImagePropertyExifDictionary] = [
            kCGImagePropertyExifDateTimeOriginal: "2026:07:14 21:05:33", kCGImagePropertyExifFNumber: 1.85, kCGImagePropertyExifExposureTime: 1.0 / 120,
            kCGImagePropertyExifISOSpeedRatings: [64], kCGImagePropertyExifFocalLength: 6.81,
        ] as CFDictionary
        facts[kCGImagePropertyGPSDictionary] = [
            kCGImagePropertyGPSLatitude: 46.8139, kCGImagePropertyGPSLatitudeRef: "N", kCGImagePropertyGPSLongitude: 71.208, kCGImagePropertyGPSLongitudeRef: "W",
        ] as CFDictionary
    }
    CGImageDestinationAddImage(to, image, facts as CFDictionary)
    guard CGImageDestinationFinalize(to) else { print("FAIL \(name)"); exit(1) }
}

func book(_ name: String, pages: Int, password: String? = nil) {
    var box = CGRect(x: 0, y: 0, width: 595, height: 842)
    let facts = password.map { [kCGPDFContextUserPassword: $0, kCGPDFContextOwnerPassword: $0] as CFDictionary }
    let context = CGContext(out.appendingPathComponent(name) as CFURL, mediaBox: &box, facts)!
    for page in 1...pages {
        // One page in ten lies on its side.
        var size = page % 10 == 0 ? CGRect(x: 0, y: 0, width: 842, height: 595) : box
        context.beginPage(mediaBox: &size)
        NSGraphicsContext.current = NSGraphicsContext(cgContext: context, flipped: false)
        NSAttributedString(string: "Page \(page)", attributes: [.font: NSFont.boldSystemFont(ofSize: 32)]).draw(at: NSPoint(x: 60, y: size.height - 100))
        let text = String(repeating: "Kamiro shows a long book one page at a time, and only draws the pages in view. ", count: 24)
        NSAttributedString(string: text, attributes: [.font: NSFont.systemFont(ofSize: 11)])
            .draw(in: NSRect(x: 60, y: 60, width: size.width - 120, height: size.height - 180))
        context.endPage()
    }
    context.closePDF()
}

save(picture(4000, 3000, "wide"), "Photo wide.jpg", .jpeg)
save(turned(picture(3000, 4000, "tall")), "Photo tall.jpg", .jpeg, orientation: 6)
save(turned(picture(3000, 4000, "heic", hue: 0.3)), "Photo tall.heic", .heic, orientation: 6)
save(picture(16000, 12000, "huge", hue: 0.8), "Huge.jpg", .jpeg, camera: false)
save(picture(1200, 9000, "strip", hue: 0.1), "Strip.png", .png, camera: false)
book("Book.pdf", pages: 300)
book("Locked.pdf", pages: 2, password: "secret")
let many = out.appendingPathComponent("many")
try! FileManager.default.createDirectory(at: many, withIntermediateDirectories: true)
for n in 1...50 { autoreleasepool { save(picture(4000, 3000, "\(n)", hue: CGFloat(n) / 50), "many/\(n).jpg", .jpeg) } }
