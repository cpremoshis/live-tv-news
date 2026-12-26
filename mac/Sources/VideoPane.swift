import AVFoundation
import SwiftUI

/// The live video, letterboxed to its aspect ratio, with loading / retry status on top. An
/// audio-only channel shows its artwork instead.
struct VideoPane: View {
    let player: LivePlayer
    /// Guide preview and multi-view tiles show smaller status text.
    let compact: Bool

    var body: some View {
        ZStack {
            PlayerSurface(player: player.player)
            if let still = player.channel?.stillImage {
                StillImage(url: still)
            }
            switch player.status {
            case .idle, .playing:
                EmptyView()
            case .loading:
                ProgressView().controlSize(compact ? .small : .large)
            case .retrying(let seconds):
                VStack(spacing: 4) {
                    Text("Stream unavailable")
                        .font(.system(size: compact ? 13 : 20))
                        .foregroundStyle(Palette.text)
                    Text("Retrying in \(seconds)s")
                        .font(.system(size: compact ? 11 : 14))
                        .foregroundStyle(Palette.textDim)
                        .monospacedDigit()
                }
            }
        }
        .background(.black)
    }
}

/// Radio artwork, fitted to the pane. Nothing is drawn until it has loaded.
private struct StillImage: View {
    let url: String
    @State private var loaded: NSImage?

    var body: some View {
        Group {
            if let image = LogoStore.cached(url) ?? loaded {
                Image(nsImage: image).resizable().interpolation(.high).scaledToFit()
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .task(id: url) { loaded = await LogoStore.load(url) }
    }
}

private struct PlayerSurface: NSViewRepresentable {
    let player: AVPlayer

    func makeNSView(context: Context) -> SurfaceView { SurfaceView(player: player) }
    func updateNSView(_ view: SurfaceView, context: Context) {}

    final class SurfaceView: NSView {
        private let playerLayer: AVPlayerLayer

        init(player: AVPlayer) {
            playerLayer = AVPlayerLayer(player: player)
            super.init(frame: .zero)
            wantsLayer = true
            playerLayer.videoGravity = .resizeAspect
            layer?.addSublayer(playerLayer)
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError() }

        override func layout() {
            super.layout()
            // Resize with the window, without Core Animation's default quarter-second lag.
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            playerLayer.frame = bounds
            CATransaction.commit()
        }

        // Clicks belong to the SwiftUI views around the video.
        override func hitTest(_ point: NSPoint) -> NSView? { nil }
    }
}
