import SwiftUI

/// The sea behind the home screen. It rises as the day's time is used, until it covers the sun.
struct Tide: View, Animatable {
    /// 0 is low water, 1 is the daily limit.
    var level: Double
    var isStill: Bool

    var animatableData: Double {
        get { level }
        set { level = newValue }
    }

    var body: some View {
        TimelineView(.animation(paused: isStill)) { timeline in
            let time = timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: 10_000)
            Canvas { context, size in
                draw(in: &context, size: size, time: time)
            }
        }
        .background(
            LinearGradient(colors: [Palette.ink, Palette.dusk, Palette.sun.opacity(0.55)], startPoint: .top, endPoint: .bottom)
        )
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }

    private func draw(in context: inout GraphicsContext, size: CGSize, time: Double) {
        let width = Double(size.width), depth = Double(size.height)
        let water = depth * (0.66 - 0.40 * level)

        let radius = width * 0.23
        let bob = sin(time * 0.35) * 5
        let sun = CGRect(x: width * 0.70 - radius, y: depth * 0.40 - radius + bob, width: radius * 2, height: radius * 2)
        context.drawLayer { glow in
            glow.addFilter(.blur(radius: 46))
            glow.fill(Path(ellipseIn: sun.insetBy(dx: -18, dy: -18)), with: .color(Palette.sun.opacity(0.55)))
        }
        context.fill(
            Path(ellipseIn: sun),
            with: .linearGradient(Gradient(colors: [Palette.sand, Palette.sun]), startPoint: sun.origin, endPoint: CGPoint(x: sun.midX, y: sun.maxY))
        )

        // Back to front: slower and paler far away, quicker and darker close by.
        let layers: [(offset: Double, height: Double, length: Double, speed: Double, color: Color)] = [
            (0, 9, 1.15, 0.32, Palette.shallow.opacity(0.72)),
            (34, 12, 0.85, -0.45, Palette.deep.opacity(0.88)),
            (84, 15, 0.70, 0.62, Palette.ink),
        ]
        for layer in layers {
            let crest = wave(size: size, y: water + layer.offset, height: layer.height, length: layer.length, phase: time * layer.speed)
            context.fill(crest, with: .color(layer.color))
        }
    }

    private func wave(size: CGSize, y: Double, height: Double, length: Double, phase: Double) -> Path {
        let width = Double(size.width), depth = Double(size.height)
        let turns = 2 * Double.pi / (max(width, 1) * length)
        return Path { path in
            path.move(to: CGPoint(x: 0, y: depth))
            for x in stride(from: 0.0, through: width + 6, by: 6) {
                let swell = sin(x * turns + phase)
                let ripple = sin(x * turns * 2.3 - phase * 1.4) * 0.3
                path.addLine(to: CGPoint(x: x, y: y + (swell + ripple) * height))
            }
            path.addLine(to: CGPoint(x: width + 6, y: depth))
            path.closeSubpath()
        }
    }
}
