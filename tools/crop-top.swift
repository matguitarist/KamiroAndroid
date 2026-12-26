import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

// Cuts the top off a phone screenshot, so the status bar's notifications aren't kept.
let args = CommandLine.arguments
guard args.count == 4, let top = Int(args[3]),
      let source = CGImageSourceCreateWithURL(URL(fileURLWithPath: args[1]) as CFURL, nil),
      let image = CGImageSourceCreateImageAtIndex(source, 0, nil),
      let cropped = image.cropping(to: CGRect(x: 0, y: top, width: image.width, height: image.height - top)),
      let out = CGImageDestinationCreateWithURL(URL(fileURLWithPath: args[2]) as CFURL, UTType.png.identifier as CFString, 1, nil) else { exit(1) }
CGImageDestinationAddImage(out, cropped, nil)
exit(CGImageDestinationFinalize(out) ? 0 : 1)
