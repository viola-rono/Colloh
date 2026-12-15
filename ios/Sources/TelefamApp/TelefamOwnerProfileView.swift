import SwiftUI
import PhotosUI
import TelefamShared
#if canImport(UIKit)
import UIKit
#endif

public struct TelefamOwnerProfileView: View {
    @Environment(\.colorScheme) private var scheme
    @Binding public var session: AppleSessionModel
    public var onOpenComingSoon: (String) -> Void
    public var onRequirePhoneStepUp: () -> Void
    public var onSignOut: () -> Void
    public var onOpenConnections: (TelefamConnectionsRoute) -> Void

    @State private var activeBgIndex: Int = 0
    @State private var selectedProfileTab: Int = 0
    @State private var showEditSheet: Bool = false
    @State private var showBackgroundSheet: Bool = false
    @State private var uploadQueue: [ApplePendingUploadJob] = TelefamAppleSecurity.shared.readPendingQueue()
    @State private var bannerError: String? = nil

    @State private var avatarPickerItem: PhotosPickerItem? = nil
    @State private var bgPickerItem: PhotosPickerItem? = nil
    @State private var pendingBgSlot: Int = 0
    @State private var pendingCropData: Data? = nil
    @State private var pendingCropIsAvatar: Bool = true
    @State private var cropScale: CGFloat = 1.0
    @State private var cropOffset: CGSize = .zero

    public init(
        session: Binding<AppleSessionModel>,
        onOpenComingSoon: @escaping (String) -> Void,
        onRequirePhoneStepUp: @escaping () -> Void,
        onSignOut: @escaping () -> Void,
        onOpenConnections: @escaping (TelefamConnectionsRoute) -> Void = { _ in }
    ) {
        self._session = session
        self.onOpenComingSoon = onOpenComingSoon
        self.onRequirePhoneStepUp = onRequirePhoneStepUp
        self.onSignOut = onSignOut
        self.onOpenConnections = onOpenConnections
    }

    private var coverSources: [String] {
        if !session.localBackgroundPaths.isEmpty {
            return Array(session.localBackgroundPaths.prefix(5))
        }
        return Array(session.backgroundPhotos.prefix(5))
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                coverAndAvatarHeader
                uploadProgressList
                identityAndBioSection
                followersAndShareRow
                profileSubTabsRow
                postsComingSoonGrid
            }
            .padding(.bottom, 28)
        }
        .background(TelefamColors.background(scheme).ignoresSafeArea(edges: .top))
        .refreshable {
            await refreshOwnerProfile()
        }
        .task(id: session.userId) {
            await refreshOwnerProfile()
        }
        .task(id: coverSources.count) {
            guard coverSources.count > 1 else {
                activeBgIndex = 0
                return
            }
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                withAnimation(.easeInOut(duration: 0.8)) {
                    activeBgIndex = (activeBgIndex + 1) % coverSources.count
                }
            }
        }
        .onChange(of: avatarPickerItem) { _, item in
            guard let item else { return }
            Task {
                if let data = try? await item.loadTransferable(type: Data.self) {
                    pendingCropData = data
                    pendingCropIsAvatar = true
                    cropScale = 1.0
                    cropOffset = .zero
                }
                avatarPickerItem = nil
            }
        }
        .onChange(of: bgPickerItem) { _, item in
            guard let item else { return }
            Task {
                if let data = try? await item.loadTransferable(type: Data.self) {
                    pendingCropData = data
                    pendingCropIsAvatar = false
                    cropScale = 1.0
                    cropOffset = .zero
                }
                bgPickerItem = nil
            }
        }
        .sheet(isPresented: $showEditSheet) {
            AppleEditProfileSheet(
                session: $session,
                onVerifyPhone: {
                    showEditSheet = false
                    onRequirePhoneStepUp()
                }
            )
        }
        .sheet(isPresented: $showBackgroundSheet) {
            NavigationStack {
                VStack(spacing: 16) {
                    PhotosPicker(selection: $bgPickerItem, matching: .images) {
                        Label("Add Photo", systemImage: "plus.circle.fill")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(TelefamColors.crimson)
                    .disabled(coverSources.count >= 5)

                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack(spacing: 12) {
                            ForEach(Array(coverSources.enumerated()), id: \.offset) { idx, path in
                                ZStack(alignment: .topTrailing) {
                                    RoundedRectangle(cornerRadius: 12)
                                        .fill(TelefamColors.surface(scheme))
                                        .frame(width: 150, height: 90)
                                        .overlay(Text("Slot \(idx + 1)").font(.caption))
                                    Button(role: .destructive) {
                                        if idx < session.localBackgroundPaths.count {
                                            session.localBackgroundPaths.remove(at: idx)
                                        }
                                        if idx < session.backgroundPhotos.count {
                                            session.backgroundPhotos.remove(at: idx)
                                        }
                                        TelefamAppleSecurity.shared.saveSessionToKeychain(session)
                                    } label: {
                                        Image(systemName: "trash.circle.fill")
                                            .foregroundStyle(.white, TelefamColors.crimson)
                                    }
                                    .padding(6)
                                }
                            }
                        }
                    }
                    Spacer()
                }
                .padding()
                .navigationTitle("Background Photos (\(coverSources.count)/5)")
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Done") { showBackgroundSheet = false }
                    }
                }
            }
            .presentationDetents([.medium])
        }
        .sheet(isPresented: Binding(
            get: { pendingCropData != nil },
            set: { if !$0 { pendingCropData = nil } }
        )) {
            AppleCropSheet(
                rawData: pendingCropData ?? Data(),
                isAvatar: pendingCropIsAvatar,
                scale: $cropScale,
                offset: $cropOffset,
                onCancel: { pendingCropData = nil },
                onConfirm: { raw in
                    processAndQueueMedia(raw: raw, isAvatar: pendingCropIsAvatar)
                    pendingCropData = nil
                }
            )
        }
    }

    private var coverAndAvatarHeader: some View {
        ZStack(alignment: .bottomLeading) {
            ZStack(alignment: .bottomTrailing) {
                Group {
                    if coverSources.isEmpty {
                        TelefamLiveCoverView()
                    } else {
                        let source = coverSources[activeBgIndex % coverSources.count]
                        #if canImport(UIKit)
                        if let img = UIImage(contentsOfFile: source) {
                            Image(uiImage: img).resizable().scaledToFill()
                        } else if let url = URL(string: source) {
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
                        #else
                        TelefamLiveCoverView()
                        #endif
                    }
                }
                .frame(height: 205)
                .clipped()
                .overlay(alignment: .top) {
                    WaveTopAccent()
                        .fill(TelefamColors.crimson.opacity(coverSources.isEmpty ? 0.45 : 0.85))
                        .frame(height: 46)
                }

                Button {
                    pendingBgSlot = coverSources.count
                    showBackgroundSheet = true
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "camera.fill").font(.caption)
                        Text("Change Background").font(.custom("Inter", size: 11).weight(.semibold))
                    }
                    .foregroundStyle(.white)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(Color.black.opacity(0.55))
                    .clipShape(Capsule())
                }
                .padding(.trailing, 14)
                .padding(.bottom, 18)

                Button(action: onSignOut) {
                    Image(systemName: "rectangle.portrait.and.arrow.right")
                        .foregroundStyle(.white)
                        .padding(10)
                        .background(Color.black.opacity(0.35))
                        .clipShape(Circle())
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
                .padding(.top, 14)
                .padding(.trailing, 12)
            }
            .padding(.bottom, 42)

            HStack(alignment: .bottom) {
                PhotosPicker(selection: $avatarPickerItem, matching: .images) {
                    ZStack(alignment: .bottomTrailing) {
                        Circle()
                            .fill(TelefamColors.surface(scheme))
                            .frame(width: 100, height: 100)
                            .overlay(
                                Group {
                                    #if canImport(UIKit)
                                    if let path = session.localAvatarPath,
                                       let img = UIImage(contentsOfFile: path) {
                                        Image(uiImage: img).resizable().scaledToFill()
                                    } else {
                                        Image(systemName: "person.fill")
                                            .font(.system(size: 38))
                                            .foregroundStyle(TelefamColors.crimson)
                                    }
                                    #else
                                    Image(systemName: "person.fill")
                                        .font(.system(size: 38))
                                        .foregroundStyle(TelefamColors.crimson)
                                    #endif
                                }
                                .clipShape(Circle())
                            )
                            .overlay(Circle().stroke(TelefamColors.background(scheme), lineWidth: 4))

                        Circle()
                            .fill(TelefamColors.background(scheme))
                            .frame(width: 32, height: 32)
                            .overlay(Image(systemName: "camera.fill").font(.caption))
                            .shadow(radius: 3)
                    }
                }

                Spacer()

                HStack(spacing: 8) {
                    Button {
                        showEditSheet = true
                    } label: {
                        Label("Edit Profile", systemImage: "pencil")
                            .font(.custom("Inter", size: 13).weight(.semibold))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 9)
                            .overlay(Capsule().stroke(TelefamColors.border(scheme), lineWidth: 1))
                    }
                    .buttonStyle(.plain)

                    Button {
                        onOpenComingSoon("Settings")
                    } label: {
                        Label("Settings", systemImage: "gearshape.fill")
                            .font(.custom("Inter", size: 13).weight(.semibold))
                            .padding(.horizontal, 14)
                            .padding(.vertical, 9)
                            .overlay(Capsule().stroke(TelefamColors.border(scheme), lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                }
                .padding(.bottom, 6)
            }
            .padding(.horizontal, 16)
        }
    }

    @ViewBuilder
    private var uploadProgressList: some View {
        if !uploadQueue.isEmpty || bannerError != nil {
            VStack(spacing: 8) {
                ForEach(uploadQueue) { job in
                    VStack(alignment: .leading, spacing: 6) {
                        HStack {
                            Text(job.lastError ?? (job.status == "UPLOADING" ? "Uploading \(job.progressPercent)%" : "Queued offline"))
                                .font(.custom("Inter", size: 12).weight(.medium))
                            Spacer()
                            if job.status == "FAILED" {
                                Button("Retry") { retryPendingUploads() }
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(TelefamColors.crimson)
                            }
                        }
                        if job.status != "FAILED" {
                            ProgressView(value: Double(job.progressPercent), total: 100)
                                .tint(TelefamColors.crimson)
                        }
                    }
                    .padding(12)
                    .background(TelefamColors.surface(scheme))
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                }
                if let bannerError {
                    Text(bannerError)
                        .font(.custom("Inter", size: 12).weight(.medium))
                        .foregroundStyle(TelefamColors.crimson)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .padding(.horizontal, 16)
            .padding(.top, 8)
        }
    }

    private var identityAndBioSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            // Strictly omit verification badge on Owner Profile
            Text(session.displayName)
                .font(.custom("Inter", size: 22).weight(.bold))

            Text("@\(session.username)")
                .font(.custom("Inter", size: 14))
                .foregroundStyle(TelefamColors.muted(scheme))

            HStack(alignment: .top, spacing: 6) {
                Text("\u{201C}")
                    .font(.system(size: 26, weight: .black))
                Text(session.bio.isEmpty ? (session.countryIso ?? "KE") : "\(session.bio) \(session.countryIso ?? "")")
                    .font(.custom("Inter", size: 14).weight(.medium))
                    .padding(.top, 4)
            }
            .padding(.top, 4)
        }
        .padding(.horizontal, 16)
        .padding(.top, 8)
    }

    private var followersAndShareRow: some View {
        HStack {
            HStack(spacing: 14) {
                Button {
                    onOpenConnections(
                        TelefamConnectionsRoute(
                            targetUserId: session.userId,
                            kind: "FOLLOWERS",
                            displayTitle: session.displayName
                        )
                    )
                } label: {
                    VStack {
                        Text(TelefamProfileFormatter.formatCompactCount(session.followersCount))
                            .font(.custom("Inter", size: 16).weight(.bold))
                            .foregroundStyle(TelefamColors.textPrimary(scheme))
                        Text("Followers")
                            .font(.custom("Inter", size: 11))
                            .foregroundStyle(TelefamColors.muted(scheme))
                    }
                }
                .buttonStyle(.plain)

                Divider().frame(height: 26)

                Button {
                    onOpenConnections(
                        TelefamConnectionsRoute(
                            targetUserId: session.userId,
                            kind: "FOLLOWING",
                            displayTitle: session.displayName
                        )
                    )
                } label: {
                    VStack {
                        Text(TelefamProfileFormatter.formatCompactCount(session.followingCount))
                            .font(.custom("Inter", size: 16).weight(.bold))
                            .foregroundStyle(TelefamColors.textPrimary(scheme))
                        Text("Following")
                            .font(.custom("Inter", size: 11))
                            .foregroundStyle(TelefamColors.muted(scheme))
                    }
                }
                .buttonStyle(.plain)
            }

            Spacer()

            ShareLink(item: URL(string: "https://telefam.app/@\(session.username)")!) {
                Label("Share Profile", systemImage: "square.and.arrow.up")
                    .font(.custom("Inter", size: 13).weight(.semibold))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(TelefamColors.crimson)
                    .clipShape(Capsule())
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    private var profileSubTabsRow: some View {
        let tabs = [("Posts", "square.grid.2x2.fill"), ("Reposts", "arrow.2.squarepath"), ("Locked", "lock.fill"), ("Saved", "bookmark.fill")]
        return ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(Array(tabs.enumerated()), id: \.offset) { idx, item in
                    Button {
                        selectedProfileTab = idx
                    } label: {
                        Label(item.0, systemImage: item.1)
                            .font(.custom("Inter", size: 13).weight(.semibold))
                            .foregroundStyle(selectedProfileTab == idx ? .white : .primary)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            .background(selectedProfileTab == idx ? TelefamColors.crimson : TelefamColors.surface(scheme))
                            .clipShape(Capsule())
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(.horizontal, 16)
        }
        .padding(.bottom, 10)
    }

    private var postsComingSoonGrid: some View {
        let cols = Array(repeating: GridItem(.flexible(), spacing: 8), count: 3)
        return LazyVGrid(columns: cols, spacing: 8) {
            ForEach(0..<6, id: \.self) { idx in
                RoundedRectangle(cornerRadius: 14)
                    .fill(TelefamColors.surface(scheme))
                    .aspectRatio(0.95, contentMode: .fit)
                    .overlay(
                        VStack(spacing: 6) {
                            Image(systemName: "lock.fill").foregroundStyle(TelefamColors.crimson)
                            ComingSoonPill()
                        }
                    )
                    .overlay(alignment: .topTrailing) {
                        Image(systemName: idx % 2 == 0 ? "play.fill" : "photo.fill")
                            .font(.caption)
                            .foregroundStyle(TelefamColors.muted(scheme))
                            .padding(8)
                    }
                    .onTapGesture { onOpenComingSoon("Posts") }
            }
        }
        .padding(.horizontal, 12)
    }

    private func processAndQueueMedia(raw: Data, isAvatar: Bool) {
        if session.authProvider == "GOOGLE" && !session.phoneVerified && session.requiresPhoneStepUp {
            onRequirePhoneStepUp()
            return
        }
        guard let sanitized = TelefamMediaSanitizer.inspectMagicAndSanitize(
            rawData: raw,
            isAvatar: isAvatar,
            scale: cropScale,
            offsetXFraction: cropOffset.width / 250.0,
            offsetYFraction: cropOffset.height / 250.0
        ) else {
            bannerError = "Error has occurred, try again"
            return
        }

        if isAvatar {
            session.localAvatarPath = sanitized.fileURL.path
        } else {
            if pendingBgSlot < session.localBackgroundPaths.count {
                session.localBackgroundPaths[pendingBgSlot] = sanitized.fileURL.path
            } else if session.localBackgroundPaths.count < 5 {
                session.localBackgroundPaths.append(sanitized.fileURL.path)
            }
        }
        TelefamAppleSecurity.shared.saveSessionToKeychain(session)

        let job = ApplePendingUploadJob(
            id: UUID().uuidString,
            operationType: isAvatar ? "AVATAR_UPLOAD" : "BACKGROUND_UPLOAD",
            slotIndex: pendingBgSlot,
            localFilePath: sanitized.fileURL.path,
            progressPercent: 15,
            status: "QUEUED",
            lastError: nil
        )
        uploadQueue.append(job)
        TelefamAppleSecurity.shared.savePendingQueue(uploadQueue)
        retryPendingUploads()
    }

    private func retryPendingUploads() {
        Task {
            let reachable = await TelefamAppleSecurity.shared.verifyServerReachability()
            if !reachable {
                uploadQueue = uploadQueue.map { j in
                    var m = j
                    m.status = "FAILED"
                    m.lastError = "No internet, try again"
                    return m
                }
                TelefamAppleSecurity.shared.savePendingQueue(uploadQueue)
            }
        }
    }

    private func refreshOwnerProfile() async {
        let outcome = await TelefamAppleSecurity.shared.fetchPublicProfile(
            accessToken: session.accessToken,
            targetUserId: session.userId
        )
        if case .success(let remote) = outcome {
            session.followersCount = remote.followersCount
            session.followingCount = remote.followingCount
            session.subscribersCount = remote.subscribersCount
            if !remote.displayName.isEmpty { session.displayName = remote.displayName }
            if !remote.username.isEmpty { session.username = remote.username }
            session.bio = remote.bio
            if let av = remote.avatarUrl { session.avatarUrl = av }
            if !remote.backgroundPhotos.isEmpty { session.backgroundPhotos = remote.backgroundPhotos }
            TelefamAppleSecurity.shared.saveSessionToKeychain(session)
            bannerError = nil
        } else if case .noInternet = outcome {
            bannerError = "No internet, try again"
        }
    }
}

private struct WaveTopAccent: Shape {
    func path(in rect: CGRect) -> Path {
        var p = Path()
        p.move(to: .zero)
        p.addLine(to: CGPoint(x: rect.width, y: 0))
        p.addLine(to: CGPoint(x: rect.width, y: rect.height * 0.25))
        p.addCurve(
            to: CGPoint(x: 0, y: rect.height * 0.65),
            control1: CGPoint(x: rect.width * 0.68, y: rect.height * 0.8),
            control2: CGPoint(x: rect.width * 0.30, y: rect.height * 0.1)
        )
        p.closeSubpath()
        return p
    }
}

private struct AppleEditProfileSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Binding var session: AppleSessionModel
    var onVerifyPhone: () -> Void

    @State private var name: String = ""
    @State private var username: String = ""
    @State private var bio: String = ""
    @State private var dobDate: Date = Calendar.current.date(byAdding: .year, value: -18, to: Date()) ?? Date()
    @State private var gender: String = "Prefer not to say"
    @State private var errorMsg: String? = nil

    private var maxAllowedDob: Date {
        Calendar.current.date(byAdding: .year, value: -13, to: Date()) ?? Date()
    }

    var body: some View {
        NavigationStack {
            Form {
                Section("Profile") {
                    TextField("Name", text: $name)
                    TextField("Username", text: $username)
                    TextField("Bio", text: $bio, axis: .vertical)
                    DatePicker("Date of Birth", selection: $dobDate, in: ...maxAllowedDob, displayedComponents: .date)
                    Picker("Gender", selection: $gender) {
                        Text("Female").tag("Female")
                        Text("Male").tag("Male")
                        Text("Non-binary").tag("Non-binary")
                        Text("Prefer not to say").tag("Prefer not to say")
                    }
                }
                Section("Phone") {
                    HStack {
                        Text(session.phoneMasked ?? "Not linked")
                        Spacer()
                        Button("Verify") { onVerifyPhone() }
                            .foregroundStyle(TelefamColors.crimson)
                    }
                }
                if let errorMsg {
                    Text(errorMsg).foregroundStyle(TelefamColors.crimson)
                }
            }
            .navigationTitle("Edit Profile")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        let fmt = DateFormatter()
                        fmt.dateFormat = "yyyy-MM-dd"
                        let dobStr = fmt.string(from: dobDate)
                        guard TelefamMediaSanitizer.validateDobAge13Plus(dobStr),
                              let cleanUser = TelefamMediaSanitizer.sanitizeUsername(username) else {
                            errorMsg = "Error has occurred, try again"
                            return
                        }
                        session.displayName = name.trimmingCharacters(in: .whitespacesAndNewlines)
                        session.username = cleanUser
                        session.bio = bio.trimmingCharacters(in: .whitespacesAndNewlines)
                        session.dateOfBirth = dobStr
                        session.gender = gender
                        TelefamAppleSecurity.shared.saveSessionToKeychain(session)
                        dismiss()
                    }
                }
            }
            .onAppear {
                name = session.displayName
                username = session.username
                bio = session.bio
                gender = session.gender ?? "Prefer not to say"
            }
        }
    }
}

private struct AppleCropSheet: View {
    let rawData: Data
    let isAvatar: Bool
    @Binding var scale: CGFloat
    @Binding var offset: CGSize
    var onCancel: () -> Void
    var onConfirm: (Data) -> Void

    var body: some View {
        NavigationStack {
            VStack(spacing: 16) {
                ZStack {
                    Color.black
                    #if canImport(UIKit)
                    if let uiImage = UIImage(data: rawData) {
                        Image(uiImage: uiImage)
                            .resizable()
                            .scaledToFill()
                            .scaleEffect(scale)
                            .offset(offset)
                    }
                    #endif
                }
                .frame(maxWidth: .infinity)
                .aspectRatio(isAvatar ? 1.0 : 16.0 / 9.0, contentMode: .fit)
                .clipShape(isAvatar ? AnyShape(Circle()) : AnyShape(RoundedRectangle(cornerRadius: 16)))
                .gesture(
                    DragGesture().onChanged { val in
                        offset = val.translation
                    }
                )

                Slider(value: $scale, in: 1.0...4.0)
                    .tint(TelefamColors.crimson)
                    .padding(.horizontal)
            }
            .padding()
            .navigationTitle("Crop Photo")
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", action: onCancel) }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { onConfirm(rawData) }.foregroundStyle(TelefamColors.crimson)
                }
            }
        }
    }
}
