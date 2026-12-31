import SwiftUI
import WebKit

/// One site, kept alive while the app runs. Owns the web view and applies the engine's decisions.
@MainActor
@Observable
final class WebSession: NSObject {
    let site: Site
    private(set) var progress = 0.0
    private(set) var isLoading = false
    private(set) var canGoBack = false
    /// A second reel was opened in a row.
    private(set) var isLocked = false
    private(set) var problem: String?

    @ObservationIgnored let webView: WKWebView
    @ObservationIgnored var onRemoved: ([String: Int]) -> Void = { _ in }
    @ObservationIgnored private var settings: FilterSettings
    @ObservationIgnored private var observers: [NSKeyValueObservation] = []
    @ObservationIgnored private var shown: URL?
    @ObservationIgnored private var beforeReel: URL?
    @ObservationIgnored private var isAwake = false
    @ObservationIgnored private var filterTask: Task<Void, Never>?

    /// Our scripts live here, out of the page's reach.
    private static let world = WKContentWorld.world(name: "Lull")

    init(site: Site, settings: FilterSettings) {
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
        webView.isOpaque = false
        webView.backgroundColor = .clear

        let refresh = UIRefreshControl()
        refresh.addAction(UIAction { [weak self] _ in self?.reload() }, for: .valueChanged)
        webView.scrollView.refreshControl = refresh

        observe()
        apply(settings)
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
        ]
    }

    // MARK: Filters

    /// Installs the filters for `settings`, then loads the page again so that they take hold.
    func apply(_ settings: FilterSettings) {
        self.settings = settings
        filterTask?.cancel()
        filterTask = Task { [site] in
            let bundle = try? await Task.detached { try Engine.bundle(for: site, settings: settings) }.value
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
            load(shown ?? site.start)
        }
    }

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

    func wake() { isAwake = true }

    func sleep() {
        isAwake = false
        Task { await webView.pauseAllMediaPlayback() }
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
        if !harmless { problem = error.localizedDescription }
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

    func makeUIView(context: Context) -> WKWebView { session.webView }
    func updateUIView(_ view: WKWebView, context: Context) {}
}
