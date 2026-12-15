import SwiftUI
import TelefamShared
#if canImport(UIKit)
import UIKit
#endif

public struct TelefamProfileRoute: Hashable, Identifiable {
    public let userId: String
    public var id: String { userId }
    public init(userId: String) { self.userId = userId }
}

public struct TelefamConnectionsRoute: Hashable, Identifiable {
    public let targetUserId: String
    public let kind: String // FOLLOWERS | FOLLOWING | SUBSCRIBERS
    public let displayTitle: String
    public var id: String { "\(targetUserId)_\(kind)" }

    public init(targetUserId: String, kind: String, displayTitle: String) {
        self.targetUserId = targetUserId
        self.kind = kind
        self.displayTitle = displayTitle
    }
}

public struct TelefamUserProfileView: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.dismiss) private var dismiss

    public let session: AppleSessionModel
    public let targetUserId: String
    public var onOpenComingSoon: (String) -> Void
    public var onOpenProfile: (String) -> Void
    public var onOpenConnections: (TelefamConnectionsRoute) -> Void
    public var onOpenMessage: ((String) -> Void)? = nil
    public var onProfileMutated: (() -> Void)? = nil

    @State private var profile: ApplePublicProfileModel? = nil
    @State private var isLoading: Bool = false
    @State private var isFollowMutating: Bool = false
    @State private var isBlockMutating: Bool = false
    @State private var errorMessage: String? = nil
    @State private var toastMessage: String? = nil

    @State private var activeBgIndex: Int = 0
    @State private var selectedTab: Int = 0 // 0=Posts, 1=Reels, 2=Repost

    @State private var showNicknameSheet: Bool = false
    @State private var nicknameInput: String = ""
    @State private var isSavingNickname: Bool = false

    @State private var showBlockConfirm: Bool = false

    @State private var showReportSheet: Bool = false
    @State private var reportStep: Int = 0 // 0=Reason, 1=Details, 2=Review, 3=Success
    @State private var reportReason: String = "SPAM"
    @State private var reportDetails: String = ""
    @State private var reportAlsoBlock: Bool = false
    @State private var reportSubmitting: Bool = false
    @State private var reportError: String? = nil
    @State private var reportId: String? = nil

    public init(
        session: AppleSessionModel,
        targetUserId: String,
        onOpenComingSoon: @escaping (String) -> Void,
        onOpenProfile: @escaping (String) -> Void,
        onOpenConnections: @escaping (TelefamConnectionsRoute) -> Void,
        onOpenMessage: ((String) -> Void)? = nil,
        onProfileMutated: (() -> Void)? = nil
    ) {
        self.session = session
        self.targetUserId = targetUserId
        self.onOpenComingSoon = onOpenComingSoon
        self.onOpenProfile = onOpenProfile
        self.onOpenConnections = onOpenConnections
        self.onOpenMessage = onOpenMessage
        self.onProfileMutated = onProfileMutated
    }

    private var visibleDisplayName: String {
        guard let profile else { return "Telefam User" }
        return TelefamProfileFormatter.resolveVisibleDisplayName(
            publicName: profile.displayName,
            customNickname: profile.customNickname
        )
    }

    private var coverPhotos: [String] {
        guard let profile, profile.isAvailable else { return [] }
        return Array(profile.backgroundPhotos.prefix(5))
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                coverAndAvatarHeader

                if let errorMessage {
                    HStack(spacing: 8) {
                        Image(systemName: errorMessage.contains("No internet") ? "wifi.slash" : "exclamationmark.triangle")
                            .foregroundStyle(TelefamColors.crimson)
                        Text(errorMessage)
                            .font(.custom("Inter", size: 12).weight(.medium))
                            .foregroundStyle(TelefamColors.textPrimary(scheme))
                        Spacer()
                        Button("Retry") { Task { await refreshProfile() } }
                            .font(.custom("Inter", size: 12).weight(.semibold))
                            .foregroundStyle(TelefamColors.crimson)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(TelefamColors.crimsonTint.opacity(scheme == .dark ? 0.25 : 1.0))
                    .clipShape(RoundedRectangle(cornerRadius: 10))
                    .padding(.horizontal, 16)
                    .padding(.top, 8)
                }

                if let toastMessage {
                    Text(toastMessage)
                        .font(.custom("Inter", size: 12).weight(.semibold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(TelefamColors.verifiedGreen)
                        .clipShape(Capsule())
                        .padding(.horizontal, 16)
                        .padding(.top, 8)
                }

                if isLoading && profile == nil {
                    skeletonContent
                } else if let profile {
                    if !profile.isAvailable {
                        unavailableBanner(profile: profile)
                    } else {
                        statsThreeColumns(profile: profile)
                        actionButtonsRow(profile: profile)
                        contentTabsRow
                        postsComingSoonSection
                    }
                } else {
                    emptyFallback
                }
            }
            .padding(.bottom, 32)
        }
        .background(TelefamColors.background(scheme).ignoresSafeArea(edges: .top))
        .navigationBarBackButtonHidden(true)
        .refreshable {
            await refreshProfile()
        }
        .task(id: targetUserId) {
            if let cached = TelefamAppleSecurity.shared.readCachedPublicProfile(userId: targetUserId) {
                profile = cached
            }
            await refreshProfile()
            await listenRealtime()
        }
        .task(id: coverPhotos.count) {
            guard coverPhotos.count > 1 else {
                activeBgIndex = 0
                return
            }
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                withAnimation(.easeInOut(duration: 0.7)) {
                    activeBgIndex = (activeBgIndex + 1) % coverPhotos.count
                }
            }
        }
        .sheet(isPresented: $showNicknameSheet) {
            nicknameSheet
        }
        .alert(
            (profile?.isBlockedByViewer == true) ? "Unblock User" : "Block User",
            isPresented: $showBlockConfirm
        ) {
            Button("Cancel", role: .cancel) {}
            Button(
                (profile?.isBlockedByViewer == true) ? "Unblock" : "Block",
                role: (profile?.isBlockedByViewer == true) ? nil : .destructive
            ) {
                Task { await toggleBlock() }
            }
        } message: {
            Text(
                (profile?.isBlockedByViewer == true)
                    ? "Allow this user to see your profile and connect again?"
                    : "Blocking severs follows and hides profiles mutually."
            )
        }
        .sheet(isPresented: $showReportSheet) {
            reportMultiStepSheet
        }
    }

    private var coverAndAvatarHeader: some View {
        ZStack(alignment: .topLeading) {
            VStack(alignment: .leading, spacing: 0) {
                ZStack {
                    if coverPhotos.isEmpty {
                        TelefamLiveCoverView()
                    } else {
                        let urlStr = coverPhotos[activeBgIndex % coverPhotos.count]
                        if let url = URL(string: urlStr) {
                            AsyncImage(url: url) { phase in
                                if let image = phase.image {
                                    image.resizable().scaledToFill()
                                } else {
                                    TelefamLiveCoverView()
                                }
                            }
                        } else {
                            TelefamLiveCoverView()
                        }
                    }
                }
                .frame(height: 204)
                .clipped()
                .overlay(alignment: .top) {
                    HStack {
                        Button {
                            dismiss()
                        } label: {
                            Image(systemName: "chevron.left")
                                .font(.system(size: 16, weight: .bold))
                                .foregroundStyle(.white)
                                .frame(width: 40, height: 40)
                                .background(Color.black.opacity(0.42))
                                .clipShape(Circle())
                        }
                        .accessibilityLabel("Back")

                        Spacer()

                        Menu {
                            if let profile, profile.isAvailable {
                                Button {
                                    copyProfileLink(profile: profile)
                                } label: {
                                    Label("Copy profile link", systemImage: "link")
                                }

                                Button {
                                    nicknameInput = profile.customNickname ?? ""
                                    showNicknameSheet = true
                                } label: {
                                    Label("Set nickname", systemImage: "pencil")
                                }
                            }

                            Button(role: (profile?.isBlockedByViewer == true) ? nil : .destructive) {
                                showBlockConfirm = true
                            } label: {
                                Label(
                                    (profile?.isBlockedByViewer == true) ? "Unblock" : "Block",
                                    systemImage: "hand.raised"
                                )
                            }

                            Button(role: .destructive) {
                                reportStep = 0
                                reportReason = "SPAM"
                                reportDetails = ""
                                reportAlsoBlock = false
                                reportError = nil
                                reportId = nil
                                showReportSheet = true
                            } label: {
                                Label("Report", systemImage: "flag")
                            }
                        } label: {
                            Image(systemName: "ellipsis")
                                .font(.system(size: 16, weight: .bold))
                                .foregroundStyle(.white)
                                .frame(width: 40, height: 40)
                                .background(Color.black.opacity(0.42))
                                .clipShape(Circle())
                        }
                        .accessibilityLabel("Profile options")
                    }
                    .padding(.horizontal, 14)
                    .padding(.top, 14)
                }

                // Identity Row overlapping bottom left of cover
                HStack(alignment: .top, spacing: 14) {
                    avatarCircle
                        .offset(y: -42)
                        .padding(.bottom, -42)

                    VStack(alignment: .leading, spacing: 3) {
                        HStack(spacing: 6) {
                            Text(visibleDisplayName)
                                .font(.custom("Inter", size: 22).weight(.bold))
                                .foregroundStyle(TelefamColors.textPrimary(scheme))
                                .lineLimit(2)
                            if profile?.isVerified == true && profile?.isAvailable == true {
                                Image(systemName: "checkmark.seal.fill")
                                    .foregroundStyle(TelefamColors.crimson)
                                    .font(.system(size: 16))
                            }
                        }
                        if let p = profile {
                            Text("@\(p.username)")
                                .font(.custom("Inter", size: 14))
                                .foregroundStyle(TelefamColors.muted(scheme))
                            if let nick = p.customNickname, !nick.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                                Text("Nickname visible only to you")
                                    .font(.custom("Inter", size: 11).weight(.medium))
                                    .foregroundStyle(TelefamColors.crimson)
                            }
                        }
                    }
                    .padding(.top, 10)

                    Spacer(minLength: 0)
                }
                .padding(.horizontal, 16)

                if let p = profile, p.isAvailable, !p.bio.isEmpty {
                    Text(p.bio)
                        .font(.custom("Inter", size: 14))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                        .padding(.horizontal, 16)
                        .padding(.top, 12)
                }
            }
        }
    }

    private var avatarCircle: some View {
        ZStack {
            Circle()
                .fill(TelefamColors.crimson)
                .frame(width: 110, height: 110)

            if let p = profile, p.isAvailable, let av = p.avatarUrl, let url = URL(string: av) {
                AsyncImage(url: url) { phase in
                    if let img = phase.image {
                        img.resizable().scaledToFill()
                    } else {
                        avatarInitialText
                    }
                }
                .frame(width: 110, height: 110)
                .clipShape(Circle())
            } else {
                avatarInitialText
            }
        }
        .overlay(Circle().stroke(TelefamColors.background(scheme), lineWidth: 4))
        .shadow(color: .black.opacity(0.14), radius: 8, y: 4)
    }

    private var avatarInitialText: some View {
        Text(String(visibleDisplayName.prefix(1)).uppercased())
            .font(.custom("Inter", size: 38).weight(.bold))
            .foregroundStyle(.white)
    }

    private func statsThreeColumns(profile: ApplePublicProfileModel) -> some View {
        HStack(spacing: 0) {
            statCell(
                value: TelefamProfileFormatter.formatCompactCount(profile.followersCount),
                label: "Followers"
            ) {
                onOpenConnections(
                    TelefamConnectionsRoute(
                        targetUserId: profile.id,
                        kind: "FOLLOWERS",
                        displayTitle: visibleDisplayName
                    )
                )
            }

            Divider().frame(height: 32)

            statCell(
                value: TelefamProfileFormatter.formatCompactCount(profile.followingCount),
                label: "Following"
            ) {
                onOpenConnections(
                    TelefamConnectionsRoute(
                        targetUserId: profile.id,
                        kind: "FOLLOWING",
                        displayTitle: visibleDisplayName
                    )
                )
            }

            Divider().frame(height: 32)

            statCell(
                value: TelefamProfileFormatter.formatCompactCount(profile.subscribersCount),
                label: "Subscribers"
            ) {
                onOpenConnections(
                    TelefamConnectionsRoute(
                        targetUserId: profile.id,
                        kind: "SUBSCRIBERS",
                        displayTitle: visibleDisplayName
                    )
                )
            }
        }
        .padding(.vertical, 16)
        .padding(.horizontal, 12)
    }

    private func statCell(value: String, label: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            VStack(spacing: 2) {
                Text(value)
                    .font(.custom("Inter", size: 18).weight(.bold))
                    .foregroundStyle(TelefamColors.textPrimary(scheme))
                Text(label)
                    .font(.custom("Inter", size: 12))
                    .foregroundStyle(TelefamColors.muted(scheme))
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func actionButtonsRow(profile: ApplePublicProfileModel) -> some View {
        HStack(spacing: 10) {
            primaryActionPill(profile: profile)
            Button {
                if let onOpenMessage {
                    onOpenMessage(profile.id)
                } else {
                    onOpenComingSoon("Message")
                }
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "ellipsis.message.fill").font(.system(size: 13))
                    Text("Message").font(.custom("Inter", size: 13).weight(.semibold))
                }
                .foregroundStyle(TelefamColors.textPrimary(scheme))
                .frame(maxWidth: .infinity, minHeight: 42)
                .background(TelefamColors.surface(scheme))
                .overlay(Capsule().stroke(TelefamColors.border(scheme), lineWidth: 1))
                .clipShape(Capsule())
            }
            .buttonStyle(.plain)

            Button {
                onOpenComingSoon("Subscribe")
            } label: {
                HStack(spacing: 6) {
                    Image(systemName: "crown.fill").font(.system(size: 13))
                    Text("Subscribe").font(.custom("Inter", size: 13).weight(.semibold))
                }
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity, minHeight: 42)
                .background(TelefamColors.crimson)
                .clipShape(Capsule())
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 16)
    }

    private func primaryActionPill(profile: ApplePublicProfileModel) -> some View {
        let title: String
        let icon: String
        let bg: Color
        let fg: Color
        let outlined: Bool

        if profile.isBlockedByViewer {
            title = "Unblock"; icon = "hand.raised.slash"
            bg = TelefamColors.surface(scheme); fg = TelefamColors.crimson; outlined = true
        } else if profile.isFriend || (profile.iFollow && profile.followsMe) {
            title = "Friends"; icon = "person.crop.circle.badge.checkmark"
            bg = TelefamColors.verifiedGreen; fg = .white; outlined = false
        } else if !profile.iFollow && profile.followsMe {
            title = "Follow Back"; icon = "person.badge.plus"
            bg = TelefamColors.crimson; fg = .white; outlined = false
        } else if profile.iFollow {
            title = "Following"; icon = "checkmark"
            bg = TelefamColors.surface(scheme); fg = TelefamColors.textPrimary(scheme); outlined = true
        } else {
            title = "Follow"; icon = "person.badge.plus"
            bg = TelefamColors.crimson; fg = .white; outlined = false
        }

        return Button {
            if profile.isBlockedByViewer {
                showBlockConfirm = true
            } else {
                Task { await toggleFollow(profile) }
            }
        } label: {
            HStack(spacing: 6) {
                if isFollowMutating || isBlockMutating {
                    ProgressView().controlSize(.mini).tint(fg)
                } else {
                    Image(systemName: icon).font(.system(size: 13, weight: .semibold))
                }
                Text(title).font(.custom("Inter", size: 13).weight(.semibold)).lineLimit(1)
            }
            .foregroundStyle(fg)
            .frame(maxWidth: .infinity, minHeight: 42)
            .background(bg)
            .overlay(Capsule().stroke(outlined ? TelefamColors.border(scheme) : Color.clear, lineWidth: 1))
            .clipShape(Capsule())
        }
        .buttonStyle(.plain)
        .disabled(isFollowMutating || isBlockMutating)
    }

    private var contentTabsRow: some View {
        let tabs = [("Posts", "square.grid.2x2.fill"), ("Reels", "play.rectangle"), ("Repost", "arrow.2.squarepath")]
        return HStack(spacing: 10) {
            ForEach(Array(tabs.enumerated()), id: \.offset) { idx, tab in
                let selected = selectedTab == idx
                Button {
                    selectedTab = idx
                } label: {
                    VStack(spacing: 6) {
                        HStack(spacing: 6) {
                            Image(systemName: tab.1).font(.system(size: 13, weight: .semibold))
                            Text(tab.0).font(.custom("Inter", size: 13).weight(.semibold))
                        }
                        .foregroundStyle(selected ? .white : TelefamColors.textPrimary(scheme))
                        .frame(maxWidth: .infinity, minHeight: 38)
                        .background(selected ? TelefamColors.crimson : TelefamColors.surface(scheme))
                        .overlay(Capsule().stroke(selected ? Color.clear : TelefamColors.border(scheme), lineWidth: 1))
                        .clipShape(Capsule())

                        Rectangle()
                            .fill(selected ? TelefamColors.crimson : Color.clear)
                            .frame(width: 56, height: 2.5)
                    }
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 16)
    }

    private var postsComingSoonSection: some View {
        VStack(spacing: 12) {
            TelefamClapperboard3DBadge()
            Text("Posts, Reels & Repost")
                .font(.custom("Inter", size: 19).weight(.bold))
                .foregroundStyle(TelefamColors.textPrimary(scheme))
            Text("Coming Soon")
                .font(.custom("Inter", size: 16).weight(.bold))
                .foregroundStyle(.white)
                .padding(.horizontal, 34)
                .padding(.vertical, 10)
                .background(TelefamColors.crimson)
                .clipShape(Capsule())
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 28)
    }

    private func unavailableBanner(profile: ApplePublicProfileModel) -> some View {
        VStack(spacing: 14) {
            Image(systemName: profile.isBlockedByViewer || profile.hasBlockedViewer ? "hand.raised.fill" : "person.crop.circle.badge.xmark")
                .font(.system(size: 38))
                .foregroundStyle(TelefamColors.crimson)
            Text(
                profile.isBlockedByViewer
                    ? "You blocked this user"
                    : (profile.hasBlockedViewer ? "Profile unavailable" : "Profile unavailable")
            )
            .font(.custom("Inter", size: 17).weight(.semibold))
            .foregroundStyle(TelefamColors.textPrimary(scheme))
            if profile.isBlockedByViewer {
                Button("Unblock") {
                    showBlockConfirm = true
                }
                .buttonStyle(.borderedProminent)
                .tint(TelefamColors.crimson)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(32)
    }

    private var skeletonContent: some View {
        VStack(spacing: 16) {
            HStack(spacing: 12) {
                ForEach(0..<3, id: \.self) { _ in
                    RoundedRectangle(cornerRadius: 8).fill(TelefamColors.surface(scheme)).frame(height: 44)
                }
            }
            HStack(spacing: 10) {
                ForEach(0..<3, id: \.self) { _ in
                    Capsule().fill(TelefamColors.surface(scheme)).frame(height: 42)
                }
            }
            RoundedRectangle(cornerRadius: 16).fill(TelefamColors.surface(scheme)).frame(height: 180)
        }
        .padding(16)
    }

    private var emptyFallback: some View {
        VStack(spacing: 12) {
            Image(systemName: "person.fill.questionmark")
                .font(.system(size: 36))
                .foregroundStyle(TelefamColors.crimson)
            Text(errorMessage ?? "Profile unavailable")
                .font(.custom("Inter", size: 15).weight(.medium))
            Button("Retry") { Task { await refreshProfile() } }
                .buttonStyle(.borderedProminent)
                .tint(TelefamColors.crimson)
        }
        .frame(maxWidth: .infinity)
        .padding(40)
    }

    private var nicknameSheet: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("Nickname", text: $nicknameInput)
                        .onChange(of: nicknameInput) { _, val in
                            let sanitized = String(val.prefix(40))
                            if sanitized != val { nicknameInput = sanitized }
                        }
                } footer: {
                    Text("Visible only to you.")
                }
            }
            .navigationTitle("Set Nickname")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Cancel") { showNicknameSheet = false }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        Task { await saveNickname() }
                    }
                    .disabled(isSavingNickname)
                }
            }
        }
        .presentationDetents([.height(240)])
    }

    private var reportMultiStepSheet: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                if reportStep == 0 {
                    List(TelefamProfileFormatter.reportReasons, id: \.key) { item in
                        Button {
                            reportReason = item.key
                        } label: {
                            HStack {
                                Text(item.label)
                                    .foregroundStyle(TelefamColors.textPrimary(scheme))
                                Spacer()
                                if reportReason == item.key {
                                    Image(systemName: "checkmark.circle.fill")
                                        .foregroundStyle(TelefamColors.crimson)
                                }
                            }
                        }
                    }
                    .listStyle(.plain)

                    Button {
                        reportStep = 1
                    } label: {
                        Text("Next")
                            .font(.custom("Inter", size: 15).weight(.semibold))
                            .frame(maxWidth: .infinity, minHeight: 46)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(TelefamColors.crimson)
                    .padding(.horizontal)
                } else if reportStep == 1 {
                    TextEditor(text: $reportDetails)
                        .frame(height: 130)
                        .padding(8)
                        .background(TelefamColors.surface(scheme))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(TelefamColors.border(scheme), lineWidth: 1))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                        .onChange(of: reportDetails) { _, val in
                            let clean = TelefamProfileFormatter.sanitizeReportDetails(val)
                            if clean != val { reportDetails = clean }
                        }

                    Text("\(reportDetails.count)/500")
                        .font(.caption)
                        .foregroundStyle(TelefamColors.muted(scheme))
                        .frame(maxWidth: .infinity, alignment: .trailing)

                    Toggle("Also block this user", isOn: $reportAlsoBlock)
                        .tint(TelefamColors.crimson)

                    HStack {
                        Button("Back") { reportStep = 0 }
                        Spacer()
                        Button("Next") { reportStep = 2 }
                            .buttonStyle(.borderedProminent)
                            .tint(TelefamColors.crimson)
                    }
                } else if reportStep == 2 {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Reason: \(reportReason)")
                            .font(.custom("Inter", size: 15).weight(.semibold))
                        if !reportDetails.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                            Text(reportDetails)
                                .font(.custom("Inter", size: 13))
                                .foregroundStyle(TelefamColors.muted(scheme))
                        }
                        if reportAlsoBlock {
                            Label("User will also be blocked", systemImage: "hand.raised.fill")
                                .font(.custom("Inter", size: 13).weight(.medium))
                                .foregroundStyle(TelefamColors.crimson)
                        }
                    }
                    .padding()
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(TelefamColors.surface(scheme))
                    .clipShape(RoundedRectangle(cornerRadius: 14))

                    if let reportError {
                        Text(reportError)
                            .font(.custom("Inter", size: 13))
                            .foregroundStyle(TelefamColors.crimson)
                    }

                    Spacer()

                    HStack {
                        Button("Back") { reportStep = 1 }.disabled(reportSubmitting)
                        Spacer()
                        Button {
                            Task { await submitReport() }
                        } label: {
                            if reportSubmitting {
                                ProgressView().tint(.white)
                            } else {
                                Text("Submit")
                            }
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(TelefamColors.crimson)
                        .disabled(reportSubmitting)
                    }
                } else {
                    VStack(spacing: 14) {
                        Spacer()
                        Image(systemName: "checkmark.circle.fill")
                            .font(.system(size: 52))
                            .foregroundStyle(TelefamColors.verifiedGreen)
                        Text("Report Submitted")
                            .font(.custom("Inter", size: 20).weight(.bold))
                        if let reportId {
                            Text("Ref: \(reportId)")
                                .font(.caption)
                                .foregroundStyle(TelefamColors.muted(scheme))
                        }
                        Spacer()
                        Button("Done") {
                            showReportSheet = false
                        }
                        .buttonStyle(.borderedProminent)
                        .tint(TelefamColors.crimson)
                        .frame(maxWidth: .infinity)
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .padding()
            .navigationTitle("Report")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if reportStep < 3 {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { showReportSheet = false }
                    }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    private func refreshProfile() async {
        if profile == nil { isLoading = true }
        let outcome = await TelefamAppleSecurity.shared.fetchPublicProfile(
            accessToken: session.accessToken,
            targetUserId: targetUserId
        )
        isLoading = false
        switch outcome {
        case .success(let loaded):
            profile = loaded
            errorMessage = nil
        case .noInternet:
            errorMessage = "No internet, try again"
        case .rateLimited:
            errorMessage = "Error has occurred, try again later"
        case .notFound:
            errorMessage = "Profile unavailable"
        case .forbidden, .maskedError:
            errorMessage = "Error has occurred, try again"
        }
    }

    private func toggleFollow(_ current: ApplePublicProfileModel) async {
        guard !isFollowMutating else { return }
        isFollowMutating = true
        let desired = !current.iFollow
        let delta: Int64 = desired ? 1 : -1
        var optimistic = current
        optimistic.iFollow = desired
        optimistic.isFriend = desired && current.followsMe
        optimistic.followersCount = max(0, current.followersCount + delta)
        profile = optimistic

        let outcome = await TelefamAppleSecurity.shared.mutateFollow(
            accessToken: session.accessToken,
            targetUserId: current.id,
            follow: desired,
            idempotencyKey: "flw_\(UUID().uuidString.replacingOccurrences(of: "-", with: ""))"
        )
        isFollowMutating = false
        switch outcome {
        case .success(let reply):
            if var updated = profile {
                updated.iFollow = reply.iFollow
                updated.followsMe = reply.followsMe
                updated.isFriend = reply.isFriend
                profile = updated
                TelefamAppleSecurity.shared.saveCachedPublicProfile(updated)
            }
            errorMessage = nil
            onProfileMutated?()
        case .noInternet:
            profile = current
            errorMessage = "No internet, try again"
        case .rateLimited:
            profile = current
            errorMessage = "Error has occurred, try again later"
        case .maskedError:
            profile = current
            errorMessage = "Error has occurred, try again"
        }
    }

    private func saveNickname() async {
        isSavingNickname = true
        let outcome = await TelefamAppleSecurity.shared.mutateNickname(
            accessToken: session.accessToken,
            targetUserId: targetUserId,
            nickname: nicknameInput
        )
        isSavingNickname = false
        switch outcome {
        case .success(let reply):
            if var p = profile {
                p.customNickname = reply.customNickname
                profile = p
                TelefamAppleSecurity.shared.saveCachedPublicProfile(p)
            }
            showNicknameSheet = false
            showTransientToast("Nickname saved")
            onProfileMutated?()
        case .noInternet:
            errorMessage = "No internet, try again"
            showNicknameSheet = false
        case .rateLimited:
            errorMessage = "Error has occurred, try again later"
            showNicknameSheet = false
        case .forbidden, .notFound, .maskedError:
            errorMessage = "Error has occurred, try again"
            showNicknameSheet = false
        }
    }

    private func toggleBlock() async {
        guard !isBlockMutating else { return }
        let block = !(profile?.isBlockedByViewer ?? false)
        isBlockMutating = true
        let outcome = await TelefamAppleSecurity.shared.mutateBlock(
            accessToken: session.accessToken,
            targetUserId: targetUserId,
            block: block
        )
        isBlockMutating = false
        switch outcome {
        case .success(let reply):
            if var p = profile {
                p.isBlockedByViewer = reply.isBlockedByViewer
                p.hasBlockedViewer = reply.hasBlockedViewer
                p.iFollow = reply.iFollow
                p.followsMe = reply.followsMe
                p.isFriend = reply.isFriend
                p.isAvailable = !reply.isBlockedByViewer && !reply.hasBlockedViewer
                profile = p
                TelefamAppleSecurity.shared.saveCachedPublicProfile(p)
            }
            if !block {
                await refreshProfile()
            }
            showTransientToast(block ? "Blocked" : "Unblocked")
            onProfileMutated?()
        case .noInternet:
            errorMessage = "No internet, try again"
        case .rateLimited:
            errorMessage = "Error has occurred, try again later"
        case .forbidden, .notFound, .maskedError:
            errorMessage = "Error has occurred, try again"
        }
    }

    private func submitReport() async {
        reportSubmitting = true
        reportError = nil
        let payload = AppleReportPayload(
            reason: reportReason,
            details: TelefamProfileFormatter.sanitizeReportDetails(reportDetails),
            alsoBlock: reportAlsoBlock,
            idempotencyKey: "rep_\(UUID().uuidString.replacingOccurrences(of: "-", with: ""))"
        )
        let outcome = await TelefamAppleSecurity.shared.submitReport(
            accessToken: session.accessToken,
            targetUserId: targetUserId,
            payload: payload
        )
        reportSubmitting = false
        switch outcome {
        case .success(let reply):
            reportId = reply.reportId
            reportStep = 3
            if reply.blockedUser {
                await refreshProfile()
                onProfileMutated?()
            }
        case .noInternet:
            reportError = "No internet, try again"
        case .rateLimited:
            reportError = "Error has occurred, try again later"
        case .forbidden, .notFound, .maskedError:
            reportError = "Error has occurred, try again"
        }
    }

    private func copyProfileLink(profile: ApplePublicProfileModel) {
        let link = profile.profileLink.isEmpty ? "https://telefam.app/@\(profile.username)" : profile.profileLink
        #if canImport(UIKit)
        UIPasteboard.general.string = link
        #endif
        showTransientToast("Link copied")
    }

    private func showTransientToast(_ msg: String) {
        toastMessage = msg
        Task {
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            if toastMessage == msg {
                toastMessage = nil
            }
        }
    }

    private func listenRealtime() async {
        while !Task.isCancelled {
            await TelefamAppleSecurity.shared.streamRealtimeEvents { event in
                Task { @MainActor in
                    guard event.targetUserId == targetUserId || event.actorUserId == targetUserId else { return }
                    if var p = profile {
                        if let fc = event.followersCount { p.followersCount = fc }
                        if let fgc = event.followingCount { p.followingCount = fgc }
                        if let sc = event.subscribersCount { p.subscribersCount = sc }
                        if let iflw = event.iFollow { p.iFollow = iflw }
                        if let flwm = event.followsMe { p.followsMe = flwm }
                        if let fr = event.isFriend { p.isFriend = fr }
                        if let ibbv = event.isBlockedByViewer { p.isBlockedByViewer = ibbv }
                        if let hbv = event.hasBlockedViewer { p.hasBlockedViewer = hbv }
                        if event.type == "NICKNAME_UPDATED" && event.targetUserId == targetUserId {
                            p.customNickname = event.customNickname
                        }
                        if let dn = event.displayName { p.displayName = dn }
                        if let un = event.username { p.username = un }
                        if let bio = event.bio { p.bio = bio }
                        if let av = event.avatarUrl { p.avatarUrl = av }
                        if let bgs = event.backgroundPhotos { p.backgroundPhotos = bgs }
                        p.isAvailable = !p.isBlockedByViewer && !p.hasBlockedViewer
                        profile = p
                        TelefamAppleSecurity.shared.saveCachedPublicProfile(p)
                    }
                }
            }
            if Task.isCancelled { break }
            try? await Task.sleep(nanoseconds: 4_000_000_000)
        }
    }
}
