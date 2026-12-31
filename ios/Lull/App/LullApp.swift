import SwiftUI

@main
struct LullApp: App {
    @State private var model = AppModel()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .preferredColorScheme(.dark)
                .tint(Palette.sun)
                .onOpenURL { url in
                    withAnimation(.glide) { _ = model.open(link: url.absoluteString) }
                }
                .onChange(of: phase, initial: true) { _, new in model.sceneChanged(active: new == .active) }
        }
    }
}
