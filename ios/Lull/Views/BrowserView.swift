import SwiftUI

struct BrowserView: View {
    @Environment(AppModel.self) private var model
    let session: WebSession
    let insets: EdgeInsets
    let goHome: () -> Void
    let switchSite: () -> Void

    var body: some View {
        ZStack(alignment: .top) {
            Palette.ink
            WebSurface(session: session).padding(.top, insets.top)

            progress.padding(.top, insets.top)

            Puck(session: session, insets: insets, goHome: goHome, switchSite: switchSite)

            if let notice {
                NoticeView(notice: notice, goHome: goHome)
                    .transition(.opacity.combined(with: .scale(scale: 1.05)))
            }
        }
        .animation(.glide, value: notice?.title)
    }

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
