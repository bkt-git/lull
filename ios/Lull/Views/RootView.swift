import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var cards: [Site: CGRect] = [:]
    @State private var showsSettings = false

    var body: some View {
        GeometryReader { screen in
            let full = CGRect(origin: .zero, size: CGSize(
                width: screen.size.width + screen.safeAreaInsets.leading + screen.safeAreaInsets.trailing,
                height: screen.size.height + screen.safeAreaInsets.top + screen.safeAreaInsets.bottom
            ))
            ZStack {
                Tide(level: model.tide, isStill: reduceMotion || model.current != nil)
                    .animation(.easeInOut(duration: 1.6), value: model.tide)

                HomeView(cards: $cards, insets: screen.safeAreaInsets, open: open, openSettings: { showsSettings = true })
                    // Without this, the home screen would stretch a page on a phone that is turned sideways.
                    .frame(width: full.width, height: full.height)
                    .scaleEffect(model.current == nil || reduceMotion ? 1 : 0.93)
                    .opacity(model.current == nil ? 1 : 0)
                    .allowsHitTesting(model.current == nil)
                    .accessibilityHidden(model.current != nil)

                ForEach(Site.allCases) { site in
                    if let session = model.sessions[site] {
                        let isOpen = model.current == site
                        BrowserView(session: session, insets: screen.safeAreaInsets, goHome: goHome, switchSite: { open(site.other) })
                            .frame(width: full.width, height: full.height)
                            // The page never changes size: only the window onto it grows out of its card.
                            .clipShape(Window(frame: isOpen || reduceMotion ? full : cards[site] ?? full, radius: isOpen ? 0 : 28))
                            .opacity(isOpen ? 1 : 0)
                            .allowsHitTesting(isOpen)
                            .accessibilityHidden(!isOpen)
                            .zIndex(isOpen ? 1 : 0)
                    }
                }
            }
            .ignoresSafeArea()
        }
        .ignoresSafeArea(.keyboard)
        .background(Palette.ink)
        .sensoryFeedback(.impact(weight: .medium), trigger: model.current)
        .sheet(isPresented: $showsSettings, onDismiss: model.applySettings) { SettingsView() }
        .task {
            // Let the first frames through before starting WebKit.
            try? await Task.sleep(for: .milliseconds(500))
            #if DEBUG
            // The build opens pages for its screenshots, the same way a link from another app does.
            let page = ProcessInfo.processInfo.environment["LULL_PAGE"] ?? ""
            if page == "sample" { return model.showSampleDay() }
            if page == "settings" { return showsSettings = true }
            if page == "sideways" {
                // YouTube plays nothing in the build's simulator, so a stand-in page shows the layout.
                model.open(.youtube)
                await model.sessions[.youtube]?.showSidewaysSample()
                try? await Task.sleep(for: .seconds(2))
                let outline = await model.sessions[.youtube]?.outline()
                try? outline?.write(to: .documentsDirectory.appending(path: "outline.txt"), atomically: true, encoding: .utf8)
                return
            }
            if model.open(link: page), let site = model.current {
                // Kept next to the screenshots, to see what the filters see.
                try? await Task.sleep(for: .seconds(10))
                let outline = await model.sessions[site]?.outline()
                try? outline?.write(to: .documentsDirectory.appending(path: "outline.txt"), atomically: true, encoding: .utf8)
                return
            }
            #endif
            model.prepare(model.lastSite)
            // The other one follows once the first has had its turn.
            try? await Task.sleep(for: .seconds(4))
            model.prepare(model.lastSite.other)
        }
    }

    private func open(_ site: Site) {
        model.prepare(site)
        // One turn later, so a page that has just been created grows from its card too.
        Task { withAnimation(.glide) { model.open(site) } }
    }

    private func goHome() {
        withAnimation(.glide) { model.goHome() }
    }
}

private struct Window: Shape {
    var frame: CGRect
    var radius: CGFloat

    var animatableData: AnimatablePair<CGRect.AnimatableData, CGFloat> {
        get { AnimatablePair(frame.animatableData, radius) }
        set {
            frame.animatableData = newValue.first
            radius = newValue.second
        }
    }

    func path(in _: CGRect) -> Path {
        Path(roundedRect: frame, cornerRadius: max(radius, 0), style: .continuous)
    }
}
