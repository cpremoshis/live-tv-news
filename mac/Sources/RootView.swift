import SwiftUI

struct RootView: View {
    let model: AppModel

    var body: some View {
        GeometryReader { geo in
            let layout = model.multi.map { TileLayout(count: $0.channels.count, size: geo.size) }
            ZStack(alignment: .topLeading) {
                Color.black
                if model.mode == .guide { GuideView(model: model) }

                // Keyed by player, so a tile that goes full screen keeps its running video.
                ForEach(panes(in: geo.size, layout: layout)) { pane in
                    VideoPane(player: pane.player, compact: model.multi != nil || model.mode == .guide)
                        .overlay {
                            Color.clear.contentShape(.rect)
                                .onTapGesture { click(tile: pane.index) }
                                .contextMenu { videoMenu(tile: pane.index) }
                        }
                        .frame(width: pane.frame.width, height: pane.frame.height)
                        .offset(x: pane.frame.minX, y: pane.frame.minY)
                }
                if let multi = model.multi, let layout {
                    let frame = layout.frames[multi.focus]
                    // The highlighted tile has the sound; red while it is being moved.
                    Rectangle()
                        .strokeBorder(multi.moving ? Palette.live : Palette.highlight, lineWidth: multi.moving ? 5 : 3)
                        .frame(width: frame.width, height: frame.height)
                        .offset(x: frame.minX, y: frame.minY)
                        .allowsHitTesting(false)
                }

                if model.mode == .watching, model.bannerVisible, let current = model.current {
                    InfoBanner(model: model, channel: current)
                        .frame(maxHeight: .infinity, alignment: .bottom)
                        .transition(.move(edge: .bottom))
                }
                if model.mode == .channelList {
                    ChannelListView(model: model).transition(.move(edge: .leading))
                }
                if model.mode == .multiPicker {
                    MultiPickerView(model: model)
                        .frame(maxWidth: .infinity, alignment: .trailing)
                        .transition(.move(edge: .trailing))
                }

                if let toast = model.toast {
                    Text(toast)
                        .font(.system(size: 15))
                        .foregroundStyle(Palette.text)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 8)
                        .background(Palette.panel, in: .rect(cornerRadius: 6))
                        .frame(maxWidth: .infinity)
                        .padding(.top, Metrics.top)
                }
                if let error = model.error {
                    Text(error)
                        .font(.system(size: 20))
                        .foregroundStyle(Palette.text)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
            }
            .animation(.easeOut(duration: 0.2), value: model.mode)
            .animation(.easeOut(duration: 0.2), value: model.bannerVisible)
        }
        .ignoresSafeArea()
        .onChange(of: idle) { hidePointer(idle) }
    }

    // MARK: Video placement

    private struct Pane: Identifiable {
        let player: LivePlayer
        let index: Int
        let frame: CGRect
        var id: ObjectIdentifier { player.id }
    }

    private func panes(in size: CGSize, layout: TileLayout?) -> [Pane] {
        if let multi = model.multi, let layout {
            return multi.players.enumerated().map { Pane(player: $1, index: $0, frame: layout.frames[$0]) }
        }
        var frame = CGRect(origin: .zero, size: size)
        if model.mode == .guide {
            let preview = GuideView.previewSize
            frame = CGRect(
                x: size.width - Metrics.margin - preview.width, y: Metrics.top,
                width: preview.width, height: preview.height)
        }
        return [Pane(player: model.main, index: 0, frame: frame)]
    }

    // MARK: Mouse

    private func click(tile: Int) {
        let double = NSApp.currentEvent?.clickCount == 2
        switch model.mode {
        case .watching: if double { model.window?.toggleFullScreen(nil) } else { model.showBanner() }
        case .guide: if let ch = model.main.channel { model.select(ch) }
        case .channelList: model.closeChannelList()
        case .multiPicker: model.closeMultiPicker()
        case .multiView: if double { model.watchTile(tile) } else { model.focusTile(tile) }
        }
    }

    @ViewBuilder
    private func videoMenu(tile: Int) -> some View {
        if let multi = model.multi {
            Button("Watch \(multi.channels[tile].name)") { model.watchTile(tile) }
            FavoriteButton(model: model, channel: multi.channels[tile])
            Divider()
            Button("Change Channels…") { model.openMultiPicker() }
            Button("Exit Multi-view") { model.exitMultiView() }
        } else {
            Button("Guide") { model.openGuide() }
            Button("Channel List") { model.openChannelList() }
            Button("Multi-view…") { model.openMultiPicker() }
            Divider()
            FavoriteButton(model: model, channel: model.favoriteTarget)
        }
    }

    /// Nothing on screen but video, and the mouse is resting.
    private var idle: Bool {
        !model.pointerActive && (model.mode == .watching || model.mode == .multiView)
    }

    private func hidePointer(_ hide: Bool) {
        for button in [NSWindow.ButtonType.closeButton, .miniaturizeButton, .zoomButton] {
            model.window?.standardWindowButton(button)?.isHidden = hide
        }
        if hide, NSApp.isActive, model.window?.isKeyWindow == true { NSCursor.setHiddenUntilMouseMoves(true) }
    }
}

/// Bottom "now watching" banner shown after a channel change, on Return or on a click.
struct InfoBanner: View {
    let model: AppModel
    let channel: Channel

    var body: some View {
        HStack(spacing: 20) {
            ChannelLogo(channel: channel, padding: 10).frame(width: 128, height: 72)
            VStack(alignment: .leading, spacing: 5) {
                HStack(spacing: 10) {
                    Text(String(channel.number))
                        .font(.system(size: 22, weight: .medium))
                        .foregroundStyle(Palette.textDim)
                    Text(channel.name)
                        .font(.system(size: 26, weight: .semibold))
                        .foregroundStyle(Palette.text)
                    LiveBadge()
                    if model.favorites.contains(channel.id) {
                        Image(systemName: "star.fill").foregroundStyle(Palette.star)
                    }
                }
                HStack(spacing: 6) {
                    Image(systemName: "antenna.radiowaves.left.and.right").font(.system(size: 12))
                    Text(model.place(channel)).font(.system(size: 14))
                    if let language = channel.language {
                        Text("·").font(.system(size: 14))
                        Image(systemName: languageSymbol).font(.system(size: 12))
                        Text(language).font(.system(size: 14))
                    }
                }
                .foregroundStyle(Palette.textDim)
                HStack(spacing: 22) {
                    HStack(spacing: 5) {
                        KeyHint(symbols: ["arrowkeys.up.filled"]) { model.step(-1) }
                            .accessibilityLabel("Previous channel")
                        KeyHint(symbols: ["arrowkeys.down.filled"], label: "Change channel") { model.step(1) }
                            .accessibilityLabel("Next channel")
                    }
                    KeyHint(symbols: ["arrowkeys.left.filled"], label: "Channel list") { model.openChannelList() }
                    KeyHint(symbols: ["arrowkeys.right.filled"], label: "Multi-view") { model.openMultiPicker() }
                    KeyHint(symbols: ["escape"], label: model.returnToMulti == nil ? "Guide" : "Back to multi-view") {
                        model.back()
                    }
                }
            }
            Spacer()
            TimelineView(.everyMinute) { context in
                Text(context.date, format: .dateTime.hour().minute())
                    .font(.system(size: 22))
                    .foregroundStyle(Palette.text)
            }
        }
        .lineLimit(1)
        .padding(.horizontal, Metrics.margin)
        .padding(.vertical, 18)
        .background(Palette.background)
    }
}
