import AppKit
import Observation

enum Mode { case watching, channelList, guide, multiPicker, multiView }

struct GuideSection: Identifiable {
    static let favoritesID = "favorites"
    let id: String
    let title: String
    let channels: [Channel]
}

/// A line in the guide, the channel list or the multi-view picker.
enum ListItem: Identifiable {
    case header(GuideSection)
    case row(section: String, channel: Channel)

    var id: String {
        switch self {
        case .header(let section): "h:\(section.id)"
        case .row(let section, let channel): "r:\(section):\(channel.id)"
        }
    }
    var channel: Channel? {
        if case .row(_, let channel) = self { channel } else { nil }
    }
    var sectionID: String {
        switch self {
        case .header(let section): section.id
        case .row(let section, _): section
        }
    }
}

/// An active multi-view grid. The highlighted tile has the sound.
struct MultiView {
    var channels: [Channel]
    var players: [LivePlayer]
    var focus: Int
    /// Set while the highlighted tile is being moved (hold Return); the layout to restore on Esc.
    var moveOrigin: (channels: [Channel], players: [LivePlayer], focus: Int)?

    var moving: Bool { moveOrigin != nil }
}

/// Asks the open list to scroll. `serial` makes repeated requests for the same row distinct.
struct ScrollRequest: Equatable {
    enum Placement { case nearest, top, center }
    let itemID: String
    let placement: Placement
    let serial: Int
}

@MainActor @Observable
final class AppModel {
    static let maxTiles = 4

    private(set) var loading = true
    private(set) var error: String?
    private(set) var channels: [Channel] = []
    private(set) var sections: [GuideSection] = []
    private(set) var favorites = Prefs.favorites
    /// The channel being watched (the guide preview may be playing another one).
    private(set) var current: Channel?
    private(set) var mode = Mode.watching
    private(set) var bannerVisible = false
    private(set) var toast: String?
    private(set) var muted = false
    /// False once the mouse has rested for a few seconds; hides the pointer and window buttons.
    private(set) var pointerActive = true

    /// The full-screen / guide preview player. In multi-view it is one of the tiles.
    private(set) var main = LivePlayer()
    private(set) var multi: MultiView?
    /// Channels ticked in the multi-view picker, in tile order.
    private(set) var picks: [String] = []
    /// Set after going full screen from multi-view: Esc returns to this grid.
    private(set) var returnToMulti: [Channel]?

    /// ID of the highlighted row in whichever list is open.
    private(set) var cursor: String?
    private(set) var scrollRequest: ScrollRequest?

    @ObservationIgnored weak var window: NSWindow?

    @ObservationIgnored private var categories: [Category] = []
    @ObservationIgnored private var bannerTask: Task<Void, Never>?
    @ObservationIgnored private var previewTask: Task<Void, Never>?
    @ObservationIgnored private var toastTask: Task<Void, Never>?
    @ObservationIgnored private var pointerTask: Task<Void, Never>?
    @ObservationIgnored private var hoverPoint = CGPoint.zero
    @ObservationIgnored private var lastPointerMove = Date.distantPast
    /// Runs while Return is down: released in time = OK, held = favorite (or move a tile).
    @ObservationIgnored private var holdTask: Task<Void, Never>?

    func start() async {
        do {
            let lineup = try await ChannelRepository.load()
            channels = lineup.channels
            categories = lineup.categories
            rebuildSections()
            loading = false
            let last = Prefs.lastChannel
            tune(channels.first { $0.id == last } ?? channels[0])
            pointerMoved()
        } catch {
            loading = false
            self.error = "Couldn't download the channel list. Check the internet connection and reopen the app."
        }
    }

    func location(_ ch: Channel) -> String {
        ch.language.map { "\(place(ch))  ·  \($0)" } ?? place(ch)
    }

    /// Just the country (or category), for places that show the language with its own icon.
    func place(_ ch: Channel) -> String {
        ch.country ?? categories.first { $0.id == ch.category }?.name ?? ch.category
    }

    // MARK: - Watching

    func tune(_ ch: Channel) {
        previewTask?.cancel()
        main.play(ch)
        current = ch
        Prefs.lastChannel = ch.id
        showBanner()
    }

    /// Move through the lineup, wrapping. -1 = up the guide, +1 = down.
    func step(_ delta: Int) {
        guard mode == .watching, !channels.isEmpty else { return }
        let i = channels.firstIndex { $0.id == current?.id } ?? 0
        tune(channels[(i + delta + channels.count) % channels.count])
    }

    func showBanner() {
        bannerTask?.cancel()
        bannerVisible = true
        bannerTask = after(4.5) { $0.bannerVisible = false }
    }

    /// Pick a channel from the guide or channel list and watch it.
    func select(_ ch: Channel) {
        mode = .watching
        tune(ch)
    }

    func toggleMute() {
        muted.toggle()
        applyAudio()
        flash(muted ? "Muted" : "Sound on")
    }

    /// After the Mac wakes, every stream is far behind live: reconnect them.
    func reloadStreams() {
        if let multi { multi.players.forEach { $0.reload() } } else { main.reload() }
    }

    // MARK: - Favorites

    /// The channel that a favorite command applies to right now.
    var favoriteTarget: Channel? {
        switch mode {
        case .guide, .channelList: cursorChannel ?? current
        case .multiView: multi.map { $0.channels[$0.focus] }
        case .watching, .multiPicker: current
        }
    }

    func toggleFavorite(_ ch: Channel) {
        let oldIndex = rows.firstIndex { $0.id == cursor }
        if favorites.remove(ch.id) == nil { favorites.insert(ch.id) }
        Prefs.favorites = favorites
        rebuildSections()
        // When the highlighted row leaves Favorites, highlight the row that takes its place.
        if let oldIndex, !rows.contains(where: { $0.id == cursor }) {
            setCursor(rows[min(oldIndex, rows.count - 1)].id)
        }
        if let cursor, mode == .guide || mode == .channelList { scroll(to: cursor, .nearest) }
    }

    private func rebuildSections() {
        var result: [GuideSection] = []
        func add(_ id: String, _ title: String, _ list: [Channel]) {
            if !list.isEmpty { result.append(GuideSection(id: id, title: title, channels: list)) }
        }
        add(GuideSection.favoritesID, "Favorites", channels.filter { favorites.contains($0.id) })
        for category in categories {
            add(category.id, category.name, channels.filter { $0.category == category.id })
        }
        let known = Set(categories.map(\.id))
        add("other", "Other", channels.filter { !known.contains($0.category) })
        sections = result
    }

    // MARK: - Lists (guide, channel list, picker)

    /// Lines of the open list. The picker leaves Favorites out, as every channel is listed once.
    var items: [ListItem] {
        sections
            .filter { mode != .multiPicker || $0.id != GuideSection.favoritesID }
            .flatMap { section in
                [.header(section)] + section.channels.map { .row(section: section.id, channel: $0) }
            }
    }

    private var rows: [ListItem] { items.filter { $0.channel != nil } }

    var cursorItem: ListItem? { items.first { $0.id == cursor } }
    var cursorChannel: Channel? { cursorItem?.channel }

    private func scroll(to id: String, _ placement: ScrollRequest.Placement) {
        scrollRequest = ScrollRequest(itemID: id, placement: placement, serial: (scrollRequest?.serial ?? 0) + 1)
    }

    /// Highlight the playing channel in its region (not its Favorites copy).
    private func cursorToCurrent() {
        let row = rows.first { $0.channel?.id == current?.id && $0.sectionID != GuideSection.favoritesID } ?? rows.first
        cursor = row?.id
        if let row { scroll(to: row.id, .center) }
    }

    private func moveCursor(_ delta: Int) {
        let rows = rows
        guard !rows.isEmpty else { return }
        let old = rows.firstIndex { $0.id == cursor } ?? 0
        let new = min(max(old + delta, 0), rows.count - 1)
        let row = rows[new]
        setCursor(row.id)
        // Moving up onto the first row of a group also reveals the group's header.
        let firstInSection = new == 0 || rows[new - 1].sectionID != row.sectionID
        scroll(to: delta < 0 && firstInSection ? "h:\(row.sectionID)" : row.id, .nearest)
    }

    private func setCursor(_ id: String) {
        guard id != cursor else { return }
        cursor = id
        guard mode == .guide, let ch = cursorChannel else { return }
        // Switch the preview once the highlight has rested here briefly.
        previewTask?.cancel()
        previewTask = after(0.5) { $0.main.play(ch) }
    }

    /// The mouse is over a row in the channel list or multi-view picker. Ignored when it was the
    /// list that moved, not the mouse. Ignored in the guide, where highlighting a channel starts
    /// its preview: there it takes a click or the arrow keys.
    func hover(_ id: String) {
        guard mode != .guide else { return }
        let point = NSEvent.mouseLocation
        guard point != hoverPoint else { return }
        hoverPoint = point
        setCursor(id)
    }

    func jump(toSection id: String) {
        guard let row = rows.first(where: { $0.sectionID == id }) else { return }
        setCursor(row.id)
        scroll(to: "h:\(id)", .top)
    }

    private func jumpSection(_ delta: Int) {
        guard let i = sections.firstIndex(where: { $0.id == cursorItem?.sectionID }) else { return }
        let next = i + delta
        if sections.indices.contains(next) { jump(toSection: sections[next].id) }
    }

    // MARK: - Opening and closing panels

    func openGuide() {
        guard !channels.isEmpty, mode != .guide else { return }
        if multi != nil { leaveMultiView(keeping: gridMain) }
        returnToMulti = nil
        bannerVisible = false
        mode = .guide
        cursorToCurrent()
    }

    /// Leave the guide and carry on with the channel that was playing before it opened.
    func closeGuide() {
        mode = .watching
        if let current { tune(current) }
    }

    func openChannelList() {
        guard !channels.isEmpty, mode != .channelList else { return }
        if mode == .guide { closeGuide() }
        if multi != nil { exitMultiView() }
        bannerVisible = false
        mode = .channelList
        cursorToCurrent()
    }

    func closeChannelList() {
        mode = .watching
    }

    /// Opened from the grid, the picker is ticked with the grid's channels; otherwise with the
    /// current channel plus the last set watched.
    func openMultiPicker() {
        guard !channels.isEmpty, mode != .multiPicker else { return }
        if mode == .guide { closeGuide() }
        if let multi {
            if multi.moving { multiBack() }
            picks = multi.channels.map(\.id)
        } else {
            let last = Prefs.multiView.filter { id in channels.contains { $0.id == id } && id != current?.id }
            picks = Array(([current?.id].compactMap { $0 } + last).prefix(Self.maxTiles))
            returnToMulti = nil
        }
        bannerVisible = false
        mode = .multiPicker
        cursor = rows.first?.id
        if let first = items.first { scroll(to: first.id, .top) }
    }

    func closeMultiPicker() {
        mode = multi != nil ? .multiView : .watching
    }

    // MARK: - Multi-view

    var pickedChannels: [Channel] {
        picks.compactMap { id in channels.first { $0.id == id } }
    }

    func togglePick(_ ch: Channel) {
        if let i = picks.firstIndex(of: ch.id) {
            picks.remove(at: i)
        } else if picks.count >= Self.maxTiles {
            flash("Up to \(Self.maxTiles) channels")
        } else {
            picks.append(ch.id)
        }
    }

    func startMultiViewFromPicks() {
        let chosen = pickedChannels
        guard chosen.count >= 2 else {
            flash("Pick at least 2 channels")
            return
        }
        Prefs.multiView = chosen.map(\.id)
        startMultiView(chosen)
    }

    private func startMultiView(_ chosen: [Channel]) {
        previewTask?.cancel()
        // Channels that are already playing keep their players, so they don't reload.
        let heard = multi.map { $0.channels[$0.focus].id } ?? main.channel?.id
        var running: [String: LivePlayer] = [:]
        for player in multi?.players ?? [main] {
            if let id = player.channel?.id { running[id] = player } else { player.stop() }
        }
        let cap = chosen.count <= 2 ? CGSize(width: 1920, height: 1080) : CGSize(width: 1280, height: 720)
        let players = chosen.map { ch in
            let player = running.removeValue(forKey: ch.id) ?? LivePlayer()
            player.maxResolution = cap
            player.play(ch)
            return player
        }
        running.values.forEach { $0.stop() }

        let focus = chosen.firstIndex { $0.id == heard } ?? 0
        if !players.contains(where: { $0 === main }) { main = players[focus] }
        multi = MultiView(channels: chosen, players: players, focus: focus)
        applyAudio()
        returnToMulti = nil
        bannerVisible = false
        mode = .multiView
    }

    /// Arrow keys in the grid: move the highlight, or the held tile when rearranging.
    private func multiArrow(_ dx: Int, _ dy: Int) {
        guard let multi else { return }
        let count = multi.channels.count
        let centredTile = count == 3 && multi.focus == 2
        // Right with nothing further right: reopen the picker to change the channels.
        if dx > 0, !multi.moving, multi.focus % 2 == 1 || centredTile {
            openMultiPicker()
            return
        }
        var next: Int
        if centredTile {
            // Centred bottom tile: up goes to the top-left tile; left does nothing.
            guard dy < 0 else { return }
            next = 0
        } else {
            let col = min(max(multi.focus % 2 + dx, 0), 1)
            let row = min(max(multi.focus / 2 + dy, 0), 1)
            next = row * 2 + col
            if count == 3, next == 3 { next = 2 }
        }
        guard next != multi.focus, next < count else { return }
        if multi.moving {
            self.multi?.channels.swapAt(multi.focus, next)
            self.multi?.players.swapAt(multi.focus, next)
        }
        focusTile(next)
    }

    func focusTile(_ index: Int) {
        multi?.focus = index
        applyAudio()
    }

    private func startMovingTile() {
        guard let multi, !multi.moving else { return }
        self.multi?.moveOrigin = (multi.channels, multi.players, multi.focus)
    }

    /// Return in the grid: drop a held tile in place, otherwise watch the highlighted tile.
    private func multiOK() {
        guard let multi else { return }
        if multi.moving {
            self.multi?.moveOrigin = nil
            Prefs.multiView = multi.channels.map(\.id)
        } else {
            watchTile(multi.focus)
        }
    }

    /// Watch one tile full screen on its running player; Esc returns to the grid.
    func watchTile(_ index: Int) {
        guard let multi else { return }
        leaveMultiView(keeping: multi.players[index])
        returnToMulti = multi.channels
        mode = .watching
        tune(multi.channels[index])
    }

    /// Esc in the grid: cancel a move in progress, otherwise leave multi-view.
    private func multiBack() {
        if let origin = multi?.moveOrigin {
            multi = MultiView(channels: origin.channels, players: origin.players, focus: origin.focus)
            applyAudio()
        } else {
            exitMultiView()
        }
    }

    /// Leave multi-view for the channel that was playing before it.
    func exitMultiView() {
        guard multi != nil else { return }
        let player = gridMain
        leaveMultiView(keeping: player)
        returnToMulti = nil
        mode = .watching
        if let ch = player.channel { tune(ch) }
    }

    private var gridMain: LivePlayer {
        guard let multi else { return main }
        return multi.players.first { $0 === main } ?? multi.players[multi.focus]
    }

    private func leaveMultiView(keeping player: LivePlayer) {
        multi?.players.filter { $0 !== player }.forEach { $0.stop() }
        multi = nil
        main = player
        current = player.channel ?? current
        main.maxResolution = .zero
        applyAudio()
    }

    private func applyAudio() {
        guard let multi else {
            main.player.isMuted = muted
            return
        }
        for (i, player) in multi.players.enumerated() {
            player.player.isMuted = muted || i != multi.focus
        }
    }

    // MARK: - Input

    /// Esc: closes panels, cancels, or opens the guide, like BACK on the TV remote.
    func back() {
        switch mode {
        case .guide: closeGuide()
        case .channelList: closeChannelList()
        case .multiPicker: closeMultiPicker()
        case .multiView: multiBack()
        case .watching:
            if let returnToMulti { startMultiView(returnToMulti) } else { openGuide() }
        }
    }

    private enum Key {
        static let left: UInt16 = 123, right: UInt16 = 124, down: UInt16 = 125, up: UInt16 = 126
        static let returnKey: UInt16 = 36, enter: UInt16 = 76, escape: UInt16 = 53
        static let pageUp: UInt16 = 116, pageDown: UInt16 = 121
    }

    /// Plain keys work like the TV remote. Returns false to let the system have the key.
    func handleKey(_ event: NSEvent) -> Bool {
        let modifiers: NSEvent.ModifierFlags = [.command, .control, .option]
        guard !channels.isEmpty, event.modifierFlags.isDisjoint(with: modifiers) else { return false }

        if event.keyCode == Key.returnKey || event.keyCode == Key.enter {
            handleOK(event)
            return true
        }
        guard event.type == .keyDown else { return false }
        switch event.keyCode {
        case Key.escape:
            if !event.isARepeat { back() }
        case Key.up: arrow(0, -1, isRepeat: event.isARepeat)
        case Key.down: arrow(0, 1, isRepeat: event.isARepeat)
        case Key.left: arrow(-1, 0, isRepeat: event.isARepeat)
        case Key.right: arrow(1, 0, isRepeat: event.isARepeat)
        case Key.pageUp: page(-1)
        case Key.pageDown: page(1)
        default:
            guard event.charactersIgnoringModifiers?.lowercased() == "f" else { return false }
            if !event.isARepeat { window?.toggleFullScreen(nil) }
        }
        return true
    }

    private func arrow(_ dx: Int, _ dy: Int, isRepeat: Bool) {
        // Holding left/right must not run through one panel into the next.
        if dx != 0, isRepeat { return }
        switch mode {
        case .watching:
            if dy != 0 { step(dy) } else if dx < 0 { openChannelList() } else { openMultiPicker() }
        case .guide:
            if dy != 0 { moveCursor(dy) } else { jumpSection(dx) }
        case .channelList:
            if dy != 0 { moveCursor(dy) } else if dx > 0 { closeChannelList() }
        case .multiPicker:
            if dy != 0 { moveCursor(dy) } else if dx > 0 { startMultiViewFromPicks() } else { closeMultiPicker() }
        case .multiView:
            multiArrow(dx, dy)
        }
    }

    private func page(_ direction: Int) {
        switch mode {
        case .watching: step(direction)
        case .guide, .channelList, .multiPicker: moveCursor(direction * 8)
        case .multiView: break
        }
    }

    /// Timed here rather than with key repeats, which can be turned off in System Settings.
    private func handleOK(_ event: NSEvent) {
        if event.type == .keyUp {
            guard let holdTask else { return }
            holdTask.cancel()
            self.holdTask = nil
            ok()
        } else if !event.isARepeat {
            holdTask?.cancel()
            holdTask = after(0.4) {
                $0.holdTask = nil
                $0.okHeld()
            }
        }
    }

    private func okHeld() {
        switch mode {
        case .multiView: startMovingTile()
        case .guide, .channelList: if let ch = cursorChannel { toggleFavorite(ch) }
        case .watching, .multiPicker: break
        }
    }

    private func ok() {
        switch mode {
        case .watching: showBanner()
        case .guide, .channelList: if let ch = cursorChannel { select(ch) }
        case .multiPicker: if let ch = cursorChannel { togglePick(ch) }
        case .multiView: multiOK()
        }
    }

    /// The mouse moved over the window: bring back the pointer and window buttons.
    func pointerMoved() {
        guard Date().timeIntervalSince(lastPointerMove) > 0.3 else { return }
        lastPointerMove = Date()
        pointerActive = true
        pointerTask?.cancel()
        pointerTask = after(3) { $0.pointerActive = false }
    }

    // MARK: - Helpers

    private func flash(_ message: String) {
        toastTask?.cancel()
        toast = message
        toastTask = after(2.5) { $0.toast = nil }
    }

    private func after(_ seconds: Double, _ action: @escaping (AppModel) -> Void) -> Task<Void, Never> {
        Task { [weak self] in
            try? await Task.sleep(for: .seconds(seconds))
            if !Task.isCancelled, let self { action(self) }
        }
    }
}
