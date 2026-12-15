import SwiftUI
import TelefamShared

@main
struct TelefamWatchApp: App {
    var body: some Scene {
        WindowGroup {
            VStack(spacing: 10) {
                TelefamLogoView(size: 46, cornerRadius: 12)
                TelefamWordmarkView(fontSize: 18)
                ComingSoonPill()
            }
        }
    }
}
