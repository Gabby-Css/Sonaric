import AVFoundation
import Foundation

struct Track: Identifiable, Equatable {
    let id = UUID()
    let url: URL
    let title: String
}

/// Backing music that plays while you record. Volume 0 to 1 follows a curve so the low end is easy to set.
final class MusicController: NSObject, ObservableObject, AVAudioPlayerDelegate {
    @Published private(set) var queue: [Track] = []
    @Published private(set) var index = 0
    @Published private(set) var isPlaying = false
    @Published private(set) var position: TimeInterval = 0
    @Published private(set) var duration: TimeInterval = 0
    @Published private(set) var error: String?
    @Published var volume: Float = 0.7 {
        didSet { player?.volume = MusicController.amplitude(volume) }
    }
    @Published var loop = true

    private var player: AVAudioPlayer?
    private var timer: Timer?
    private var scoped: [URL] = []

    var current: Track? { queue.indices.contains(index) ? queue[index] : nil }

    static func amplitude(_ v: Float) -> Float { max(0, min(1, v)) * max(0, min(1, v)) }

    func setQueue(_ urls: [URL]) {
        stopAccess()
        pause()
        player = nil
        var tracks: [Track] = []
        for url in urls.prefix(100) {
            if url.startAccessingSecurityScopedResource() { scoped.append(url) }
            tracks.append(Track(url: url, title: url.deletingPathExtension().lastPathComponent))
        }
        queue = tracks
        index = 0
        error = nil
        prepare()
    }

    private func stopAccess() {
        scoped.forEach { $0.stopAccessingSecurityScopedResource() }
        scoped = []
    }

    private func prepare() {
        player?.stop()
        player = nil
        position = 0
        duration = 0
        guard let track = current else { return }
        do {
            let p = try AVAudioPlayer(contentsOf: track.url)
            p.delegate = self
            p.volume = MusicController.amplitude(volume)
            p.prepareToPlay()
            player = p
            duration = p.duration
            error = nil
        } catch {
            self.error = "Could not open \"\(track.title)\". It may be protected or damaged."
        }
    }

    func play() {
        guard let p = player else { return }
        try? AVAudioSession.sharedInstance().setActive(true)
        if p.play() {
            isPlaying = true
            startTimer()
        }
    }

    func pause() {
        player?.pause()
        isPlaying = false
        stopTimer()
    }

    func toggle() {
        if isPlaying { pause() } else { play() }
    }

    func next() { move(to: index + 1) }

    func previous() {
        if position > 3 {
            player?.currentTime = 0
            position = 0
        } else {
            move(to: index - 1)
        }
    }

    func seek(to time: TimeInterval) {
        player?.currentTime = max(0, min(duration, time))
        position = player?.currentTime ?? 0
    }

    private func move(to newIndex: Int) {
        guard !queue.isEmpty else { return }
        let wasPlaying = isPlaying
        var target = newIndex
        if target >= queue.count { target = 0 }
        if target < 0 { target = queue.count - 1 }
        index = target
        prepare()
        if wasPlaying { play() }
    }

    private func startTimer() {
        stopTimer()
        timer = Timer.scheduledTimer(withTimeInterval: 0.25, repeats: true) { [weak self] _ in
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
            let atEnd = self.index + 1 >= self.queue.count
            if atEnd && !self.loop {
                self.isPlaying = false
                self.stopTimer()
                self.position = 0
                self.prepare()
            } else {
                self.isPlaying = true
                self.move(to: self.index + 1)
                self.play()
            }
        }
    }
}
