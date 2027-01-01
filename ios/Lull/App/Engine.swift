import Foundation
import LullCore

/// Swift's side of the Rust engine. Every call is a pure function, so any thread may use it.
enum Engine {
    struct Bundle: Decodable {
        let filtersVersion: Int
        let rules: String
        let rulesId: String
        let pageScript: String
        let guardScript: String
    }

    struct Decision: Decodable, Equatable {
        enum Action: String, Decodable { case allow, redirect, external, lock, block }
        let action: Action
        var url: String?
    }

    struct Segment: Codable, Equatable {
        let start, end: Double
        let kind: String
    }

    struct Link: Decodable, Equatable {
        let site: Site
        let url: URL
    }

    struct Failure: Error, CustomStringConvertible { let description: String }

    /// `pack` holds downloaded filters. The engine uses them if they are newer than its own.
    static func bundle(for site: Site, settings: FilterSettings, pack: String?) throws -> Bundle {
        try call(Request(op: "bundle", site: site, pack: pack, settings: settings))
    }

    static func version(ofPack pack: String) throws -> Int {
        try call(Request(op: "pack", pack: pack, settings: FilterSettings()))
    }

    static func sponsorQuery(video: String, settings: FilterSettings) -> URL? {
        (try? call(Request(op: "sponsorQuery", video: video, settings: settings)) as String).flatMap(URL.init(string:))
    }

    static func sponsorSegments(of video: String, in reply: String) -> [Segment] {
        (try? call(Request(op: "sponsorSegments", text: reply, video: video, settings: FilterSettings()))) ?? []
    }

    static func decide(_ url: URL, previous: URL?, settings: FilterSettings) -> Decision {
        let request = Request(op: "decide", url: url.absoluteString, previous: previous?.absoluteString, settings: settings)
        return (try? call(request)) ?? Decision(action: .allow)
    }

    /// An Instagram or YouTube link somewhere in `text`, without its tracking.
    static func link(in text: String) -> Link? {
        try? call(Request(op: "link", text: text, settings: FilterSettings()))
    }

    static func looksAIMade(_ texts: [String], settings: FilterSettings) -> [Bool] {
        (try? call(Request(op: "score", texts: texts, settings: settings))) ?? texts.map { _ in false }
    }

    private struct Request: Encodable {
        let op: String
        var site: Site?
        var url: String?
        var previous: String?
        var text: String?
        var video: String?
        var pack: String?
        var texts: [String]?
        let settings: FilterSettings
    }

    private struct Reply<Value: Decodable>: Decodable {
        let ok: Value?
        let error: String?
    }

    private static func call<Value: Decodable>(_ request: Request) throws -> Value {
        let body = String(decoding: try JSONEncoder().encode(request), as: UTF8.self)
        guard let raw = lull_call(body) else { throw Failure(description: "no reply") }
        defer { lull_free(raw) }
        let reply = try JSONDecoder().decode(Reply<Value>.self, from: Data(String(cString: raw).utf8))
        guard let value = reply.ok else { throw Failure(description: reply.error ?? "empty reply") }
        return value
    }
}
