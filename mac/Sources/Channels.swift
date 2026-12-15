import Foundation
import os

/// The channel list file, shared with the Android app (app/src/main/assets/channels.json).
struct ChannelLineup: Decodable {
    var categories: [Category]
    var channels: [Channel]
}

struct Category: Decodable {
    let id: String
    let name: String
}

struct Channel: Decodable, Identifiable, Equatable {
    let id: String
    let number: Int
    let name: String
    let category: String
    let country: String?
    let language: String?
    let logo: String?
    /// Stream URLs in priority order; later entries are backups.
    let streams: [String]

    /// The streams AVPlayer can open: everything but DASH (.mpd).
    var playableStreams: [String] {
        streams.filter { !(URL(string: $0)?.path.lowercased().hasSuffix(".mpd") ?? false) }
    }
}

/// Loads the lineup: the hosted file (cached on success), then the last cached copy, then the
/// copy built into the app.
enum ChannelRepository {
    /// Same as CHANNEL_LIST_URL in the Android build: the copy on this repo's main branch, so
    /// pushing channels.json updates installed apps. Empty = use the built-in list.
    private static let remoteURL =
        "https://raw.githubusercontent.com/cpremoshis/live-tv-news/main/app/src/main/assets/channels.json"
    private static let log = Logger(subsystem: "com.livenews.mac", category: "Channels")

    private static var cacheFile: URL {
        URL.applicationSupportDirectory.appending(path: "Live News/channels.json")
    }

    static func load() async throws -> ChannelLineup {
        if let url = URL(string: remoteURL) {
            do {
                let request = URLRequest(url: url, timeoutInterval: 10)
                let (data, response) = try await URLSession.shared.data(for: request)
                guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
                let lineup = try parse(data)
                try? FileManager.default.createDirectory(
                    at: cacheFile.deletingLastPathComponent(), withIntermediateDirectories: true)
                try? data.write(to: cacheFile)
                return lineup
            } catch {
                log.warning("Remote channel list unavailable, falling back: \(error)")
            }
            if let data = try? Data(contentsOf: cacheFile), let lineup = try? parse(data) { return lineup }
        }
        guard let bundled = Bundle.main.url(forResource: "channels", withExtension: "json") else {
            throw CocoaError(.fileNoSuchFile)
        }
        return try parse(Data(contentsOf: bundled))
    }

    private static func parse(_ data: Data) throws -> ChannelLineup {
        var lineup = try JSONDecoder().decode(ChannelLineup.self, from: data)
        lineup.channels = lineup.channels
            .filter { !$0.playableStreams.isEmpty }
            .sorted { $0.number < $1.number }
        guard !lineup.channels.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
        return lineup
    }
}

/// Small persisted user state: last watched channel, favorites and last multi-view set.
enum Prefs {
    private static let store = UserDefaults.standard

    static var lastChannel: String? {
        get { store.string(forKey: "last_channel") }
        set { store.set(newValue, forKey: "last_channel") }
    }
    static var favorites: Set<String> {
        get { Set(store.stringArray(forKey: "favorites") ?? []) }
        set { store.set(newValue.sorted(), forKey: "favorites") }
    }
    /// Last multi-view selection, in tile order.
    static var multiView: [String] {
        get { store.stringArray(forKey: "multi_view") ?? [] }
        set { store.set(newValue, forKey: "multi_view") }
    }
}
