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

@MainActor
private enum LogoCache {
    private static var images: [String: NSImage] = [:]

    static func image(for id: String) -> NSImage? {
        if let image = images[id] { return image }
        guard let url = Bundle.main.url(forResource: id, withExtension: "png", subdirectory: "logos"),
              let image = NSImage(contentsOf: url) else { return nil }
        images[id] = image
        return image
    }
}

/// Channel logo from the app bundle or its URL, falling back to a monogram. Drawn on a light
/// tile because most broadcaster logos are designed for white backgrounds.
struct ChannelLogo: View {
    let channel: Channel
    var padding: CGFloat = 6
    var starred = false

    var body: some View {
        Group {
            if let image = LogoCache.image(for: channel.id) {
                Image(nsImage: image).resizable().interpolation(.high).scaledToFit()
            } else {
                AsyncImage(url: channel.logo.flatMap(URL.init(string:))) { image in
                    image.resizable().scaledToFit()
                } placeholder: {
                    Text(channel.name.split(separator: " ").prefix(2).map { $0.prefix(1) }.joined().uppercased())
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(Palette.onHighlight)
                }
            }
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
/// keyboard highlight, and moves the highlight with the mouse.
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
