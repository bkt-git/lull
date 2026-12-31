import Foundation

/// What happened on each day. Stays on the phone.
struct Ledger: Codable, Equatable {
    struct Day: Codable, Equatable {
        var seconds: [String: Int] = [:]
        var removed: [String: Int] = [:]
        var extraMinutes = 0

        var totalSeconds: Int { seconds.values.reduce(0, +) }
        var totalRemoved: Int { removed.values.reduce(0, +) }
    }

    private(set) var days: [String: Day] = [:]

    static func key(_ date: Date, calendar: Calendar = .current) -> String {
        let c = calendar.dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
    }

    subscript(date: Date) -> Day {
        get { days[Self.key(date)] ?? Day() }
        set { days[Self.key(date)] = newValue }
    }

    /// The last seven days, oldest first.
    func week(endingOn today: Date, calendar: Calendar = .current) -> [(date: Date, day: Day)] {
        (0..<7).reversed().compactMap { back in
            calendar.date(byAdding: .day, value: -back, to: today).map { ($0, self[$0]) }
        }
    }

    mutating func forget(before date: Date) {
        let oldest = Self.key(date)
        days = days.filter { $0.key >= oldest }
    }
}
