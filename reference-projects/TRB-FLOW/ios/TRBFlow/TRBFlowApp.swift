import SwiftUI

@main
struct TRBFlowApp: App {
    @StateObject private var bridge = LocalGgufBridge()
    @StateObject private var router = OfflineCommandRouter()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(bridge)
                .environmentObject(router)
                .preferredColorScheme(.dark)
        }
    }
}
