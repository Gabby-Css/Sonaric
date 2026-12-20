import SwiftUI
import UniformTypeIdentifiers

struct EnhanceSource: Identifiable {
    let id = UUID()
    let url: URL
    let name: String
    let scoped: Bool
}

struct LibraryView: View {
    @EnvironmentObject private var store: RecordingStore
    @EnvironmentObject private var player: PlayerController

    @State private var query = ""
    @State private var open: RecordingItem?
    @State private var importing = false
    @State private var enhanceTarget: EnhanceSource?

    private var filtered: [RecordingItem] {
        let q = query.trimmingCharacters(in: .whitespaces)
        return q.isEmpty ? store.items : store.items.filter { $0.name.localizedCaseInsensitiveContains(q) }
    }

    var body: some View {
        VStack(spacing: 12) {
            HStack {
                Text("Library").font(.largeTitle.weight(.semibold)).foregroundStyle(Brand.text)
                Spacer()
                if !store.items.isEmpty {
                    Text("\(store.items.count) recording\(store.items.count == 1 ? "" : "s")")
                        .font(.caption).foregroundStyle(Brand.textMuted)
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)

            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass").foregroundStyle(Brand.textMuted)
                TextField("Search recordings", text: $query)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .foregroundStyle(Brand.text)
                if !query.isEmpty {
                    Button {
                        query = ""
                    } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(Brand.textMuted)
                    }
                    .accessibilityLabel("Clear search")
                }
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 48)
            .glass(radius: 24)
            .padding(.horizontal, 16)

            if filtered.isEmpty {
                emptyState
            } else {
                ScrollView {
                    LazyVStack(spacing: 10) {
                        ForEach(filtered) { item in
                            Button {
                                open = item
                            } label: {
                                RecordingRow(item: item)
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("Open \(item.name)")
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 12)
                }
            }

            SecondaryButton(title: "Clean a file", systemImage: "wand.and.stars") { importing = true }
                .padding(.bottom, 4)
        }
        .onAppear { store.refresh() }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.audio], allowsMultipleSelection: false) { result in
            if case .success(let urls) = result, let url = urls.first {
                enhanceTarget = EnhanceSource(url: url, name: url.deletingPathExtension().lastPathComponent, scoped: true)
            }
        }
        .sheet(item: $open) { item in
            PlayerSheet(item: item) { picked in
                open = nil
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) {
                    enhanceTarget = EnhanceSource(url: picked.url, name: picked.name, scoped: false)
                }
            }
        }
        .sheet(item: $enhanceTarget) { target in
            EnhanceSheet(source: target)
        }
    }

    private var emptyState: some View {
        VStack(spacing: 12) {
            Spacer()
            Image(systemName: "waveform")
                .font(.system(size: 44, weight: .light))
                .foregroundStyle(Brand.cyan)
            Text(query.isEmpty ? "No recordings yet" : "Nothing matches \"\(query)\"")
                .font(.headline).foregroundStyle(Brand.text)
            Text(query.isEmpty
                 ? "Press the red button on the Record tab. Your recordings show up here and in the Files app."
                 : "Try a different word.")
                .font(.subheadline).foregroundStyle(Brand.textMuted)
                .multilineTextAlignment(.center)
                .padding(.horizontal, 32)
            Spacer()
        }
        .frame(maxWidth: .infinity)
    }
}

private struct RecordingRow: View {
    let item: RecordingItem

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "play.fill")
                .foregroundStyle(Brand.cyan)
                .frame(width: 44, height: 44)
                .background(Circle().fill(Brand.scrim.opacity(0.6)))
                .overlay(Circle().strokeBorder(Color.white.opacity(0.45), lineWidth: 1))
            VStack(alignment: .leading, spacing: 2) {
                Text(item.name).font(.body.weight(.medium)).foregroundStyle(Brand.text).lineLimit(1)
                Text(item.date.formatted(date: .abbreviated, time: .shortened))
                    .font(.caption).foregroundStyle(Brand.textMuted)
                Text((item.duration > 0 ? formatClock(item.duration) + "  ·  " : "") + item.qualityLabel + "  ·  " + formatSize(item.size))
                    .font(.caption).foregroundStyle(Brand.textMuted).lineLimit(1)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .frame(minHeight: 72)
        .glass(radius: 18)
    }
}
