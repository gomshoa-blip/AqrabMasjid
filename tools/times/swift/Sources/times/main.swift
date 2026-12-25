import Foundation

// Small stand-in for the app settings that PrayerCalc.swift uses (PrayerCalc.swift is copied here by the workflow)
enum Prefs {
    static var country: String?
    static var uqFix: String?
    static func iqama(_ p: Prayer) -> Int? { nil }
}

var out = ""
let root = CommandLine.arguments[1]
let f = DateFormatter()
f.locale = Locale(identifier: "en_US_POSIX"); f.timeZone = TimeZone(secondsFromGMT: 0); f.dateFormat = "HH:mm"
for line in try String(contentsOfFile: root + "/tools/times/places.txt", encoding: .utf8).split(separator: "\n") {
    let p = line.split(separator: " ").map(String.init)
    Prefs.country = p[0]
    for m in 1...12 { for d in [5, 20] {
        let noon = Calendar(identifier: .gregorian).date(from: DateComponents(year: 2027, month: m, day: d, hour: 12))!
        let t = PrayerCalc.day(lat: Double(p[1])!, lng: Double(p[2])!, day: noon)!.list
        out += "\(p[0]) \(p[1]) \(p[2]) " + String(format: "2027-%02d-%02d", m, d) + " " + t.map { f.string(from: $0.adhan) }.joined(separator: " ") + "\n"
    } }
}
// Every Saudi city point, every day of the official tables (points written by site.js)
Prefs.country = "SA"
let ds = DateFormatter()
ds.locale = Locale(identifier: "en_US_POSIX"); ds.timeZone = TimeZone(secondsFromGMT: 0); ds.dateFormat = "yyyy-MM-dd"
let dayCount = try String(contentsOfFile: "/tmp/sa-days.txt", encoding: .utf8).split(separator: "\n").count
// The file the phones download must give the same fixes, and a broken file must be refused
let web = try String(contentsOfFile: root + "/site/uq-fix-1.txt", encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines)
precondition(PrayerCalc.readFix(web) != nil && PrayerCalc.readFix("<html>") == nil && PrayerCalc.readFix(String(web.prefix(2000))) == nil)
Prefs.uqFix = web
let firstNoon = Calendar(identifier: .gregorian).date(from: DateComponents(year: 2026, month: 1, day: 1, hour: 12))!
for line in try String(contentsOfFile: "/tmp/sa-points.txt", encoding: .utf8).split(separator: "\n") {
    let p = line.split(separator: " ").map(String.init)
    for i in 0..<dayCount {
        let noon = firstNoon.addingTimeInterval(Double(i) * 86_400)
        let t = PrayerCalc.day(lat: Double(p[0])!, lng: Double(p[1])!, day: noon)!.list
        out += "SA \(p[0]) \(p[1]) \(ds.string(from: noon)) " + t.map { f.string(from: $0.adhan) }.joined(separator: " ") + "\n"
    }
}
try out.write(toFile: "/tmp/iphone.txt", atomically: true, encoding: .utf8)
