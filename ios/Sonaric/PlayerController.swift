import AVFoundation
import Foundation

/// Plays a saved recording, with seek and speed.
final class PlayerController: NSObject, ObservableObject, AVAudioPlayerDelegate {
    @Published private(set) var current: URL?
    @Published private(set) var isPlaying = false
    @Published private(set) var position: TimeInterval = 0
    @Published private(set) var duration: TimeInterval = 0
    @Published private(set) var error: String?
    @Published var rate: Float = 1 {
        didSet { player?.rate = rate }
    }

    private var player: AVAudioPlayer?
    private var timer: Timer?

    func load(_ url: URL) {
        if current == url, player != nil { return }
        stop()
        do {
            let p = try AVAudioPlayer(contentsOf: url)
            p.enableRate = true
            p.delegate = self
            p.prepareToPlay()
            p.rate = rate
            player = p
            current = url
            duration = p.duration
            position = 0
            error = nil
        } catch {
            current = nil
            self.error = "This file could not be played."
        }
    }

    func toggle() {
        guard let p = player else { return }
        if isPlaying {
            p.pause()
            isPlaying = false
            stopTimer()
        } else {
            try? AVAudioSession.sharedInstance().setActive(true)
            if p.currentTime >= p.duration - 0.05 { p.currentTime = 0 }
            if p.play() {
                p.rate = rate
                isPlaying = true
                startTimer()
            }
        }
    }

    func seek(to time: TimeInterval) {
        guard let p = player else { return }
        p.currentTime = max(0, min(duration, time))
        position = p.currentTime
    }

    func skip(by seconds: TimeInterval) {
        seek(to: position + seconds)
    }

    func stop() {
        player?.stop()
        player = nil
        isPlaying = false
        position = 0
        duration = 0
        current = nil
        stopTimer()
    }

    private func startTimer() {
        stopTimer()
        timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in
            guard let self = self, let p = self.player else { return }
            self.position = p.currentTime
        }
    }

    private func stopTimer() {
        timer?.invalidate()
        timer = nil
    }

    func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        DispatchQueue.main.async {
            self.isPlaying = false
            self.stopTimer()
            self.position = self.duration
        }
    }
}
