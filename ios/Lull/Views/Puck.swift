import SwiftUI

/// The one floating control over a page. Drag it anywhere: it settles on the nearer side.
/// Tap it and the controls fan out.
struct Puck: View {
    let session: WebSession
    let insets: EdgeInsets
    let goHome: () -> Void
    let switchSite: () -> Void

    @AppStorage("puckOnLeft") private var isOnLeft = false
    @AppStorage("puckHeight") private var height = 0.66
    @State private var drag = CGSize.zero
    @State private var isOpen = false

    private let size: CGFloat = 52
    private let gap: CGFloat = 10

    private struct Item: Identifiable {
        let id: String
        let symbol: String
        var isEnabled = true
        let action: () -> Void
    }

    private var items: [Item] {
        [
            Item(id: "Home", symbol: "house.fill", action: goHome),
            Item(id: "Open \(session.site.other.name)", symbol: session.site.other.symbol, action: switchSite),
            Item(id: "Reload", symbol: "arrow.clockwise", action: session.reload),
            Item(id: "Back", symbol: "chevron.left", isEnabled: session.canGoBack, action: session.goBack),
        ]
    }

    var body: some View {
        GeometryReader { space in
            let step = size + gap
            let fan = CGFloat(items.count) * step
            let top = insets.top + size
            let bottom = max(space.size.height - insets.bottom - 130, top + 1)
            let restingY = top + (bottom - top) * CGFloat(height)
            // Opens upwards, unless there is no room for it there.
            let direction: CGFloat = restingY - fan > insets.top ? -1 : 1
            let edge = 12 + size / 2
            let x = isOnLeft ? edge : space.size.width - edge

            ZStack {
                if isOpen {
                    Color.black.opacity(0.28)
                        .contentShape(.rect)
                        .onTapGesture { toggle() }
                        .transition(.opacity)
                        .accessibilityHidden(true)
                }

                ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                    Button {
                        toggle()
                        item.action()
                    } label: {
                        face(item.symbol).opacity(item.isEnabled ? 1 : 0.4)
                    }
                    .buttonStyle(PressStyle())
                    .disabled(!item.isEnabled)
                    .accessibilityLabel(item.id)
                    .scaleEffect(isOpen ? 1 : 0.3)
                    .opacity(isOpen ? 1 : 0)
                    .position(x: x, y: isOpen ? restingY + direction * CGFloat(index + 1) * step : restingY)
                    .animation(.pop.delay(isOpen ? Double(index) * 0.035 : 0), value: isOpen)
                    .allowsHitTesting(isOpen)
                    .accessibilityHidden(!isOpen)
                }

                face(isOpen ? "xmark" : "water.waves")
                    .contentTransition(.symbolEffect(.replace))
                    .contentShape(.circle)
                    .scaleEffect(drag == .zero ? 1 : 1.14)
                    .onTapGesture { toggle() }
                    .gesture(
                        DragGesture(minimumDistance: 6)
                            .onChanged { value in
                                isOpen = false
                                withAnimation(.interactiveSpring) { drag = value.translation }
                            }
                            .onEnded { value in
                                // Where a flick would carry it, not just where it was let go.
                                let endX = x + value.predictedEndTranslation.width
                                let endY = restingY + value.predictedEndTranslation.height
                                withAnimation(.pop) {
                                    isOnLeft = endX < space.size.width / 2
                                    height = Double(min(max((endY - top) / (bottom - top), 0), 1))
                                    drag = .zero
                                }
                            }
                    )
                    .accessibilityLabel(isOpen ? "Close controls" : "Controls")
                    .accessibilityAddTraits(.isButton)
                    .accessibilityAction { toggle() }
                    .position(x: x + drag.width, y: restingY + drag.height)
            }
        }
        .sensoryFeedback(.impact(weight: .light), trigger: isOpen)
        .sensoryFeedback(.selection, trigger: isOnLeft)
    }

    private func toggle() {
        withAnimation(.pop) { isOpen.toggle() }
    }

    private func face(_ symbol: String) -> some View {
        Image(systemName: symbol)
            .font(.system(size: 18, weight: .semibold))
            .foregroundStyle(Palette.foam)
            .frame(width: size, height: size)
            .background(Palette.ink.opacity(0.55), in: .circle)
            .glass(in: .circle)
    }
}
