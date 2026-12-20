import SwiftUI

/// Same palette as the Android app.
enum Brand {
    static let ink = Color(red: 0.039, green: 0.043, blue: 0.082)
    static let text = Color(red: 0.953, green: 0.961, blue: 1.0)
    static let textMuted = Color(red: 0.639, green: 0.675, blue: 0.839)
    static let violet = Color(red: 0.545, green: 0.420, blue: 1.0)
    static let cyan = Color(red: 0.239, green: 0.878, blue: 1.0)
    static let coral = Color(red: 1.0, green: 0.302, blue: 0.427)
    /// Coral for text and icons on glass (plain coral is 4.0:1 there, this is 5.7:1).
    static let coralText = Color(red: 1.0, green: 0.541, blue: 0.620)
    static let mint = Color(red: 0.204, green: 0.898, blue: 0.655)
    static let amber = Color(red: 1.0, green: 0.784, blue: 0.341)
    /// Dark base under every glass layer, so text never sits on the raw aurora.
    static let scrim = Color(red: 0.063, green: 0.075, blue: 0.188)

    static let recordGradient = LinearGradient(
        colors: [Color(red: 1.0, green: 0.416, blue: 0.369), coral, Color(red: 0.851, green: 0.227, blue: 0.549)],
        startPoint: .topLeading, endPoint: .bottomTrailing
    )
    static let waveGradient = LinearGradient(colors: [cyan, violet, coral], startPoint: .top, endPoint: .bottom)
}

// MARK: - glass surface

private let rimGradient = LinearGradient(
    colors: [Color.white.opacity(0.50), Color.white.opacity(0.12), Color.white.opacity(0.25)],
    startPoint: .topLeading, endPoint: .bottomTrailing
)

/// iOS 26 gets the system Liquid Glass; older iPhones get a blur material. Both sit on the same dark scrim.
private struct SystemGlass<S: Shape>: ViewModifier {
    let shape: S
    let interactive: Bool

    @ViewBuilder
    func body(content: Content) -> some View {
        #if compiler(>=6.2)
        if #available(iOS 26.0, *) {
            if interactive {
                content.glassEffect(.regular.interactive(), in: shape)
            } else {
                content.glassEffect(.regular, in: shape)
            }
        } else {
            content.background(.ultraThinMaterial, in: shape)
        }
        #else
        content.background(.ultraThinMaterial, in: shape)
        #endif
    }
}

private struct GlassSurface: ViewModifier {
    let radius: CGFloat
    let interactive: Bool

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        content
            .background(shape.fill(Brand.scrim.opacity(0.62)))
            .modifier(SystemGlass(shape: shape, interactive: interactive))
            .overlay(shape.strokeBorder(rimGradient, lineWidth: 1))
    }
}

extension View {
    func glass(radius: CGFloat = 24, interactive: Bool = false) -> some View {
        modifier(GlassSurface(radius: radius, interactive: interactive))
    }
}

// MARK: - aurora backdrop

/// The slow aurora that the glass floats over. Stands still when Reduce Motion is on.
struct GlassBackdrop: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        Group {
            if reduceMotion {
                aurora(phase: 0)
            } else {
                TimelineView(.animation(minimumInterval: 1.0 / 24.0)) { context in
                    aurora(phase: context.date.timeIntervalSinceReferenceDate / 60.0 * 2.0 * Double.pi)
                }
            }
        }
        .ignoresSafeArea()
        .accessibilityHidden(true)
    }

    private func aurora(phase: Double) -> some View {
        Canvas { gc, size in
            gc.fill(Path(CGRect(origin: .zero, size: size)), with: .color(Brand.ink))
            let m = max(size.width, size.height)
            func blob(_ color: Color, _ alpha: Double, _ fx: Double, _ fy: Double, _ rf: Double) {
                let center = CGPoint(x: size.width * fx, y: size.height * fy)
                let r = m * rf
                let rect = CGRect(x: center.x - r, y: center.y - r, width: r * 2, height: r * 2)
                let gradient = Gradient(colors: [color.opacity(alpha), color.opacity(0)])
                gc.fill(
                    Path(ellipseIn: rect),
                    with: .radialGradient(gradient, center: center, startRadius: 0, endRadius: r)
                )
            }
            blob(Brand.violet, 0.22, 0.15 + 0.07 * sin(phase), 0.10 + 0.04 * cos(phase), 0.75)
            blob(Brand.cyan, 0.13, 0.95 + 0.05 * cos(phase), 0.45 + 0.06 * sin(phase), 0.60)
            blob(Brand.coral, 0.15, 0.20 + 0.08 * cos(phase), 0.95 + 0.03 * sin(phase), 0.70)
        }
    }
}

// MARK: - components

struct GlassCard<Content: View>: View {
    let title: String?
    let trailing: AnyView?
    let content: Content

    init(_ title: String? = nil, trailing: AnyView? = nil, @ViewBuilder content: () -> Content) {
        self.title = title
        self.trailing = trailing
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if title != nil || trailing != nil {
                HStack {
                    if let title = title {
                        Text(title).font(.headline).foregroundStyle(Brand.text)
                    }
                    Spacer(minLength: 8)
                    if let trailing = trailing { trailing }
                }
            }
            content
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .glass(radius: 24)
    }
}

struct ChoiceChip: View {
    let label: String
    let selected: Bool
    var enabled: Bool = true
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(label)
                .font(.subheadline.weight(.medium))
                .foregroundStyle(selected ? Brand.ink : Brand.text)
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(
                    Capsule().fill(selected ? Brand.violet : Brand.scrim.opacity(0.6))
                )
                .overlay(
                    Capsule().strokeBorder(Color.white.opacity(selected ? 0.35 : 0.45), lineWidth: 1)
                )
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.4)
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }
}

struct ToggleRow: View {
    let title: String
    var subtitle: String? = nil
    @Binding var isOn: Bool
    var enabled: Bool = true

    var body: some View {
        Toggle(isOn: $isOn) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.body).foregroundStyle(Brand.text)
                if let subtitle = subtitle {
                    Text(subtitle).font(.caption).foregroundStyle(Brand.textMuted)
                }
            }
        }
        .tint(Brand.violet)
        .frame(minHeight: 44)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.45)
    }
}

struct SliderRow: View {
    let label: String
    let valueText: String
    @Binding var value: Float
    let range: ClosedRange<Float>
    var step: Float? = nil
    var enabled: Bool = true

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(label).font(.body).foregroundStyle(Brand.text)
                Spacer()
                Text(valueText).font(.subheadline.monospacedDigit()).foregroundStyle(Brand.textMuted)
            }
            if let step = step {
                Slider(value: $value, in: range, step: step).tint(Brand.violet)
            } else {
                Slider(value: $value, in: range).tint(Brand.violet)
            }
        }
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.45)
        .accessibilityElement(children: .combine)
    }
}

struct PrimaryButton: View {
    let title: String
    var systemImage: String? = nil
    var enabled: Bool = true
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let systemImage = systemImage { Image(systemName: systemImage) }
                Text(title).font(.body.weight(.semibold))
            }
            .foregroundStyle(Brand.ink)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(Capsule().fill(Brand.violet))
            .overlay(
                Capsule().fill(LinearGradient(colors: [Color.white.opacity(0.25), Color.white.opacity(0)], startPoint: .top, endPoint: .bottom))
            )
            .overlay(Capsule().strokeBorder(rimGradient, lineWidth: 1))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.4)
    }
}

struct SecondaryButton: View {
    let title: String
    var systemImage: String? = nil
    var danger: Bool = false
    var enabled: Bool = true
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let systemImage = systemImage { Image(systemName: systemImage) }
                Text(title).font(.subheadline.weight(.medium))
            }
            .foregroundStyle(danger ? Brand.coralText : Brand.text)
            .padding(.horizontal, 16)
            .frame(minHeight: 48)
            .background(Capsule().fill(Brand.scrim.opacity(0.6)))
            .overlay(Capsule().strokeBorder(Color.white.opacity(0.45), lineWidth: 1))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.4)
    }
}

/// A round glass control with an SF Symbol.
struct RoundGlassButton: View {
    let systemImage: String
    let label: String
    var size: CGFloat = 64
    var enabled: Bool = true
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Image(systemName: systemImage)
                .font(.system(size: size * 0.4, weight: .semibold))
                .foregroundStyle(Brand.text)
                .frame(width: size, height: size)
                .background(Circle().fill(Brand.scrim.opacity(0.6)))
                .overlay(Circle().strokeBorder(Color.white.opacity(0.45), lineWidth: 1))
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.35)
        .accessibilityLabel(label)
    }
}

// MARK: - tab bar

enum AppTab: String, CaseIterable, Identifiable {
    case record, library, settings

    var id: String { rawValue }
    var title: String {
        switch self {
        case .record: return "Record"
        case .library: return "Library"
        case .settings: return "Settings"
        }
    }
    var icon: String {
        switch self {
        case .record: return "mic.fill"
        case .library: return "list.bullet"
        case .settings: return "slider.horizontal.3"
        }
    }
}

struct GlassTabBar: View {
    @Binding var tab: AppTab

    var body: some View {
        HStack(spacing: 4) {
            ForEach(AppTab.allCases) { item in
                let selected = tab == item
                Button {
                    tab = item
                } label: {
                    VStack(spacing: 2) {
                        Image(systemName: item.icon).font(.system(size: 20, weight: .semibold))
                        Text(item.title).font(.caption2)
                    }
                    .foregroundStyle(selected ? Brand.cyan : Brand.textMuted)
                    .frame(maxWidth: .infinity, minHeight: 56)
                    .background(Capsule().fill(selected ? Brand.cyan.opacity(0.16) : Color.clear))
                    .overlay(Capsule().strokeBorder(Brand.cyan.opacity(selected ? 0.55 : 0), lineWidth: 1))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(item.title)
                .accessibilityAddTraits(selected ? [.isButton, .isSelected] : [.isButton])
            }
        }
        .padding(6)
        .glass(radius: 32, interactive: true)
        .padding(.horizontal, 16)
        .padding(.bottom, 6)
    }
}
