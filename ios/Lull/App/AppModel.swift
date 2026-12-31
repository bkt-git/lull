import SwiftUI
import WebKit

@MainActor
@Observable
final class AppModel {
    /// The site on screen, or nil on the home screen.
    private(set) var current: Site?
    private(set) var sessions: [Site: WebSession] = [:]
    private(set) var ledger: Ledger
    var settings: FilterSettings { didSet { if settings != oldValue { save(settings, "settings") } } }
    /// Minutes a day, or 0 for no limit.
    var dailyLimit: Int { didSet { UserDefaults.standard.set(dailyLimit, forKey: "dailyLimit") } }

    @ObservationIgnored private var appliedSettings: FilterSettings
    @ObservationIgnored private var clock: Task<Void, Never>?

    init() {
        let settings: FilterSettings = Self.load("settings") ?? FilterSettings()
        var ledger: Ledger = Self.load("ledger") ?? Ledger()
        ledger.forget(before: .now.addingTimeInterval(-60 * 86_400))
        self.settings = settings
        self.appliedSettings = settings
        self.ledger = ledger
        self.dailyLimit = UserDefaults.standard.integer(forKey: "dailyLimit")
    }

    // MARK: Moving around

    var lastSite: Site { Site(rawValue: UserDefaults.standard.string(forKey: "lastSite") ?? "") ?? .instagram }

    /// Loads a site behind the home screen, so that opening it feels instant.
    func prepare(_ site: Site) {
        guard sessions[site] == nil else { return }
        let session = WebSession(site: site, settings: settings)
        session.onRemoved = { [weak self] in self?.record($0) }
        sessions[site] = session
        // Loads, but keeps quiet until it is opened.
        session.sleep()
    }

    func open(_ site: Site) {
        prepare(site)
        if let current, current != site { sessions[current]?.sleep() }
        sessions[site]?.wake()
        current = site
        UserDefaults.standard.set(site.rawValue, forKey: "lastSite")
    }

    /// Opens a link from another app. False when there is nothing in it for us.
    @discardableResult
    func open(link text: String) -> Bool {
        guard let link = Engine.link(in: text) else { return false }
        prepare(link.site)
        sessions[link.site]?.visit(link.url)
        open(link.site)
        return true
    }

    func goHome() {
        if let current { sessions[current]?.sleep() }
        current = nil
        saveLedger()
    }

    func applySettings() {
        guard settings != appliedSettings else { return }
        appliedSettings = settings
        sessions.values.forEach { $0.apply(settings) }
    }

    func signOutEverywhere() async {
        goHome()
        let store = WKWebsiteDataStore.default()
        await store.removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), modifiedSince: .distantPast)
        sessions = [:]
    }

    // MARK: Time and counts

    var today: Ledger.Day { ledger[.now] }
    var allowedSeconds: Int { (dailyLimit + today.extraMinutes) * 60 }
    var isOutOfTime: Bool { dailyLimit > 0 && today.totalSeconds >= allowedSeconds }

    /// How high the tide stands: 0 is a calm day, 1 is the limit (or an hour without one).
    var tide: Double {
        let full = dailyLimit > 0 ? allowedSeconds : 3600
        return min(Double(today.totalSeconds) / Double(max(full, 1)), 1)
    }

    func allowMore(minutes: Int) {
        // Counted from now, so that it is always worth the full amount.
        let usedMinutes = (today.totalSeconds + 59) / 60
        ledger[.now].extraMinutes = usedMinutes - dailyLimit + minutes
        saveLedger()
        if let current { sessions[current]?.wake() }
    }

    func sceneChanged(active: Bool) {
        clock?.cancel()
        clock = nil
        guard active else { return saveLedger() }
        clock = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard !Task.isCancelled else { return }
                self?.tick()
            }
        }
    }

    private func tick() {
        guard let current, !isOutOfTime else { return }
        ledger[.now].seconds[current.rawValue, default: 0] += 1
        if today.totalSeconds.isMultiple(of: 20) { saveLedger() }
        if isOutOfTime { sessions[current]?.sleep() }
    }

    private func record(_ counts: [String: Int]) {
        for (kind, n) in counts { ledger[.now].removed[kind, default: 0] += n }
    }

    // MARK: Storage

    private func saveLedger() { save(ledger, "ledger") }

    private func save(_ value: some Encodable, _ key: String) {
        UserDefaults.standard.set(try? JSONEncoder().encode(value), forKey: key)
    }

    private static func load<Value: Decodable>(_ key: String) -> Value? {
        UserDefaults.standard.data(forKey: key).flatMap { try? JSONDecoder().decode(Value.self, from: $0) }
    }
}
