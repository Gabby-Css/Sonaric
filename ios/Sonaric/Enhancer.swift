import AVFoundation
import Foundation
import SonaricDSP

struct EnhanceOptions {
    var denoise = true
    var strength: Float = 0.7
    var rumbleFilter = true
    var normalize = true
    var leveler = false
}

enum EnhanceError: Error {
    case cancelled
    case unreadable
    case cannotWrite
}

/// Offline clean-up for any audio file: remove background noise, optionally normalise, and save a new copy.
/// The original is never touched.
enum Enhancer {
    private static let chunk: AVAudioFrameCount = 16_384

    static func run(
        source: URL,
        store: RecordingStore,
        baseName: String,
        options: EnhanceOptions,
        isCancelled: () -> Bool,
        progress: (Float) -> Void
    ) throws -> URL {
        guard let file = try? AVAudioFile(forReading: source) else { throw EnhanceError.unreadable }
        let format = file.processingFormat
        let rate = format.sampleRate
        let channels = Int(format.channelCount)
        let total = file.length
        guard rate > 0, channels > 0, total > 0 else { throw EnhanceError.unreadable }
        guard let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: chunk) else { throw EnhanceError.unreadable }

        let ext = source.pathExtension.lowercased()
        let lossless = ["wav", "aif", "aiff", "caf", "flac"].contains(ext)
        let quality: Quality = lossless ? .ultra : .high

        // Pass 1: loudest sample, so a quiet file can be lifted safely.
        var gainDb: Float = 0
        if options.normalize {
            var peak: Float = 0
            file.framePosition = 0
            var done: AVAudioFramePosition = 0
            while done < total {
                if isCancelled() { throw EnhanceError.cancelled }
                try file.read(into: buffer, frameCount: min(chunk, AVAudioFrameCount(total - done)))
                let n = Int(buffer.frameLength)
                if n == 0 { break }
                if let data = buffer.floatChannelData {
                    for c in 0..<channels {
                        let p = data[c]
                        for i in 0..<n {
                            let a = abs(p[i])
                            if a > peak { peak = a }
                        }
                    }
                }
                done += AVAudioFramePosition(n)
                progress(Float(done) / Float(total) * 0.25)
            }
            if peak > 1e-4 {
                gainDb = min(24, max(0, 20 * log10(0.89 / peak)))
            }
        }

        var cfg = DspChain.Config()
        cfg.sampleRate = Int(rate)
        cfg.gainDb = gainDb
        cfg.highPassHz = options.rumbleFilter ? 90 : 0
        cfg.noiseStrength = options.denoise ? options.strength : 0
        cfg.leveler = options.leveler
        cfg.limiter = true
        let chain = DspChain(cfg)

        let outURL = store.newFileURL(baseName: baseName, fileExtension: quality.fileExtension)
        let sink: FileSink
        do {
            sink = try FileSink(url: outURL, rate: rate, quality: quality)
        } catch {
            throw EnhanceError.cannotWrite
        }

        let base: Float = options.normalize ? 0.25 : 0
        file.framePosition = 0
        var done: AVAudioFramePosition = 0
        var mono = [Float](repeating: 0, count: Int(chunk))
        var out = [Float](repeating: 0, count: Int(chunk) + DspChain.extraCapacity())
        do {
            while done < total {
                if isCancelled() { throw EnhanceError.cancelled }
                try file.read(into: buffer, frameCount: min(chunk, AVAudioFrameCount(total - done)))
                let n = Int(buffer.frameLength)
                if n == 0 { break }
                guard let data = buffer.floatChannelData else { throw EnhanceError.unreadable }
                let inv = 1 / Float(channels)
                for i in 0..<n { mono[i] = 0 }
                for c in 0..<channels {
                    let p = data[c]
                    for i in 0..<n { mono[i] += p[i] * inv }
                }
                let written = mono.withUnsafeBufferPointer { input in
                    out.withUnsafeMutableBufferPointer { output in
                        chain.process(input.baseAddress!, count: n, output: output.baseAddress!)
                    }
                }
                if written > 0 { sink.write(out, count: written) }
                done += AVAudioFramePosition(n)
                progress(base + Float(done) / Float(total) * (1 - base))
            }
            var tail = [Float](repeating: 0, count: DspChain.flushCapacity())
            let m = tail.withUnsafeMutableBufferPointer { chain.flush($0.baseAddress!) }
            if m > 0 { sink.write(tail, count: m) }
            sink.close()
        } catch {
            sink.close()
            try? FileManager.default.removeItem(at: outURL)
            throw error
        }
        if sink.failed {
            try? FileManager.default.removeItem(at: outURL)
            throw EnhanceError.cannotWrite
        }
        progress(1)
        return outURL
    }
}
