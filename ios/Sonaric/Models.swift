import Foundation
import SwiftUI

enum Quality: String, CaseIterable, Identifiable, Codable {
    case low, medium, high, veryHigh, ultra

    var id: String { rawValue }

    var label: String {
        switch self {
        case .low: return "Low"
        case .medium: return "Medium"
        case .high: return "High"
        case .veryHigh: return "Very high"
        case .ultra: return "Ultra high"
        }
    }

    var tagline: String {
        switch self {
        case .low: return "Voice notes, tiny files"
        case .medium: return "Everyday, balanced"
        case .high: return "Clear voice and music"
        case .veryHigh: return "Studio-grade AAC"
        case .ultra: return "Lossless WAV, 16-bit"
        }
    }

    /// Requested AAC bit rate in bit/s. 0 means lossless WAV.
    var bitrate: Int {
        switch self {
        case .low: return 64_000
        case .medium: return 128_000
        case .high: return 192_000
        case .veryHigh: return 256_000
        case .ultra: return 0
        }
    }

    var lossless: Bool { bitrate == 0 }
    var fileExtension: String { lossless ? "wav" : "m4a" }
    var detail: String { lossless ? "WAV lossless" : "AAC \(bitrate / 1000) kbps" }

    /// Rough bytes per second for the size hint. WAV assumes 48 kHz mono 16-bit.
    var bytesPerSecond: Int { lossless ? 96_000 : bitrate / 8 }
}

enum Profile: String, CaseIterable, Identifiable, Codable {
    case voice, lecture, studio, music

    var id: String { rawValue }

    var label: String {
        switch self {
        case .voice: return "Voice"
        case .lecture: return "Lecture"
        case .studio: return "Studio"
        case .music: return "Music"
        }
    }

    var blurb: String {
        switch self {
        case .voice: return "Talks, notes, interviews"
        case .lecture: return "Speaker is far away"
        case .studio: return "Raw, nothing added"
        case .music: return "Jams and instruments"
        }
    }

    /// Raw profiles ask iOS not to process the microphone signal.
    var rawSource: Bool { self == .studio || self == .music }
}

struct AppSettings: Codable, Equatable {
    var quality: Quality = .high
    var profile: Profile = .voice
    var noiseOn = true
    var noiseStrength: Float = 0.65
    var rumbleFilter = true
    var leveler = true
    var gainDb: Float = 0
    var echoCancel = false
    var keepScreenOn = true
    var haptics = true
    var musicVolume: Float = 0.7
    var musicLoop = true
    var musicAutoStart = true

    func applying(profile p: Profile) -> AppSettings {
        var s = self
        s.profile = p
        switch p {
        case .voice:
            s.noiseOn = true; s.noiseStrength = 0.65; s.rumbleFilter = true
            s.leveler = true; s.gainDb = 0; s.echoCancel = false
        case .lecture:
            s.noiseOn = true; s.noiseStrength = 0.5; s.rumbleFilter = true
            s.leveler = true; s.gainDb = 6; s.echoCancel = false
        case .studio, .music:
            s.noiseOn = false; s.rumbleFilter = false
            s.leveler = false; s.gainDb = 0; s.echoCancel = false
        }
        return s
    }
}

final class SettingsStore: ObservableObject {
    private static let key = "sonaric.settings.v1"

    @Published var value: AppSettings {
        didSet {
            if let data = try? JSONEncoder().encode(value) {
                UserDefaults.standard.set(data, forKey: SettingsStore.key)
            }
        }
    }

    init() {
        if let data = UserDefaults.standard.data(forKey: SettingsStore.key),
           let saved = try? JSONDecoder().decode(AppSettings.self, from: data) {
            value = saved
        } else {
            value = AppSettings()
        }
    }

    func update(_ change: (inout AppSettings) -> Void) {
        var copy = value
        change(&copy)
        value = copy
    }

    func binding<T>(_ keyPath: WritableKeyPath<AppSettings, T>) -> Binding<T> {
        Binding<T>(
            get: { self.value[keyPath: keyPath] },
            set: { newValue in self.update { $0[keyPath: keyPath] = newValue } }
        )
    }
}

struct RecordingItem: Identifiable, Equatable {
    let url: URL
    let name: String
    let date: Date
    let size: Int64
    let duration: TimeInterval

    var id: String { url.path }
    var lossless: Bool { url.pathExtension.lowercased() == "wav" }
    var kbps: Int { duration > 0 ? Int(Double(size) * 8.0 / duration / 1000.0) : 0 }
    var qualityLabel: String {
        if lossless { return "WAV lossless" }
        return kbps > 0 ? "AAC \(kbps) kbps" : "AAC"
    }
}

func formatClock(_ seconds: TimeInterval) -> String {
    let total = Int(max(0, seconds))
    let h = total / 3600
    let m = (total % 3600) / 60
    let s = total % 60
    return h > 0 ? String(format: "%d:%02d:%02d", h, m, s) : String(format: "%02d:%02d", m, s)
}

func formatSize(_ bytes: Int64) -> String {
    let b = Double(bytes)
    if b >= 1_073_741_824 { return String(format: "%.2f GB", b / 1_073_741_824) }
    if b >= 1_048_576 { return String(format: "%.1f MB", b / 1_048_576) }
    if b >= 1024 { return String(format: "%d KB", Int(b / 1024)) }
    return "\(bytes) B"
}
