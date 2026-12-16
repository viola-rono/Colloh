import SwiftUI
import TelefamShared

let telefamPrimaryReactions = ["❤️", "👍", "👎", "🔥", "🥰", "👏", "😁"]
let telefamExtendedReactions = ["😂", "😮", "😢", "🙏", "🎉", "💯", "👀", "🤔", "⚡", "💜"]

struct ApplePinnedMessagesBanner: View {
    @Environment(\.colorScheme) private var scheme
    let pins: [ApplePinnedMessage]
    let activeIndex: Int
    let onCycleAndJump: () -> Void
    let onUnpin: (String) -> Void

    var body: some View {
        if !pins.isEmpty {
            let safeIdx = min(max(0, activeIndex), pins.count - 1)
            let active = pins[safeIdx]
            HStack(spacing: 8) {
                RoundedRectangle(cornerRadius: 2)
                    .fill(TelefamColors.chatPurple)
                    .frame(width: 3, height: 26)
                Image(systemName: "pin.fill")
                    .font(.system(size: 13))
                    .foregroundStyle(TelefamColors.chatPurple)
                VStack(alignment: .leading, spacing: 1) {
                    HStack(spacing: 6) {
                        Text("Pinned")
                            .font(.custom("Inter", size: 11.5).weight(.bold))
                            .foregroundStyle(TelefamColors.chatPurple)
                        if pins.count > 1 {
                            Text("\(safeIdx + 1)/\(pins.count)")
                                .font(.custom("Inter", size: 11))
                                .foregroundStyle(TelefamColors.muted(scheme))
                        }
                    }
                    Text(active.previewText)
                        .font(.custom("Inter", size: 12.5))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                        .lineLimit(1)
                }
                Spacer()
                Button {
                    onUnpin(active.messageId)
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(TelefamColors.muted(scheme))
                        .frame(width: 32, height: 32)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(TelefamColors.surface(scheme).opacity(0.94))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(TelefamColors.border(scheme), lineWidth: 0.8)
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .padding(.horizontal, 10)
            .padding(.bottom, 4)
            .contentShape(Rectangle())
            .onTapGesture { onCycleAndJump() }
        }
    }
}

struct AppleComposerContextBar: View {
    @Environment(\.colorScheme) private var scheme
    let replyTarget: AppleChatMessage?
    let editingMessage: AppleChatMessage?
    let peerName: String
    let currentUserId: String
    let onDismiss: () -> Void

    var body: some View {
        if replyTarget != nil || editingMessage != nil {
            let title: String = {
                if editingMessage != nil { return "Edit" }
                if replyTarget?.senderId == currentUserId { return "You" }
                return peerName
            }()
            let snippet: String = {
                if let e = editingMessage { return e.plaintext }
                guard let r = replyTarget else { return "" }
                if r.envelopeType == "VOICE" { return "Voice message" }
                if r.envelopeType != "TEXT" { return r.stickerTitle ?? r.envelopeType }
                return r.plaintext
            }()

            HStack(spacing: 8) {
                Image(systemName: editingMessage != nil ? "pencil" : "arrowshape.turn.up.left")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(TelefamColors.chatPurple)
                RoundedRectangle(cornerRadius: 2)
                    .fill(TelefamColors.chatPurple)
                    .frame(width: 2.5, height: 24)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title)
                        .font(.custom("Inter", size: 12).weight(.bold))
                        .foregroundStyle(TelefamColors.chatPurple)
                        .lineLimit(1)
                    Text(snippet)
                        .font(.custom("Inter", size: 12))
                        .foregroundStyle(TelefamColors.muted(scheme))
                        .lineLimit(1)
                }
                Spacer()
                Button(action: onDismiss) {
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .semibold))
                        .foregroundStyle(TelefamColors.muted(scheme))
                        .frame(width: 30, height: 30)
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(TelefamColors.surface(scheme).opacity(0.95))
            .overlay(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .stroke(TelefamColors.chatPurple.opacity(0.35), lineWidth: 0.8)
            )
            .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
            .padding(.horizontal, 12)
            .padding(.bottom, 4)
        }
    }
}

struct AppleMessageActionOverlay: View {
    @Environment(\.colorScheme) private var scheme
    let message: AppleChatMessage
    let isMine: Bool
    let currentUserId: String
    @Binding var showExtendedEmojis: Bool
    @Binding var showDeleteSubmenu: Bool
    let onDismiss: () -> Void
    let onReact: (String) -> Void
    let onReply: () -> Void
    let onCopy: () -> Void
    let onForward: () -> Void
    let onTogglePin: () -> Void
    let onEdit: () -> Void
    let onTranslate: () -> Void
    let onDeleteForMe: () -> Void
    let onDeleteForEveryone: () -> Void

    var body: some View {
        let myEmoji = message.reactions.first(where: { $0.userId == currentUserId })?.emoji
        let isText = message.envelopeType == "TEXT" && !message.plaintext.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty

        ZStack {
            Color.black.opacity(0.56)
                .ignoresSafeArea()
                .onTapGesture { onDismiss() }

            VStack(alignment: isMine ? .trailing : .leading, spacing: 10) {
                // Floating Emoji Reaction Pill
                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 4) {
                        ForEach(telefamPrimaryReactions, id: \.self) { emoji in
                            let selected = myEmoji == emoji
                            Button { onReact(emoji) } label: {
                                Text(emoji)
                                    .font(.system(size: 22))
                                    .frame(width: 36, height: 36)
                                    .background(selected ? TelefamColors.chatPurple.opacity(0.25) : .clear)
                                    .clipShape(Circle())
                            }
                            .buttonStyle(.plain)
                        }
                        Button {
                            withAnimation(.easeInOut(duration: 0.18)) { showExtendedEmojis.toggle() }
                        } label: {
                            Image(systemName: showExtendedEmojis ? "chevron.up" : "chevron.down")
                                .font(.system(size: 13, weight: .bold))
                                .foregroundStyle(TelefamColors.textPrimary(scheme))
                                .frame(width: 30, height: 30)
                                .background(TelefamColors.border(scheme).opacity(0.55))
                                .clipShape(Circle())
                        }
                        .buttonStyle(.plain)
                    }

                    if showExtendedEmojis {
                        LazyVGrid(columns: Array(repeating: GridItem(.fixed(36), spacing: 6), count: 5), spacing: 6) {
                            ForEach(telefamExtendedReactions, id: \.self) { emoji in
                                let selected = myEmoji == emoji
                                Button { onReact(emoji) } label: {
                                    Text(emoji)
                                        .font(.system(size: 20))
                                        .frame(width: 36, height: 36)
                                        .background(selected ? TelefamColors.chatPurple.opacity(0.25) : .clear)
                                        .clipShape(Circle())
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                }
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(TelefamColors.surface(scheme))
                .overlay(
                    RoundedRectangle(cornerRadius: 24, style: .continuous)
                        .stroke(TelefamColors.border(scheme), lineWidth: 0.8)
                )
                .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
                .shadow(color: .black.opacity(0.25), radius: 12, y: 4)

                // Compact Action Menu
                VStack(spacing: 0) {
                    menuRow(icon: "arrowshape.turn.up.left", label: "Reply", action: onReply)
                    if isText {
                        menuRow(icon: "doc.on.doc", label: "Copy", action: onCopy)
                    }
                    if !message.viewOnce {
                        menuRow(icon: "arrowshape.turn.up.forward", label: "Forward", action: onForward)
                    }
                    menuRow(icon: message.isPinned ? "pin.slash" : "pin", label: message.isPinned ? "Unpin" : "Pin", action: onTogglePin)
                    if isMine && isText {
                        menuRow(icon: "pencil", label: "Edit", action: onEdit)
                    }
                    if isText {
                        menuRow(icon: "globe", label: "Translate", action: onTranslate)
                    }

                    Divider().padding(.vertical, 2)

                    Button {
                        withAnimation(.easeInOut(duration: 0.16)) { showDeleteSubmenu.toggle() }
                    } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "trash")
                                .font(.system(size: 16))
                                .foregroundStyle(TelefamColors.crimson)
                                .frame(width: 22)
                            Text("Delete")
                                .font(.custom("Inter", size: 15).weight(.medium))
                                .foregroundStyle(TelefamColors.crimson)
                            Spacer()
                            Image(systemName: showDeleteSubmenu ? "chevron.up" : "chevron.right")
                                .font(.system(size: 12, weight: .semibold))
                                .foregroundStyle(TelefamColors.crimson)
                        }
                        .padding(.horizontal, 14)
                        .padding(.vertical, 11)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)

                    if showDeleteSubmenu {
                        VStack(spacing: 0) {
                            menuRow(icon: "trash", label: "Delete for me", tint: TelefamColors.textPrimary(scheme), action: onDeleteForMe)
                            if isMine {
                                menuRow(icon: "sparkles", label: "Delete for everyone", tint: TelefamColors.crimson, action: onDeleteForEveryone)
                            }
                        }
                        .background(TelefamColors.border(scheme).opacity(0.28))
                    }
                }
                .frame(width: 226)
                .background(TelefamColors.surface(scheme))
                .overlay(
                    RoundedRectangle(cornerRadius: 18, style: .continuous)
                        .stroke(TelefamColors.border(scheme), lineWidth: 0.8)
                )
                .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                .shadow(color: .black.opacity(0.25), radius: 12, y: 4)
            }
            .padding(.horizontal, 20)
        }
    }

    private func menuRow(icon: String, label: String, tint: Color? = nil, action: @escaping () -> Void) -> some View {
        let color = tint ?? TelefamColors.textPrimary(scheme)
        return Button(action: action) {
            HStack(spacing: 12) {
                Image(systemName: icon)
                    .font(.system(size: 16))
                    .foregroundStyle(color)
                    .frame(width: 22)
                Text(label)
                    .font(.custom("Inter", size: 15).weight(.medium))
                    .foregroundStyle(color)
                Spacer()
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

struct AppleForwardMessageSheet: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.dismiss) private var dismiss
    let conversations: [AppleChatConversation]
    let contacts: [AppleContactUser]
    let onSelectConversation: (AppleChatConversation) -> Void
    let onSelectContact: (AppleContactUser) -> Void

    @State private var query: String = ""

    var body: some View {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let filteredConvs = q.isEmpty ? conversations : conversations.filter {
            $0.visibleName.lowercased().contains(q) || $0.peerUsername.lowercased().contains(q)
        }
        let existingIds = Set(conversations.map(\.peerUserId))
        let filteredContacts = contacts.filter { c in
            !existingIds.contains(c.id) && (
                q.isEmpty ||
                c.displayName.lowercased().contains(q) ||
                c.username.lowercased().contains(q) ||
                (c.customNickname?.lowercased().contains(q) == true)
            )
        }

        NavigationStack {
            VStack(spacing: 10) {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass")
                        .foregroundStyle(TelefamColors.muted(scheme))
                    TextField("Search", text: $query)
                        .textFieldStyle(.plain)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(TelefamColors.surface(scheme))
                .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                .padding(.horizontal)

                List {
                    if !filteredConvs.isEmpty {
                        Section("Chats") {
                            ForEach(filteredConvs) { conv in
                                Button {
                                    onSelectConversation(conv)
                                    dismiss()
                                } label: {
                                    forwardRow(name: conv.visibleName, username: "@\(conv.peerUsername)")
                                }
                            }
                        }
                    }
                    if !filteredContacts.isEmpty {
                        Section("Contacts") {
                            ForEach(filteredContacts) { contact in
                                let nick = contact.customNickname?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
                                let name = nick.isEmpty ? contact.displayName : nick
                                Button {
                                    onSelectContact(contact)
                                    dismiss()
                                } label: {
                                    forwardRow(name: name, username: "@\(contact.username)")
                                }
                            }
                        }
                    }
                }
                .listStyle(.insetGrouped)
            }
            .navigationTitle("Forward")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { dismiss() }
                }
            }
        }
    }

    private func forwardRow(name: String, username: String) -> some View {
        HStack(spacing: 10) {
            Circle()
                .fill(TelefamColors.chatPurpleTint)
                .frame(width: 36, height: 36)
                .overlay(
                    Text(String(name.prefix(1)).uppercased())
                        .font(.custom("Inter", size: 14).weight(.bold))
                        .foregroundStyle(TelefamColors.chatPurple)
                )
            VStack(alignment: .leading, spacing: 2) {
                Text(name)
                    .font(.custom("Inter", size: 14).weight(.semibold))
                    .foregroundStyle(TelefamColors.textPrimary(scheme))
                Text(username)
                    .font(.custom("Inter", size: 12))
                    .foregroundStyle(TelefamColors.muted(scheme))
            }
            Spacer()
            Image(systemName: "paperplane.fill")
                .font(.system(size: 13))
                .foregroundStyle(TelefamColors.chatPurple)
        }
    }
}

struct AppleVaporizeMessageWrapper<Content: View>: View {
    @Environment(\.colorScheme) private var scheme
    let messageId: String
    let isVaporizing: Bool
    let isMine: Bool
    @ViewBuilder let content: () -> Content

    @State private var startTime: Date? = nil
    private let duration: Double = 0.65

    private struct Particle {
        let xFrac: Double
        let yFrac: Double
        let vx: Double
        let vy: Double
        let radius: Double
        let delayFrac: Double
        let isAccent: Bool
    }

    private var particles: [Particle] {
        var seed = UInt64(bitPattern: Int64(messageId.hashValue))
        func nextUnit() -> Double {
            seed = seed &* 6364136223846793005 &+ 1442695040888963407
            return Double((seed >> 16) & 0xFFFF) / 65535.0
        }
        return (0..<180).map { _ in
            let angle = nextUnit() * .pi * 2.0
            let speed = 18.0 + nextUnit() * 56.0
            return Particle(
                xFrac: nextUnit(),
                yFrac: nextUnit(),
                vx: cos(angle) * speed,
                vy: sin(angle) * speed - 20.0,
                radius: 1.2 + nextUnit() * 2.0,
                delayFrac: nextUnit() * 0.25,
                isAccent: nextUnit() < 0.55
            )
        }
    }

    var body: some View {
        ZStack {
            content()
                .opacity(isVaporizing ? 0.0 : 1.0)
                .animation(.easeOut(duration: 0.26), value: isVaporizing)

            if isVaporizing {
                TimelineView(.animation(minimumInterval: 1.0 / 60.0)) { timeline in
                    let elapsed = startTime.map { timeline.date.timeIntervalSince($0) } ?? 0
                    let p = min(1.0, max(0.0, elapsed / duration))
                    let pts = particles
                    let inkColor = scheme == .dark ? Color.white : Color.black

                    Canvas { ctx, size in
                        let bubbleW = size.width * 0.7
                        let startX = isMine ? (size.width - bubbleW) : 0.0
                        for pt in pts {
                            let denom = max(0.01, 1.0 - pt.delayFrac)
                            let localT = min(1.0, max(0.0, (p - pt.delayFrac) / denom))
                            if localT > 0.0 && localT < 1.0 {
                                let ox = startX + pt.xFrac * bubbleW
                                let oy = pt.yFrac * size.height
                                let dx = pt.vx * localT * 1.4
                                let dy = pt.vy * localT * 1.4 + (localT * localT * 18.0)
                                let alpha = (1.0 - localT) * 0.9
                                let r = pt.radius * (1.0 - localT * 0.45)
                                let rect = CGRect(x: ox + dx - r, y: oy + dy - r, width: r * 2.0, height: r * 2.0)
                                let color = (pt.isAccent ? TelefamColors.chatPurple : inkColor).opacity(alpha)
                                ctx.fill(Path(ellipseIn: rect), with: .color(color))
                            }
                        }
                    }
                    .allowsHitTesting(false)
                }
            }
        }
        .onChange(of: isVaporizing) { _, newValue in
            if newValue { startTime = Date() }
        }
    }
}

struct AppleReactionFlowLayout: Layout {
    var spacing: CGFloat = 4

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxW = proposal.width ?? .infinity
        var x: CGFloat = 0
        var y: CGFloat = 0
        var rowH: CGFloat = 0
        var usedW: CGFloat = 0

        for view in subviews {
            let sz = view.sizeThatFits(.unspecified)
            if x + sz.width > maxW && x > 0 {
                x = 0
                y += rowH + spacing
                rowH = 0
            }
            usedW = max(usedW, x + sz.width)
            x += sz.width + spacing
            rowH = max(rowH, sz.height)
        }
        return CGSize(width: usedW, height: y + rowH)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        var y = bounds.minY
        var rowH: CGFloat = 0

        for view in subviews {
            let sz = view.sizeThatFits(.unspecified)
            if x + sz.width > bounds.maxX && x > bounds.minX {
                x = bounds.minX
                y += rowH + spacing
                rowH = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(sz))
            x += sz.width + spacing
            rowH = max(rowH, sz.height)
        }
    }
}
