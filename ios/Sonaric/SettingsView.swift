import SwiftUI

struct SettingsView: View {
    @EnvironmentObject private var settings: SettingsStore

    private var version: String {
        let v = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "3.3.0"
        return v
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                HStack {
                    Text("Settings").font(.largeTitle.weight(.semibold)).foregroundStyle(Brand.text)
                    Spacer()
                }
                .padding(.top, 8)

                GlassCard("Recording") {
                    ToggleRow(
                        title: "Keep screen on while recording",
                        subtitle: "Only while a recording is running",
                        isOn: settings.binding(\.keepScreenOn)
                    )
                    ToggleRow(
                        title: "Haptics",
                        subtitle: "A tap when you start and stop",
                        isOn: settings.binding(\.haptics)
                    )
                }

                GlassCard("Your recordings") {
                    Text("Recordings are saved on your iPhone. Open the Files app, then On My iPhone, then Sonaric, to copy or back them up.")
                        .font(.subheadline).foregroundStyle(Brand.textMuted)
                    Text("Ultra high uses about \(formatSize(Int64(Quality.ultra.bytesPerSecond * 3600))) per hour. High uses about \(formatSize(Int64(Quality.high.bytesPerSecond * 3600))) per hour.")
                        .font(.caption).foregroundStyle(Brand.textMuted)
                }

                GlassCard("Good to know") {
                    Text("Recording keeps going when you lock the phone or switch apps. A phone call pauses it, and you can resume afterwards.")
                        .font(.subheadline).foregroundStyle(Brand.textMuted)
                    Text("Playing music from the speaker while you record means the mic hears it. Use headphones for the cleanest result.")
                        .font(.subheadline).foregroundStyle(Brand.textMuted)
                }

                GlassCard("About") {
                    Text("Sonaric \(version)").font(.body.weight(.medium)).foregroundStyle(Brand.text)
                    Text("Noise removal runs on your phone. Nothing is uploaded.")
                        .font(.caption).foregroundStyle(Brand.textMuted)
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 16)
        }
    }
}
