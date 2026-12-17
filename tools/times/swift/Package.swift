// swift-tools-version:5.5
import PackageDescription

let package = Package(
    name: "times",
    dependencies: [.package(url: "https://github.com/batoulapps/adhan-swift", from: "1.0.0")],
    targets: [.executableTarget(name: "times", dependencies: [.product(name: "Adhan", package: "adhan-swift")])]
)
