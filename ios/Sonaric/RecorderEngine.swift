import AVFoundation
import Foundation
import QuartzCore
import SonaricDSP
import UIKit

enum RecState {
    case idle, starting, recording, paused, saving
}

enum AudioSessionSetup {
    /// One session for everything: record and play at the same time, other apps' audio may continue.
    static func prepare() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(
            .playAndRecord, mode: .default,
            options: [.defaultToSpeaker, .allowBluetooth, .mixWithOthers]
        )
        try? session.setActive(true)
    }

    static var headphonesConnected: Bool {
        let ports: [AVAudioSession.Port] = [.headphones, .bluetoothA2DP, .bluetoothHFP, .bluetoothLE, .usbAudio, .carAudio, .airPlay]
        return AVAudioSession.sharedInstance().currentRoute.outputs.contains { ports.contains($0.portType) }
    }
}

final class RecorderEngine: ObservableObject {
    @Published private(set) var state: RecState = .idle
    @Published private(set) var elapsed: TimeInterval = 0
    @Published private(set) var level: Float = 0
    @Published private(set) var levelHistory: [Float] = []
    @Published private(set) var tooLoud = false
    @Published private(set) var headphones = false
    @Published private(set) var savedTick = 0
    @Published var message: String?

    private let engine = AVAudioEngine()
    private let queue = DispatchQueue(label: "app.sonaric.dsp", qos: .userInitiated)

    // Only touched on `queue`.
    private var chain: DspChain?
    private var sink: FileSink?
    private var fileURL: URL?
    private var rate: Double = 48_000
    private var framesWritten: Int64 = 0
    private var paused = false
    private var loudHoldUntil: CFTimeInterval = 0
    private var historyTick = 0

    private var observers: [NSObjectProtocol] = []

    init() {
        headphones = AudioSessionSetup.headphonesConnected
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: AVAudioSession.routeChangeNotification, object: nil, queue: .main) { [weak self] _ in
            self?.headphones = AudioSessionSetup.headphonesConnected
        })
        observers.append(center.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] note in
            guard let self = self,
                  let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt,
                  AVAudioSession.InterruptionType(rawValue: raw) == .began else { return }
            if self.state == .recording {
                self.pause()
                self.message = "Recording paused by another app or a call. Tap resume when you are ready."
            }
        })
        observers.append(center.addObserver(forName: .AVAudioEngineConfigurationChange, object: engine, queue: .main) { [weak self] _ in
            self?.handleConfigurationChange()
        })
    }

    deinit {
        observers.forEach { NotificationCenter.default.removeObserver($0) }
    }

    // MARK: control

    func start(settings: AppSettings, store: RecordingStore, started: @escaping (Bool) -> Void) {
        guard state == .idle else { return }
        state = .starting
        AVAudioSession.sharedInstance().requestRecordPermission { [weak self] granted in
            DispatchQueue.main.async {
                guard let self = self else { return }
                guard granted else {
                    self.state = .idle
                    self.message = "The microphone is turned off. Open Settings, choose Sonaric, and allow Microphone."
                    started(false)
                    return
                }
                started(self.begin(settings: settings, store: store))
            }
        }
    }

    private func begin(settings: AppSettings, store: RecordingStore) -> Bool {
        do {
            let session = AVAudioSession.sharedInstance()
            let mode: AVAudioSession.Mode = settings.echoCancel ? .voiceChat : (settings.profile.rawSource ? .measurement : .default)
            try session.setCategory(.playAndRecord, mode: mode, options: [.defaultToSpeaker, .allowBluetooth, .mixWithOthers])
            try? session.setPreferredSampleRate(settings.quality == .low || settings.quality == .medium ? 44_100 : 48_000)
            try session.setActive(true)

            let input = engine.inputNode
            let format = input.outputFormat(forBus: 0)
            guard format.sampleRate > 0, format.channelCount > 0 else {
                throw SinkError.cannotOpen
            }

            var cfg = DspChain.Config()
            cfg.sampleRate = Int(format.sampleRate)
            cfg.gainDb = settings.gainDb
            cfg.highPassHz = settings.rumbleFilter ? 90 : 0
            cfg.noiseStrength = settings.noiseOn ? settings.noiseStrength : 0
            cfg.leveler = settings.leveler
            cfg.limiter = true

            let url = store.newFileURL(fileExtension: settings.quality.fileExtension)
            let newSink = try FileSink(url: url, rate: format.sampleRate, quality: settings.quality)
            let newChain = DspChain(cfg)

            queue.sync {
                self.chain = newChain
                self.sink = newSink
                self.fileURL = url
                self.rate = format.sampleRate
                self.framesWritten = 0
                self.paused = false
                self.historyTick = 0
            }

            input.removeTap(onBus: 0)
            input.installTap(onBus: 0, bufferSize: 4096, format: format) { [weak self] buffer, _ in
                self?.ingest(buffer)
            }
            engine.prepare()
            try engine.start()

            elapsed = 0
            level = 0
            levelHistory = []
            tooLoud = false
            headphones = AudioSessionSetup.headphonesConnected
            state = .recording
            if settings.haptics { UIImpactFeedbackGenerator(style: .medium).impactOccurred() }
            return true
        } catch {
            engine.inputNode.removeTap(onBus: 0)
            queue.sync {
                self.sink?.close()
                if let url = self.fileURL { try? FileManager.default.removeItem(at: url) }
                self.chain = nil
                self.sink = nil
                self.fileURL = nil
            }
            state = .idle
            message = "Could not start recording. Check that no other app is using the microphone."
            return false
        }
    }

    func pause() {
        guard state == .recording else { return }
        queue.async { self.paused = true }
        state = .paused
        level = 0
    }

    func resume() {
        guard state == .paused else { return }
        queue.async { self.paused = false }
        state = .recording
    }

    func stop(haptics: Bool = true) {
        guard state == .recording || state == .paused else { return }
        state = .saving
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        queue.async { [weak self] in
            guard let self = self else { return }
            if let chain = self.chain, let sink = self.sink {
                var tail = [Float](repeating: 0, count: DspChain.flushCapacity())
                let m = tail.withUnsafeMutableBufferPointer { chain.flush($0.baseAddress!) }
                if m > 0 { sink.write(tail, count: m) }
                self.framesWritten += Int64(max(0, m))
                sink.close()
            }
            let frames = self.framesWritten
            let url = self.fileURL
            let failed = self.sink?.failed ?? false
            self.chain = nil
            self.sink = nil
            self.fileURL = nil
            self.framesWritten = 0
            self.paused = false
            DispatchQueue.main.async {
                if frames <= 0, let url = url {
                    try? FileManager.default.removeItem(at: url)
                    self.message = "Nothing was recorded."
                } else if failed {
                    self.message = "Saved, but the phone ran into a problem while writing. Check free space."
                } else {
                    self.message = "Saved to your library."
                }
                self.state = .idle
                self.elapsed = 0
                self.level = 0
                self.savedTick += 1
                if haptics { UIImpactFeedbackGenerator(style: .light).impactOccurred() }
            }
        }
    }

    private func handleConfigurationChange() {
        guard state == .recording || state == .paused else { return }
        let newRate = engine.inputNode.outputFormat(forBus: 0).sampleRate
        let oldRate = queue.sync { self.rate }
        if newRate == oldRate {
            engine.prepare()
            try? engine.start()
        } else {
            message = "The microphone changed, so the recording was saved."
            stop(haptics: false)
        }
    }

    // MARK: audio thread

    private func ingest(_ buffer: AVAudioPCMBuffer) {
        let n = Int(buffer.frameLength)
        guard n > 0, let channels = buffer.floatChannelData else { return }
        let count = Int(buffer.format.channelCount)
        var mono = [Float](repeating: 0, count: n)
        if count == 1 {
            let p = channels[0]
            for i in 0..<n { mono[i] = p[i] }
        } else {
            let inv = 1 / Float(count)
            for c in 0..<count {
                let p = channels[c]
                for i in 0..<n { mono[i] += p[i] * inv }
            }
        }
        queue.async { [weak self] in
            self?.process(mono)
        }
    }

    private func process(_ mono: [Float]) {
        guard let chain = chain, let sink = sink else { return }
        if paused { return }
        let n = mono.count
        var peak: Float = 0
        for v in mono {
            let a = abs(v)
            if a > peak { peak = a }
        }
        var out = [Float](repeating: 0, count: n + DspChain.extraCapacity())
        let written = mono.withUnsafeBufferPointer { input in
            out.withUnsafeMutableBufferPointer { output in
                chain.process(input.baseAddress!, count: n, output: output.baseAddress!)
            }
        }
        if written > 0 {
            sink.write(out, count: written)
            framesWritten += Int64(written)
        }

        let db = 20 * log10(max(peak, 1e-6))
        let meter = min(1, max(0, (db + 60) / 60))
        let now = CACurrentMediaTime()
        if peak >= 0.98 { loudHoldUntil = now + 1.5 }
        let loud = now < loudHoldUntil
        let seconds = Double(framesWritten) / rate
        historyTick += 1
        let addBar = historyTick % 2 == 0
        DispatchQueue.main.async {
            self.level = meter
            self.tooLoud = loud
            self.elapsed = seconds
            if addBar {
                var h = self.levelHistory
                h.append(meter)
                if h.count > 72 { h.removeFirst(h.count - 72) }
                self.levelHistory = h
            }
        }
    }
}
