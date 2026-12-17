// CI helper: find_text <picture> <words> [top|bottom] -> "x y" (pixels, middle of the first line with these words)
import AppKit
import Vision
let a = CommandLine.arguments
guard let d = NSImage(contentsOfFile: a[1])?.cgImage(forProposedRect: nil, context: nil, hints: nil) else { exit(2) }
let r = VNRecognizeTextRequest()
r.recognitionLevel = .accurate
r.recognitionLanguages = ["ar-SA", "en-US"]
try? VNImageRequestHandler(cgImage: d).perform([r])
let all = (r.results ?? []).compactMap { o in o.topCandidates(1).first.map { ($0.string, o.boundingBox) } }
FileHandle.standardError.write(("TEXT " + all.map { $0.0 }.joined(separator: " | ") + "\n").data(using: .utf8)!)
var hit = all.filter { l in a[2].split(separator: "/").contains { l.0.contains($0) } }.sorted { $0.1.midY > $1.1.midY }
if a.count > 3, a[3] == "bottom" { hit.reverse() }
guard let h = hit.first else { exit(1) }
print(Int(h.1.midX * CGFloat(d.width)), Int((1 - h.1.midY) * CGFloat(d.height)))
