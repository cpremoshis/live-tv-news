import SwiftUI

/// Compact channel list that slides in from the left while watching: Favorites first (when there
/// are any), then each region.
struct ChannelListView: View {
    let model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("Channels").font(.system(size: 20, weight: .semibold)).foregroundStyle(Palette.text)
            let favorite = model.cursorChannel.map { model.favorites.contains($0.id) } ?? false
            KeyHint(
                symbols: ["return"], label: favorite ? "Remove favorite" : "Add favorite",
                prefix: "Hold", color: Palette.textDim
            ) {
                if let channel = model.cursorChannel { model.toggleFavorite(channel) }
            }
            .padding(.top, 2)
            .padding(.bottom, 10)
            ChannelRows(model: model, bottomInset: Metrics.margin) { channel, highlighted in
                HStack(spacing: 12) {
                    Text(String(channel.number)).font(.system(size: 14)).frame(width: 28, alignment: .leading)
                    ChannelLogo(channel: channel, padding: 4, starred: model.favorites.contains(channel.id))
                        .frame(width: 56, height: 32)
                    Text(channel.name).font(.system(size: 15)).lineLimit(1)
                    Spacer(minLength: 0)
                    if channel.id == model.current?.id { LiveBadge() }
                }
                .foregroundStyle(highlighted ? Palette.onHighlight : Palette.text)
                .padding(.horizontal, 10)
                .frame(height: 44)
                .background(highlighted ? Palette.highlight : Palette.background, in: .rect(cornerRadius: 6))
            } onClick: { model.select($0) }
        }
        .padding(.top, Metrics.top)
        .padding(.horizontal, Metrics.margin)
        .frame(width: 360)
        .frame(maxHeight: .infinity)
        .background(Palette.background)
    }
}
