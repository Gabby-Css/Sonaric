import SwiftUI

struct PlayerSheet: View {
    let item: RecordingItem
    let onEnhance: (RecordingItem) -> Void

    @EnvironmentObject private var store: RecordingStore
    @EnvironmentObject private var player: PlayerController
    @Environment(\.dismiss) private var dismiss

    @State private var renaming = false
    @State private var newName = ""
    @State private var deleting = false
    @State private var errorText: String?

    private let speeds: [Float] = [0.75, 1, 1.25, 1.5, 2]

    var body: some View {
        ZStack {
            GlassBackdrop()
            ScrollView {
                VStack(spacing: 16) {
                    VStack(spacing: 4) {
                        Text(item.name).font(.title3.weight(.semibold)).foregroundStyle(Brand.text)
                            .multilineTextAlignment(.center)
                        Text(item.qualityLabel + "  ·  " + formatSize(item.size))
                            .font(.caption).foregroundStyle(Brand.textMuted)
                    }
                    .padding(.top, 24)

                    GlassCard {
                        Slider(
                            value: Binding(get: { player.position }, set: { player.seek(to: $0) }),
                            in: 0...max(player.duration, 0.1)
                        )
                        .tint(Brand.violet)
                        .accessibilityLabel("Playback position")
                        HStack {
                            Text(formatClock(player.position))
                            Spacer()
                            Text(formatClock(player.duration))
                        }
                        .font(.caption.monospacedDigit())
                        .foregroundStyle(Brand.textMuted)

                        HStack {
                            Spacer()
                            RoundGlassButton(systemImage: "gobackward.15", label: "Back 15 seconds", size: 56) { player.skip(by: -15) }
                            Spacer()
                            Button {
                                player.toggle()
                            } label: {
                                Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                                    .font(.system(size: 30, weight: .semibold))
                                    .foregroundStyle(Brand.ink)
                                    .frame(width: 72, height: 72)
                                    .background(Circle().fill(Brand.violet))
                                    .overlay(Circle().strokeBorder(Color.white.opacity(0.35), lineWidth: 1))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel(player.isPlaying ? "Pause" : "Play")
                            Spacer()
                            RoundGlassButton(systemImage: "goforward.15", label: "Forward 15 seconds", size: 56) { player.skip(by: 15) }
                            Spacer()
                        }

                        Text("Speed").font(.caption).foregroundStyle(Brand.textMuted)
                        HStack(spacing: 6) {
                            ForEach(speeds, id: \.self) { sp in
                                ChoiceChip(label: speedLabel(sp), selected: player.rate == sp) { player.rate = sp }
                            }
                        }
                        if let error = player.error {
                            Text(error).font(.caption).foregroundStyle(Brand.amber)
                        }
                    }

                    HStack(spacing: 10) {
                        ShareLink(item: item.url) {
                            HStack(spacing: 8) {
                                Image(systemName: "square.and.arrow.up")
                                Text("Share").font(.subheadline.weight(.medium))
                            }
                            .foregroundStyle(Brand.text)
                            .frame(maxWidth: .infinity, minHeight: 48)
                            .background(Capsule().fill(Brand.scrim.opacity(0.6)))
                            .overlay(Capsule().strokeBorder(Color.white.opacity(0.45), lineWidth: 1))
                        }
                        SecondaryButton(title: "Rename", systemImage: "pencil") {
                            newName = item.name
                            renaming = true
                        }
                    }
                    HStack(spacing: 10) {
                        SecondaryButton(title: "Clean", systemImage: "wand.and.stars") {
                            player.stop()
                            onEnhance(item)
                        }
                        SecondaryButton(title: "Delete", systemImage: "trash", danger: true) { deleting = true }
                    }
                    if let errorText = errorText {
                        Text(errorText).font(.caption).foregroundStyle(Brand.amber)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 24)
            }
        }
        .preferredColorScheme(.dark)
        .presentationDetents([.large])
        .onAppear { player.load(item.url) }
        .onDisappear { player.stop() }
        .alert("Rename recording", isPresented: $renaming) {
            TextField("Name", text: $newName)
            Button("Save") {
                if store.rename(item, to: newName) {
                    dismiss()
                } else {
                    errorText = "Could not rename. That name may already exist."
                }
            }
            Button("Cancel", role: .cancel) {}
        }
        .confirmationDialog("Delete this recording?", isPresented: $deleting, titleVisibility: .visible) {
            Button("Delete", role: .destructive) {
                player.stop()
                if store.delete(item) {
                    dismiss()
                } else {
                    errorText = "Could not delete this file."
                }
            }
            Button("Keep it", role: .cancel) {}
        } message: {
            Text("\"\(item.name)\" will be removed from your iPhone. This can't be undone.")
        }
    }

    private func speedLabel(_ s: Float) -> String {
        s == Float(Int(s)) ? "\(Int(s))x" : String(format: "%gx", s)
    }
}
