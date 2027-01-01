import Foundation

/// Fetches newer filters, and finds out about newer versions of the app. Both come from the
/// project's own releases on GitHub; nothing about the person or their accounts is sent.
enum Updates {
    private static let releases = URL(string: "https://github.com/bkt-git/lull/releases/")!
    static let sourcePage = URL(string: "altstore://source?url=https://github.com/bkt-git/lull/releases/latest/download/altstore.json")!

    private static var file: URL { .applicationSupportDirectory.appending(path: "filters.json") }

    /// The filters that were downloaded last, if any. The engine decides whether they are of use.
    static func storedFilters() -> String? { try? String(contentsOf: file, encoding: .utf8) }

    /// Returns new filters, or nil when the ones in use are the newest.
    static func fetchFilters(newerThan version: Int) async throws -> String? {
        let data = try await get("download/filters/filters.json")
        let text = String(decoding: data, as: UTF8.self)
        guard try Engine.version(ofPack: text) > version else { return nil }
        try FileManager.default.createDirectory(at: .applicationSupportDirectory, withIntermediateDirectories: true)
        try data.write(to: file, options: .atomic)
        return text
    }

    /// The number of a newer app, or nil.
    static func newerApp() async throws -> String? {
        struct Source: Decodable {
            struct App: Decodable { let versions: [Version] }
            struct Version: Decodable { let version: String }
            let apps: [App]
        }
        let source = try JSONDecoder().decode(Source.self, from: try await get("latest/download/altstore.json"))
        let newest = source.apps.first?.versions.first?.version
        return newest.flatMap { $0.compare(current, options: .numeric) == .orderedDescending ? $0 : nil }
    }

    static var current: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0" }

    private static func get(_ path: String) async throws -> Data {
        var request = URLRequest(url: releases.appending(path: path), cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        request.httpShouldHandleCookies = false
        let (data, response) = try await URLSession.shared.data(for: request)
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
        return data
    }
}

/// Which parts of a video to skip. Asks SponsorBlock with a fragment of the video's fingerprint.
enum Sponsors {
    static func segments(of video: String, settings: FilterSettings) async -> [Engine.Segment] {
        guard let url = Engine.sponsorQuery(video: video, settings: settings) else { return [] }
        var request = URLRequest(url: url, timeoutInterval: 12)
        request.httpShouldHandleCookies = false
        guard let (data, response) = try? await URLSession.shared.data(for: request),
              (response as? HTTPURLResponse)?.statusCode == 200 else { return [] }
        return Engine.sponsorSegments(of: video, in: String(decoding: data, as: UTF8.self))
    }
}
