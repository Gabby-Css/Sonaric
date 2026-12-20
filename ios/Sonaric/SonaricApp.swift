import SwiftUI

@main
struct SonaricApp: App {
    @StateObject private var settings = SettingsStore()
    @StateObject private var recorder = RecorderEngine()
    @StateObject private var music = MusicController()
    @StateObject private var store = RecordingStore()
    @StateObject private var player = PlayerController()

    init() {
        AudioSessionSetup.prepare()
    }

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(settings)
                .environmentObject(recorder)
                .environmentObject(music)
                .environmentObject(store)
                .environmentObject(player)
                .preferredColorScheme(.dark)
                .tint(Brand.violet)
        }
    }
}
