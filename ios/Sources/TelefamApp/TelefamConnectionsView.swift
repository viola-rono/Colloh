import SwiftUI
import TelefamShared

public struct TelefamConnectionsView: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.dismiss) private var dismiss

    public let session: AppleSessionModel
    public let route: TelefamConnectionsRoute
    public var onOpenProfile: (String) -> Void
    public var onOpenComingSoon: (String) -> Void

    @State private var selectedKind: String
    @State private var query: String = ""
    @State private var items: [AppleConnectionUser] = []
    @State private var totalCount: Int64 = 0
    @State private var nextOffset: Int = 0
    @State private var hasMore: Bool = false
    @State private var isLoading: Bool = false
    @State private var isLoadingMore: Bool = false
    @State private var errorMessage: String? = nil
    @State private var mutatingIds: Set<String> = []

    public init(
        session: AppleSessionModel,
        route: TelefamConnectionsRoute,
        onOpenProfile: @escaping (String) -> Void,
        onOpenComingSoon: @escaping (String) -> Void
    ) {
        self.session = session
        self.route = route
        self.onOpenProfile = onOpenProfile
        self.onOpenComingSoon = onOpenComingSoon
        self._selectedKind = State(initialValue: route.kind)
    }

    public var body: some View {
        VStack(spacing: 0) {
            kindTabsRow
            searchBar

            if let errorMessage, !items.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: errorMessage.contains("No internet") ? "wifi.slash" : "exclamationmark.triangle")
                        .foregroundStyle(TelefamColors.crimson)
                    Text(errorMessage)
                        .font(.custom("Inter", size: 12).weight(.medium))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                    Spacer()
                    Button("Retry") { Task { await refreshConnections() } }
                        .font(.custom("Inter", size: 12).weight(.semibold))
                        .foregroundStyle(TelefamColors.crimson)
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 8)
                .background(TelefamColors.crimsonTint.opacity(scheme == .dark ? 0.25 : 1.0))
                .clipShape(RoundedRectangle(cornerRadius: 10))
                .padding(.horizontal, 16)
                .padding(.bottom, 6)
            }

            contentBody
        }
        .background(TelefamColors.background(scheme))
        .navigationTitle(route.displayTitle)
        .navigationBarTitleDisplayMode(.inline)
        .task(id: selectedKind) {
            await refreshConnections()
        }
    }

    private var kindTabsRow: some View {
        let tabs = [("FOLLOWERS", "Followers"), ("FOLLOWING", "Following"), ("SUBSCRIBERS", "Subscribers")]
        return HStack(spacing: 8) {
            ForEach(tabs, id: \.0) { item in
                let selected = selectedKind == item.0
                Button {
                    selectedKind = item.0
                } label: {
                    Text(item.1)
                        .font(.custom("Inter", size: 13).weight(.semibold))
                        .foregroundStyle(selected ? .white : TelefamColors.textPrimary(scheme))
                        .frame(maxWidth: .infinity, minHeight: 38)
                        .background(selected ? TelefamColors.crimson : TelefamColors.surface(scheme))
                        .overlay(Capsule().stroke(selected ? Color.clear : TelefamColors.border(scheme), lineWidth: 1))
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
    }

    private var searchBar: some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .foregroundStyle(TelefamColors.muted(scheme))
            TextField("Search users...", text: $query)
                .font(.custom("Inter", size: 14))
                .textInputAutocapitalization(.never)
                .onChange(of: query) { _, _ in
                    Task {
                        try? await Task.sleep(nanoseconds: 280_000_000)
                        await refreshConnections()
                    }
                }
            if !query.isEmpty {
                Button {
                    query = ""
                    Task { await refreshConnections() }
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundStyle(TelefamColors.muted(scheme))
                }
            }
        }
        .padding(.horizontal, 14)
        .frame(height: 44)
        .background(TelefamColors.surface(scheme))
        .overlay(RoundedRectangle(cornerRadius: 22).stroke(TelefamColors.border(scheme), lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: 22))
        .padding(.horizontal, 16)
        .padding(.bottom, 8)
    }

    @ViewBuilder
    private var contentBody: some View {
        if isLoading && items.isEmpty {
            VStack(spacing: 14) {
                ForEach(0..<6, id: \.self) { _ in
                    HStack(spacing: 12) {
                        Circle().fill(TelefamColors.surface(scheme)).frame(width: 48, height: 48)
                        VStack(alignment: .leading, spacing: 6) {
                            RoundedRectangle(cornerRadius: 6).fill(TelefamColors.surface(scheme)).frame(width: 140, height: 14)
                            RoundedRectangle(cornerRadius: 5).fill(TelefamColors.surface(scheme)).frame(width: 96, height: 11)
                        }
                        Spacer()
                        RoundedRectangle(cornerRadius: 10).fill(TelefamColors.surface(scheme)).frame(width: 90, height: 34)
                    }
                    .padding(.horizontal, 16)
                }
                Spacer()
            }
            .padding(.top, 8)
        } else if items.isEmpty {
            VStack(spacing: 12) {
                Spacer()
                if selectedKind == "SUBSCRIBERS" && errorMessage == nil {
                    TelefamClapperboard3DBadge()
                    Text("Subscribers")
                        .font(.custom("Inter", size: 18).weight(.bold))
                    ComingSoonPill()
                } else {
                    Image(systemName: errorMessage == "No internet, try again" ? "wifi.slash" : "person.2")
                        .font(.system(size: 32))
                        .foregroundStyle(TelefamColors.crimson)
                    Text(errorMessage ?? "No users yet")
                        .font(.custom("Inter", size: 16).weight(.medium))
                    if errorMessage != nil {
                        Button("Retry") { Task { await refreshConnections() } }
                            .buttonStyle(.borderedProminent)
                            .tint(TelefamColors.crimson)
                    }
                }
                Spacer()
            }
            .frame(maxWidth: .infinity)
        } else {
            List {
                ForEach(items) { user in
                    connectionRow(user)
                        .listRowBackground(TelefamColors.background(scheme))
                        .listRowSeparator(.hidden)
                        .onAppear {
                            if user.id == items.last?.id && hasMore && !isLoadingMore {
                                Task { await loadNextPage() }
                            }
                        }
                }
                if isLoadingMore {
                    HStack { Spacer(); ProgressView(); Spacer() }
                        .listRowBackground(TelefamColors.background(scheme))
                        .listRowSeparator(.hidden)
                }
            }
            .listStyle(.plain)
            .refreshable {
                await refreshConnections()
            }
        }
    }

    private func connectionRow(_ user: AppleConnectionUser) -> some View {
        let shownName = TelefamProfileFormatter.resolveVisibleDisplayName(
            publicName: user.displayName,
            customNickname: user.customNickname
        )
        return HStack(spacing: 12) {
            Button {
                onOpenProfile(user.id)
            } label: {
                HStack(spacing: 12) {
                    avatarView(user: user, shownName: shownName)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(shownName)
                            .font(.custom("Inter", size: 16).weight(.semibold))
                            .foregroundStyle(TelefamColors.textPrimary(scheme))
                            .lineLimit(1)
                        Text("@\(user.username)")
                            .font(.custom("Inter", size: 13))
                            .foregroundStyle(TelefamColors.muted(scheme))
                            .lineLimit(1)
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Spacer()

            if user.id != session.userId {
                followButton(for: user)
            }
        }
        .padding(.vertical, 4)
    }

    @ViewBuilder
    private func avatarView(user: AppleConnectionUser, shownName: String) -> some View {
        if let urlStr = user.avatarUrl, let url = URL(string: urlStr) {
            AsyncImage(url: url) { phase in
                if let img = phase.image {
                    img.resizable().scaledToFill()
                } else {
                    initialAvatar(name: shownName)
                }
            }
            .frame(width: 48, height: 48)
            .clipShape(Circle())
        } else {
            initialAvatar(name: shownName)
        }
    }

    private func initialAvatar(name: String) -> some View {
        Circle()
            .fill(TelefamColors.crimson)
            .frame(width: 48, height: 48)
            .overlay(
                Text(String(name.prefix(1)).uppercased())
                    .font(.custom("Inter", size: 18).weight(.bold))
                    .foregroundStyle(.white)
            )
    }

    private func followButton(for user: AppleConnectionUser) -> some View {
        let label: String
        let icon: String
        let bg: Color
        let fg: Color
        let isOutlined: Bool

        if user.isFriend || (user.iFollow && user.followsMe) {
            label = "Friends"; icon = "person.crop.circle.badge.checkmark"
            bg = TelefamColors.verifiedGreen; fg = .white; isOutlined = false
        } else if !user.iFollow && user.followsMe {
            label = "Follow Back"; icon = "person.badge.plus"
            bg = TelefamColors.crimson; fg = .white; isOutlined = false
        } else if user.iFollow {
            label = "Following"; icon = "checkmark"
            bg = TelefamColors.surface(scheme); fg = TelefamColors.textPrimary(scheme); isOutlined = true
        } else {
            label = "Follow"; icon = "person.badge.plus"
            bg = TelefamColors.crimson; fg = .white; isOutlined = false
        }

        return Button {
            Task { await toggleFollow(user) }
        } label: {
            HStack(spacing: 6) {
                if mutatingIds.contains(user.id) {
                    ProgressView().controlSize(.mini).tint(fg)
                } else {
                    Image(systemName: icon).font(.system(size: 13, weight: .semibold))
                }
                Text(label).font(.custom("Inter", size: 13).weight(.semibold))
            }
            .foregroundStyle(fg)
            .padding(.horizontal, 14)
            .frame(minHeight: 38)
            .background(bg)
            .overlay(
                RoundedRectangle(cornerRadius: 10)
                    .stroke(isOutlined ? TelefamColors.border(scheme) : Color.clear, lineWidth: 1)
            )
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
        .buttonStyle(.plain)
        .disabled(mutatingIds.contains(user.id))
    }

    private func refreshConnections() async {
        isLoading = true
        errorMessage = nil
        let outcome = await TelefamAppleSecurity.shared.fetchConnections(
            accessToken: session.accessToken,
            targetUserId: route.targetUserId,
            kind: selectedKind,
            query: query,
            limit: 20,
            offset: 0
        )
        isLoading = false
        switch outcome {
        case .success(let page):
            items = page.items
            totalCount = page.totalCount
            nextOffset = page.nextOffset
            hasMore = page.hasMore
        case .noInternet:
            errorMessage = "No internet, try again"
        case .rateLimited:
            errorMessage = "Error has occurred, try again later"
        case .forbidden:
            items = []
            errorMessage = "Profile unavailable"
        case .notFound, .maskedError:
            errorMessage = "Error has occurred, try again"
        }
    }

    private func loadNextPage() async {
        isLoadingMore = true
        let outcome = await TelefamAppleSecurity.shared.fetchConnections(
            accessToken: session.accessToken,
            targetUserId: route.targetUserId,
            kind: selectedKind,
            query: query,
            limit: 20,
            offset: nextOffset
        )
        isLoadingMore = false
        if case .success(let page) = outcome {
            let existing = Set(items.map(\.id))
            items.append(contentsOf: page.items.filter { !existing.contains($0.id) })
            nextOffset = page.nextOffset
            hasMore = page.hasMore
        }
    }

    private func toggleFollow(_ user: AppleConnectionUser) async {
        guard !mutatingIds.contains(user.id) else { return }
        mutatingIds.insert(user.id)
        let desired = !user.iFollow
        let idx = items.firstIndex(where: { $0.id == user.id })
        if let idx {
            items[idx].iFollow = desired
            items[idx].isFriend = desired && user.followsMe
        }
        let outcome = await TelefamAppleSecurity.shared.mutateFollow(
            accessToken: session.accessToken,
            targetUserId: user.id,
            follow: desired,
            idempotencyKey: "flw_\(UUID().uuidString.replacingOccurrences(of: "-", with: ""))"
        )
        mutatingIds.remove(user.id)
        switch outcome {
        case .success(let reply):
            if let idx = items.firstIndex(where: { $0.id == reply.targetUserId }) {
                items[idx].iFollow = reply.iFollow
                items[idx].followsMe = reply.followsMe
                items[idx].isFriend = reply.isFriend
            }
            errorMessage = nil
        case .noInternet:
            if let idx = items.firstIndex(where: { $0.id == user.id }) { items[idx] = user }
            errorMessage = "No internet, try again"
        case .rateLimited:
            if let idx = items.firstIndex(where: { $0.id == user.id }) { items[idx] = user }
            errorMessage = "Error has occurred, try again later"
        case .maskedError:
            if let idx = items.firstIndex(where: { $0.id == user.id }) { items[idx] = user }
            errorMessage = "Error has occurred, try again"
        }
    }
}
