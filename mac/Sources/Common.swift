import SwiftUI

extension Color {
    init(hex: UInt32) {
        self.init(
            .sRGB,
            red: Double(hex >> 16 & 0xFF) / 255,
            green: Double(hex >> 8 & 0xFF) / 255,
            blue: Double(hex & 0xFF) / 255
        )
    }
}

/// Same colors as the Android app. Solid only: no transparency or gradients.
enum Palette {
    static let background = Color(hex: 0x0B0F17)
    static let panel = Color(hex: 0x151B26)
    static let block = Color(hex: 0x1C2433)
    static let highlight = Color(hex: 0xE8ECF2)
    static let onHighlight = Color(hex: 0x0B0F17)
    static let text = Color(hex: 0xE8ECF2)
    static let textDim = Color(hex: 0x9AA4B5)
    static let live = Color(hex: 0xE53935)
    static let logoTile = Color(hex: 0xF2F4F7)
    static let hint = Color(hex: 0x6E7787)
    static let subOnHighlight = Color(hex: 0x4A5262)
    static let star = Color(hex: 0xFFC94D)
    static let starOnLogo = Color(hex: 0xE0A800)
}

enum Metrics {
    static let margin: CGFloat = 24
    /// Clears the window's close/minimize/zoom buttons.
    static let top: CGFloat = 40
}

/// Downloads channel logos (and radio artwork) from the URLs in the channel list and keeps them
/// in memory and in a disk cache, so they still show when GitHub can't be reached.
@MainActor
enum LogoStore {
    private static var images: [String: NSImage] = [:]
    private static var loading: [String: Task<NSImage?, Never>] = [:]
    private static let session: URLSession = {
        let config = URLSessionConfiguration.default
        config.urlCache = URLCache(
            memoryCapacity: 4 << 20, diskCapacity: 50 << 20,
            directory: URL.cachesDirectory.appending(path: "com.livenews.mac/Logos"))
        return URLSession(configuration: config)
    }()

    static func cached(_ url: String?) -> NSImage? {
        url.flatMap { images[$0] }
    }

    static func load(_ urlString: String?) async -> NSImage? {
        guard let urlString, let url = URL(string: urlString) else { return nil }
        if let image = images[urlString] { return image }
        if let task = loading[urlString] { return await task.value }
        let task = Task<NSImage?, Never> {
            // Fresh copy if possible; otherwise whatever is cached, however old.
            for policy in [URLRequest.CachePolicy.useProtocolCachePolicy, .returnCacheDataDontLoad] {
                let request = URLRequest(url: url, cachePolicy: policy, timeoutInterval: 15)
                if let (data, response) = try? await session.data(for: request),
                   (response as? HTTPURLResponse)?.statusCode ?? 200 == 200,
                   let image = NSImage(data: data) {
                    return image
                }
            }
            return nil
        }
        loading[urlString] = task
        let image = await task.value
        loading[urlString] = nil
        if let image { images[urlString] = image }
        return image
    }
}

/// Channel logo from the URL in the channel list, falling back to a monogram. Drawn on a light
/// tile because most broadcaster logos are designed for white backgrounds.
struct ChannelLogo: View {
    let channel: Channel
    var padding: CGFloat = 6
    var starred = false
    @State private var loaded: NSImage?

    var body: some View {
        Group {
            if let image = LogoStore.cached(channel.logo) ?? loaded {
                Image(nsImage: image).resizable().interpolation(.high).scaledToFit()
            } else {
                Text(channel.name.split(separator: " ").prefix(2).map { $0.prefix(1) }.joined().uppercased())
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(Palette.onHighlight)
            }
        }
        .task(id: channel.logo) {
            loaded = await LogoStore.load(channel.logo)
        }
        .padding(padding)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Palette.logoTile, in: .rect(cornerRadius: 6))
        .overlay(alignment: .topTrailing) {
            if starred {
                Image(systemName: "star.fill")
                    .font(.system(size: 8))
                    .foregroundStyle(Palette.starOnLogo)
                    .padding(3)
            }
        }
    }
}

struct LiveBadge: View {
    var body: some View {
        Text("LIVE")
            .font(.system(size: 10, weight: .bold))
            .kerning(1)
            .foregroundStyle(.white)
            .padding(.horizontal, 6)
            .padding(.vertical, 2)
            .background(Palette.live, in: .rect(cornerRadius: 3))
    }
}

/// A key to press, drawn as symbols, and what it does. Also a button for the mouse.
struct KeyHint: View {
    let symbols: [String]
    var label: String?
    var prefix: String?
    var color = Palette.hint
    var symbolColor = Palette.text
    var size: CGFloat = 12
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) {
                if let prefix { Text(prefix) }
                ForEach(symbols, id: \.self) {
                    Image(systemName: $0).font(.system(size: size + 2)).foregroundStyle(symbolColor)
                }
                if let label { Text(label) }
            }
            .font(.system(size: size))
            .foregroundStyle(color)
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
    }
}

struct SectionHeader: View {
    let title: String

    var body: some View {
        Text(title.uppercased())
            .font(.system(size: 11, weight: .bold))
            .kerning(1.5)
            .foregroundStyle(Palette.textDim)
            .padding(.top, 8)
            .padding(.bottom, 2)
    }
}

/// The scrolling list behind the guide, the channel list and the picker. Follows the model's
/// keyboard highlight; outside the guide, the mouse moves the highlight too.
struct ChannelRows<Row: View>: View {
    let model: AppModel
    var headerInset: CGFloat = 10
    var bottomInset: CGFloat = 0
    @ViewBuilder let row: (Channel, _ highlighted: Bool) -> Row
    let onClick: (Channel) -> Void

    var body: some View {
        ScrollViewReader { proxy in
            ScrollView {
                // Not lazy: with about 100 fixed-height rows it's cheap, and scrolling is exact.
                VStack(alignment: .leading, spacing: 4) {
                    ForEach(model.items) { item in
                        switch item {
                        case .header(let section):
                            SectionHeader(title: section.title).padding(.leading, headerInset)
                        case .row(_, let channel):
                            row(channel, item.id == model.cursor)
                                .contentShape(.rect)
                                .onTapGesture { onClick(channel) }
                                .onContinuousHover { if case .active = $0 { model.hover(item.id) } }
                                .contextMenu { FavoriteButton(model: model, channel: channel) }
                                .accessibilityElement(children: .combine)
                                .accessibilityAddTraits(.isButton)
                        }
                    }
                }
                .padding(.bottom, bottomInset)
            }
            .scrollIndicators(.never)
            .onAppear { scroll(proxy) }
            .onChange(of: model.scrollRequest) { scroll(proxy) }
        }
    }

    private func scroll(_ proxy: ScrollViewProxy) {
        guard let request = model.scrollRequest else { return }
        let anchor: UnitPoint? = switch request.placement {
        case .nearest: nil
        case .top: .top
        case .center: .center
        }
        proxy.scrollTo(request.itemID, anchor: anchor)
    }
}

/// Shown beside a channel's language. The translate symbol arrived in macOS 14.4.
let languageSymbol: String = {
    if #available(macOS 14.4, *) { "translate" } else { "character.bubble" }
}()
