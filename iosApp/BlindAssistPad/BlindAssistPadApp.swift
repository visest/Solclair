import SwiftUI

@main
struct BlindAssistPadApp: App {
    var body: some Scene {
        WindowGroup {
            PadAssistMainView()
                .preferredColorScheme(.dark)
        }
    }
}
