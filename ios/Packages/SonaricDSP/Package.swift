// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "SonaricDSP",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [
        .library(name: "SonaricDSP", targets: ["SonaricDSP"]),
    ],
    targets: [
        .target(name: "SonaricDSP"),
        .testTarget(name: "SonaricDSPTests", dependencies: ["SonaricDSP"]),
    ],
    swiftLanguageVersions: [.v5]
)
