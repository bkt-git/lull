import SwiftUI
import WebKit

/// One site, kept alive while the app runs. Owns the web view and applies the engine's decisions.
@MainActor
@Observable
final class WebSession: NSObject {
    struct Skip: Equatable {
        let id = UUID()
        let kind: String
        let seconds: Int
    }

    let site: Site
    private(set) var progress = 0.0
    private(set) var isLoading = false
    private(set) var canGoBack = false
    /// A second reel was opened in a row.
    private(set) var isLocked = false
    private(set) var problem: String?
    /// Covers the page until it has something to show.
    private(set) var isReady = false
    /// The site's own tabs, drawn by the app. Empty where the site shows none, such as inside a chat.
    private(set) var tabs: [Tab] = []
    private(set) var activeTab: Tab?
    private(set) var isBarTucked = false
    /// Goes up each time a swipe to the next reel is held back.
    private(set) var heldSwipes = 0
    /// The part of a video that was skipped last.
    private(set) var skip: Skip?
    /// The phone is turned sideways and the video has the whole screen.
    private(set) var isFull = false
    private(set) var isWatching = false
    private(set) var pageColor = Palette.ink

    @ObservationIgnored let webView: WKWebView
    @ObservationIgnored var onRemoved: ([String: Int]) -> Void = { _ in }
    @ObservationIgnored private var settings: FilterSettings
    @ObservationIgnored private var observers: [NSKeyValueObservation] = []
    @ObservationIgnored private var shown: URL?
    @ObservationIgnored private var first: URL?
    @ObservationIgnored private var hasFilters = false
    @ObservationIgnored private var lastOffset = 0.0
    @ObservationIgnored private var beforeReel: URL?
    @ObservationIgnored private var isAwake = false
    @ObservationIgnored private var waiting: (settings: FilterSettings, pack: String?)?
    @ObservationIgnored private var filterTask: Task<Void, Never>?

    /// Our scripts live here, out of the page's reach.
    private static let world = WKContentWorld.world(name: "Lull")

    init(site: Site, settings: FilterSettings, pack: String?) {
        self.site = site
        self.settings = settings

        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default()
        config.allowsInlineMediaPlayback = true
        config.allowsPictureInPictureMediaPlayback = true
        config.mediaTypesRequiringUserActionForPlayback = []
        config.preferences.isElementFullscreenEnabled = true
        config.applicationNameForUserAgent = "Version/\(UIDevice.current.systemVersion) Mobile/15E148 Safari/604.1"
        webView = WKWebView(frame: .zero, configuration: config)
        super.init()

        config.userContentController.addScriptMessageHandler(MessageBridge(self), contentWorld: Self.world, name: "lull")
        webView.navigationDelegate = self
        webView.uiDelegate = self
        webView.allowsBackForwardNavigationGestures = true
        webView.allowsLinkPreview = false
        webView.scrollView.showsVerticalScrollIndicator = false
        webView.scrollView.showsHorizontalScrollIndicator = false
        webView.isOpaque = false
        webView.backgroundColor = .clear

        let refresh = UIRefreshControl()
        refresh.addAction(UIAction { [weak self] _ in self?.reload() }, for: .valueChanged)
        webView.scrollView.refreshControl = refresh

        observe()
        apply(settings, pack: pack)
    }

    private func observe() {
        // WebKit reports these on the main thread. The address also changes for in-page navigation.
        observers = [
            webView.observe(\.estimatedProgress) { [weak self] view, _ in
                MainActor.assumeIsolated { self?.progress = view.estimatedProgress }
            },
            webView.observe(\.isLoading) { [weak self] view, _ in
                MainActor.assumeIsolated {
                    self?.isLoading = view.isLoading
                    if !view.isLoading { view.scrollView.refreshControl?.endRefreshing() }
                }
            },
            webView.observe(\.canGoBack) { [weak self] view, _ in
                MainActor.assumeIsolated { self?.canGoBack = view.canGoBack }
            },
            webView.observe(\.url) { [weak self] view, _ in
                MainActor.assumeIsolated { self?.addressChanged(to: view.url) }
            },
            webView.scrollView.observe(\.contentOffset) { [weak self] view, _ in
                MainActor.assumeIsolated { self?.scrolled(view) }
            },
        ]
    }

    /// The bar tucks itself away while reading down and returns on the way up.
    private func scrolled(_ view: UIScrollView) {
        let offset = Double(view.contentOffset.y + view.adjustedContentInset.top)
        let end = Double(view.contentSize.height - view.bounds.height)
        let step = offset - lastOffset
        guard abs(step) > 6 else { return }
        lastOffset = offset
        guard view.isDragging || view.isDecelerating || offset <= 0 else { return }
        // Bouncing at either end is not reading.
        let tucked = offset > 80 && (step > 0 || offset > end)
        if tucked != isBarTucked { withAnimation(.glide) { isBarTucked = tucked } }
    }

    // MARK: Filters

    /// Installs the filters for `settings`, then loads the page again so that they take hold.
    func apply(_ settings: FilterSettings, pack: String?) {
        self.settings = settings
        waiting = nil
        filterTask?.cancel()
        filterTask = Task { [site] in
            let bundle = try? await Task.detached { try Engine.bundle(for: site, settings: settings, pack: pack) }.value
            let rules = await Self.compile(bundle)
            guard !Task.isCancelled else { return }

            let controller = webView.configuration.userContentController
            controller.removeAllUserScripts()
            controller.removeAllContentRuleLists()
            if let rules { controller.add(rules) }
            if let bundle {
                controller.addUserScript(WKUserScript(source: bundle.pageScript, injectionTime: .atDocumentStart, forMainFrameOnly: true, in: .page))
                controller.addUserScript(WKUserScript(source: bundle.guardScript, injectionTime: .atDocumentStart, forMainFrameOnly: true, in: Self.world))
            }
            hasFilters = true
            load(first ?? shown ?? site.start)
            first = nil
        }
    }

    /// Waits until the page is out of sight.
    func applyLater(_ settings: FilterSettings, pack: String?) { waiting = (settings, pack) }

    private static func compile(_ bundle: Engine.Bundle?) async -> WKContentRuleList? {
        guard let bundle, let store = WKContentRuleListStore.default() else { return nil }
        if let ready = try? await store.contentRuleList(forIdentifier: bundle.rulesId) { return ready }
        return try? await store.compileContentRuleList(forIdentifier: bundle.rulesId, encodedContentRuleList: bundle.rules)
    }

    // MARK: Moving around

    private func load(_ url: URL) {
        problem = nil
        webView.load(URLRequest(url: url))
    }

    /// Goes straight to a page that was opened from outside.
    func visit(_ url: URL) {
        isLocked = false
        shown = nil
        beforeReel = nil
        isReady = false
        // Nothing may load before the filters are in place.
        if hasFilters { load(url) } else { first = url }
    }

    /// Presses the site's own button, so the page changes without loading again.
    func go(to tab: Tab) {
        if tab != activeTab { dissolve() }
        activeTab = tab
        isBarTucked = false
        webView.callAsyncJavaScript("return lullGo(tab)", arguments: ["tab": tab.rawValue], in: nil, in: Self.world)
    }

    /// Fades from a picture of the old page to the new one.
    private func dissolve() {
        guard !UIAccessibility.isReduceMotionEnabled, let picture = webView.snapshotView(afterScreenUpdates: false) else { return }
        webView.addSubview(picture)
        UIView.animate(withDuration: 0.28, delay: 0.09, options: [.curveEaseOut, .allowUserInteraction]) {
            picture.alpha = 0
            picture.transform = CGAffineTransform(scaleX: 1.025, y: 1.025)
        } completion: { _ in
            picture.removeFromSuperview()
        }
    }

    /// The page's structure, without any words or names, for fixing filters.
    func outline() async -> String? {
        try? await webView.callAsyncJavaScript("return lullOutline()", contentWorld: Self.world) as? String
    }

    func goBack() { webView.goBack() }

    func reload() {
        problem = nil
        if webView.url == nil { load(shown ?? site.start) } else { webView.reload() }
    }

    func leaveReel() {
        isLocked = false
        shown = nil
        load(beforeReel ?? site.start)
    }

    func uncover() { isReady = true }

    func wake() {
        isAwake = true
        Orientation.allowSideways(isWatching)
        Task { await webView.setAllMediaPlaybackSuspended(false) }
    }

    func sleep() {
        isAwake = false
        // Also stops anything that would start by itself while the page is out of sight.
        Task { await webView.setAllMediaPlaybackSuspended(true) }
        Orientation.allowSideways(false)
        if let waiting { apply(waiting.settings, pack: waiting.pack) }
    }

    /// The app is leaving the screen. iOS stops the video at that moment, so the page is told to go on,
    /// twice, because the stop comes at no fixed time.
    func keepPlaying() {
        guard isAwake, isWatching else { return }
        var work = UIBackgroundTaskIdentifier.invalid
        let finish = {
            UIApplication.shared.endBackgroundTask(work)
            work = .invalid
        }
        work = UIApplication.shared.beginBackgroundTask(withName: "Keep playing") { finish() }
        Task {
            for wait in [150, 900] {
                try? await Task.sleep(for: .milliseconds(wait))
                _ = try? await webView.callAsyncJavaScript("lullKeepPlaying()", contentWorld: Self.world)
            }
            finish()
        }
    }

    private func lock() {
        guard !isLocked else { return }
        isLocked = true
        Task { await webView.pauseAllMediaPlayback() }
    }

    private func addressChanged(to url: URL?) {
        guard let url, url != shown, !isLocked else { return }
        let decision = Engine.decide(url, previous: shown, settings: settings)
        switch decision.action {
        case .lock:
            lock()
        case .redirect:
            // `replace` keeps the page we are avoiding out of the back list.
            guard let target = decision.url else { return }
            webView.callAsyncJavaScript("location.replace(url)", arguments: ["url": target], in: nil, in: Self.world)
        case .allow, .external, .block:
            shown = url
            if !url.path.contains("/reel") { beforeReel = url }
        }
    }

    // MARK: Messages from guard.js

    fileprivate func receive(_ body: Any) async -> Any? {
        guard let message = body as? [String: Any] else { return nil }
        switch message["type"] as? String {
        case "removed":
            if let counts = message["counts"] as? [String: Int] { onRemoved(counts) }
        case "reelEnd":
            lock()
        case "reelEdge":
            heldSwipes += 1
        case "watch":
            isWatching = message["on"] as? Bool ?? false
            if isAwake { Orientation.allowSideways(isWatching) }
        case "full":
            isFull = message["on"] as? Bool ?? false
        case "segments":
            guard let video = message["video"] as? String else { return nil }
            return await Sponsors.segments(of: video, settings: settings).map { ["start": $0.start, "end": $0.end, "kind": $0.kind] as [String: Any] }
        case "skipped":
            skip = Skip(kind: message["kind"] as? String ?? "", seconds: message["seconds"] as? Int ?? 0)
        case "bar":
            let tabs = (message["tabs"] as? [String] ?? []).compactMap(Tab.init(rawValue:))
            let active = (message["active"] as? String).flatMap(Tab.init(rawValue:))
            withAnimation(.glide) {
                self.tabs = Tab.allCases.filter(tabs.contains)
                activeTab = active
                if tabs.isEmpty { isBarTucked = false }
            }
        case "color":
            guard let rgb = message["rgb"] as? [Double], rgb.count == 3 else { return nil }
            pageColor = Color(red: rgb[0] / 255, green: rgb[1] / 255, blue: rgb[2] / 255)
        case "ready":
            withAnimation(.easeOut(duration: 0.4)) { isReady = true }
        case "score":
            guard let texts = message["texts"] as? [String] else { return nil }
            let settings = settings
            return await Task.detached { Engine.looksAIMade(texts, settings: settings) }.value
        default:
            break
        }
        return nil
    }
}

/// In the order they appear in the bar.
enum Tab: String, CaseIterable, Identifiable {
    case home, search, create, subscriptions, messages, profile, you

    var id: String { rawValue }
    var name: String { self == .messages ? "Messages" : rawValue.capitalized }
    var symbol: String {
        switch self {
        case .home: "house"
        case .search: "magnifyingglass"
        case .create: "plus.app"
        case .subscriptions: "play.square.stack"
        case .messages: "paperplane"
        case .profile, .you: "person.crop.circle"
        }
    }
}

/// WebKit holds on to its message handler for good; this keeps it from holding the session too.
private final class MessageBridge: NSObject, WKScriptMessageHandlerWithReply {
    private weak var session: WebSession?

    init(_ session: WebSession) { self.session = session }

    func userContentController(
        _ controller: WKUserContentController,
        didReceive message: WKScriptMessage,
        replyHandler: @escaping @MainActor @Sendable (Any?, String?) -> Void
    ) {
        let body = message.body
        Task { @MainActor in
            replyHandler(await session?.receive(body) ?? NSNull(), nil)
        }
    }
}

extension WebSession: WKNavigationDelegate, WKUIDelegate {
    func webView(_ webView: WKWebView, decidePolicyFor action: WKNavigationAction) async -> WKNavigationActionPolicy {
        // Frames inside a page belong to the page; only whole-page moves are ours to judge.
        guard action.targetFrame?.isMainFrame ?? true, let url = action.request.url else { return .allow }
        let decision = Engine.decide(url, previous: shown, settings: settings)
        switch decision.action {
        case .allow:
            return .allow
        case .lock:
            lock()
        case .redirect:
            if let target = decision.url.flatMap(URL.init(string:)) { load(target) }
        case .external:
            if isAwake, let target = decision.url.flatMap(URL.init(string:)) { await UIApplication.shared.open(target) }
        case .block:
            break
        }
        return .cancel
    }

    func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
        let error = error as NSError
        // Cancelled by us or by a newer page: nothing went wrong.
        let harmless = (error.domain == NSURLErrorDomain && error.code == NSURLErrorCancelled) || error.domain == "WebKitErrorDomain"
        if !harmless {
            problem = error.localizedDescription
            isReady = true
        }
    }

    func webViewWebContentProcessDidTerminate(_ webView: WKWebView) {
        webView.reload()
    }

    /// Links that ask for a new window open in this one.
    func webView(
        _ webView: WKWebView,
        createWebViewWith configuration: WKWebViewConfiguration,
        for action: WKNavigationAction,
        windowFeatures: WKWindowFeatures
    ) -> WKWebView? {
        webView.load(action.request)
        return nil
    }
}

struct WebSurface: UIViewRepresentable {
    let session: WebSession
    /// The page reaches every edge, for a video on a phone that is turned sideways.
    let isEdgeToEdge: Bool

    func makeUIView(context: Context) -> WKWebView { session.webView }
    func updateUIView(_ view: WKWebView, context: Context) {
        view.scrollView.contentInsetAdjustmentBehavior = isEdgeToEdge ? .never : .automatic
        view.scrollView.bounces = !isEdgeToEdge
    }
}

#if DEBUG
extension WebSession {
    func showSidewaysSample() async {
        try? await Task.sleep(for: .seconds(2))
        webView.loadHTMLString("""
        <meta name=viewport content="width=device-width, viewport-fit=cover"><body style="margin:0;background:#0f0f0f">
        <ytm-mobile-topbar-renderer style="position:fixed;top:0;width:100%;height:48px;background:#300">header</ytm-mobile-topbar-renderer>
        <div class=player-container style="position:fixed;top:48px;width:100%;height:220px"><div><div id=movie_player style="height:220px">
        <video style="position:absolute;width:300px;height:200px;background:#257"></video></div></div></div>
        """, baseURL: URL(string: "https://m.youtube.com/watch?v=abcdefghijk"))
        try? await Task.sleep(for: .seconds(2))
        for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
            scene.requestGeometryUpdate(.iOS(interfaceOrientations: .landscapeRight))
        }
    }
}
#endif
