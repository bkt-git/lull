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

    private(set) var filtersVersion = 0
    private(set) var newApp: String?
    private(set) var isChecking = false

    @ObservationIgnored private var pack = Updates.storedFilters()
    @ObservationIgnored private var appliedSettings: FilterSettings
    @ObservationIgnored private var clock: Task<Void, Never>?

    init() {
        let saved = UserDefaults.standard.data(forKey: "settings")
        let settings = saved.flatMap { try? FilterSettings(saved: $0) } ?? FilterSettings()
        var ledger: Ledger = Self.load("ledger") ?? Ledger()
        ledger.forget(before: .now.addingTimeInterval(-60 * 86_400))
        self.settings = settings
        self.appliedSettings = settings
        self.ledger = ledger
        self.dailyLimit = UserDefaults.standard.integer(forKey: "dailyLimit")
        self.filtersVersion = (try? Engine.bundle(for: .youtube, settings: settings, pack: pack))?.filtersVersion ?? 0
    }

    // MARK: Moving around

    var lastSite: Site { Site(rawValue: UserDefaults.standard.string(forKey: "lastSite") ?? "") ?? .instagram }

    /// Loads a site behind the home screen, so that opening it feels instant.
    func prepare(_ site: Site) {
        guard sessions[site] == nil else { return }
        let session = WebSession(site: site, settings: settings, pack: pack)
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
        sessions.values.forEach { $0.apply(settings, pack: pack) }
    }

    // MARK: Updates

    /// Looks for new filters and a new app, at most every six hours unless asked.
    func checkForUpdates(now: Bool = false) async {
        let last = UserDefaults.standard.double(forKey: "lastUpdateCheck")
        guard !isChecking, now || Date.now.timeIntervalSince1970 - last > 6 * 3600 else { return }
        isChecking = true
        defer { isChecking = false }
        do {
            if let text = try await Updates.fetchFilters(newerThan: filtersVersion) {
                pack = text
                filtersVersion = (try? Engine.version(ofPack: text)) ?? filtersVersion
                // A page somebody is looking at is left alone: it gets them next time.
                for (site, session) in sessions where site != current { session.apply(settings, pack: text) }
                if let current { sessions[current]?.applyLater(settings, pack: text) }
            }
            newApp = try await Updates.newerApp()
            UserDefaults.standard.set(Date.now.timeIntervalSince1970, forKey: "lastUpdateCheck")
        } catch {
            // No connection, or nothing published yet. The filters in use stay.
        }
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

    func sceneChanged(to phase: ScenePhase) {
        clock?.cancel()
        clock = nil
        if phase == .background, current == .youtube, settings.backgroundPlay, !isOutOfTime {
            sessions[.youtube]?.keepPlaying()
        }
        guard phase == .active else { return saveLedger() }
        Task { await checkForUpdates() }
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

#if DEBUG
extension AppModel {
    /// An invented day, for the pictures in the README.
    func showSampleDay() {
        for (back, minutes) in [38, 22, 47, 15, 30, 9].enumerated() {
            ledger[.now.addingTimeInterval(-86_400 * Double(back + 1))].seconds = ["instagram": minutes * 60]
        }
        ledger[.now] = Ledger.Day(seconds: ["instagram": 11 * 60, "youtube": 16 * 60], removed: ["ads": 34, "shorts": 21, "ai": 6], extraMinutes: 0)
    }
}
#endif
