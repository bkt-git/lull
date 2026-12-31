import Foundation

enum Site: String, Codable, CaseIterable, Identifiable {
    case instagram, youtube

    var id: String { rawValue }
    var name: String { self == .instagram ? "Instagram" : "YouTube" }
    var other: Site { self == .instagram ? .youtube : .instagram }
    var symbol: String { self == .instagram ? "camera.fill" : "play.fill" }
    var start: URL {
        #if DEBUG
        // Lets the build open any page for a screenshot.
        if let page = Self.testPage, page.site == self { return page.url }
        #endif
        return home
    }
    private var home: URL {
        URL(string: self == .instagram ? "https://www.instagram.com/" : "https://m.youtube.com/")!
    }

    #if DEBUG
    static let testPage: (site: Site, url: URL)? = {
        guard let url = ProcessInfo.processInfo.environment["LULL_PAGE"].flatMap(URL.init(string:)) else { return nil }
        return (url.host()?.contains("instagram") == true ? .instagram : .youtube, url)
    }()
    #endif
}

enum Strictness: String, Codable, CaseIterable, Identifiable {
    case labelled, balanced, strict

    var id: String { rawValue }
    var name: String {
        switch self {
        case .labelled: "Labelled"
        case .balanced: "Balanced"
        case .strict: "Strict"
        }
    }
}

/// Property names are shared with `Settings` in the Rust engine.
struct FilterSettings: Codable, Equatable {
    var hideAds = true
    var hideShortVideo = true
    var hideSuggested = true
    var hideExplore = true
    var hideStories = false
    var messagesOnly = false
    var hideComments = false
    var hideRelated = false
    var subscriptionsFirst = false
    var hideAi = true
    var aiStrictness = Strictness.balanced
    var grayscale = false
}
