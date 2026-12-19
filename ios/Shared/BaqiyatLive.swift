#if canImport(ActivityKit)
import ActivityKit
import Foundation

/// Lock screen card while the «الباقيات الصالحات» mic is on (iPhone Live Activity).
@available(iOS 16.1, *)
struct BaqiyatAttributes: ActivityAttributes {
    struct ContentState: Codable, Hashable {
        var total: Int      // today's total from the page
        var heard: Int      // phrases heard while the screen was off (counted on the page when opened)
    }
    var start: Date
}
#endif
