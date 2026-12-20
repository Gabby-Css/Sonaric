import SwiftUI
import UIKit

struct RootView: View {
    @EnvironmentObject private var settings: SettingsStore
    @EnvironmentObject private var recorder: RecorderEngine
    @EnvironmentObject private var music: MusicController
    @EnvironmentObject private var store: RecordingStore

    @State private var tab: AppTab = .record
    @State private var toast: String?

    var body: some View {
        ZStack {
            GlassBackdrop()
            Group {
                switch tab {
                case .record: RecordView()
                case .library: LibraryView()
                case .settings: SettingsView()
                }
            }
        }
        .safeAreaInset(edge: .bottom) {
            GlassTabBar(tab: $tab)
        }
        .overlay(alignment: .top) {
            if let toast = toast {
                Text(toast)
                    .font(.subheadline)
                    .foregroundStyle(Brand.text)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 12)
                    .glass(radius: 20)
                    .padding(.horizontal, 24)
                    .padding(.top, 8)
                    .transition(.opacity)
                    .accessibilityAddTraits(.isStaticText)
            }
        }
        .onReceive(recorder.$message.compactMap { $0 }) { text in
            withAnimation { toast = text }
            recorder.message = nil
            DispatchQueue.main.asyncAfter(deadline: .now() + 3.5) {
                withAnimation { toast = nil }
            }
        }
        .onReceive(recorder.$savedTick) { _ in
            store.refresh()
        }
        .onReceive(recorder.$state) { state in
            let recording = state == .recording || state == .paused
            UIApplication.shared.isIdleTimerDisabled = settings.value.keepScreenOn && recording
        }
        .onAppear {
            music.volume = settings.value.musicVolume
            music.loop = settings.value.musicLoop
            store.refresh()
        }
    }
}
