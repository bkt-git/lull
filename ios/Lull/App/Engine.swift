import Foundation
import LullCore

/// Swift's side of the Rust engine. Every call is a pure function, so any thread may use it.
enum Engine {
    struct Bundle: Decodable {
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

    struct Link: Decodable, Equatable {
        let site: Site
        let url: URL
    }

    struct Failure: Error, CustomStringConvertible { let description: String }

    static func bundle(for site: Site, settings: FilterSettings) throws -> Bundle {
        try call(Request(op: "bundle", site: site, settings: settings))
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
