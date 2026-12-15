import SwiftUI

/// Tile positions for a 2-up row or 2x2 grid. Tiles touch; 4-up fills a 16:9 window exactly, and
/// 2-up and 3-up are as large as 16:9 allows, centred.
struct TileLayout {
    let frames: [CGRect]

    init(count: Int, size: CGSize) {
        let rows: CGFloat = count <= 2 ? 1 : 2
        let width = min(size.width / 2, size.height / rows * 16 / 9)
        let height = width * 9 / 16
        let left = (size.width - width * 2) / 2
        let top = (size.height - height * rows) / 2
        frames = (0..<count).map { i in
            // With three channels, the bottom one is centred under the top two.
            let x = count == 3 && i == 2 ? (size.width - width) / 2 : left + width * CGFloat(i % 2)
            return CGRect(x: x, y: top + height * CGFloat(i / 2), width: width, height: height)
        }
    }
}

/// Right-hand panel for choosing 2–4 channels to watch together.
struct MultiPickerView: View {
    let model: AppModel

    var body: some View {
        let count = model.picks.count
        VStack(alignment: .leading, spacing: 0) {
            Text("Multi-view").font(.system(size: 20, weight: .semibold)).foregroundStyle(Palette.text)
            HStack(spacing: 5) {
                Text("Up to \(AppModel.maxTiles) channels  ·")
                Image(systemName: "return").foregroundStyle(Palette.text)
                Text("to pick")
            }
            .font(.system(size: 12))
            .foregroundStyle(Palette.textDim)
            .padding(.top, 2)
            .padding(.bottom, 12)

            Button { model.startMultiViewFromPicks() } label: {
                HStack(spacing: 8) {
                    if count >= 2 {
                        Text("\(count) selected  ·")
                        Image(systemName: "arrowkeys.right.filled")
                        Text("Watch")
                    } else {
                        Text("Pick at least 2 channels")
                    }
                }
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(count >= 2 ? .white : Palette.textDim)
                .frame(maxWidth: .infinity)
                .frame(height: 40)
                .background(count >= 2 ? Palette.live : Palette.block, in: .rect(cornerRadius: 6))
            }
            .buttonStyle(.plain)
            .padding(.bottom, 10)

            selected.padding(.bottom, 10)

            ChannelRows(model: model, bottomInset: Metrics.margin) { channel, highlighted in
                HStack(spacing: 12) {
                    PickBox(order: model.picks.firstIndex(of: channel.id))
                    ChannelLogo(channel: channel, padding: 3).frame(width: 52, height: 30)
                    Text(channel.name)
                        .font(.system(size: 15))
                        .lineLimit(1)
                        .foregroundStyle(highlighted ? Palette.onHighlight : Palette.text)
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 10)
                .frame(height: 42)
                .background(highlighted ? Palette.highlight : Palette.background, in: .rect(cornerRadius: 6))
            } onClick: { model.togglePick($0) }
        }
        .padding(.top, Metrics.top)
        .padding(.horizontal, Metrics.margin)
        .frame(width: 380)
        .frame(maxHeight: .infinity)
        .background(Palette.background)
    }

    /// The picked channels in tile order; click one to drop it. Always four slots, so the list
    /// below doesn't shift under the mouse as channels are ticked.
    private var selected: some View {
        Grid(horizontalSpacing: 6, verticalSpacing: 6) {
            ForEach(0..<2, id: \.self) { row in
                GridRow {
                    slot(row * 2)
                    slot(row * 2 + 1)
                }
            }
        }
    }

    @ViewBuilder
    private func slot(_ index: Int) -> some View {
        let picked = model.pickedChannels
        if picked.indices.contains(index) {
            Button { model.togglePick(picked[index]) } label: {
                HStack(spacing: 8) {
                    PickBox(order: index)
                    Text(picked[index].name).font(.system(size: 12)).lineLimit(1).foregroundStyle(Palette.text)
                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 7)
                .frame(maxWidth: .infinity)
                .frame(height: 36)
                .background(Palette.block, in: .rect(cornerRadius: 6))
            }
            .buttonStyle(.plain)
        } else {
            RoundedRectangle(cornerRadius: 6).fill(Palette.panel).frame(maxWidth: .infinity).frame(height: 36)
        }
    }
}

/// Checkbox showing the tile number (1–4) once ticked.
private struct PickBox: View {
    let order: Int?

    var body: some View {
        RoundedRectangle(cornerRadius: 4)
            .strokeBorder(order == nil ? Palette.textDim : Palette.live, lineWidth: 2)
            .background(order == nil ? nil : RoundedRectangle(cornerRadius: 4).fill(Palette.live))
            .overlay {
                if let order {
                    Text("\(order + 1)").font(.system(size: 12, weight: .bold)).foregroundStyle(.white)
                }
            }
            .frame(width: 22, height: 22)
    }
}
