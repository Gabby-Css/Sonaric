import SwiftUI

private final class CancelFlag {
    private let lock = NSLock()
    private var value = false

    var isSet: Bool {
        lock.lock()
        defer { lock.unlock() }
        return value
    }

    func set() {
        lock.lock()
        value = true
        lock.unlock()
    }
}

struct EnhanceSheet: View {
    let source: EnhanceSource

    @EnvironmentObject private var store: RecordingStore
    @Environment(\.dismiss) private var dismiss

    @State private var options = EnhanceOptions()
    @State private var running = false
    @State private var progress: Float = 0
    @State private var resultName: String?
    @State private var errorText: String?
    @State private var flag = CancelFlag()

    var body: some View {
        ZStack {
            GlassBackdrop()
            ScrollView {
                VStack(spacing: 16) {
                    VStack(spacing: 4) {
                        Text("Clean a file").font(.title3.weight(.semibold)).foregroundStyle(Brand.text)
                        Text(source.name).font(.caption).foregroundStyle(Brand.textMuted).lineLimit(2)
                            .multilineTextAlignment(.center)
                    }
                    .padding(.top, 24)

                    GlassCard("What to do") {
                        ToggleRow(title: "Remove background noise", subtitle: "Fans, hiss, hum, traffic", isOn: $options.denoise, enabled: !running)
                        SliderRow(
                            label: "Strength",
                            valueText: options.strength < 0.34 ? "Light" : (options.strength < 0.67 ? "Balanced" : "Strong"),
                            value: $options.strength, range: 0.1...1, enabled: !running && options.denoise
                        )
                        ToggleRow(title: "Cut low rumble", isOn: $options.rumbleFilter, enabled: !running)
                        ToggleRow(title: "Make quiet files louder", subtitle: "Lifts the peak to a safe level", isOn: $options.normalize, enabled: !running)
                        ToggleRow(title: "Even out volume", subtitle: "Good for far-away voices", isOn: $options.leveler, enabled: !running)
                    }

                    if running {
                        VStack(spacing: 8) {
                            ProgressView(value: Double(progress)).tint(Brand.violet)
                            Text("\(Int(progress * 100))%").font(.caption.monospacedDigit()).foregroundStyle(Brand.textMuted)
                            SecondaryButton(title: "Cancel", systemImage: "xmark") { flag.set() }
                        }
                    } else if let name = resultName {
                        VStack(spacing: 6) {
                            Text("Done. Saved as").font(.body).foregroundStyle(Brand.mint)
                            Text(name).font(.body.weight(.medium)).foregroundStyle(Brand.text)
                            SecondaryButton(title: "Close", systemImage: "checkmark") { dismiss() }
                        }
                    } else {
                        PrimaryButton(title: "Clean it", systemImage: "wand.and.stars", action: start)
                    }
                    if let errorText = errorText {
                        Text(errorText).font(.subheadline).foregroundStyle(Brand.amber)
                    }
                    Text("Your original file is never changed. The cleaned copy is saved in your library.")
                        .font(.caption).foregroundStyle(Brand.textMuted).multilineTextAlignment(.center)
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
            }
        }
        .preferredColorScheme(.dark)
        .presentationDetents([.large])
        .interactiveDismissDisabled(running)
    }

    private func start() {
        running = true
        progress = 0
        errorText = nil
        resultName = nil
        let cancel = CancelFlag()
        flag = cancel
        let src = source
        let opts = options
        let target = store
        DispatchQueue.global(qos: .userInitiated).async {
            let accessed = src.scoped ? src.url.startAccessingSecurityScopedResource() : false
            defer { if accessed { src.url.stopAccessingSecurityScopedResource() } }
            do {
                let out = try Enhancer.run(
                    source: src.url, store: target, baseName: src.name + " (clean)", options: opts,
                    isCancelled: { cancel.isSet },
                    progress: { p in DispatchQueue.main.async { progress = p } }
                )
                DispatchQueue.main.async {
                    running = false
                    resultName = out.deletingPathExtension().lastPathComponent
                    target.refresh()
                }
            } catch EnhanceError.cancelled {
                DispatchQueue.main.async { running = false }
            } catch EnhanceError.unreadable {
                DispatchQueue.main.async {
                    running = false
                    errorText = "This file could not be read. Try an m4a, mp3, wav or similar audio file."
                }
            } catch {
                DispatchQueue.main.async {
                    running = false
                    errorText = "The cleaned file could not be saved. Check free space and try again."
                }
            }
        }
    }
}
