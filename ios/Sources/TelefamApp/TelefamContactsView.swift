import SwiftUI
import TelefamShared

public struct TelefamContactsView: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.dismiss) private var dismiss

    public let session: AppleSessionModel
    public var onOpenComingSoon: (String) -> Void
    public var onOpenUserProfile: (String) -> Void

    @State private var activeTab: String = "ALL"
    @State private var sortMode: String = "DEFAULT"
    @State private var searchQuery: String = ""
    @State private var countryFilter: String? = nil
    @State private var mutualOnly: Bool = false
    @State private var showFilterSheet: Bool = false

    @State private var cachedItems: [AppleContactUser] = []
    @State private var remoteItems: [AppleContactUser]? = nil
    @State private var nextOffset: Int = 0
    @State private var hasMore: Bool = false
    @State private var isInitialLoading: Bool = false
    @State private var isLoadingMore: Bool = false
    @State private var errorMessage: String? = nil
    @State private var mutatingIds: Set<String> = []

    public init(
        session: AppleSessionModel,
        onOpenComingSoon: @escaping (String) -> Void,
        onOpenUserProfile: @escaping (String) -> Void = { _ in }
    ) {
        self.session = session
        self.onOpenComingSoon = onOpenComingSoon
        self.onOpenUserProfile = onOpenUserProfile
    }

    private var displayedItems: [AppleContactUser] {
        let base = remoteItems ?? cachedItems
        let q = searchQuery.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return base.filter { user in
            if activeTab == "FOLLOWERS" && !user.followsMe { return false }
            if activeTab == "FOLLOWING" && !user.iFollow { return false }
            if mutualOnly && !user.isFriend && !user.followsMe && user.mutualCount == 0 { return false }
            if let countryFilter, user.countryIso?.uppercased() != countryFilter.uppercased() { return false }
            if !q.isEmpty {
                let countryName = user.countryIso.flatMap { Locale.current.localizedString(forRegionCode: $0)?.lowercased() } ?? ""
                let match = user.displayName.lowercased().contains(q) ||
                    (user.customNickname?.lowercased().contains(q) ?? false) ||
                    user.username.lowercased().contains(q) ||
                    (user.countryIso?.lowercased().contains(q) ?? false) ||
                    countryName.contains(q)
                if !match { return false }
            }
            return true
        }
    }

    public var body: some View {
        VStack(spacing: 0) {
            categoryStrip
            searchAndFilterRow
            sectionHeaderRow

            if let errorMessage, !displayedItems.isEmpty {
                HStack(spacing: 8) {
                    Image(systemName: errorMessage.contains("No internet") ? "wifi.slash" : "exclamationmark.triangle")
                        .foregroundStyle(TelefamColors.crimson)
                    Text(errorMessage)
                        .font(.custom("Inter", size: 12).weight(.medium))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                    Spacer()
                    Button("Retry") { Task { await refreshContacts(force: true) } }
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

            contentList
        }
        .background(TelefamColors.background(scheme))
        .navigationTitle("Contacts")
        .navigationBarTitleDisplayMode(.inline)
        .task {
            if let cached = TelefamAppleSecurity.shared.readContactsCache() {
                cachedItems = cached.items
            }
            await refreshContacts(force: false)
        }
        .sheet(isPresented: $showFilterSheet) {
            filterSheet
        }
    }

    private var categoryStrip: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 10) {
                categoryCard(id: "ALL", title: "All", systemIcon: "person.2", comingSoon: false)
                categoryCard(id: "FOLLOWERS", title: "Followers", systemIcon: "star", comingSoon: false)
                categoryCard(id: "FOLLOWING", title: "Following", systemIcon: "person.badge.plus", comingSoon: false)
                categoryCard(id: "GROUPS", title: "Groups", systemIcon: "person.3", comingSoon: true)
                categoryCard(id: "CHANNELS", title: "Channels", systemIcon: "paperplane", comingSoon: true)
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 8)
        }
    }

    private func categoryCard(id: String, title: String, systemIcon: String, comingSoon: Bool) -> some View {
        let selected = !comingSoon && activeTab == id
        return Button {
            if comingSoon {
                onOpenComingSoon(title)
            } else {
                activeTab = id
                if id == "ALL" && searchQuery.isEmpty && countryFilter == nil && sortMode == "DEFAULT" {
                    remoteItems = nil
                }
                Task { await refreshContacts(force: id != "ALL") }
            }
        } label: {
            VStack(spacing: 6) {
                Image(systemName: systemIcon)
                    .font(.system(size: 17, weight: .semibold))
                Text(title)
                    .font(.custom("Inter", size: 12).weight(selected ? .semibold : .medium))
            }
            .frame(minWidth: 84, minHeight: 64)
            .padding(.horizontal, 10)
            .foregroundStyle(selected ? Color.white : TelefamColors.textPrimary(scheme))
            .background(selected ? TelefamColors.crimson : TelefamColors.surface(scheme))
            .overlay(
                RoundedRectangle(cornerRadius: 14)
                    .stroke(selected ? Color.clear : TelefamColors.border(scheme), lineWidth: 1)
            )
            .overlay(alignment: .topTrailing) {
                if comingSoon {
                    Image(systemName: "lock.fill")
                        .font(.system(size: 9))
                        .foregroundStyle(TelefamColors.crimson)
                        .padding(6)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: 14))
        }
        .buttonStyle(.plain)
    }

    private var searchAndFilterRow: some View {
        HStack(spacing: 10) {
            HStack(spacing: 8) {
                Image(systemName: "magnifyingglass")
                    .foregroundStyle(TelefamColors.muted(scheme))
                TextField("Search users, groups or channels...", text: $searchQuery)
                    .font(.custom("Inter", size: 14))
                    .textInputAutocapitalization(.never)
                    .onChange(of: searchQuery) { _, newValue in
                        Task {
                            try? await Task.sleep(nanoseconds: 260_000_000)
                            await refreshContacts(force: !newValue.isEmpty)
                        }
                    }
                if !searchQuery.isEmpty {
                    Button {
                        searchQuery = ""
                        remoteItems = nil
                        Task { await refreshContacts(force: false) }
                    } label: {
                        Image(systemName: "xmark.circle.fill")
                            .foregroundStyle(TelefamColors.muted(scheme))
                    }
                }
            }
            .padding(.horizontal, 14)
            .frame(height: 46)
            .background(TelefamColors.surface(scheme))
            .overlay(RoundedRectangle(cornerRadius: 23).stroke(TelefamColors.border(scheme), lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 23))

            Button { showFilterSheet = true } label: {
                Image(systemName: "slider.horizontal.3")
                    .frame(width: 46, height: 46)
                    .foregroundStyle((countryFilter != nil || mutualOnly) ? TelefamColors.crimson : TelefamColors.textPrimary(scheme))
                    .background(TelefamColors.surface(scheme))
                    .overlay(Circle().stroke(TelefamColors.border(scheme), lineWidth: 1))
                    .clipShape(Circle())
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 6)
    }

    private var sectionHeaderRow: some View {
        HStack {
            Text(activeTab == "FOLLOWERS" ? "Followers" : (activeTab == "FOLLOWING" ? "Following" : "Discover People"))
                .font(.custom("Inter", size: 19).weight(.semibold))
                .foregroundStyle(TelefamColors.textPrimary(scheme))
            Spacer()
            Menu {
                Button("Default") { sortMode = "DEFAULT"; Task { await refreshContacts(force: false) } }
                Button("Name") { sortMode = "NAME"; Task { await refreshContacts(force: true) } }
                Button("Country") { sortMode = "COUNTRY"; Task { await refreshContacts(force: true) } }
                Button("Mutual") { sortMode = "MUTUAL"; Task { await refreshContacts(force: true) } }
            } label: {
                HStack(spacing: 4) {
                    Text("Sort by: \(sortMode.capitalized)")
                        .font(.custom("Inter", size: 13))
                    Image(systemName: "chevron.down")
                        .font(.system(size: 11))
                }
                .foregroundStyle(TelefamColors.muted(scheme))
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
    }

    @ViewBuilder
    private var contentList: some View {
        if isInitialLoading && displayedItems.isEmpty {
            ScrollView {
                VStack(spacing: 14) {
                    ForEach(0..<6, id: \.self) { _ in
                        HStack(spacing: 12) {
                            Circle().fill(TelefamColors.surface(scheme)).frame(width: 48, height: 48)
                            VStack(alignment: .leading, spacing: 6) {
                                RoundedRectangle(cornerRadius: 6).fill(TelefamColors.surface(scheme)).frame(width: 140, height: 14)
                                RoundedRectangle(cornerRadius: 5).fill(TelefamColors.surface(scheme)).frame(width: 96, height: 11)
                            }
                            Spacer()
                            RoundedRectangle(cornerRadius: 10).fill(TelefamColors.surface(scheme)).frame(width: 92, height: 34)
                        }
                        .padding(.horizontal, 16)
                    }
                }
                .padding(.top, 8)
            }
        } else if displayedItems.isEmpty {
            VStack(spacing: 12) {
                Spacer()
                Image(systemName: errorMessage == "No internet, try again" ? "wifi.slash" : "person.2")
                    .font(.system(size: 32))
                    .foregroundStyle(TelefamColors.crimson)
                Text(errorMessage ?? "No users found")
                    .font(.custom("Inter", size: 16).weight(.medium))
                Button("Retry") { Task { await refreshContacts(force: true) } }
                    .buttonStyle(.borderedProminent)
                    .tint(TelefamColors.crimson)
                Spacer()
            }
            .frame(maxWidth: .infinity)
        } else {
            List {
                ForEach(displayedItems) { contact in
                    contactRow(contact)
                        .listRowBackground(TelefamColors.background(scheme))
                        .listRowSeparator(.hidden)
                        .onAppear {
                            if contact.id == displayedItems.last?.id && hasMore && !isLoadingMore {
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
                await refreshContacts(force: true)
            }
        }
    }

    private func contactRow(_ contact: AppleContactUser) -> some View {
        let shownName = TelefamProfileFormatter.resolveVisibleDisplayName(
            publicName: contact.displayName,
            customNickname: contact.customNickname
        )
        return HStack(spacing: 12) {
            Button {
                onOpenUserProfile(contact.id)
            } label: {
                HStack(spacing: 12) {
                    avatarView(for: contact, shownName: shownName)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(shownName)
                            .font(.custom("Inter", size: 16).weight(.semibold))
                            .foregroundStyle(TelefamColors.textPrimary(scheme))
                            .lineLimit(1)
                        Text("@\(contact.username)")
                            .font(.custom("Inter", size: 13))
                            .foregroundStyle(TelefamColors.muted(scheme))
                            .lineLimit(1)
                    }
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Spacer()
            followButton(for: contact)
        }
        .padding(.vertical, 4)
    }

    @ViewBuilder
    private func avatarView(for contact: AppleContactUser, shownName: String) -> some View {
        if let urlStr = contact.avatarUrl, let url = URL(string: urlStr) {
            AsyncImage(url: url) { phase in
                if let image = phase.image {
                    image.resizable().scaledToFill()
                } else {
                    initialAvatar(for: shownName)
                }
            }
            .frame(width: 48, height: 48)
            .clipShape(Circle())
        } else {
            initialAvatar(for: shownName)
        }
    }

    private func initialAvatar(for name: String) -> some View {
        let initial = String(name.trimmingCharacters(in: .whitespacesAndNewlines).prefix(1)).uppercased()
        return Circle()
            .fill(TelefamColors.crimson)
            .frame(width: 48, height: 48)
            .overlay(
                Text(initial.isEmpty ? "T" : initial)
                    .font(.custom("Inter", size: 18).weight(.bold))
                    .foregroundStyle(.white)
            )
    }

    private func followButton(for contact: AppleContactUser) -> some View {
        let label: String
        let icon: String
        let bg: Color
        let fg: Color
        let isOutlined: Bool

        if contact.isFriend || (contact.iFollow && contact.followsMe) {
            label = "Friends"; icon = "person.crop.circle.badge.checkmark"
            bg = Color(red: 0.086, green: 0.639, blue: 0.290); fg = .white; isOutlined = false
        } else if !contact.iFollow && contact.followsMe {
            label = "Follow Back"; icon = "person.badge.plus"
            bg = TelefamColors.crimson; fg = .white; isOutlined = false
        } else if contact.iFollow {
            label = "Following"; icon = "checkmark"
            bg = TelefamColors.surface(scheme); fg = TelefamColors.textPrimary(scheme); isOutlined = true
        } else {
            label = "Follow"; icon = "person.badge.plus"
            bg = TelefamColors.crimson; fg = .white; isOutlined = false
        }

        return Button {
            Task { await toggleFollow(contact) }
        } label: {
            HStack(spacing: 6) {
                if mutatingIds.contains(contact.id) {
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
        .disabled(mutatingIds.contains(contact.id))
    }

    private var filterSheet: some View {
        NavigationStack {
            Form {
                Toggle("Friends & Followers", isOn: $mutualOnly)
                TextField("Country code (e.g. KE, US)", text: Binding(
                    get: { countryFilter ?? "" },
                    set: { countryFilter = $0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : $0.uppercased().prefix(2).description }
                ))
            }
            .navigationTitle("Filter")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Reset") {
                        countryFilter = nil
                        mutualOnly = false
                        showFilterSheet = false
                        Task { await refreshContacts(force: false) }
                    }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Apply") {
                        showFilterSheet = false
                        Task { await refreshContacts(force: true) }
                    }
                }
            }
        }
        .presentationDetents([.medium])
    }

    private func refreshContacts(force: Bool) async {
        let isDefaultUnfiltered = activeTab == "ALL" && searchQuery.isEmpty && countryFilter == nil && sortMode == "DEFAULT"
        if !force && isDefaultUnfiltered && !TelefamAppleSecurity.shared.shouldRefreshContactsCache() {
            if let cached = TelefamAppleSecurity.shared.readContactsCache() {
                cachedItems = cached.items
                nextOffset = cached.items.count
                hasMore = cached.items.count >= 20
                return
            }
        }

        if cachedItems.isEmpty { isInitialLoading = true }
        errorMessage = nil
        await flushPendingFollows()

        let outcome = await TelefamAppleSecurity.shared.fetchContacts(
            accessToken: session.accessToken,
            tab: activeTab,
            query: searchQuery,
            countryIso: countryFilter,
            sort: sortMode,
            limit: 20,
            offset: 0
        )
        isInitialLoading = false
        switch outcome {
        case .success(let page):
            nextOffset = page.nextOffset
            hasMore = page.hasMore
            if isDefaultUnfiltered {
                cachedItems = page.items
                remoteItems = nil
                TelefamAppleSecurity.shared.saveContactsCache(
                    AppleContactsCacheEnvelope(
                        items: page.items,
                        lastSyncedEpochMs: Int64(Date().timeIntervalSince1970 * 1000),
                        serverEpochMs: page.serverEpochMs
                    )
                )
            } else {
                remoteItems = page.items
            }
        case .noInternet:
            errorMessage = "No internet, try again"
        case .rateLimited:
            errorMessage = "Error has occurred, try again later"
        case .maskedError:
            errorMessage = "Error has occurred, try again"
        }
    }

    private func loadNextPage() async {
        isLoadingMore = true
        let isDefaultUnfiltered = activeTab == "ALL" && searchQuery.isEmpty && countryFilter == nil && sortMode == "DEFAULT"
        let outcome = await TelefamAppleSecurity.shared.fetchContacts(
            accessToken: session.accessToken,
            tab: activeTab,
            query: searchQuery,
            countryIso: countryFilter,
            sort: sortMode,
            limit: 20,
            offset: nextOffset
        )
        isLoadingMore = false
        if case .success(let page) = outcome {
            nextOffset = page.nextOffset
            hasMore = page.hasMore
            if isDefaultUnfiltered {
                let existingIds = Set(cachedItems.map(\.id))
                cachedItems.append(contentsOf: page.items.filter { !existingIds.contains($0.id) })
            } else {
                let existingIds = Set((remoteItems ?? []).map(\.id))
                remoteItems = (remoteItems ?? []) + page.items.filter { !existingIds.contains($0.id) }
            }
        }
    }

    private func toggleFollow(_ contact: AppleContactUser) async {
        guard !mutatingIds.contains(contact.id) else { return }
        mutatingIds.insert(contact.id)
        let desiredFollow = !contact.iFollow
        applyOptimisticFollow(targetId: contact.id, iFollow: desiredFollow, followsMe: contact.followsMe)

        let job = ApplePendingFollowJob(
            id: UUID().uuidString,
            targetUserId: contact.id,
            desiredFollow: desiredFollow,
            previousIFollow: contact.iFollow,
            previousIsFriend: contact.isFriend,
            idempotencyKey: "flw_\(UUID().uuidString.replacingOccurrences(of: "-", with: ""))"
        )
        var queue = TelefamAppleSecurity.shared.readPendingFollowJobs().filter { $0.targetUserId != contact.id }
        queue.append(job)
        TelefamAppleSecurity.shared.savePendingFollowJobs(queue)

        let outcome = await TelefamAppleSecurity.shared.mutateFollow(
            accessToken: session.accessToken,
            targetUserId: job.targetUserId,
            follow: job.desiredFollow,
            idempotencyKey: job.idempotencyKey
        )
        mutatingIds.remove(contact.id)

        switch outcome {
        case .success(let reply):
            applyOptimisticFollow(targetId: reply.targetUserId, iFollow: reply.iFollow, followsMe: reply.followsMe)
            let remaining = TelefamAppleSecurity.shared.readPendingFollowJobs().filter { $0.id != job.id }
            TelefamAppleSecurity.shared.savePendingFollowJobs(remaining)
            errorMessage = nil
        case .noInternet:
            errorMessage = "No internet, try again"
        case .rateLimited:
            applyOptimisticFollow(targetId: contact.id, iFollow: job.previousIFollow, followsMe: contact.followsMe)
            let remaining = TelefamAppleSecurity.shared.readPendingFollowJobs().filter { $0.id != job.id }
            TelefamAppleSecurity.shared.savePendingFollowJobs(remaining)
            errorMessage = "Error has occurred, try again later"
        case .maskedError:
            applyOptimisticFollow(targetId: contact.id, iFollow: job.previousIFollow, followsMe: contact.followsMe)
            let remaining = TelefamAppleSecurity.shared.readPendingFollowJobs().filter { $0.id != job.id }
            TelefamAppleSecurity.shared.savePendingFollowJobs(remaining)
            errorMessage = "Error has occurred, try again"
        }
    }

    private func flushPendingFollows() async {
        let jobs = TelefamAppleSecurity.shared.readPendingFollowJobs()
        guard !jobs.isEmpty else { return }
        var remaining: [ApplePendingFollowJob] = []
        for job in jobs {
            let res = await TelefamAppleSecurity.shared.mutateFollow(
                accessToken: session.accessToken,
                targetUserId: job.targetUserId,
                follow: job.desiredFollow,
                idempotencyKey: job.idempotencyKey
            )
            switch res {
            case .success(let reply):
                applyOptimisticFollow(targetId: reply.targetUserId, iFollow: reply.iFollow, followsMe: reply.followsMe)
            case .noInternet:
                remaining.append(job)
            case .rateLimited:
                errorMessage = "Error has occurred, try again later"
            case .maskedError:
                break
            }
        }
        TelefamAppleSecurity.shared.savePendingFollowJobs(remaining)
    }

    private func applyOptimisticFollow(targetId: String, iFollow: Bool, followsMe: Bool) {
        for idx in cachedItems.indices where cachedItems[idx].id == targetId {
            cachedItems[idx].iFollow = iFollow
            cachedItems[idx].followsMe = followsMe
            cachedItems[idx].isFriend = iFollow && followsMe
        }
        if var remote = remoteItems {
            for idx in remote.indices where remote[idx].id == targetId {
                remote[idx].iFollow = iFollow
                remote[idx].followsMe = followsMe
                remote[idx].isFriend = iFollow && followsMe
            }
            remoteItems = remote
        }
        if let cached = TelefamAppleSecurity.shared.readContactsCache() {
            TelefamAppleSecurity.shared.saveContactsCache(
                AppleContactsCacheEnvelope(
                    items: cachedItems,
                    lastSyncedEpochMs: cached.lastSyncedEpochMs,
                    serverEpochMs: cached.serverEpochMs
                )
            )
        }
    }
}
