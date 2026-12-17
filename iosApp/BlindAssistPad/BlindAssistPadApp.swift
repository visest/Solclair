import SwiftUI
import UIKit

@main
struct SolclairApp: App {
    var body: some Scene {
        WindowGroup {
            PadAssistMainView()
                .preferredColorScheme(.dark)
                #if targetEnvironment(simulator)
                .task {
                    guard ProcessInfo.processInfo.arguments.contains("-SolclairLandscape") else { return }
                    guard let scene = UIApplication.shared.connectedScenes
                        .compactMap({ $0 as? UIWindowScene }).first else { return }
                    scene.requestGeometryUpdate(.iOS(interfaceOrientations: .landscapeRight))
                }
                #endif
        }
    }
}
