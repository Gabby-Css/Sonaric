import SwiftUI
import UniformTypeIdentifiers
import UIKit

struct RecordView: View {
    @EnvironmentObject private var settings: SettingsStore
    @EnvironmentObject private var recorder: RecorderEngine
    @EnvironmentObject private var music: MusicController
    @EnvironmentObject private var store: RecordingStore

    @State private var pickingMusic = false

    private var active: Bool { recorder.state == .recording || recorder.state == .paused }
    private var locked: Bool { active || recorder.state == .starting || recorder.state == .saving }

    var body: some View {
        VStack(spacing: 0) {
            header
            ScrollView {
                VStack(spacing: 12) {
                    MusicCard(pickMusic: { pickingMusic = true }, recording: active)
                    SoundCard(locked: locked)
                    QualityCard(locked: locked)
                }
                .padding(.horizontal, 16)
                .padding(.top, 8)
                .padding(.bottom, 16)
            }
        }
        .fileImporter(isPresented: $pickingMusic, allowedContentTypes: [.audio], allowsMultipleSelection: true) { result in
            if case .success(let urls) = result, !urls.isEmpty {
                music.setQueue(urls)
            }
        }
    }

    private var header: some View {
        VStack(spacing: 8) {
            HStack {
                routePill
                Spacer()
            }
            .padding(.horizontal, 16)

            VStack(spacing: 6) {
                statusLine

                Text(formatClock(recorder.elapsed))
                    .font(.system(size: 60, weight: .light).monospacedDigit())
                    .minimumScaleFactor(0.5)
                    .lineLimit(1)
                    .foregroundStyle(Brand.text)
                    .accessibilityLabel("Recording time \(formatClock(recorder.elapsed))")

                Text(settings.value.quality.label + "  ·  " + settings.value.quality.detail)
                    .font(.caption)
                    .foregroundStyle(Brand.textMuted)

                LiveWave(history: recorder.levelHistory, active: recorder.state == .recording)
                    .frame(height: 64)
                    .padding(.top, 6)
                    .accessibilityHidden(true)

                Text(recorder.tooLoud ? "Too loud. Lower the input level." : (active ? "Level \(Int(recorder.level * 60 - 60)) dB" : " "))
                    .font(.caption.weight(.medium))
                    .foregroundStyle(recorder.tooLoud ? Brand.amber : Brand.textMuted)
                    .frame(minHeight: 18)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .frame(maxWidth: .infinity)
            .glass(radius: 28)
            .padding(.horizontal, 16)

            HStack(spacing: 28) {
                RoundGlassButton(
                    systemImage: recorder.state == .paused ? "play.fill" : "pause.fill",
                    label: recorder.state == .paused ? "Resume recording" : "Pause recording",
                    enabled: active
                ) {
                    if recorder.state == .paused { recorder.resume() } else { recorder.pause() }
                }
                recordButton
                Color.clear.frame(width: 64, height: 64)
            }
            .padding(.top, 4)
        }
        .padding(.top, 8)
    }

    private var routePill: some View {
        HStack(spacing: 6) {
            Image(systemName: recorder.headphones ? "headphones" : "speaker.wave.2.fill")
                .foregroundStyle(recorder.headphones ? Brand.mint : Brand.amber)
            Text(recorder.headphones ? "Headphones" : "Speaker")
                .font(.caption)
                .foregroundStyle(Brand.text)
        }
        .padding(.horizontal, 12)
        .frame(minHeight: 36)
        .glass(radius: 18)
    }

    private var statusLine: some View {
        let (text, color): (String, Color) = {
            switch recorder.state {
            case .idle: return ("READY", Brand.textMuted)
            case .starting: return ("STARTING", Brand.amber)
            case .recording: return ("RECORDING", Brand.coralText)
            case .paused: return ("PAUSED", Brand.amber)
            case .saving: return ("SAVING", Brand.cyan)
            }
        }()
        return HStack(spacing: 8) {
            Circle().fill(color).frame(width: 8, height: 8)
            Text(text).font(.subheadline.weight(.medium)).foregroundStyle(color)
        }
        .accessibilityElement(children: .combine)
    }

    private var recordButton: some View {
        let enabled = recorder.state == .idle || active
        let label = active ? "Stop and save recording" : "Start recording"
        return Button(action: toggleRecord) {
            ZStack {
                Circle()
                    .fill(Brand.coral.opacity(0.22))
                    .frame(width: 104, height: 104)
                    .scaleEffect(recorder.state == .recording ? 1 + CGFloat(recorder.level) * 0.22 : 1)
                    .animation(.easeOut(duration: 0.09), value: recorder.level)
                Circle()
                    .fill(Brand.recordGradient)
                    .frame(width: 84, height: 84)
                    .overlay(
                        Circle().fill(LinearGradient(colors: [Color.white.opacity(0.25), Color.white.opacity(0)], startPoint: .top, endPoint: .bottom))
                    )
                    .overlay(Circle().strokeBorder(Color.white.opacity(0.45), lineWidth: 1))
                Image(systemName: active ? "stop.fill" : "mic.fill")
                    .font(.system(size: active ? 30 : 34, weight: .semibold))
                    .foregroundStyle(Color.white)
            }
            .frame(width: 112, height: 112)
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.5)
        .accessibilityLabel(label)
    }

    private func toggleRecord() {
        switch recorder.state {
        case .idle:
            recorder.start(settings: settings.value, store: store) { started in
                if started && settings.value.musicAutoStart && !music.queue.isEmpty {
                    music.play()
                }
            }
        case .recording, .paused:
            if settings.value.musicAutoStart { music.pause() }
            recorder.stop(haptics: settings.value.haptics)
        default:
            break
        }
    }
}

/// Scrolling loudness bars while recording.
struct LiveWave: View {
    let history: [Float]
    let active: Bool

    var body: some View {
        Canvas { gc, size in
            let n = 72
            let gap: CGFloat = 3
            let barW = max(1, (size.width - gap * CGFloat(n - 1)) / CGFloat(n))
            let offset = n - history.count
            for i in 0..<n {
                let idx = i - offset
                let v: CGFloat = idx >= 0 && idx < history.count ? CGFloat(history[idx]) : 0
                let h = max(3, v * size.height)
                let rect = CGRect(x: CGFloat(i) * (barW + gap), y: (size.height - h) / 2, width: barW, height: h)
                let path = Path(roundedRect: rect, cornerRadius: barW / 2)
                if idx >= 0 && active {
                    gc.fill(path, with: .linearGradient(
                        Gradient(colors: [Brand.cyan, Brand.violet, Brand.coral]),
                        startPoint: CGPoint(x: 0, y: 0), endPoint: CGPoint(x: 0, y: size.height)
                    ))
                } else {
                    gc.fill(path, with: .color(Color.white.opacity(0.18)))
                }
            }
        }
    }
}

// MARK: - cards

private struct MusicCard: View {
    @EnvironmentObject private var settings: SettingsStore
    @EnvironmentObject private var recorder: RecorderEngine
    @EnvironmentObject private var music: MusicController

    let pickMusic: () -> Void
    let recording: Bool

    var body: some View {
        GlassCard("Backing music", trailing: changeButton) {
            if music.queue.isEmpty {
                Text("Play a song while you record. Pick one or more tracks from your iPhone.")
                    .font(.body).foregroundStyle(Brand.textMuted)
                PrimaryButton(title: "Choose music", systemImage: "music.note", action: pickMusic)
            } else {
                VStack(alignment: .leading, spacing: 2) {
                    Text(music.current?.title ?? "-")
                        .font(.body.weight(.medium)).foregroundStyle(Brand.text).lineLimit(1)
                    Text(trackLine).font(.caption).foregroundStyle(Brand.textMuted)
                }
                ProgressView(value: music.duration > 0 ? music.position / music.duration : 0)
                    .tint(Brand.violet)
                HStack {
                    Spacer()
                    RoundGlassButton(systemImage: "backward.fill", label: "Previous track", size: 48) { music.previous() }
                    Spacer()
                    Button {
                        music.toggle()
                    } label: {
                        Image(systemName: music.isPlaying ? "pause.fill" : "play.fill")
                            .font(.system(size: 24, weight: .semibold))
                            .foregroundStyle(Brand.ink)
                            .frame(width: 56, height: 56)
                            .background(Circle().fill(Brand.violet))
                            .overlay(Circle().strokeBorder(Color.white.opacity(0.35), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(music.isPlaying ? "Pause music" : "Play music")
                    Spacer()
                    RoundGlassButton(systemImage: "forward.fill", label: "Next track", size: 48) { music.next() }
                    Spacer()
                }
                SliderRow(
                    label: "Music volume",
                    valueText: "\(Int((music.volume * 100).rounded()))%",
                    value: Binding(
                        get: { music.volume },
                        set: { v in
                            music.volume = v
                            settings.update { $0.musicVolume = v }
                        }
                    ),
                    range: 0...1
                )
                ToggleRow(
                    title: "Start with recording",
                    subtitle: "Music begins when you press record",
                    isOn: settings.binding(\.musicAutoStart)
                )
                ToggleRow(
                    title: "Loop playlist",
                    isOn: Binding(
                        get: { settings.value.musicLoop },
                        set: { v in
                            music.loop = v
                            settings.update { $0.musicLoop = v }
                        }
                    )
                )
                if let error = music.error {
                    Text(error).font(.caption).foregroundStyle(Brand.amber)
                }
                routeHint
            }
        }
    }

    private var trackLine: String {
        var line = "\(formatClock(music.position)) / \(formatClock(music.duration))"
        if music.queue.count > 1 { line += "  ·  track \(music.index + 1) of \(music.queue.count)" }
        return line
    }

    private var changeButton: AnyView? {
        guard !music.queue.isEmpty else { return nil }
        return AnyView(
            Button(music.queue.count > 1 ? "Change (\(music.queue.count))" : "Change", action: pickMusic)
                .font(.subheadline.weight(.medium))
                .foregroundStyle(Brand.cyan)
                .frame(minHeight: 44)
        )
    }

    @ViewBuilder
    private var routeHint: some View {
        if recording || music.isPlaying {
            if recorder.headphones {
                Text("Headphones connected. Your voice is recorded without the music.")
                    .font(.subheadline.weight(.medium)).foregroundStyle(Brand.mint)
            } else {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Music is playing from the speaker, so the mic will pick it up.")
                        .font(.subheadline.weight(.medium)).foregroundStyle(Brand.amber)
                    if !recording {
                        Text("Plug in headphones, or turn on Echo cancel in the Sound card.")
                            .font(.caption).foregroundStyle(Brand.textMuted)
                    }
                }
            }
        }
    }
}

private struct SoundCard: View {
    @EnvironmentObject private var settings: SettingsStore
    let locked: Bool

    var body: some View {
        let s = settings.value
        GlassCard("Sound", trailing: lockedNote) {
            Text("What are you recording?").font(.caption).foregroundStyle(Brand.textMuted)
            HStack(spacing: 8) {
                ForEach(Array(Profile.allCases.prefix(2))) { p in
                    ChoiceChip(label: p.label, selected: s.profile == p, enabled: !locked) {
                        settings.update { $0 = $0.applying(profile: p) }
                    }
                }
            }
            HStack(spacing: 8) {
                ForEach(Array(Profile.allCases.dropFirst(2))) { p in
                    ChoiceChip(label: p.label, selected: s.profile == p, enabled: !locked) {
                        settings.update { $0 = $0.applying(profile: p) }
                    }
                }
            }
            Text(s.profile.blurb).font(.caption).foregroundStyle(Brand.textMuted)
            ToggleRow(
                title: "Remove background noise",
                subtitle: "Fans, hiss, hum, traffic and room tone",
                isOn: settings.binding(\.noiseOn), enabled: !locked
            )
            SliderRow(
                label: "Noise removal strength",
                valueText: s.noiseStrength < 0.34 ? "Light" : (s.noiseStrength < 0.67 ? "Balanced" : "Strong"),
                value: settings.binding(\.noiseStrength),
                range: 0.1...1,
                enabled: !locked && s.noiseOn
            )
            ToggleRow(
                title: "Cut low rumble",
                subtitle: "Removes handling thumps and wind below 90 Hz",
                isOn: settings.binding(\.rumbleFilter), enabled: !locked
            )
            ToggleRow(
                title: "Even out volume",
                subtitle: "Lifts quiet speech, tames loud peaks",
                isOn: settings.binding(\.leveler), enabled: !locked
            )
            SliderRow(
                label: "Input boost",
                valueText: (s.gainDb > 0 ? "+" : "") + "\(Int(s.gainDb.rounded())) dB",
                value: settings.binding(\.gainDb),
                range: -12...24,
                step: 1,
                enabled: !locked
            )
            ToggleRow(
                title: "Echo cancel",
                subtitle: "For music from the speaker. Voice-call style capture",
                isOn: settings.binding(\.echoCancel), enabled: !locked
            )
        }
    }

    private var lockedNote: AnyView? {
        guard locked else { return nil }
        return AnyView(Text("Locked while recording").font(.caption).foregroundStyle(Brand.textMuted))
    }
}

private struct QualityCard: View {
    @EnvironmentObject private var settings: SettingsStore
    let locked: Bool

    var body: some View {
        GlassCard("Quality", trailing: lockedNote) {
            ForEach(Quality.allCases) { q in
                QualityRow(q: q, selected: settings.value.quality == q, enabled: !locked) {
                    settings.update { $0.quality = q }
                }
            }
        }
    }

    private var lockedNote: AnyView? {
        guard locked else { return nil }
        return AnyView(Text("Locked while recording").font(.caption).foregroundStyle(Brand.textMuted))
    }
}

private struct QualityRow: View {
    let q: Quality
    let selected: Bool
    let enabled: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(q.label).font(.body.weight(.medium)).foregroundStyle(Brand.text)
                    Text(q.tagline).font(.caption).foregroundStyle(Brand.textMuted)
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 2) {
                    Text(q.detail).font(.subheadline.weight(.medium))
                        .foregroundStyle(selected ? Brand.cyan : Brand.textMuted)
                    Text("about \(formatSize(Int64(q.bytesPerSecond * 60))) / min")
                        .font(.caption).foregroundStyle(Brand.textMuted)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 8)
            .frame(minHeight: 60)
            .background(RoundedRectangle(cornerRadius: 16, style: .continuous).fill(Brand.scrim.opacity(0.6)))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .strokeBorder(selected ? Brand.violet : Color.white.opacity(0.45), lineWidth: selected ? 2 : 1)
            )
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.5)
        .accessibilityAddTraits(selected ? [.isSelected] : [])
    }
}
