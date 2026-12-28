import SwiftUI

/// Details of the highlighted channel top-left, space for the live preview top-right (RootView
/// places the video there), category tabs, a time header and one row per channel.
struct GuideView: View {
    static let previewSize = CGSize(width: 400, height: 225)
    private static let channelColumn: CGFloat = 200
    private static let slot: TimeInterval = 30 * 60
    private static let window: TimeInterval = 2 * 60 * 60

    let model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            DetailsPanel(model: model)
                .frame(height: Self.previewSize.height)
                .padding(.trailing, Self.previewSize.width + Metrics.margin)
            SectionTabs(model: model)
                .padding(.top, 14)
                .padding(.bottom, 6)
            TimelineView(.everyMinute) { context in
                VStack(spacing: 0) {
                    timeHeader(context.date)
                    rows.background(alignment: .topLeading) { nowLine(context.date) }
                }
            }
        }
        .padding(.horizontal, Metrics.margin)
        .padding(.top, Metrics.top)
        .background(Palette.background)
    }

    private var rows: some View {
        ChannelRows(model: model, headerInset: 0, bottomInset: Metrics.margin) { channel, highlighted in
            GuideRow(
                channel: channel,
                place: model.place(channel),
                highlighted: highlighted,
                favorite: model.favorites.contains(channel.id),
                playing: channel.id == model.current?.id,
                channelColumn: Self.channelColumn
            )
        } onClick: { model.select($0) }
    }

    private func slotStart(_ now: Date) -> Date {
        // Half-hour slots line up with the hour in local time, including :30 and :45 time zones.
        let parts = Calendar.current.dateComponents([.minute, .second], from: now)
        let intoSlot = (parts.minute ?? 0) % 30 * 60 + (parts.second ?? 0)
        return now.addingTimeInterval(-Double(intoSlot))
    }

    private func nowFraction(_ now: Date) -> CGFloat {
        now.timeIntervalSince(slotStart(now)) / Self.window
    }

    private func timeHeader(_ now: Date) -> some View {
        HStack(spacing: 0) {
            Text("Today  \(now, format: .dateTime.hour().minute())")
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(Palette.text)
                .frame(width: Self.channelColumn + 4, alignment: .leading)
            GeometryReader { geo in
                ForEach(0..<Int(Self.window / Self.slot), id: \.self) { i in
                    Text(slotStart(now).addingTimeInterval(Double(i) * Self.slot), format: .dateTime.hour().minute())
                        .font(.system(size: 12))
                        .foregroundStyle(Palette.textDim)
                        .frame(height: geo.size.height)
                        .offset(x: geo.size.width * Double(i) * Self.slot / Self.window + 8)
                }
                Circle()
                    .fill(Palette.live)
                    .frame(width: 8, height: 8)
                    .offset(x: geo.size.width * nowFraction(now) - 4, y: geo.size.height - 8)
            }
        }
        .frame(height: 26)
    }

    /// Behind the rows, so it only shows in the gaps between them.
    private func nowLine(_ now: Date) -> some View {
        GeometryReader { geo in
            Rectangle()
                .fill(Palette.live)
                .frame(width: 2)
                .offset(x: geo.size.width * nowFraction(now) - 1)
        }
        .padding(.leading, Self.channelColumn + 4)
    }
}

private struct DetailsPanel: View {
    let model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let channel = model.cursorChannel {
                let favorite = model.favorites.contains(channel.id)
                ChannelLogo(channel: channel, padding: 8).frame(width: 120, height: 56)
                HStack(spacing: 10) {
                    Text(String(channel.number)).font(.system(size: 20)).foregroundStyle(Palette.textDim)
                    Text(channel.name).font(.system(size: 24, weight: .semibold)).foregroundStyle(Palette.text)
                    if favorite { Image(systemName: "star.fill").foregroundStyle(Palette.star) }
                }
                HStack(spacing: 8) {
                    LiveBadge()
                    Text(model.location(channel)).font(.system(size: 13)).foregroundStyle(Palette.textDim)
                }
                Spacer()
                HStack(spacing: 18) {
                    KeyHint(symbols: ["return"], label: "Watch", size: 11) { model.select(channel) }
                    KeyHint(
                        symbols: ["return"], label: favorite ? "Remove favorite" : "Add favorite",
                        prefix: "Hold", size: 11
                    ) { model.toggleFavorite(channel) }
                    KeyHint(symbols: ["escape"], label: "Close", size: 11) { model.closeGuide() }
                }
            }
        }
        .lineLimit(1)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

private struct SectionTabs: View {
    let model: AppModel

    var body: some View {
        HStack(spacing: 8) {
            ForEach(model.sections) { section in
                let selected = section.id == model.cursorItem?.sectionID
                Button { model.jump(toSection: section.id) } label: {
                    Text(section.title)
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(selected ? Palette.text : Palette.textDim)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 5)
                        .background(selected ? Palette.block : Palette.background, in: .capsule)
                        .contentShape(.capsule)
                }
                .buttonStyle(.plain)
            }
        }
    }
}

private struct GuideRow: View {
    let channel: Channel
    let place: String
    let highlighted: Bool
    let favorite: Bool
    let playing: Bool
    let channelColumn: CGFloat

    /// The translate symbol arrived in macOS 14.4.
    private static let languageSymbol: String = {
        if #available(macOS 14.4, *) { "translate" } else { "character.bubble" }
    }()

    var body: some View {
        HStack(spacing: 4) {
            HStack(spacing: 0) {
                Text(String(channel.number))
                    .font(.system(size: 14, weight: .medium))
                    .foregroundStyle(playing ? Palette.live : Palette.textDim)
                    .frame(width: 38, alignment: .leading)
                ChannelLogo(channel: channel, padding: 5, starred: favorite)
            }
            .padding(.leading, 10)
            .padding(.trailing, 6)
            .padding(.vertical, 6)
            .frame(width: channelColumn)
            .background(highlighted ? Palette.block : Palette.panel, in: .rect(cornerRadius: 6))

            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(channel.name)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(highlighted ? Palette.onHighlight : Palette.text)
                    HStack(spacing: 5) {
                        Text("Live coverage  ·")
                        Image(systemName: "antenna.radiowaves.left.and.right").font(.system(size: 10))
                        Text(place)
                        if let language = channel.language {
                            Text("·")
                            Image(systemName: Self.languageSymbol).font(.system(size: 10))
                            Text(language)
                        }
                    }
                    .font(.system(size: 12))
                    .foregroundStyle(highlighted ? Palette.subOnHighlight : Palette.textDim)
                }
                Spacer()
                if playing { LiveBadge() }
            }
            .lineLimit(1)
            .padding(.horizontal, 14)
            .frame(maxHeight: .infinity)
            .background(highlighted ? Palette.highlight : Palette.block, in: .rect(cornerRadius: 6))
        }
        .frame(height: 52)
    }
}
