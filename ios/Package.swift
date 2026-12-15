// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "TelefamApple",
    platforms: [
        .iOS(.v17),
        .watchOS(.v10)
    ],
    products: [
        .library(name: "TelefamShared", targets: ["TelefamShared"])
    ],
    targets: [
        .target(
            name: "TelefamCoreCxx",
            path: "../core",
            sources: ["src/telefam_core.cpp"],
            publicHeadersPath: "include",
            cxxSettings: [.headerSearchPath("include")]
        ),
        .target(
            name: "TelefamShared",
            dependencies: ["TelefamCoreCxx"],
            path: "Sources/TelefamShared"
        ),
        .executableTarget(
            name: "TelefamApp",
            dependencies: ["TelefamShared"],
            path: "Sources/TelefamApp"
        ),
        .executableTarget(
            name: "TelefamWatchApp",
            dependencies: ["TelefamShared"],
            path: "Sources/TelefamWatchApp"
        )
    ],
    cxxLanguageStandard: .cxx20
)
