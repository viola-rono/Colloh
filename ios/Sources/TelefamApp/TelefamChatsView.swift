import SwiftUI
import TelefamShared

public struct TelefamChatsView: View {
    @Environment(\.colorScheme) private var scheme

    public let session: AppleSessionModel
    public var onOpenConversation: (AppleChatConversation) -> Void
    public var onOpenComingSoon: (String) -> Void
    public var onTotalUnreadChanged: (Int) -> Void

    @State private var conversations: [AppleChatConversation] = []
    @State private var searchQuery: String = ""
    @State private var showSearch: Bool = false
    @State private var selectedTab: Int = 0 // 0=All, 1=Groups, 2=Channels
    @State private var isLoading: Bool = false
    @State private var errorText: String? = nil

    public init(
        session: AppleSessionModel,
        onOpenConversation: @escaping (AppleChatConversation) -> Void,
        onOpenComingSoon: @escaping (String) -> Void,
        onTotalUnreadChanged: @escaping (Int) -> Void
    ) {
        self.session = session
        self.onOpenConversation = onOpenConversation
        self.onOpenComingSoon = onOpenComingSoon
        self.onTotalUnreadChanged = onTotalUnreadChanged
    }

    public var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            // Top bar: Telefam + Search + Settings (Coming Soon)
            HStack(spacing: 10) {
                ZStack {
                    RoundedRectangle(cornerRadius: 10, style: .continuous)
                        .fill(TelefamColors.chatPurple)
                    Image(systemName: "paperplane.fill")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(.white)
                }
                .frame(width: 34, height: 34)

                TelefamWordmarkView(fontSize: 20)
                Spacer()

                Button {
                    withAnimation {
                        showSearch.toggle()
                        if !showSearch { searchQuery = "" }
                    }
                } label: {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(TelefamColors.chatPurple)
                        .frame(width: 38, height: 38)
                        .background(TelefamColors.surface(scheme))
                        .clipShape(Circle())
                }

                Button {
                    onOpenComingSoon("Settings")
                } label: {
                    Image(systemName: "gearshape")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(TelefamColors.chatPurple)
                        .frame(width: 38, height: 38)
                        .background(TelefamColors.surface(scheme))
                        .clipShape(Circle())
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)

            Text("Chats")
                .font(.custom("Inter", size: 28).weight(.bold))
                .foregroundStyle(TelefamColors.textPrimary(scheme))
                .padding(.horizontal, 16)

            if showSearch {
                HStack(spacing: 8) {
                    Image(systemName: "magnifyingglass").foregroundStyle(TelefamColors.chatPurple)
                    TextField("Search", text: $searchQuery)
                        .textFieldStyle(.plain)
                        .onChange(of: searchQuery) { _, _ in
                            Task { await refreshChats() }
                        }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 9)
                .background(TelefamColors.surface(scheme))
                .clipShape(Capsule())
                .padding(.horizontal, 16)
                .padding(.top, 8)
            }

            // Capsule tabs: All (Purple) | Groups (Coming Soon) | Channels (Coming Soon)
            HStack(spacing: 8) {
                filterPill(title: "All", icon: "bubble.left.fill", active: selectedTab == 0) {
                    selectedTab = 0
                }
                filterPill(title: "Groups", icon: "person.2.fill", active: false) {
                    onOpenComingSoon("Groups")
                }
                filterPill(title: "Channels", icon: "megaphone.fill", active: false) {
                    onOpenComingSoon("Channels")
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)

            if let errorText {
                HStack(spacing: 8) {
                    Image(systemName: errorText.contains("No internet") ? "wifi.slash" : "exclamationmark.triangle")
                        .foregroundStyle(TelefamColors.chatPurple)
                    Text(errorText)
                        .font(.custom("Inter", size: 12).weight(.medium))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                    Spacer()
                    Button("Retry") { Task { await refreshChats() } }
                        .font(.custom("Inter", size: 12).weight(.bold))
                        .foregroundStyle(TelefamColors.chatPurple)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(TelefamColors.chatPurpleTint.opacity(scheme == .dark ? 0.18 : 1.0))
                .clipShape(RoundedRectangle(cornerRadius: 10))
                .padding(.horizontal, 16)
                .padding(.bottom, 6)
            }

            if isLoading && conversations.isEmpty {
                List(0..<6, id: \.self) { _ in
                    HStack(spacing: 12) {
                        Circle().fill(TelefamColors.surface(scheme)).frame(width: 52, height: 52)
                        VStack(alignment: .leading, spacing: 6) {
                            RoundedRectangle(cornerRadius: 6).fill(TelefamColors.surface(scheme)).frame(width: 140, height: 14)
                            RoundedRectangle(cornerRadius: 6).fill(TelefamColors.surface(scheme)).frame(width: 210, height: 12)
                        }
                    }
                    .listRowBackground(Color.clear)
                }
                .listStyle(.plain)
            } else if conversations.isEmpty {
                VStack(spacing: 10) {
                    Spacer()
                    Image(systemName: "bubble.left.and.bubble.right.fill")
                        .font(.system(size: 36))
                        .foregroundStyle(TelefamColors.chatPurple)
                    Text("No messages")
                        .font(.custom("Inter", size: 16).weight(.semibold))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                    Spacer()
                }
                .frame(maxWidth: .infinity)
            } else {
                List {
                    ForEach(conversations) { item in
                        Button {
                            onOpenConversation(item)
                        } label: {
                            chatRow(item)
                        }
                        .buttonStyle(.plain)
                        .listRowInsets(EdgeInsets(top: 6, leading: 16, bottom: 6, trailing: 16))
                        .listRowSeparatorTint(TelefamColors.border(scheme).opacity(0.6))
                        .listRowBackground(Color.clear)
                    }
                }
                .listStyle(.plain)
                .refreshable {
                    await refreshChats()
                }
            }
        }
        .background(TelefamColors.background(scheme))
        .task(id: session.userId) {
            let cached = await TelefamChatEngine.shared.readCachedConversations(userId: session.userId)
            conversations = cached
            onTotalUnreadChanged(cached.reduce(0) { $0 + $1.unreadCount })
            await TelefamChatEngine.shared.publishBundle(session: session)
            await TelefamChatEngine.shared.flushOutbox(session: session)
            await refreshChats()
        }
    }

    private func filterPill(title: String, icon: String, active: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 6) {
                Image(systemName: icon).font(.system(size: 12, weight: .semibold))
                Text(title).font(.custom("Inter", size: 13).weight(.semibold))
            }
            .foregroundStyle(active ? .white : TelefamColors.textPrimary(scheme))
            .frame(maxWidth: .infinity, minHeight: 38)
            .background(active ? TelefamColors.chatPurple : TelefamColors.surface(scheme))
            .clipShape(Capsule())
        }
        .buttonStyle(.plain)
    }

    private func chatRow(_ item: AppleChatConversation) -> some View {
        HStack(spacing: 12) {
            ZStack(alignment: .bottomTrailing) {
                if let av = item.peerAvatarUrl, let url = URL(string: av) {
                    AsyncImage(url: url) { phase in
                        if let img = phase.image {
                            img.resizable().scaledToFill()
                        } else {
                            avatarFallback(item.visibleName)
                        }
                    }
                    .frame(width: 52, height: 52)
                    .clipShape(Circle())
                } else {
                    avatarFallback(item.visibleName)
                }

                if item.peerIsOnline {
                    Circle()
                        .fill(TelefamColors.onlineGreen)
                        .frame(width: 13, height: 13)
                        .overlay(Circle().stroke(TelefamColors.background(scheme), lineWidth: 2))
                }
            }

            VStack(alignment: .leading, spacing: 3) {
                HStack {
                    Text(item.visibleName)
                        .font(.custom("Inter", size: 15.5).weight(.semibold))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                        .lineLimit(1)
                    Spacer()
                    Text(formatRowTime(item.lastMessageAtEpochMs))
                        .font(.custom("Inter", size: 12))
                        .foregroundStyle(item.unreadCount > 0 ? TelefamColors.chatPurple : TelefamColors.muted(scheme))
                }

                HStack(spacing: 5) {
                    if item.lastMessageSenderId == session.userId {
                        Image(systemName: item.lastMessageQueued ? "clock" : (item.lastMessageRead ? "checkmark.circle.fill" : "checkmark"))
                            .font(.system(size: 12, weight: .semibold))
                            .foregroundStyle(TelefamColors.chatPurple)
                    }
                    Text(item.lastSnippet)
                        .font(.custom("Inter", size: 13.5))
                        .foregroundStyle(TelefamColors.muted(scheme))
                        .lineLimit(1)
                    Spacer()
                    if item.unreadCount > 0 {
                        Text("\(min(item.unreadCount, 999))")
                            .font(.custom("Inter", size: 11).weight(.bold))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 7)
                            .frame(minWidth: 22, minHeight: 22)
                            .background(TelefamColors.chatPurple)
                            .clipShape(Capsule())
                    }
                }
            }
        }
    }

    private func avatarFallback(_ name: String) -> some View {
        Circle()
            .fill(TelefamColors.chatPurpleTint)
            .frame(width: 52, height: 52)
            .overlay(
                Text(String(name.prefix(1)).uppercased())
                    .font(.custom("Inter", size: 18).weight(.bold))
                    .foregroundStyle(TelefamColors.chatPurple)
            )
    }

    private func refreshChats() async {
        if conversations.isEmpty { isLoading = true }
        let res = await TelefamChatEngine.shared.fetchChats(session: session, query: searchQuery)
        isLoading = false
        switch res {
        case .success(let list):
            conversations = list
            errorText = nil
            onTotalUnreadChanged(list.reduce(0) { $0 + $1.unreadCount })
        case .noInternet:
            errorText = "No internet, try again"
        case .rateLimited:
            errorText = "Error has occurred, try again later"
        default:
            errorText = "Error has occurred, try again"
        }
    }

    private func formatRowTime(_ epochMs: Int64) -> String {
        guard epochMs > 0 else { return "" }
        let df = DateFormatter()
        df.dateFormat = "h:mm a"
        return df.string(from: Date(timeIntervalSince1970: Double(epochMs) / 1000.0))
    }
}
