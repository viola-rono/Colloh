import SwiftUI
import TelefamShared
#if canImport(UIKit)
import UIKit
#endif

public struct TelefamHomeView: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.horizontalSizeClass) private var sizeClass
    @State private var selectedTab: Int = 0
    @State private var comingSoonFeature: String? = nil
    @State private var showPhoneStepUp: Bool = false
    @State private var showContacts: Bool = false
    @State private var contactsPath = NavigationPath()
    @State private var profilePath = NavigationPath()
    @State private var chatsPath = NavigationPath()
    @State private var totalUnreadCount: Int = 0

    @State public var session: AppleSessionModel
    public var onSignOut: () -> Void

    public init(session: AppleSessionModel, onSignOut: @escaping () -> Void) {
        self._session = State(initialValue: session)
        self.onSignOut = onSignOut
    }

    public var body: some View {
        Group {
            if sizeClass == .regular {
                NavigationSplitView {
                    List {
                        Button("Home") { selectedTab = 0 }
                        Button("Reels") { selectedTab = 1 }
                        Button("Post") { selectedTab = 2 }
                        Button("Chats") { selectedTab = 3 }
                        Button("Profile") { selectedTab = 4 }
                    }
                    .navigationTitle("Telefam")
                } detail: {
                    activeDetailView
                }
            } else {
                TabView(selection: $selectedTab) {
                    mainBody.tabItem { Label("Home", systemImage: "house.fill") }.tag(0)
                    lockedTab("Reels", icon: "film").tabItem { Label("Reels", systemImage: "film") }.tag(1)
                    lockedTab("Post", icon: "plus.circle.fill").tabItem { Label("Post", systemImage: "plus.circle.fill") }.tag(2)
                    chatsTab
                        .tabItem {
                            Label("Chats", systemImage: selectedTab == 3 ? "bubble.left.and.bubble.right.fill" : "bubble.left")
                        }
                        .badge(totalUnreadCount > 0 ? totalUnreadCount : 0)
                        .tag(3)
                    ownerProfileTab
                        .tabItem {
                            profileTabLabel
                        }
                        .tag(4)
                }
                .tint(selectedTab == 3 ? TelefamColors.chatPurple : TelefamColors.crimson)
            }
        }
        .onAppear {
            if session.requiresPhoneStepUp {
                showPhoneStepUp = true
            }
        }
        .task(id: session.userId) {
            while !Task.isCancelled {
                await TelefamAppleSecurity.shared.streamRealtimeEvents(accessToken: session.accessToken) { event in
                    Task { @MainActor in
                        if event.targetUserId == session.userId {
                            if let fc = event.followersCount { session.followersCount = fc }
                            if let fgc = event.followingCount { session.followingCount = fgc }
                            if let sc = event.subscribersCount { session.subscribersCount = sc }
                            TelefamAppleSecurity.shared.saveSessionToKeychain(session)
                        }
                    }
                }
                if Task.isCancelled { break }
                try? await Task.sleep(nanoseconds: 5_000_000_000)
            }
        }
        .sheet(isPresented: $showPhoneStepUp) {
            ApplePhoneStepUpSheet(session: $session)
        }
        .sheet(isPresented: $showContacts) {
            NavigationStack(path: $contactsPath) {
                TelefamContactsView(
                    session: session,
                    onOpenComingSoon: { comingSoonFeature = $0 },
                    onOpenUserProfile: { targetId in
                        if targetId == session.userId {
                            showContacts = false
                            selectedTab = 4
                        } else {
                            contactsPath.append(TelefamProfileRoute(userId: targetId))
                        }
                    }
                )
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Close") { showContacts = false }
                    }
                }
                .navigationDestination(for: TelefamProfileRoute.self) { route in
                    TelefamUserProfileView(
                        session: session,
                        targetUserId: route.userId,
                        onOpenComingSoon: { comingSoonFeature = $0 },
                        onOpenProfile: { nextId in
                            if nextId == session.userId {
                                showContacts = false
                                selectedTab = 4
                            } else {
                                contactsPath.append(TelefamProfileRoute(userId: nextId))
                            }
                        },
                        onOpenConnections: { connRoute in
                            contactsPath.append(connRoute)
                        },
                        onOpenMessage: { uid in
                            showContacts = false
                            selectedTab = 3
                            Task {
                                if case .success(let conv) = await TelefamChatEngine.shared.openDirectChat(session: session, targetUserId: uid) {
                                    chatsPath.append(conv)
                                }
                            }
                        }
                    )
                }
                .navigationDestination(for: TelefamConnectionsRoute.self) { connRoute in
                    TelefamConnectionsView(
                        session: session,
                        route: connRoute,
                        onOpenProfile: { nextId in
                            if nextId == session.userId {
                                showContacts = false
                                selectedTab = 4
                            } else {
                                contactsPath.append(TelefamProfileRoute(userId: nextId))
                            }
                        },
                        onOpenComingSoon: { comingSoonFeature = $0 }
                    )
                }
            }
        }
        .sheet(item: Binding(
            get: { comingSoonFeature.map { IdentifiableText(value: $0) } },
            set: { comingSoonFeature = $0?.value }
        )) { item in
            VStack(spacing: 12) {
                Text(item.value).font(.custom("Inter", size: 20).weight(.bold))
                ComingSoonPill()
            }
            .presentationDetents([.height(200)])
        }
    }

    @ViewBuilder
    private var activeDetailView: some View {
        switch selectedTab {
        case 1: lockedTab("Reels", icon: "film")
        case 2: lockedTab("Post", icon: "plus.circle.fill")
        case 3: chatsTab
        case 4: ownerProfileTab
        default: mainBody
        }
    }

    @ViewBuilder
    private var profileTabLabel: some View {
        #if canImport(UIKit)
        if let path = session.localAvatarPath, let img = UIImage(contentsOfFile: path) {
            Label {
                Text("Profile")
            } icon: {
                Image(uiImage: img)
                    .resizable()
                    .scaledToFill()
                    .frame(width: 24, height: 24)
                    .clipShape(Circle())
            }
        } else {
            Label("Profile", systemImage: "person.fill")
        }
        #else
        Label("Profile", systemImage: "person.fill")
        #endif
    }

    private var ownerProfileTab: some View {
        NavigationStack(path: $profilePath) {
            TelefamOwnerProfileView(
                session: $session,
                onOpenComingSoon: { comingSoonFeature = $0 },
                onRequirePhoneStepUp: { showPhoneStepUp = true },
                onSignOut: {
                    Task { await TelefamChatEngine.shared.resetInMemoryOnSignOut() }
                    TelefamAppleSecurity.shared.clearKeychainSession()
                    onSignOut()
                },
                onOpenConnections: { connRoute in
                    profilePath.append(connRoute)
                }
            )
            .navigationDestination(for: TelefamConnectionsRoute.self) { connRoute in
                TelefamConnectionsView(
                    session: session,
                    route: connRoute,
                    onOpenProfile: { nextId in
                        if nextId == session.userId {
                            profilePath = NavigationPath()
                        } else {
                            profilePath.append(TelefamProfileRoute(userId: nextId))
                        }
                    },
                    onOpenComingSoon: { comingSoonFeature = $0 }
                )
            }
            .navigationDestination(for: TelefamProfileRoute.self) { route in
                TelefamUserProfileView(
                    session: session,
                    targetUserId: route.userId,
                    onOpenComingSoon: { comingSoonFeature = $0 },
                    onOpenProfile: { nextId in
                        if nextId == session.userId {
                            profilePath = NavigationPath()
                        } else {
                            profilePath.append(TelefamProfileRoute(userId: nextId))
                        }
                    },
                    onOpenConnections: { connRoute in
                        profilePath.append(connRoute)
                    },
                    onOpenMessage: { uid in
                        profilePath = NavigationPath()
                        selectedTab = 3
                        Task {
                            if case .success(let conv) = await TelefamChatEngine.shared.openDirectChat(session: session, targetUserId: uid) {
                                chatsPath.append(conv)
                            }
                        }
                    }
                )
            }
        }
    }

    private var chatsTab: some View {
        NavigationStack(path: $chatsPath) {
            TelefamChatsView(
                session: session,
                onOpenConversation: { conv in
                    chatsPath.append(conv)
                },
                onOpenComingSoon: { comingSoonFeature = $0 },
                onTotalUnreadChanged: { totalUnreadCount = $0 }
            )
            .navigationDestination(for: AppleChatConversation.self) { conv in
                TelefamConversationView(
                    session: session,
                    conversation: conv,
                    onOpenComingSoon: { comingSoonFeature = $0 },
                    onOpenProfile: { peerId in
                        chatsPath.append(TelefamProfileRoute(userId: peerId))
                    }
                )
            }
            .navigationDestination(for: TelefamProfileRoute.self) { route in
                TelefamUserProfileView(
                    session: session,
                    targetUserId: route.userId,
                    onOpenComingSoon: { comingSoonFeature = $0 },
                    onOpenProfile: { nextId in
                        if nextId == session.userId {
                            selectedTab = 4
                        } else {
                            chatsPath.append(TelefamProfileRoute(userId: nextId))
                        }
                    },
                    onOpenConnections: { connRoute in
                        chatsPath.append(connRoute)
                    },
                    onOpenMessage: { uid in
                        Task {
                            if case .success(let conv) = await TelefamChatEngine.shared.openDirectChat(session: session, targetUserId: uid) {
                                chatsPath.append(conv)
                            }
                        }
                    }
                )
            }
            .navigationDestination(for: TelefamConnectionsRoute.self) { connRoute in
                TelefamConnectionsView(
                    session: session,
                    route: connRoute,
                    onOpenProfile: { nextId in
                        if nextId == session.userId {
                            selectedTab = 4
                        } else {
                            chatsPath.append(TelefamProfileRoute(userId: nextId))
                        }
                    },
                    onOpenComingSoon: { comingSoonFeature = $0 }
                )
            }
        }
    }

    private var mainBody: some View {
        ScrollView {
            VStack(spacing: 14) {
                HStack {
                    TelefamLogoView(size: 38, cornerRadius: 10)
                    TelefamWordmarkView(fontSize: 22)
                    Spacer()
                    Button { comingSoonFeature = "Search" } label: { Image(systemName: "magnifyingglass") }
                    Button { comingSoonFeature = "Notifications" } label: { Image(systemName: "bell") }
                    Button { showContacts = true } label: { Image(systemName: "person.2") }
                }
                .padding(.horizontal)

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        storySlot(title: "Add Story", isAdd: true)
                        storySlot(title: "My Story", isAdd: false)
                        storySlot(title: "Dev Hub", isAdd: false)
                        storySlot(title: "Security", isAdd: false)
                    }
                    .padding(.horizontal)
                }

                ForEach(0..<3, id: \.self) { _ in
                    VStack(spacing: 12) {
                        HStack {
                            Circle().fill(TelefamColors.surface(scheme)).frame(width: 38, height: 38)
                            Spacer()
                            ComingSoonPill()
                        }
                        RoundedRectangle(cornerRadius: 14)
                            .fill(TelefamColors.surface(scheme))
                            .frame(height: 150)
                            .overlay(ComingSoonPill())
                    }
                    .padding(14)
                    .background(TelefamColors.surface(scheme).opacity(0.6))
                    .clipShape(RoundedRectangle(cornerRadius: 18))
                    .padding(.horizontal)
                    .onTapGesture { comingSoonFeature = "Posts" }
                }
            }
        }
        .background(TelefamColors.background(scheme))
    }

    private func storySlot(title: String, isAdd: Bool) -> some View {
        VStack(spacing: 8) {
            if isAdd {
                ComingSoonPill()
                Circle().fill(TelefamColors.crimson).frame(width: 38, height: 38)
                    .overlay(Image(systemName: "plus").foregroundStyle(.white))
            } else {
                Circle().stroke(TelefamColors.crimson, lineWidth: 2).frame(width: 42, height: 42)
                    .overlay(Image(systemName: "lock.fill").font(.caption))
                ComingSoonPill()
            }
            Text(title).font(.custom("Inter", size: 11))
        }
        .frame(width: 96, height: 148)
        .background(TelefamColors.surface(scheme))
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .onTapGesture { comingSoonFeature = "Stories" }
    }

    private func lockedTab(_ title: String, icon: String) -> some View {
        VStack(spacing: 12) {
            Image(systemName: icon).font(.largeTitle).foregroundStyle(TelefamColors.crimson)
            Text(title).font(.custom("Inter", size: 22).weight(.bold))
            ComingSoonPill()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(TelefamColors.background(scheme))
    }
}

private struct ApplePhoneStepUpSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var session: AppleSessionModel
    @State private var phoneInput: String = ""
    @State private var otpCode: String = ""
    @State private var sentOtp: Bool = false

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                Text("Verify Phone Number")
                    .font(.custom("Inter", size: 20).weight(.bold))
                TextField("Phone number", text: $phoneInput)
                    .keyboardType(.phonePad)
                    .textFieldStyle(.roundedBorder)
                if sentOtp {
                    TextField("6-digit OTP", text: $otpCode)
                        .keyboardType(.numberPad)
                        .textFieldStyle(.roundedBorder)
                    Button("Verify OTP") {
                        session.phoneVerified = true
                        session.requiresPhoneStepUp = false
                        TelefamAppleSecurity.shared.saveSessionToKeychain(session)
                        dismiss()
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(TelefamColors.crimson)
                } else {
                    Button("Send OTP") { sentOtp = true }
                        .buttonStyle(.borderedProminent)
                        .tint(TelefamColors.crimson)
                }
                Spacer()
            }
            .padding()
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
        }
        .presentationDetents([.medium])
    }
}

private struct IdentifiableText: Identifiable {
    let id = UUID()
    let value: String
}
