import AVFoundation
import Foundation

enum SinkError: Error {
    case cannotOpen
}

/// Writes mono Float samples to an AAC (.m4a) or lossless WAV (.wav) file.
final class FileSink {
    private var file: AVAudioFile?
    private let format: AVAudioFormat
    private(set) var failed = false

    init(url: URL, rate: Double, quality: Quality) throws {
        var opened: AVAudioFile?
        if quality.lossless {
            let settings: [String: Any] = [
                AVFormatIDKey: kAudioFormatLinearPCM,
                AVSampleRateKey: rate,
                AVNumberOfChannelsKey: 1,
                AVLinearPCMBitDepthKey: 16,
                AVLinearPCMIsFloatKey: false,
                AVLinearPCMIsBigEndianKey: false,
                AVLinearPCMIsNonInterleaved: false,
            ]
            opened = try AVAudioFile(forWriting: url, settings: settings)
        } else {
            // The iPhone AAC encoder caps the bit rate for mono, so walk down until it accepts one.
            let ladder = [quality.bitrate, 192_000, 160_000, 128_000, 96_000, 64_000, 48_000]
            var tried = Set<Int>()
            for bitrate in ladder where bitrate <= quality.bitrate && !tried.contains(bitrate) {
                tried.insert(bitrate)
                if let f = FileSink.openAAC(url: url, rate: rate, bitrate: bitrate) {
                    opened = f
                    break
                }
            }
        }
        guard let ready = opened else { throw SinkError.cannotOpen }
        file = ready
        format = ready.processingFormat
    }

    /// Opens the file and writes a few milliseconds of silence to prove the encoder accepts the settings.
    private static func openAAC(url: URL, rate: Double, bitrate: Int) -> AVAudioFile? {
        let settings: [String: Any] = [
            AVFormatIDKey: kAudioFormatMPEG4AAC,
            AVSampleRateKey: rate,
            AVNumberOfChannelsKey: 1,
            AVEncoderBitRateKey: bitrate,
            AVEncoderAudioQualityKey: AVAudioQuality.max.rawValue,
        ]
        do {
            let f = try AVAudioFile(forWriting: url, settings: settings)
            guard let probe = AVAudioPCMBuffer(pcmFormat: f.processingFormat, frameCapacity: 256) else { return nil }
            probe.frameLength = 256
            if let data = probe.floatChannelData {
                for i in 0..<256 { data[0][i] = 0 }
            }
            try f.write(from: probe)
            return f
        } catch {
            try? FileManager.default.removeItem(at: url)
            return nil
        }
    }

    func write(_ samples: [Float], count: Int) {
        guard let file = file, count > 0, count <= samples.count else { return }
        guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: AVAudioFrameCount(count)),
              let data = buffer.floatChannelData else { return }
        let dst = data[0]
        for i in 0..<count { dst[i] = samples[i] }
        buffer.frameLength = AVAudioFrameCount(count)
        do {
            try file.write(from: buffer)
        } catch {
            failed = true
        }
    }

    /// Finishes the file. AVAudioFile writes its header when it is released.
    func close() {
        file = nil
    }
}

/// Where recordings live: Documents/Recordings, which also shows up in the Files app.
final class RecordingStore: ObservableObject {
    @Published private(set) var items: [RecordingItem] = []
    let directory: URL

    init() {
        let docs = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        directory = docs.appendingPathComponent("Recordings", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        refresh()
    }

    static func sanitized(_ name: String) -> String {
        let bad = CharacterSet(charactersIn: "/\\:?*\"<>|")
        let cleaned = name.components(separatedBy: bad).joined(separator: " ")
        let trimmed = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)
        return String(trimmed.prefix(80))
    }

    /// A new, unused file URL such as "Recording 2026-12-20 04.15.07.m4a".
    func newFileURL(baseName: String? = nil, fileExtension: String) -> URL {
        let base: String
        if let given = baseName, !RecordingStore.sanitized(given).isEmpty {
            base = RecordingStore.sanitized(given)
        } else {
            let f = DateFormatter()
            f.locale = Locale(identifier: "en_US_POSIX")
            f.dateFormat = "yyyy-MM-dd HH.mm.ss"
            base = "Recording " + f.string(from: Date())
        }
        var candidate = directory.appendingPathComponent(base + "." + fileExtension)
        var n = 2
        while FileManager.default.fileExists(atPath: candidate.path) {
            candidate = directory.appendingPathComponent("\(base) \(n).\(fileExtension)")
            n += 1
        }
        return candidate
    }

    func refresh() {
        let dir = directory
        DispatchQueue.global(qos: .userInitiated).async {
            let keys: [URLResourceKey] = [.fileSizeKey, .creationDateKey, .contentModificationDateKey]
            let urls = (try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: keys)) ?? []
            var found: [RecordingItem] = []
            for url in urls where ["m4a", "wav"].contains(url.pathExtension.lowercased()) {
                let values = try? url.resourceValues(forKeys: Set(keys))
                let size = Int64(values?.fileSize ?? 0)
                let date = values?.creationDate ?? values?.contentModificationDate ?? Date()
                var duration: TimeInterval = 0
                if let audio = try? AVAudioFile(forReading: url), audio.processingFormat.sampleRate > 0 {
                    duration = Double(audio.length) / audio.processingFormat.sampleRate
                }
                found.append(RecordingItem(
                    url: url,
                    name: url.deletingPathExtension().lastPathComponent,
                    date: date, size: size, duration: duration
                ))
            }
            found.sort { $0.date > $1.date }
            DispatchQueue.main.async { self.items = found }
        }
    }

    @discardableResult
    func rename(_ item: RecordingItem, to newName: String) -> Bool {
        let clean = RecordingStore.sanitized(newName)
        guard !clean.isEmpty else { return false }
        let target = item.url.deletingLastPathComponent().appendingPathComponent(clean + "." + item.url.pathExtension)
        if target == item.url { return true }
        guard !FileManager.default.fileExists(atPath: target.path) else { return false }
        do {
            try FileManager.default.moveItem(at: item.url, to: target)
            refresh()
            return true
        } catch {
            return false
        }
    }

    @discardableResult
    func delete(_ item: RecordingItem) -> Bool {
        do {
            try FileManager.default.removeItem(at: item.url)
            refresh()
            return true
        } catch {
            return false
        }
    }
}
