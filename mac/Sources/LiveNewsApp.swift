import SwiftUI

@main
struct LiveNewsApp: App {
    @NSApplicationDelegateAdaptor private var delegate: AppDelegate
    @State private var model = AppModel()

    var body: some Scene {
        Window("Live News", id: "main") {
            RootView(model: model)
                .frame(minWidth: 960, minHeight: 540)
                .preferredColorScheme(.dark)
                .background(WindowSetup(model: model))
                .task { await model.start() }
        }
        .windowStyle(.hiddenTitleBar)
        .defaultSize(width: 1280, height: 720)
        .commands { ChannelCommands(model: model) }
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }
}

private struct ChannelCommands: Commands {
    let model: AppModel

    var body: some Commands {
        CommandMenu("Channel") {
            Button("Previous Channel") { model.step(-1) }
                .keyboardShortcut(.upArrow, modifiers: [])
                .disabled(model.mode != .watching)
            Button("Next Channel") { model.step(1) }
                .keyboardShortcut(.downArrow, modifiers: [])
                .disabled(model.mode != .watching)
            Divider()
            Button("Guide") { model.openGuide() }
                .keyboardShortcut("g", modifiers: [])
            Button("Channel List") { model.openChannelList() }
                .keyboardShortcut("l", modifiers: [])
            Button(model.multi == nil ? "Multi-view…" : "Change Multi-view Channels…") { model.openMultiPicker() }
                .keyboardShortcut("v", modifiers: [])
            Divider()
            FavoriteButton(model: model, channel: model.favoriteTarget)
                .keyboardShortcut("d")
            Button(model.muted ? "Unmute" : "Mute") { model.toggleMute() }
                .keyboardShortcut("m", modifiers: [])
        }
    }
}

struct FavoriteButton: View {
    let model: AppModel
    let channel: Channel?

    var body: some View {
        let isFavorite = channel.map { model.favorites.contains($0.id) } ?? false
        Button(isFavorite ? "Remove from Favorites" : "Add to Favorites") {
            if let channel { model.toggleFavorite(channel) }
        }
        .disabled(channel == nil)
    }
}

/// Connects the model to its NSWindow: remote-style keys, mouse activity and wake from sleep.
private struct WindowSetup: NSViewRepresentable {
    let model: AppModel

    func makeNSView(context: Context) -> NSView { SetupView(model: model) }
    func updateNSView(_ view: NSView, context: Context) {}

    final class SetupView: NSView {
        private let model: AppModel
        private var monitor: Any?

        init(model: AppModel) {
            self.model = model
            super.init(frame: .zero)
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError() }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            guard let window, monitor == nil else { return }
            model.window = window
            window.backgroundColor = .black
            window.acceptsMouseMovedEvents = true
            let model = model
            monitor = NSEvent.addLocalMonitorForEvents(
                matching: [.keyDown, .keyUp, .mouseMoved, .leftMouseDown]
            ) { [weak window] event in
                guard event.window === window else { return event }
                switch event.type {
                case .keyDown, .keyUp:
                    return model.handleKey(event) ? nil : event
                default:
                    model.pointerMoved()
                    return event
                }
            }
            NSWorkspace.shared.notificationCenter.addObserver(
                forName: NSWorkspace.didWakeNotification, object: nil, queue: .main
            ) { _ in
                MainActor.assumeIsolated { model.reloadStreams() }
            }
        }
    }
}
