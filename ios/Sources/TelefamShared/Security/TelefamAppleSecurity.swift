import Foundation
import Security
import CryptoKit
import DeviceCheck
import Network

public struct AppleIntegrityReport {
    public let riskLevel: String
    public let suspectedTamper: Bool
    public let attestationToken: String?
}

public struct AppleSessionModel: Codable {
    public let accessToken: String
    public let refreshToken: String
    public let expiresAtEpochSec: Int64
    public let userId: String
    public var displayName: String
    public var username: String
    public var bio: String
    public var dateOfBirth: String?
    public var gender: String?
    public var countryIso: String?
    public var phoneMasked: String?
    public var authProvider: String
    public var phoneVerified: Bool
    public var avatarUrl: String?
    public var localAvatarPath: String?
    public var backgroundPhotos: [String]
    public var localBackgroundPaths: [String]
    public var requiresPhoneStepUp: Bool
    public let isVerified: Bool
    public let riskStatus: String
    public var syncVersion: Int64
    public var followersCount: Int64
    public var followingCount: Int64
    public var subscribersCount: Int64

    enum CodingKeys: String, CodingKey {
        case accessToken, refreshToken, expiresAtEpochSec, userId, displayName, username, bio
        case dateOfBirth, gender, countryIso, phoneMasked, authProvider, phoneVerified
        case avatarUrl, localAvatarPath, backgroundPhotos, localBackgroundPaths
        case requiresPhoneStepUp, isVerified, riskStatus, syncVersion
        case followersCount, followingCount, subscribersCount
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        accessToken = try c.decode(String.self, forKey: .accessToken)
        refreshToken = try c.decode(String.self, forKey: .refreshToken)
        expiresAtEpochSec = try c.decode(Int64.self, forKey: .expiresAtEpochSec)
        userId = try c.decode(String.self, forKey: .userId)
        displayName = try c.decodeIfPresent(String.self, forKey: .displayName) ?? "Telefam User"
        username = try c.decodeIfPresent(String.self, forKey: .username) ?? "tele283838"
        bio = try c.decodeIfPresent(String.self, forKey: .bio) ?? ""
        dateOfBirth = try c.decodeIfPresent(String.self, forKey: .dateOfBirth)
        gender = try c.decodeIfPresent(String.self, forKey: .gender)
        countryIso = try c.decodeIfPresent(String.self, forKey: .countryIso)
        phoneMasked = try c.decodeIfPresent(String.self, forKey: .phoneMasked)
        authProvider = try c.decodeIfPresent(String.self, forKey: .authProvider) ?? "PHONE"
        phoneVerified = try c.decodeIfPresent(Bool.self, forKey: .phoneVerified) ?? false
        avatarUrl = try c.decodeIfPresent(String.self, forKey: .avatarUrl)
        localAvatarPath = try c.decodeIfPresent(String.self, forKey: .localAvatarPath)
        backgroundPhotos = try c.decodeIfPresent([String].self, forKey: .backgroundPhotos) ?? []
        localBackgroundPaths = try c.decodeIfPresent([String].self, forKey: .localBackgroundPaths) ?? []
        requiresPhoneStepUp = try c.decodeIfPresent(Bool.self, forKey: .requiresPhoneStepUp) ?? false
        isVerified = try c.decodeIfPresent(Bool.self, forKey: .isVerified) ?? false
        riskStatus = try c.decodeIfPresent(String.self, forKey: .riskStatus) ?? "TRUSTED"
        syncVersion = try c.decodeIfPresent(Int64.self, forKey: .syncVersion) ?? 0
        followersCount = try c.decodeIfPresent(Int64.self, forKey: .followersCount) ?? 0
        followingCount = try c.decodeIfPresent(Int64.self, forKey: .followingCount) ?? 0
        subscribersCount = try c.decodeIfPresent(Int64.self, forKey: .subscribersCount) ?? 0
    }

    public init(
        accessToken: String,
        refreshToken: String,
        expiresAtEpochSec: Int64,
        userId: String,
        displayName: String = "Telefam User",
        username: String = "tele283838",
        bio: String = "",
        dateOfBirth: String? = nil,
        gender: String? = nil,
        countryIso: String? = Locale.current.region?.identifier.uppercased(),
        phoneMasked: String? = nil,
        authProvider: String = "PHONE",
        phoneVerified: Bool = false,
        avatarUrl: String? = nil,
        localAvatarPath: String? = nil,
        backgroundPhotos: [String] = [],
        localBackgroundPaths: [String] = [],
        requiresPhoneStepUp: Bool = false,
        isVerified: Bool = false,
        riskStatus: String = "TRUSTED",
        syncVersion: Int64 = 0,
        followersCount: Int64 = 0,
        followingCount: Int64 = 0,
        subscribersCount: Int64 = 0
    ) {
        self.accessToken = accessToken
        self.refreshToken = refreshToken
        self.expiresAtEpochSec = expiresAtEpochSec
        self.userId = userId
        self.displayName = displayName
        self.username = username
        self.bio = bio
        self.dateOfBirth = dateOfBirth
        self.gender = gender
        self.countryIso = countryIso
        self.phoneMasked = phoneMasked
        self.authProvider = authProvider
        self.phoneVerified = phoneVerified
        self.avatarUrl = avatarUrl
        self.localAvatarPath = localAvatarPath
        self.backgroundPhotos = backgroundPhotos
        self.localBackgroundPaths = localBackgroundPaths
        self.requiresPhoneStepUp = requiresPhoneStepUp
        self.isVerified = isVerified
        self.riskStatus = riskStatus
        self.syncVersion = syncVersion
        self.followersCount = followersCount
        self.followingCount = followingCount
        self.subscribersCount = subscribersCount
    }
}

public struct ApplePendingUploadJob: Codable, Identifiable {
    public let id: String
    public let operationType: String
    public let slotIndex: Int
    public let localFilePath: String?
    public var progressPercent: Int
    public var status: String
    public var lastError: String?
}

public final class TelefamAppleSecurity: NSObject, URLSessionDelegate {
    private let keychainAccount = "telefam_session_v1"
    private let queueKeyAccount = "telefam_queue_key_v1"
    private let enclaveTag = "com.telefam.developersforrum.app.popkey".data(using: .utf8)!
    private let pinnedSpkiHashes: Set<String> = [
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
    ]

    public static let shared = TelefamAppleSecurity()
    private let monitor = NWPathMonitor()
    public private(set) var isOnline: Bool = true
    public var apiBaseUrl: String = ProcessInfo.processInfo.environment["TELEFAM_API_BASE_URL"] ?? "https://api.telefam.app"

    private override init() {
        super.init()
        monitor.pathUpdateHandler = { [weak self] path in
            self?.isOnline = (path.status == .satisfied)
        }
        monitor.start(queue: DispatchQueue(label: "com.telefam.network.monitor"))
    }

    public func verifyServerReachability() async -> Bool {
        guard isOnline, let url = URL(string: "\(apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/")))/v1/health") else {
            return false
        }
        var req = URLRequest(url: url, timeoutInterval: 4)
        req.httpMethod = "GET"
        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (_, resp) = try await session.data(for: req)
            return (resp as? HTTPURLResponse)?.statusCode != nil
        } catch {
            return false
        }
    }

    public func detectJailbreakOrTamper() -> Bool {
        #if targetEnvironment(simulator)
        return false
        #else
        let suspiciousPaths = [
            "/Applications/Cydia.app",
            "/Applications/Sileo.app",
            "/Library/MobileSubstrate/MobileSubstrate.dylib",
            "/usr/sbin/sshd",
            "/etc/apt",
            "/private/var/lib/apt/"
        ]
        if suspiciousPaths.contains(where: { FileManager.default.fileExists(atPath: $0) }) {
            return true
        }
        if let _ = try? "probe".write(toFile: "/private/telefam_jb_probe.txt", atomically: true, encoding: .utf8) {
            try? FileManager.default.removeItem(atPath: "/private/telefam_jb_probe.txt")
            return true
        }
        return false
        #endif
    }

    public func evaluateDeviceAttestation() async -> AppleIntegrityReport {
        let tampered = detectJailbreakOrTamper()
        var token: String? = nil

        if DCAppAttestService.shared.isSupported {
            if let keyId = try? await DCAppAttestService.shared.generateKey() {
                token = "appattest:\(keyId)"
            }
        } else if DCDevice.current.isSupported {
            if let deviceData = try? await DCDevice.current.generateToken() {
                token = deviceData.base64EncodedString()
            }
        }

        let risk = tampered ? "JAILBROKEN" : (token != nil ? "TRUSTED" : "UNATTESTED")
        return AppleIntegrityReport(riskLevel: risk, suspectedTamper: tampered, attestationToken: token)
    }

    public func signPopPayload(method: String, path: String, body: Data) -> (ts: String, nonce: String, signature: String, pubKey: String)? {
        let ts = String(Int64(Date().timeIntervalSince1970))
        let nonce = UUID().uuidString
        let digest = SHA256.hash(data: body).map { String(format: "%02x", $0) }.joined()
        let canonical = "\(method.uppercased())\n\(path)\n\(ts)\n\(nonce)\n\(digest)".data(using: .utf8)!

        guard let privKey = loadOrCreateEnclaveKey(),
              let pubKey = SecKeyCopyPublicKey(privKey),
              let pubData = SecKeyCopyExternalRepresentation(pubKey, nil) as Data?,
              let sigData = SecKeyCreateSignature(privKey, .ecdsaSignatureMessageX962SHA256, canonical as CFData, nil) as Data?
        else {
            return nil
        }

        return (ts, nonce, sigData.base64EncodedString(), pubData.base64EncodedString())
    }

    private func loadOrCreateEnclaveKey() -> SecKey? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassKey,
            kSecAttrApplicationTag as String: enclaveTag,
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecReturnRef as String: true
        ]
        var item: CFTypeRef?
        if SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess {
            return (item as! SecKey)
        }

        var accessError: Unmanaged<CFError>?
        let access = SecAccessControlCreateWithFlags(
            kCFAllocatorDefault,
            kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            [],
            &accessError
        )
        var attributes: [String: Any] = [
            kSecAttrKeyType as String: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits as String: 256,
            kSecPrivateKeyAttrs as String: [
                kSecAttrIsPermanent as String: true,
                kSecAttrApplicationTag as String: enclaveTag,
                kSecAttrAccessControl as String: access as Any
            ]
        ]
        #if !targetEnvironment(simulator)
        attributes[kSecAttrTokenID as String] = kSecAttrTokenIDSecureEnclave
        #endif
        var error: Unmanaged<CFError>?
        return SecKeyCreateRandomKey(attributes as CFDictionary, &error)
    }

    private func loadOrCreateQueueKey() -> SymmetricKey {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: queueKeyAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        if SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
           let data = result as? Data, data.count == 32 {
            return SymmetricKey(data: data)
        }
        let fresh = SymmetricKey(size: .bits256)
        let raw = fresh.withUnsafeBytes { Data($0) }
        let addQuery: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: queueKeyAccount,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData as String: raw
        ]
        SecItemDelete(addQuery as CFDictionary)
        SecItemAdd(addQuery as CFDictionary, nil)
        return fresh
    }

    public func savePendingQueue(_ jobs: [ApplePendingUploadJob]) {
        guard let url = queueFileUrl(),
              let raw = try? JSONEncoder().encode(jobs),
              let sealed = try? AES.GCM.seal(raw, using: loadOrCreateQueueKey()).combined
        else { return }
        try? sealed.write(to: url, options: [.atomic, .completeFileProtection])
    }

    public func readPendingQueue() -> [ApplePendingUploadJob] {
        guard let url = queueFileUrl(),
              let combined = try? Data(contentsOf: url),
              let box = try? AES.GCM.SealedBox(combined: combined),
              let plain = try? AES.GCM.open(box, using: loadOrCreateQueueKey()),
              let decoded = try? JSONDecoder().decode([ApplePendingUploadJob].self, from: plain)
        else { return [] }
        return decoded
    }

    private func queueFileUrl() -> URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("telefam_pending_queue.bin")
    }

    public func saveSessionToKeychain(_ session: AppleSessionModel) {
        guard let data = try? JSONEncoder().encode(session) else { return }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: keychainAccount,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData as String: data
        ]
        SecItemDelete(query as CFDictionary)
        SecItemAdd(query as CFDictionary, nil)
    }

    public func readSessionFromKeychain() -> AppleSessionModel? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: keychainAccount,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var result: AnyObject?
        guard SecItemCopyMatching(query as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data
        else { return nil }
        return try? JSONDecoder().decode(AppleSessionModel.self, from: data)
    }

    public func clearKeychainSession() {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrAccount as String: keychainAccount
        ]
        SecItemDelete(query as CFDictionary)
        if let url = queueFileUrl() {
            try? FileManager.default.removeItem(at: url)
        }
        if let contactsUrl = contactsCacheFileUrl() {
            try? FileManager.default.removeItem(at: contactsUrl)
        }
        if let followUrl = followQueueFileUrl() {
            try? FileManager.default.removeItem(at: followUrl)
        }
        if let profileUrl = publicProfilesCacheFileUrl() {
            try? FileManager.default.removeItem(at: profileUrl)
        }
        if let profileQueueUrl = pendingProfileActionsFileUrl() {
            try? FileManager.default.removeItem(at: profileQueueUrl)
        }
    }

    private func contactsCacheFileUrl() -> URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("telefam_contacts_cache.bin")
    }

    private func followQueueFileUrl() -> URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("telefam_pending_follows.bin")
    }

    public func saveContactsCache(_ envelope: AppleContactsCacheEnvelope) {
        guard let url = contactsCacheFileUrl(),
              let raw = try? JSONEncoder().encode(envelope),
              let sealed = try? AES.GCM.seal(raw, using: loadOrCreateQueueKey()).combined
        else { return }
        try? sealed.write(to: url, options: [.atomic, .completeFileProtection])
    }

    public func readContactsCache() -> AppleContactsCacheEnvelope? {
        guard let url = contactsCacheFileUrl(),
              let combined = try? Data(contentsOf: url),
              let box = try? AES.GCM.SealedBox(combined: combined),
              let plain = try? AES.GCM.open(box, using: loadOrCreateQueueKey()),
              let decoded = try? JSONDecoder().decode(AppleContactsCacheEnvelope.self, from: plain)
        else { return nil }
        return decoded
    }

    public func shouldRefreshContactsCache(nowEpochMs: Int64 = Int64(Date().timeIntervalSince1970 * 1000)) -> Bool {
        guard let cache = readContactsCache(), !cache.items.isEmpty else { return true }
        return (nowEpochMs - cache.lastSyncedEpochMs) >= 3_600_000
    }

    public func savePendingFollowJobs(_ jobs: [ApplePendingFollowJob]) {
        guard let url = followQueueFileUrl(),
              let raw = try? JSONEncoder().encode(jobs),
              let sealed = try? AES.GCM.seal(raw, using: loadOrCreateQueueKey()).combined
        else { return }
        try? sealed.write(to: url, options: [.atomic, .completeFileProtection])
    }

    public func readPendingFollowJobs() -> [ApplePendingFollowJob] {
        guard let url = followQueueFileUrl(),
              let combined = try? Data(contentsOf: url),
              let box = try? AES.GCM.SealedBox(combined: combined),
              let plain = try? AES.GCM.open(box, using: loadOrCreateQueueKey()),
              let decoded = try? JSONDecoder().decode([ApplePendingFollowJob].self, from: plain)
        else { return [] }
        return decoded
    }

    public func fetchContacts(
        accessToken: String,
        tab: String = "ALL",
        query: String = "",
        countryIso: String? = nil,
        sort: String = "DEFAULT",
        limit: Int = 20,
        offset: Int = 0
    ) async -> AppleContactsOutcome {
        guard await verifyServerReachability() else { return .noInternet }
        let base = apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard var comp = URLComponents(string: "\(base)/v1/contacts") else { return .maskedError }
        var items = [
            URLQueryItem(name: "tab", value: tab),
            URLQueryItem(name: "sort", value: sort),
            URLQueryItem(name: "limit", value: String(min(max(limit, 1), 50))),
            URLQueryItem(name: "offset", value: String(max(offset, 0)))
        ]
        if !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            items.append(URLQueryItem(name: "q", value: query.trimmingCharacters(in: .whitespacesAndNewlines)))
        }
        if let countryIso, !countryIso.isEmpty {
            items.append(URLQueryItem(name: "country", value: countryIso.uppercased()))
        }
        comp.queryItems = items
        guard let url = comp.url else { return .maskedError }

        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = "GET"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")

        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (data, resp) = try await session.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            guard (200...299).contains(code) else { return .maskedError }
            let page = try JSONDecoder().decode(AppleContactsPageReply.self, from: data)
            let resolved = page.items.map { user in
                var copy = user
                if let av = user.avatarUrl, av.hasPrefix("/") {
                    copy.avatarUrl = "\(base)\(av)"
                }
                return copy
            }
            return .success(AppleContactsPageReply(
                items: resolved,
                nextOffset: page.nextOffset,
                hasMore: page.hasMore,
                serverEpochMs: page.serverEpochMs
            ))
        } catch {
            return (await verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func mutateFollow(
        accessToken: String,
        targetUserId: String,
        follow: Bool,
        idempotencyKey: String
    ) async -> AppleFollowMutationOutcome {
        guard await verifyServerReachability() else { return .noInternet }
        let base = apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/contacts/follow") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = "POST"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let body = AppleFollowMutationPayload(targetUserId: targetUserId, follow: follow, idempotencyKey: idempotencyKey)
        req.httpBody = try? JSONEncoder().encode(body)

        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (data, resp) = try await session.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            guard (200...299).contains(code) else { return .maskedError }
            let reply = try JSONDecoder().decode(AppleFollowMutationReply.self, from: data)
            return .success(reply)
        } catch {
            return (await verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    // MARK: - Public Profile, Connections, Nickname, Block, Report & Real-Time SSE

    private func publicProfilesCacheFileUrl() -> URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("telefam_public_profiles_cache.bin")
    }

    private func pendingProfileActionsFileUrl() -> URL? {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first?
            .appendingPathComponent("telefam_pending_profile_actions.bin")
    }

    public func readCachedPublicProfile(userId: String) -> ApplePublicProfileModel? {
        readPublicProfilesCacheMap()[userId]
    }

    public func saveCachedPublicProfile(_ profile: ApplePublicProfileModel) {
        var map = readPublicProfilesCacheMap()
        map[profile.id] = profile
        guard let url = publicProfilesCacheFileUrl(),
              let raw = try? JSONEncoder().encode(map),
              let sealed = try? AES.GCM.seal(raw, using: loadOrCreateQueueKey()).combined
        else { return }
        try? sealed.write(to: url, options: [.atomic, .completeFileProtection])
    }

    public func removeCachedPublicProfile(userId: String) {
        var map = readPublicProfilesCacheMap()
        map.removeValue(forKey: userId)
        guard let url = publicProfilesCacheFileUrl(),
              let raw = try? JSONEncoder().encode(map),
              let sealed = try? AES.GCM.seal(raw, using: loadOrCreateQueueKey()).combined
        else { return }
        try? sealed.write(to: url, options: [.atomic, .completeFileProtection])
    }

    private func readPublicProfilesCacheMap() -> [String: ApplePublicProfileModel] {
        guard let url = publicProfilesCacheFileUrl(),
              let combined = try? Data(contentsOf: url),
              let box = try? AES.GCM.SealedBox(combined: combined),
              let plain = try? AES.GCM.open(box, using: loadOrCreateQueueKey()),
              let decoded = try? JSONDecoder().decode([String: ApplePublicProfileModel].self, from: plain)
        else { return [:] }
        return decoded
    }

    public func fetchPublicProfile(
        accessToken: String,
        targetUserId: String
    ) async -> AppleProfileMutationOutcome<ApplePublicProfileModel> {
        guard await verifyServerReachability() else { return .noInternet }
        let base = apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/users/\(targetUserId)/profile") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = "GET"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")

        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (data, resp) = try await session.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 404 { return .notFound }
            guard (200...299).contains(code) else { return .maskedError }
            var profile = try JSONDecoder().decode(ApplePublicProfileModel.self, from: data)
            if let av = profile.avatarUrl, av.hasPrefix("/") {
                profile.avatarUrl = "\(base)\(av)"
            }
            profile.backgroundPhotos = profile.backgroundPhotos.map { bg in
                bg.hasPrefix("/") ? "\(base)\(bg)" : bg
            }
            saveCachedPublicProfile(profile)
            return .success(profile)
        } catch {
            return (await verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func fetchConnections(
        accessToken: String,
        targetUserId: String,
        kind: String,
        query: String = "",
        limit: Int = 20,
        offset: Int = 0
    ) async -> AppleProfileMutationOutcome<AppleConnectionsPageReply> {
        guard await verifyServerReachability() else { return .noInternet }
        let base = apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard var comp = URLComponents(string: "\(base)/v1/users/\(targetUserId)/connections") else { return .maskedError }
        var items = [
            URLQueryItem(name: "kind", value: kind),
            URLQueryItem(name: "limit", value: String(min(max(limit, 1), 50))),
            URLQueryItem(name: "offset", value: String(max(offset, 0)))
        ]
        if !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            items.append(URLQueryItem(name: "q", value: query.trimmingCharacters(in: .whitespacesAndNewlines)))
        }
        comp.queryItems = items
        guard let url = comp.url else { return .maskedError }

        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = "GET"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")

        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (data, resp) = try await session.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 403 { return .forbidden }
            if code == 404 { return .notFound }
            guard (200...299).contains(code) else { return .maskedError }
            var page = try JSONDecoder().decode(AppleConnectionsPageReply.self, from: data)
            page = AppleConnectionsPageReply(
                kind: page.kind,
                targetUserId: page.targetUserId,
                items: page.items.map { item in
                    var copy = item
                    if let av = item.avatarUrl, av.hasPrefix("/") {
                        copy.avatarUrl = "\(base)\(av)"
                    }
                    return copy
                },
                totalCount: page.totalCount,
                nextOffset: page.nextOffset,
                hasMore: page.hasMore,
                serverEpochMs: page.serverEpochMs
            )
            return .success(page)
        } catch {
            return (await verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func mutateNickname(
        accessToken: String,
        targetUserId: String,
        nickname: String
    ) async -> AppleProfileMutationOutcome<AppleNicknameReply> {
        guard await verifyServerReachability() else { return .noInternet }
        let base = apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/users/\(targetUserId)/nickname") else { return .maskedError }
        let cleaned = TelefamProfileFormatter.sanitizeNickname(nickname)
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        if cleaned.isEmpty {
            req.httpMethod = "DELETE"
        } else {
            req.httpMethod = "PUT"
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = try? JSONEncoder().encode(AppleNicknamePayload(nickname: cleaned))
        }

        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (data, resp) = try await session.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 403 { return .forbidden }
            if code == 404 { return .notFound }
            guard (200...299).contains(code) else { return .maskedError }
            let reply = try JSONDecoder().decode(AppleNicknameReply.self, from: data)
            return .success(reply)
        } catch {
            return (await verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func mutateBlock(
        accessToken: String,
        targetUserId: String,
        block: Bool
    ) async -> AppleProfileMutationOutcome<AppleBlockReply> {
        guard await verifyServerReachability() else { return .noInternet }
        let base = apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/users/\(targetUserId)/block") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = block ? "POST" : "DELETE"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")

        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (data, resp) = try await session.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 404 { return .notFound }
            guard (200...299).contains(code) else { return .maskedError }
            let reply = try JSONDecoder().decode(AppleBlockReply.self, from: data)
            return .success(reply)
        } catch {
            return (await verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func submitReport(
        accessToken: String,
        targetUserId: String,
        payload: AppleReportPayload
    ) async -> AppleProfileMutationOutcome<AppleReportReply> {
        guard await verifyServerReachability() else { return .noInternet }
        let base = apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/users/\(targetUserId)/report") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = "POST"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONEncoder().encode(payload)

        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (data, resp) = try await session.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 404 { return .notFound }
            guard (200...299).contains(code) else { return .maskedError }
            let reply = try JSONDecoder().decode(AppleReportReply.self, from: data)
            return .success(reply)
        } catch {
            return (await verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func streamRealtimeEvents(
        accessToken: String,
        onEvent: @escaping @Sendable (AppleRealtimeEvent) -> Void
    ) async {
        let base = apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/realtime/events") else { return }
        var req = URLRequest(url: url, timeoutInterval: 600)
        req.httpMethod = "GET"
        req.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("text/event-stream", forHTTPHeaderField: "Accept")

        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: nil)
        do {
            let (bytes, resp) = try await session.bytes(for: req)
            guard let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode) else { return }
            var buffer = ""
            for try await line in bytes.lines {
                if Task.isCancelled { break }
                if line.hasPrefix("data:") {
                    let slice = line.dropFirst(5).trimmingCharacters(in: .whitespaces)
                    if !buffer.isEmpty { buffer.append("\n") }
                    buffer.append(slice)
                } else if line.isEmpty && !buffer.isEmpty {
                    if let data = buffer.data(using: .utf8),
                       let event = try? JSONDecoder().decode(AppleRealtimeEvent.self, from: data) {
                        onEvent(event)
                    }
                    buffer.removeAll(keepingCapacity: true)
                }
            }
        } catch {
            // Reconnect handled by caller loop
        }
    }

    public func urlSession(
        _ session: URLSession,
        didReceive challenge: URLAuthenticationChallenge,
        completionHandler: @escaping (URLSession.AuthChallengeDisposition, URLCredential?) -> Void
    ) {
        guard challenge.protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust,
              let trust = challenge.protectionSpace.serverTrust,
              SecTrustEvaluateWithError(trust, nil),
              let certs = SecTrustCopyCertificateChain(trust) as? [SecCertificate],
              let leaf = certs.first,
              let key = SecCertificateCopyKey(leaf),
              let keyData = SecKeyCopyExternalRepresentation(key, nil) as Data?
        else {
            completionHandler(.cancelAuthenticationChallenge, nil)
            return
        }

        let spkiHash = Data(SHA256.hash(data: keyData)).base64EncodedString()
        if pinnedSpkiHashes.contains(spkiHash) {
            completionHandler(.useCredential, URLCredential(trust: trust))
        } else {
            completionHandler(.cancelAuthenticationChallenge, nil)
        }
    }
}

public struct AppleContactUser: Codable, Identifiable, Equatable {
    public let id: String
    public var displayName: String
    public var customNickname: String? = nil
    public var username: String
    public var countryIso: String?
    public var avatarUrl: String?
    public var iFollow: Bool
    public var followsMe: Bool
    public var isFriend: Bool
    public var mutualCount: Int
    public var suggestionScore: Int
}

public struct AppleContactsPageReply: Codable {
    public let items: [AppleContactUser]
    public let nextOffset: Int
    public let hasMore: Bool
    public let serverEpochMs: Int64
}

public struct AppleContactsCacheEnvelope: Codable {
    public var items: [AppleContactUser]
    public var lastSyncedEpochMs: Int64
    public var serverEpochMs: Int64
}

public struct ApplePendingFollowJob: Codable, Identifiable {
    public let id: String
    public let targetUserId: String
    public let desiredFollow: Bool
    public let previousIFollow: Bool
    public let previousIsFriend: Bool
    public let idempotencyKey: String
}

public struct AppleFollowMutationPayload: Codable {
    public let targetUserId: String
    public let follow: Bool
    public let idempotencyKey: String
}

public struct AppleFollowMutationReply: Codable {
    public let targetUserId: String
    public let iFollow: Bool
    public let followsMe: Bool
    public let isFriend: Bool
    public let serverEpochMs: Int64
}

public enum AppleContactsOutcome {
    case success(AppleContactsPageReply)
    case noInternet
    case rateLimited
    case maskedError
}

public enum AppleFollowMutationOutcome {
    case success(AppleFollowMutationReply)
    case noInternet
    case rateLimited
    case maskedError
}

public struct ApplePublicProfileModel: Codable, Identifiable, Equatable {
    public let id: String
    public var displayName: String
    public var customNickname: String?
    public var username: String
    public var bio: String
    public var countryIso: String?
    public var avatarUrl: String?
    public var backgroundPhotos: [String]
    public var followersCount: Int64
    public var followingCount: Int64
    public var subscribersCount: Int64
    public var iFollow: Bool
    public var followsMe: Bool
    public var isFriend: Bool
    public var isBlockedByViewer: Bool
    public var hasBlockedViewer: Bool
    public var isAvailable: Bool
    public var isVerified: Bool
    public var postsComingSoon: Bool?
    public var reelsComingSoon: Bool?
    public var repostsComingSoon: Bool?
    public var messageComingSoon: Bool?
    public var subscribeComingSoon: Bool?
    public var profileLink: String
    public var syncVersion: Int64
    public var serverEpochMs: Int64
}

public struct AppleConnectionUser: Codable, Identifiable, Equatable {
    public let id: String
    public var displayName: String
    public var customNickname: String?
    public var username: String
    public var countryIso: String?
    public var avatarUrl: String?
    public var iFollow: Bool
    public var followsMe: Bool
    public var isFriend: Bool
}

public struct AppleConnectionsPageReply: Codable {
    public let kind: String
    public let targetUserId: String
    public let items: [AppleConnectionUser]
    public let totalCount: Int64
    public let nextOffset: Int
    public let hasMore: Bool
    public let serverEpochMs: Int64
}

public struct AppleNicknamePayload: Codable {
    public let nickname: String
}

public struct AppleNicknameReply: Codable {
    public let targetUserId: String
    public let customNickname: String?
    public let serverEpochMs: Int64
}

public struct AppleBlockReply: Codable {
    public let targetUserId: String
    public let isBlockedByViewer: Bool
    public let hasBlockedViewer: Bool
    public let iFollow: Bool
    public let followsMe: Bool
    public let isFriend: Bool
    public let serverEpochMs: Int64
}

public struct AppleReportPayload: Codable {
    public let reason: String
    public let details: String
    public let alsoBlock: Bool
    public let idempotencyKey: String
}

public struct AppleReportReply: Codable {
    public let reportId: String
    public let targetUserId: String
    public let reason: String
    public let blockedUser: Bool
    public let createdAtEpochMs: Int64
}

public struct AppleRealtimeEvent: Codable, Sendable {
    public let type: String
    public let actorUserId: String?
    public let targetUserId: String?
    public let followersCount: Int64?
    public let followingCount: Int64?
    public let subscribersCount: Int64?
    public let iFollow: Bool?
    public let followsMe: Bool?
    public let isFriend: Bool?
    public let isBlockedByViewer: Bool?
    public let hasBlockedViewer: Bool?
    public let customNickname: String?
    public let displayName: String?
    public let username: String?
    public let bio: String?
    public let avatarUrl: String?
    public let backgroundPhotos: [String]?
    public let serverEpochMs: Int64?
}

public enum AppleProfileMutationOutcome<T> {
    case success(T)
    case noInternet
    case rateLimited
    case forbidden
    case notFound
    case maskedError
}

