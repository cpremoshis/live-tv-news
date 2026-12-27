import AVFoundation
import Observation
import os

/// Wraps a single AVPlayer for live HLS channels.
///
/// When a stream fails, or stops moving for `stallLimit` seconds, it goes to the channel's next
/// backup URL; once every URL has failed it waits (3s, 6s, 12s, 24s, then 30s) and starts again
/// from the first URL.
@MainActor @Observable
final class LivePlayer: Identifiable {
    enum Status: Equatable {
        case idle, loading, playing
        case retrying(secondsLeft: Int)
    }

    @ObservationIgnored let player = AVPlayer()
    private(set) var status = Status.idle
    /// The channel currently loaded into the player (may be a guide preview).
    private(set) var channel: Channel?

    /// Cap on the rendition AVPlayer picks (multi-view tiles don't need full HD); zero = no cap.
    @ObservationIgnored var maxResolution = CGSize.zero {
        didSet { player.currentItem?.preferredMaximumResolution = maxResolution }
    }

    @ObservationIgnored private var streamIndex = 0
    @ObservationIgnored private var failedRounds = 0
    @ObservationIgnored private var loadTask: Task<Void, Never>?
    @ObservationIgnored private var watchTask: Task<Void, Never>?

    private static let log = Logger(subsystem: "com.livenews.mac", category: "LivePlayer")
    private static let stallLimit: TimeInterval = 20
    /// Same user agent as the Android app, so both get the same streams from each CDN.
    private static let userAgent =
        "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"

    /// Tune to `ch`. No-op if it is already loaded, unless `force` is set.
    func play(_ ch: Channel, force: Bool = false) {
        if !force, ch.id == channel?.id, status != .idle { return }
        channel = ch
        streamIndex = 0
        failedRounds = 0
        startCurrent()
    }

    /// Reconnect to the live edge, e.g. after the Mac wakes from sleep.
    func reload() {
        if let channel { play(channel, force: true) }
    }

    func stop() {
        loadTask?.cancel()
        watchTask?.cancel()
        player.replaceCurrentItem(with: nil)
        status = .idle
    }

    private func startCurrent() {
        loadTask?.cancel()
        watchTask?.cancel()
        guard let ch = channel else { return }
        status = .loading
        // Clears the previous channel's last frame while the new one loads.
        player.replaceCurrentItem(with: nil)
        let stream = ch.playableStreams[streamIndex]
        Self.log.info("Loading \(ch.id, privacy: .public) stream #\(self.streamIndex): \(stream, privacy: .public)")
        loadTask = Task {
            do {
                let url = try await StreamResolver.resolve(stream)
                if Task.isCancelled { return }
                open(url, referer: ch.referer)
            } catch {
                if !Task.isCancelled { streamFailed("couldn't resolve: \(error)") }
            }
        }
    }

    private func open(_ url: URL, referer: String?) {
        var options: [String: Any] = [AVURLAssetHTTPUserAgentKey: Self.userAgent]
        // Not in the public headers, but AVFoundation has long honored it for HLS playlists and segments.
        if let referer { options["AVURLAssetHTTPHeaderFieldsKey"] = ["Referer": referer] }
        let asset = AVURLAsset(url: url, options: options)
        let item = AVPlayerItem(asset: asset)
        item.preferredMaximumResolution = maxResolution
        player.replaceCurrentItem(with: item)
        player.play()
        watchTask = Task { [weak self] in await self?.watch(item) }
    }

    /// Follows the playback clock. AVPlayer can sit in "waiting" forever without reporting an
    /// error, so a moving clock is the one reliable sign that a live stream works.
    private func watch(_ item: AVPlayerItem) async {
        var lastTime = item.currentTime()
        var lastProgress = Date()
        while true {
            try? await Task.sleep(for: .milliseconds(250))
            if Task.isCancelled { return }
            if item.status == .failed {
                streamFailed(item.error.map { "\($0)" } ?? "unknown error")
                return
            }
            // A live stream should never end or pause.
            if player.rate == 0 { player.play() }
            let time = item.currentTime()
            if player.timeControlStatus == .playing, time != lastTime {
                lastProgress = Date()
                failedRounds = 0
                if status != .playing { status = .playing }
            } else {
                let stalled = Date().timeIntervalSince(lastProgress)
                if stalled > Self.stallLimit {
                    streamFailed("no progress for \(Int(stalled))s")
                    return
                }
                if stalled > 1, status != .loading { status = .loading }
            }
            lastTime = time
        }
    }

    private func streamFailed(_ reason: String) {
        guard let ch = channel else { return }
        Self.log.warning("\(ch.id, privacy: .public) stream #\(self.streamIndex) failed: \(reason, privacy: .public)")
        if streamIndex + 1 < ch.playableStreams.count {
            streamIndex += 1
            startCurrent()
            return
        }
        streamIndex = 0
        failedRounds += 1
        player.replaceCurrentItem(with: nil)
        let wait = min(3 << min(failedRounds - 1, 4), 30)
        loadTask = Task {
            for s in stride(from: wait, to: 0, by: -1) {
                status = .retrying(secondsLeft: s)
                try? await Task.sleep(for: .seconds(1))
                if Task.isCancelled { return }
            }
            startCurrent()
        }
    }
}
