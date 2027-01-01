import SwiftUI

struct HomeView: View {
    @Environment(AppModel.self) private var model
    @Binding var cards: [Site: CGRect]
    let insets: EdgeInsets
    let open: (Site) -> Void
    let openSettings: () -> Void

    @State private var showsWeek = false
    @State private var hasArrived = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("Lull").font(.title3.weight(.semibold))
                Spacer()
                Button(action: openSettings) {
                    Image(systemName: "slider.horizontal.3")
                        .font(.body.weight(.semibold))
                        .frame(width: 46, height: 46)
                        .glass(in: .circle)
                }
                .buttonStyle(PressStyle())
                .accessibilityLabel("Settings")
            }
            .arrive(hasArrived, order: 0)

            time.arrive(hasArrived, order: 1).padding(.top, 28)

            Spacer(minLength: 24)

            removed.arrive(hasArrived, order: 2).padding(.bottom, 18)

            if let version = model.newApp {
                Link(destination: Updates.sourcePage) {
                    Label("Lull \(version) is ready in AltStore", systemImage: "arrow.down.circle.fill")
                        .font(.footnote.weight(.semibold))
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .glass(in: .capsule)
                }
                .buttonStyle(PressStyle())
                .padding(.bottom, 12)
                .transition(.scale(scale: 0.92).combined(with: .opacity))
            }

            CopiedLink().arrive(hasArrived, order: 2)

            VStack(spacing: 12) {
                ForEach(Array(Site.allCases.enumerated()), id: \.element) { index, site in
                    SiteCard(site: site, seconds: model.today.seconds[site.rawValue] ?? 0) { open(site) }
                        .onGeometryChange(for: CGRect.self) { $0.frame(in: .named("home")) } action: { cards[site] = $0 }
                        .arrive(hasArrived, order: 3 + index)
                }
            }
        }
        .foregroundStyle(Palette.foam)
        .padding(.horizontal, 22)
        .frame(maxWidth: 560)
        .padding(.top, insets.top + 6)
        .padding(.bottom, max(insets.bottom, 20))
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        // Measured inside the view, so shrinking the whole home screen doesn't move the cards.
        .coordinateSpace(.named("home"))
        .onAppear { hasArrived = true }
    }

    private var time: some View {
        Button {
            withAnimation(.glide) { showsWeek.toggle() }
        } label: {
            VStack(alignment: .leading, spacing: 2) {
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    Text(model.today.totalSeconds / 60, format: .number)
                        .font(.system(size: showsWeek ? 56 : 104, weight: .bold).width(.expanded))
                        .contentTransition(.numericText())
                        .monospacedDigit()
                    Text("min").font(.title2.weight(.medium)).opacity(0.75)
                }
                Text(caption).font(.callout).opacity(0.75)
                if showsWeek {
                    WeekChart(week: model.ledger.week(endingOn: .now), limit: model.dailyLimit)
                        .frame(height: 150)
                        .padding(.top, 20)
                        .transition(.scale(scale: 0.9, anchor: .topLeading).combined(with: .opacity))
                }
            }
        }
        .buttonStyle(PressStyle())
        .sensoryFeedback(.selection, trigger: showsWeek)
        .accessibilityHint(showsWeek ? "Hides the week" : "Shows the week")
    }

    private var caption: String {
        guard model.dailyLimit > 0 else { return "today" }
        let left = max(model.allowedSeconds - model.today.totalSeconds, 0)
        return left == 0 ? "today. That’s your limit." : "today, \((left + 59) / 60) left"
    }

    @ViewBuilder
    private var removed: some View {
        let parts = [("ads", "ads"), ("shorts", "Shorts and Reels"), ("ai", "AI posts"), ("suggested", "suggestions"), ("sponsor", "sponsor breaks")]
            .compactMap { key, name in model.today.removed[key].map { "\($0) \(name)" } }
        if !parts.isEmpty {
            Text("Kept out today: \(parts.formatted(.list(type: .and)))")
                .font(.footnote)
                .opacity(0.8)
                .contentTransition(.numericText())
        }
    }
}

/// Offers to open a link that was copied in another app. iOS only tells us that there is one;
/// what it says stays private until Paste is tapped.
private struct CopiedLink: View {
    @Environment(AppModel.self) private var model
    @Environment(\.scenePhase) private var phase
    @State private var isOffered = false
    @State private var isUnknown = false

    var body: some View {
        ZStack {
            if isOffered {
                HStack {
                    Label(isUnknown ? "Not an Instagram or YouTube link" : "Open the link you copied", systemImage: "link")
                        .font(.footnote.weight(.medium))
                    Spacer()
                    if !isUnknown {
                        PasteButton(payloadType: String.self) { texts in
                            Task { @MainActor in
                                let isOpened = withAnimation(.glide) { model.open(link: texts.joined(separator: " ")) }
                                withAnimation(.glide) {
                                    if isOpened { isOffered = false } else { isUnknown = true }
                                }
                            }
                        }
                        .buttonBorderShape(.capsule)
                    }
                }
                .padding(.leading, 18)
                .padding(.trailing, 8)
                .frame(minHeight: 52)
                .glass(in: .capsule)
                .padding(.bottom, 12)
                .transition(.scale(scale: 0.92).combined(with: .opacity))
            }
        }
        .task(id: phase) {
            guard phase == .active else { return }
            let count = UIPasteboard.general.changeCount
            guard count != UserDefaults.standard.integer(forKey: "seenPasteboard") else { return }
            UserDefaults.standard.set(count, forKey: "seenPasteboard")
            let found = try? await UIPasteboard.general.detectedPatterns(for: [\.probableWebURL])
            withAnimation(.glide) {
                isOffered = found?.isEmpty == false
                isUnknown = false
            }
        }
    }
}

private struct SiteCard: View {
    let site: Site
    let seconds: Int
    let action: () -> Void

    private var usage: String {
        switch seconds {
        case 0: "Not opened today"
        case ..<60: "Under a minute today"
        default: "\(seconds / 60) min today"
        }
    }

    var body: some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Image(systemName: site.symbol)
                    .font(.title3.weight(.semibold))
                    .foregroundStyle(Palette.ink)
                    .frame(width: 50, height: 50)
                    .background(site == .instagram ? Palette.sand : Palette.sun, in: .rect(cornerRadius: 16, style: .continuous))
                VStack(alignment: .leading, spacing: 2) {
                    Text(site.name).font(.title3.weight(.semibold))
                    Text(usage).font(.footnote).opacity(0.7)
                }
                Spacer()
                Image(systemName: "arrow.up.right").font(.body.weight(.semibold)).opacity(0.6)
            }
            .padding(16)
            .frame(maxWidth: .infinity, minHeight: 84)
            .glass(in: .rect(cornerRadius: 28, style: .continuous))
        }
        .buttonStyle(PressStyle())
    }
}

private struct WeekChart: View {
    let week: [(date: Date, day: Ledger.Day)]
    let limit: Int
    @State private var hasGrown = false

    var body: some View {
        let most = max(week.map(\.day.totalSeconds).max() ?? 0, limit * 60, 60)
        HStack(alignment: .bottom, spacing: 10) {
            ForEach(Array(week.enumerated()), id: \.offset) { index, entry in
                let share = Double(entry.day.totalSeconds) / Double(most)
                let isOver = limit > 0 && entry.day.totalSeconds > limit * 60
                VStack(spacing: 8) {
                    GeometryReader { space in
                        RoundedRectangle(cornerRadius: 7, style: .continuous)
                            .fill(isOver ? Palette.sun : Palette.foam.opacity(index == 6 ? 1 : 0.5))
                            .frame(height: max(space.size.height * (hasGrown ? share : 0), 5))
                            .frame(maxHeight: .infinity, alignment: .bottom)
                    }
                    Text(entry.date, format: .dateTime.weekday(.narrow)).font(.caption2.weight(.medium)).opacity(0.7)
                }
                .animation(.glide.delay(Double(index) * 0.035), value: hasGrown)
                .accessibilityElement()
                .accessibilityLabel(Text(entry.date, format: .dateTime.weekday(.wide)))
                .accessibilityValue("\(entry.day.totalSeconds / 60) minutes")
            }
        }
        .onAppear { hasGrown = true }
    }
}

private extension View {
    /// Rises into place once, one row after another.
    func arrive(_ hasArrived: Bool, order: Int) -> some View {
        offset(y: hasArrived ? 0 : 26)
            .opacity(hasArrived ? 1 : 0)
            .animation(.glide.delay(0.05 + Double(order) * 0.06), value: hasArrived)
    }
}
