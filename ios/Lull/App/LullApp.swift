import AVFoundation
import SwiftUI

@main
struct LullApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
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
                .onChange(of: phase, initial: true) { _, new in model.sceneChanged(to: new) }
        }
    }
}

final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        // Sound goes on when the phone is locked, and with the silent switch on, like in any video app.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        return true
    }

    func application(_ application: UIApplication, supportedInterfaceOrientationsFor window: UIWindow?) -> UIInterfaceOrientationMask {
        Orientation.allowed
    }
}

/// Everything is upright except a video.
@MainActor
enum Orientation {
    private(set) static var allowed = UIInterfaceOrientationMask.portrait

    static func allowSideways(_ isAllowed: Bool) {
        let new: UIInterfaceOrientationMask = isAllowed ? [.portrait, .landscape] : .portrait
        guard new != allowed else { return }
        allowed = new
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            scene.keyWindow?.rootViewController?.setNeedsUpdateOfSupportedInterfaceOrientations()
            if !isAllowed { scene.requestGeometryUpdate(.iOS(interfaceOrientations: .portrait)) }
        }
    }
}
