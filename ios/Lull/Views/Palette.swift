import SwiftUI

enum Palette {
    static let ink = Color(red: 0.035, green: 0.090, blue: 0.125)
    static let dusk = Color(red: 0.150, green: 0.255, blue: 0.320)
    static let deep = Color(red: 0.045, green: 0.205, blue: 0.240)
    static let shallow = Color(red: 0.130, green: 0.400, blue: 0.410)
    static let foam = Color(red: 0.930, green: 0.955, blue: 0.925)
    static let sun = Color(red: 1.000, green: 0.510, blue: 0.340)
    static let sand = Color(red: 0.965, green: 0.790, blue: 0.560)
}

extension Animation {
    /// Used for everything that moves across the screen, so the app feels like one object.
    static let glide = Animation.spring(response: 0.52, dampingFraction: 0.84)
    static let pop = Animation.spring(response: 0.34, dampingFraction: 0.68)
}

extension View {
    /// Liquid Glass where the system has it, frosted material elsewhere.
    @ViewBuilder
    func glass(in shape: some Shape) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26, *) {
            glassEffect(.regular.interactive(), in: shape)
        } else {
            frosted(in: shape)
        }
        #else
        frosted(in: shape)
        #endif
    }

    private func frosted(in shape: some Shape) -> some View {
        background(.ultraThinMaterial, in: shape)
            .overlay(shape.stroke(Palette.foam.opacity(0.14), lineWidth: 0.7))
    }
}

/// Dips while held.
struct PressStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .contentShape(.rect)
            .scaleEffect(configuration.isPressed ? 0.955 : 1)
            .animation(.pop, value: configuration.isPressed)
    }
}
