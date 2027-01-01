import SwiftUI

struct BrowserView: View {
    @Environment(AppModel.self) private var model
    let session: WebSession
    let insets: EdgeInsets
    let goHome: () -> Void
    let switchSite: () -> Void

    var body: some View {
        ZStack(alignment: .top) {
            session.pageColor.animation(.easeOut(duration: 0.3), value: session.pageColor)
            WebSurface(session: session, isEdgeToEdge: isSideways).padding(.top, isSideways ? 0 : insets.top)

            if !session.isReady { WelcomeCover(site: session.site).transition(.opacity) }

            progress.padding(.top, insets.top).opacity(isSideways ? 0 : 1)

            TabStrip(session: session)
                .padding(.bottom, max(insets.bottom - 12, 12))
                .frame(maxHeight: .infinity, alignment: .bottom)

            Note(trigger: session.heldSwipes, symbol: "water.waves", text: "Just this reel. The feed stays closed.")
                .padding(.top, insets.top + 14)
            Note(trigger: session.skip, symbol: "forward.fill", text: skipText)
                .padding(.top, insets.top + 14)

            if !isSideways {
                Puck(session: session, insets: insets, goHome: goHome, switchSite: switchSite).transition(.opacity)
            }

            if let notice {
                NoticeView(notice: notice, goHome: goHome)
                    .transition(.opacity.combined(with: .scale(scale: 1.05)))
            }
        }
        .animation(.glide, value: notice?.title)
        .statusBarHidden(isSideways)
        .persistentSystemOverlays(isSideways ? .hidden : .automatic)
        .task {
            // Never hide a slow page for long.
            try? await Task.sleep(for: .seconds(7))
            session.uncover()
        }
    }

    /// Only a video may turn, so sideways always means a video.
    private var isSideways: Bool { insets.top < insets.leading }

    private var progress: some View {
        GeometryReader { space in
            Capsule()
                .fill(Palette.sun)
                .frame(width: space.size.width * session.progress, height: 3)
                .opacity(session.isLoading ? 1 : 0)
                .animation(.easeOut(duration: 0.25), value: session.progress)
                .animation(.easeOut(duration: 0.35), value: session.isLoading)
        }
        .frame(height: 3)
        .allowsHitTesting(false)
    }

    private var skipText: String {
        guard let skip = session.skip else { return "" }
        return "Skipped \(skip.seconds) s of \(skip.kind == "selfpromo" ? "self-promotion" : "sponsor")"
    }

    private var notice: Notice? {
        if model.isOutOfTime {
            Notice(symbol: "moon.stars.fill", title: "That’s today’s time", detail: "You’ve reached your \(model.dailyLimit) minutes.", action: "5 more minutes") {
                model.allowMore(minutes: 5)
            }
        } else if session.isLocked {
            Notice(symbol: "water.waves", title: "That was the one you came for", detail: "The next reels are part of the feed, so they stay closed.", action: "Go back") {
                session.leaveReel()
            }
        } else if let problem = session.problem {
            Notice(symbol: "wifi.slash", title: "\(session.site.name) didn’t load", detail: problem, action: "Try again") {
                session.reload()
            }
        } else {
            nil
        }
    }
}

/// The site's tabs as a native bar.
private struct TabStrip: View {
    let session: WebSession
    @Namespace private var space

    var body: some View {
        if !session.tabs.isEmpty, !session.isFull {
            HStack(spacing: 2) {
                ForEach(session.tabs) { tab in
                    let isActive = tab == session.activeTab
                    Button { withAnimation(.pop) { session.go(to: tab) } } label: {
                        Image(systemName: tab.symbol)
                            .symbolVariant(isActive && tab != .search ? .fill : .none)
                            .font(.system(size: 20, weight: isActive ? .bold : .medium))
                            .foregroundStyle(Palette.foam.opacity(isActive ? 1 : 0.72))
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .background {
                                if isActive {
                                    Capsule().fill(Palette.foam.opacity(0.16)).matchedGeometryEffect(id: "active", in: space)
                                }
                            }
                    }
                    .buttonStyle(PressStyle())
                    .accessibilityLabel(tab.name)
                    .accessibilityAddTraits(isActive ? .isSelected : [])
                }
            }
            .padding(5)
            .background(Palette.ink.opacity(0.5), in: .capsule)
            .glass(in: .capsule)
            .frame(maxWidth: CGFloat(session.tabs.count) * 78)
            .padding(.horizontal, 20)
            .offset(y: session.isBarTucked ? 130 : 0)
            .transition(.offset(y: 130))
            .sensoryFeedback(.selection, trigger: session.activeTab)
        }
    }
}

/// A short word at the top of the screen each time `trigger` changes.
private struct Note<Trigger: Equatable>: View {
    let trigger: Trigger
    let symbol: String
    let text: String
    @State private var isShown = false
    @State private var shows = 0

    var body: some View {
        Label(text, systemImage: symbol)
            .font(.footnote.weight(.semibold))
            .foregroundStyle(Palette.foam)
            .padding(.horizontal, 18)
            .frame(minHeight: 42)
            .background(Palette.ink.opacity(0.6), in: .capsule)
            .glass(in: .capsule)
            .offset(y: isShown ? 0 : -30)
            .opacity(isShown ? 1 : 0)
            .allowsHitTesting(false)
            .accessibilityHidden(!isShown)
            .sensoryFeedback(.impact(flexibility: .soft), trigger: trigger)
            .onChange(of: trigger) { shows += 1 }
            .task(id: shows) {
                guard shows > 0 else { return }
                withAnimation(.pop) { isShown = true }
                try? await Task.sleep(for: .seconds(1.8))
                guard !Task.isCancelled else { return }
                withAnimation(.glide) { isShown = false }
            }
    }
}

/// What a site shows while its first page is on the way.
private struct WelcomeCover: View {
    let site: Site
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var isBreathing = false

    var body: some View {
        ZStack {
            Palette.ink
            Image(systemName: site.symbol)
                .font(.system(size: 34, weight: .semibold))
                .foregroundStyle(Palette.ink)
                .frame(width: 92, height: 92)
                .background(site == .instagram ? Palette.sand : Palette.sun, in: .rect(cornerRadius: 28, style: .continuous))
                .scaleEffect(isBreathing ? 1.06 : 0.96)
                .animation(.easeInOut(duration: 1.1).repeatForever(autoreverses: true), value: isBreathing)
        }
        .onAppear { isBreathing = !reduceMotion }
        .accessibilityLabel("Loading \(site.name)")
    }
}

struct Notice {
    let symbol: String
    let title: String
    let detail: String
    let action: String
    let perform: () -> Void
}

private struct NoticeView: View {
    let notice: Notice
    let goHome: () -> Void

    var body: some View {
        VStack(spacing: 14) {
            Image(systemName: notice.symbol)
                .font(.system(size: 50))
                .foregroundStyle(Palette.sun)
                .symbolEffect(.pulse)
                .padding(.bottom, 8)
            Text(notice.title).font(.title2.weight(.bold))
            Text(notice.detail).font(.callout).opacity(0.75)
            VStack(spacing: 10) {
                Button(action: goHome) {
                    Text("Home")
                        .frame(maxWidth: .infinity, minHeight: 54)
                        .foregroundStyle(Palette.ink)
                        .background(Palette.foam, in: .capsule)
                }
                Button(action: notice.perform) {
                    Text(notice.action).frame(maxWidth: .infinity, minHeight: 54)
                }
            }
            .font(.body.weight(.semibold))
            .buttonStyle(PressStyle())
            .padding(.top, 22)
        }
        .multilineTextAlignment(.center)
        .foregroundStyle(Palette.foam)
        .frame(maxWidth: 340)
        .padding(30)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.ink)
    }
}
