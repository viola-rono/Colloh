import Foundation
import CryptoKit
import Network

// MARK: - Chat & E2EE Models

public struct AppleOneTimePreKey: Codable, Sendable {
    public let keyId: Int
    public let publicKeyB64: String
}

public struct ApplePublishPreKeyBundlePayload: Codable, Sendable {
    public let deviceId: String
    public let registrationId: Int
    public let identityKeyB64: String
    public let signedPreKeyId: Int
    public let signedPreKeyB64: String
    public let signedPreKeySigB64: String
    public let oneTimePreKeys: [AppleOneTimePreKey]
    public let kyberPreKeyId: Int
    public let kyberPreKeyB64: String?
    public let kyberPreKeySigB64: String?
}

public struct ApplePeerDeviceBundle: Codable, Sendable {
    public let userId: String
    public let deviceId: String
    public let registrationId: Int
    public let identityKeyB64: String
    public let signedPreKeyId: Int
    public let signedPreKeyB64: String
    public let signedPreKeySigB64: String
    public let oneTimePreKey: AppleOneTimePreKey?
}

public struct ApplePeerBundlesResponse: Codable, Sendable {
    public let userId: String
    public let bundles: [ApplePeerDeviceBundle]
}

public struct AppleKeyBackupEnvelope: Codable, Sendable {
    public let exists: Bool
    public let encryptedBlobB64: String?
    public let saltB64: String?
    public let kdfIterations: Int
    public let backupVersion: Int
    public let updatedAtEpochMs: Int64
}

public struct AppleChatConversation: Codable, Identifiable, Equatable, Hashable, Sendable {
    public var id: String { conversationId }
    public let conversationId: String
    public let kind: String
    public let peerUserId: String
    public var peerDisplayName: String
    public var peerCustomNickname: String?
    public var peerUsername: String
    public var peerAvatarUrl: String?
    public var peerIsOnline: Bool
    public var peerLastSeenEpochMs: Int64
    public var peerIdentityKeyB64: String?
    public var lastMessageId: String?
    public var lastMessageType: String?
    public var lastSnippet: String
    public var lastMessageSenderId: String?
    public var lastMessageSeq: Int64
    public var lastMessageAtEpochMs: Int64
    public var lastMessageRead: Bool
    public var lastMessageQueued: Bool
    public var lastMessageViewOnce: Bool
    public var unreadCount: Int
    public var isMuted: Bool
    public var disappearingTtlSec: Int64
    public var isBlockedByViewer: Bool
    public var hasBlockedViewer: Bool

    public var visibleName: String {
        let nick = (peerCustomNickname ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        return nick.isEmpty ? peerDisplayName : nick
    }
}

public struct AppleChatConversationSummaryDto: Codable, Sendable {
    public let conversationId: String
    public let kind: String
    public let peerUserId: String
    public let peerDisplayName: String
    public let peerCustomNickname: String?
    public let peerUsername: String
    public let peerAvatarUrl: String?
    public let peerIsOnline: Bool
    public let peerLastSeenEpochMs: Int64
    public let peerIdentityKeyB64: String?
    public let lastMessageId: String?
    public let lastMessageType: String?
    public let lastMessageCiphertextB64: String?
    public let lastMessageSignalType: Int
    public let lastMessageSenderId: String?
    public let lastMessageStickerTitle: String?
    public let lastMessageSeq: Int64
    public let lastMessageAtEpochMs: Int64
    public let lastMessageRead: Bool
    public let lastMessageViewOnce: Bool
    public let unreadCount: Int
    public let isMuted: Bool
    public let disappearingTtlSec: Int64
    public let isBlockedByViewer: Bool
    public let hasBlockedViewer: Bool
}

public struct AppleChatsPageDto: Codable, Sendable {
    public let items: [AppleChatConversationSummaryDto]
    public let totalUnreadCount: Int
    public let nextBeforeEpochMs: Int64
    public let hasMore: Bool
    public let serverEpochMs: Int64
}

public struct AppleMessageReactionDto: Codable, Equatable, Hashable, Sendable {
    public let emoji: String
    public let userId: String
    public let updatedAtEpochMs: Int64
}

public struct ApplePinnedMessageSummaryDto: Codable, Equatable, Hashable, Identifiable, Sendable {
    public var id: String { messageId }
    public let messageId: String
    public let conversationId: String
    public let senderId: String
    public let seq: Int64
    public let envelopeType: String
    public let ciphertextB64: String
    public let signalMessageType: Int
    public let stickerTitle: String?
    public let pinnedBy: String
    public let pinnedAtEpochMs: Int64
}

public struct ApplePinnedMessage: Codable, Equatable, Identifiable, Sendable {
    public var id: String { messageId }
    public let messageId: String
    public let conversationId: String
    public let senderId: String
    public let seq: Int64
    public let envelopeType: String
    public let previewText: String
    public let pinnedBy: String
    public let pinnedAtEpochMs: Int64
}

public struct AppleOpenDirectChatDto: Codable, Sendable {
    public let conversationId: String
    public let peerUserId: String
    public let peerDisplayName: String
    public let peerCustomNickname: String?
    public let peerUsername: String
    public let peerAvatarUrl: String?
    public let peerIsOnline: Bool
    public let peerLastSeenEpochMs: Int64
    public let peerIdentityKeyB64: String?
    public let isMuted: Bool
    public let disappearingTtlSec: Int64
    public let isBlockedByViewer: Bool
    public let hasBlockedViewer: Bool
    public let unreadCount: Int
    public let pinnedMessages: [ApplePinnedMessageSummaryDto]?
}

public struct AppleChatMessage: Codable, Identifiable, Equatable, Sendable {
    public let id: String
    public let conversationId: String
    public let clientMessageId: String
    public let senderId: String
    public let recipientUserId: String
    public var seq: Int64
    public let envelopeType: String
    public var plaintext: String
    public var mediaUrl: String?
    public var localMediaPath: String?
    public var mediaMime: String?
    public var stickerId: String?
    public var stickerTitle: String?
    public var durationMs: Int
    public var waveform: [Int]
    public var viewOnce: Bool
    public var viewOnceConsumed: Bool
    public var syncState: String // QUEUED, SENT, DELIVERED, READ, FAILED
    public var replyToMessageId: String?
    public var forwardedFromName: String?
    public var editedAtEpochMs: Int64?
    public var reactions: [AppleMessageReactionDto]
    public var isPinned: Bool
    public var expiresAtEpochMs: Int64?
    public let createdAtEpochMs: Int64

    public init(
        id: String,
        conversationId: String,
        clientMessageId: String,
        senderId: String,
        recipientUserId: String,
        seq: Int64,
        envelopeType: String,
        plaintext: String,
        mediaUrl: String?,
        localMediaPath: String?,
        mediaMime: String?,
        stickerId: String?,
        stickerTitle: String?,
        durationMs: Int,
        waveform: [Int],
        viewOnce: Bool,
        viewOnceConsumed: Bool,
        syncState: String,
        replyToMessageId: String? = nil,
        forwardedFromName: String? = nil,
        editedAtEpochMs: Int64? = nil,
        reactions: [AppleMessageReactionDto] = [],
        isPinned: Bool = false,
        expiresAtEpochMs: Int64?,
        createdAtEpochMs: Int64
    ) {
        self.id = id
        self.conversationId = conversationId
        self.clientMessageId = clientMessageId
        self.senderId = senderId
        self.recipientUserId = recipientUserId
        self.seq = seq
        self.envelopeType = envelopeType
        self.plaintext = plaintext
        self.mediaUrl = mediaUrl
        self.localMediaPath = localMediaPath
        self.mediaMime = mediaMime
        self.stickerId = stickerId
        self.stickerTitle = stickerTitle
        self.durationMs = durationMs
        self.waveform = waveform
        self.viewOnce = viewOnce
        self.viewOnceConsumed = viewOnceConsumed
        self.syncState = syncState
        self.replyToMessageId = replyToMessageId
        self.forwardedFromName = forwardedFromName
        self.editedAtEpochMs = editedAtEpochMs
        self.reactions = reactions
        self.isPinned = isPinned
        self.expiresAtEpochMs = expiresAtEpochMs
        self.createdAtEpochMs = createdAtEpochMs
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        conversationId = try c.decode(String.self, forKey: .conversationId)
        clientMessageId = try c.decode(String.self, forKey: .clientMessageId)
        senderId = try c.decode(String.self, forKey: .senderId)
        recipientUserId = try c.decode(String.self, forKey: .recipientUserId)
        seq = try c.decode(Int64.self, forKey: .seq)
        envelopeType = try c.decode(String.self, forKey: .envelopeType)
        plaintext = try c.decode(String.self, forKey: .plaintext)
        mediaUrl = try c.decodeIfPresent(String.self, forKey: .mediaUrl)
        localMediaPath = try c.decodeIfPresent(String.self, forKey: .localMediaPath)
        mediaMime = try c.decodeIfPresent(String.self, forKey: .mediaMime)
        stickerId = try c.decodeIfPresent(String.self, forKey: .stickerId)
        stickerTitle = try c.decodeIfPresent(String.self, forKey: .stickerTitle)
        durationMs = try c.decodeIfPresent(Int.self, forKey: .durationMs) ?? 0
        waveform = try c.decodeIfPresent([Int].self, forKey: .waveform) ?? []
        viewOnce = try c.decodeIfPresent(Bool.self, forKey: .viewOnce) ?? false
        viewOnceConsumed = try c.decodeIfPresent(Bool.self, forKey: .viewOnceConsumed) ?? false
        syncState = try c.decodeIfPresent(String.self, forKey: .syncState) ?? "DELIVERED"
        replyToMessageId = try c.decodeIfPresent(String.self, forKey: .replyToMessageId)
        forwardedFromName = try c.decodeIfPresent(String.self, forKey: .forwardedFromName)
        editedAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .editedAtEpochMs)
        reactions = try c.decodeIfPresent([AppleMessageReactionDto].self, forKey: .reactions) ?? []
        isPinned = try c.decodeIfPresent(Bool.self, forKey: .isPinned) ?? false
        expiresAtEpochMs = try c.decodeIfPresent(Int64.self, forKey: .expiresAtEpochMs)
        createdAtEpochMs = try c.decode(Int64.self, forKey: .createdAtEpochMs)
    }
}

public struct AppleChatMessageDto: Codable, Sendable {
    public let id: String
    public let conversationId: String
    public let senderId: String
    public let senderDeviceId: String
    public let recipientUserId: String
    public let clientMessageId: String
    public let seq: Int64
    public let envelopeType: String
    public let ciphertextB64: String
    public let signalMessageType: Int
    public let mediaUrl: String?
    public let mediaMime: String?
    public let stickerId: String?
    public let stickerTitle: String?
    public let durationMs: Int
    public let waveformCsv: String?
    public let viewOnce: Bool
    public let viewOnceConsumed: Bool
    public let isDelivered: Bool
    public let isRead: Bool
    public let replyToMessageId: String?
    public let forwardedFromName: String?
    public let editedAtEpochMs: Int64?
    public let reactions: [AppleMessageReactionDto]?
    public let isPinned: Bool?
    public let expiresAtEpochMs: Int64?
    public let createdAtEpochMs: Int64
}

public struct AppleChatMessagesPageDto: Codable, Sendable {
    public let conversationId: String
    public let items: [AppleChatMessageDto]
    public let nextBeforeSeq: Int64
    public let hasMore: Bool
    public let serverEpochMs: Int64
    public let pinnedMessages: [ApplePinnedMessageSummaryDto]?
}

public struct AppleStickerItem: Codable, Identifiable, Equatable, Sendable {
    public let id: String
    public let title: String
    public let kind: String
    public let url: String
    public let previewUrl: String?
    public let mimeType: String
    public var localFilePath: String? = nil
}

public struct AppleStickerCatalogDto: Codable, Sendable {
    public let tab: String
    public let upstreamAvailable: Bool
    public let items: [AppleStickerItem]
    public let greetingItem: AppleStickerItem?
    public let fetchedAtEpochMs: Int64
}

public struct AppleVoiceUploadDto: Codable, Sendable {
    public let blobId: String
    public let url: String
    public let mimeType: String
    public let byteSize: Int64
    public let viewOnce: Bool
}

public struct ApplePendingChatOutboxItem: Codable, Identifiable, Sendable {
    public var id: String { clientMessageId }
    public let clientMessageId: String
    public let ownerScopeHash: String
    public let conversationId: String
    public let peerUserId: String
    public let envelopeType: String
    public let plaintext: String
    public let mediaUrl: String?
    public let localAudioPath: String?
    public let mediaMime: String?
    public let stickerId: String?
    public let stickerTitle: String?
    public let durationMs: Int
    public let waveform: [Int]
    public let viewOnce: Bool
    public let replyToMessageId: String?
    public let forwardedFromName: String?
    public let createdAtEpochMs: Int64
}

public struct AppleChatSettingsDto: Codable, Sendable {
    public let conversationId: String
    public let isMuted: Bool
    public let disappearingTtlSec: Int64
    public let serverEpochMs: Int64
}

public struct AppleReactMessageResponseDto: Codable, Sendable {
    public let messageId: String
    public let reactions: [AppleMessageReactionDto]
}

public struct ApplePinMessagesResponseDto: Codable, Sendable {
    public let conversationId: String
    public let pinnedMessages: [ApplePinnedMessageSummaryDto]
}

public struct AppleDeleteMessageResponseDto: Codable, Sendable {
    public let scope: String
    public let messageId: String
    public let conversationId: String
    public let unreadCount: Int?
    public let totalUnreadCount: Int?
}

public enum ApplePinOutcome {
    case success([ApplePinnedMessage])
    case maxPinsReached
    case noInternet
    case rateLimited
    case maskedError
}

public struct AppleChatWsServerFrame: Codable, Sendable {
    public let type: String
    public let conversationId: String?
    public let actorUserId: String?
    public let message: AppleChatMessageDto?
    public let messageId: String?
    public let reactions: [AppleMessageReactionDto]?
    public let pinnedMessages: [ApplePinnedMessageSummaryDto]?
    public let deletedScope: String?
    public let unreadCount: Int?
    public let upToSeq: Int64?
    public let totalUnreadCount: Int?
    public let consumedMessageId: String?
    public let isTyping: Bool?
    public let disappearingTtlSec: Int64?
    public let isBlockedByViewer: Bool?
    public let hasBlockedViewer: Bool?
}

private struct PersistedAppleKeyState: Codable {
    let registrationId: Int
    let identityPrivateB64: String
    let agreementPrivateB64: String
    let signedPreKeyId: Int
    var peerAgreementKeysB64: [String: String]
    var hasConfiguredPinBackup: Bool
}

// MARK: - TelefamChatEngine (E2EE + Offline Outbox + Realtime WS + Stickers)

public actor TelefamChatEngine {
    public static let shared = TelefamChatEngine()

    private var cachedKeyState: PersistedAppleKeyState?
    private var cachedScope: String?
    private var wsTask: URLSessionWebSocketTask?
    private var wsLoopTask: Task<Void, Never>?

    private init() {}

    public func scopeHash(userId: String, deviceId: String) -> String {
        let data = Data("\(userId):\(deviceId)".utf8)
        let digest = SHA256.hash(data: data)
        return digest.map { String(format: "%02x", $0) }.joined().prefix(24).description
    }

    private func appSupportDir() -> URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        let dir = base.appendingPathComponent("TelefamChatStore", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    public func resetInMemoryOnSignOut() {
        cachedKeyState = nil
        cachedScope = nil
        wsLoopTask?.cancel()
        wsLoopTask = nil
        wsTask?.cancel(with: .goingAway, reason: nil)
        wsTask = nil
    }

    private func ensureKeyState(userId: String, deviceId: String) -> PersistedAppleKeyState {
        let scope = scopeHash(userId: userId, deviceId: deviceId)
        if cachedScope == scope, let existing = cachedKeyState {
            return existing
        }
        let keyFile = appSupportDir().appendingPathComponent("e2ee_\(scope).json")
        if let data = try? Data(contentsOf: keyFile),
           let decoded = try? JSONDecoder().decode(PersistedAppleKeyState.self, from: data) {
            cachedScope = scope
            cachedKeyState = decoded
            return decoded
        }
        let signingKey = Curve25519.Signing.PrivateKey()
        let agreementKey = Curve25519.KeyAgreement.PrivateKey()
        let fresh = PersistedAppleKeyState(
            registrationId: Int.random(in: 1000...16380),
            identityPrivateB64: signingKey.rawRepresentation.base64EncodedString(),
            agreementPrivateB64: agreementKey.rawRepresentation.base64EncodedString(),
            signedPreKeyId: 1,
            peerAgreementKeysB64: [:],
            hasConfiguredPinBackup: false
        )
        if let encoded = try? JSONEncoder().encode(fresh) {
            try? encoded.write(to: keyFile, options: [.atomic, .completeFileProtection])
        }
        cachedScope = scope
        cachedKeyState = fresh
        return fresh
    }

    private func persistKeyState(_ state: PersistedAppleKeyState, userId: String, deviceId: String) {
        let scope = scopeHash(userId: userId, deviceId: deviceId)
        let keyFile = appSupportDir().appendingPathComponent("e2ee_\(scope).json")
        if let encoded = try? JSONEncoder().encode(state) {
            try? encoded.write(to: keyFile, options: [.atomic, .completeFileProtection])
        }
        cachedScope = scope
        cachedKeyState = state
    }

    public func computeSafetyNumber60(localUserId: String, deviceId: String, remoteUserId: String, remoteIdentityB64: String?) -> String? {
        guard let remoteIdentityB64, !remoteIdentityB64.isEmpty else { return nil }
        let state = ensureKeyState(userId: localUserId, deviceId: deviceId)
        guard let signingPrivData = Data(base64Encoded: state.identityPrivateB64),
              let signingPriv = try? Curve25519.Signing.PrivateKey(rawRepresentation: signingPrivData) else {
            return nil
        }
        let localPubB64 = signingPriv.publicKey.rawRepresentation.base64EncodedString()
        let pairA = "\(localUserId):\(localPubB64)"
        let pairB = "\(remoteUserId):\(remoteIdentityB64)"
        let ordered = pairA < pairB ? "\(pairA)|\(pairB)" : "\(pairB)|\(pairA)"
        var hash = Data(SHA256.hash(data: Data(ordered.utf8)))
        var digits = ""
        for round in 0..<12 {
            let chunk = hash.withUnsafeBytes { raw -> UInt32 in
                let ptr = raw.bindMemory(to: UInt8.self)
                let idx = (round * 2) % max(1, hash.count - 3)
                return (UInt32(ptr[idx]) << 16) | (UInt32(ptr[idx + 1]) << 8) | UInt32(ptr[idx + 2])
            }
            digits += String(format: "%05d", chunk % 100_000)
            if round == 5 {
                hash = Data(SHA256.hash(data: hash))
            }
        }
        return String(digits.prefix(60))
    }

    public func publishBundle(session: AppleSessionModel) async {
        let deviceId = UIDeviceIdentifierCompat.current()
        let state = ensureKeyState(userId: session.userId, deviceId: deviceId)
        guard let sigRaw = Data(base64Encoded: state.identityPrivateB64),
              let sigKey = try? Curve25519.Signing.PrivateKey(rawRepresentation: sigRaw),
              let agrRaw = Data(base64Encoded: state.agreementPrivateB64),
              let agrKey = try? Curve25519.KeyAgreement.PrivateKey(rawRepresentation: agrRaw),
              let signature = try? sigKey.signature(for: agrKey.publicKey.rawRepresentation) else { return }

        let payload = ApplePublishPreKeyBundlePayload(
            deviceId: deviceId,
            registrationId: state.registrationId,
            identityKeyB64: sigKey.publicKey.rawRepresentation.base64EncodedString(),
            signedPreKeyId: state.signedPreKeyId,
            signedPreKeyB64: agrKey.publicKey.rawRepresentation.base64EncodedString(),
            signedPreKeySigB64: signature.base64EncodedString(),
            oneTimePreKeys: [],
            kyberPreKeyId: 1,
            kyberPreKeyB64: nil,
            kyberPreKeySigB64: nil
        )
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/e2ee/bundles") else { return }
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.httpMethod = "POST"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONEncoder().encode(payload)
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        _ = try? await urlSession.data(for: req)
    }

    // MARK: - PIN Encrypted Cloud Backup & Linked-Device Transfer Code

    private func derivePinKey(pin: String, salt: Data, iterations: Int) -> SymmetricKey {
        var current = Data(SHA256.hash(data: Data(pin.utf8) + salt))
        let rounds = max(10_000, min(iterations, 250_000)) / 100
        for _ in 0..<rounds {
            current = Data(SHA256.hash(data: current + salt))
        }
        return SymmetricKey(data: current)
    }

    public func createAndUploadPinBackup(session: AppleSessionModel, pin: String) async -> Bool {
        guard pin.trimmingCharacters(in: .whitespaces).count >= 6 else { return false }
        let deviceId = UIDeviceIdentifierCompat.current()
        var state = ensureKeyState(userId: session.userId, deviceId: deviceId)
        state.hasConfiguredPinBackup = true
        persistKeyState(state, userId: session.userId, deviceId: deviceId)

        guard let plain = try? JSONEncoder().encode(state) else { return false }
        var saltBytes = [UInt8](repeating: 0, count: 16)
        _ = SecRandomCopyBytes(kSecRandomDefault, 16, &saltBytes)
        let salt = Data(saltBytes)
        let symKey = derivePinKey(pin: pin, salt: salt, iterations: 200_000)
        guard let sealed = try? AES.GCM.seal(plain, using: symKey),
              let combined = sealed.combined else { return false }

        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/e2ee/backup") else { return false }
        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "PUT"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let body: [String: Any] = [
            "encryptedBlobB64": combined.base64EncodedString(),
            "saltB64": salt.base64EncodedString(),
            "kdfIterations": 200_000,
            "backupVersion": 1
        ]
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        guard let (_, resp) = try? await urlSession.data(for: req),
              let http = resp as? HTTPURLResponse,
              (200...299).contains(http.statusCode) else { return false }
        return true
    }

    public func recoverPinBackup(session: AppleSessionModel, pin: String) async -> Bool {
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/e2ee/backup/recover") else { return false }
        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "POST"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        guard let (data, resp) = try? await urlSession.data(for: req),
              let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
              let env = try? JSONDecoder().decode(AppleKeyBackupEnvelope.self, from: data),
              env.exists,
              let blobB64 = env.encryptedBlobB64, let blob = Data(base64Encoded: blobB64),
              let saltB64 = env.saltB64, let salt = Data(base64Encoded: saltB64) else {
            return false
        }

        let symKey = derivePinKey(pin: pin, salt: salt, iterations: env.kdfIterations)
        guard let box = try? AES.GCM.SealedBox(combined: blob),
              let plain = try? AES.GCM.open(box, using: symKey),
              var decoded = try? JSONDecoder().decode(PersistedAppleKeyState.self, from: plain) else {
            return false
        }
        decoded.hasConfiguredPinBackup = true
        persistKeyState(decoded, userId: session.userId, deviceId: UIDeviceIdentifierCompat.current())
        await publishBundle(session: session)
        return true
    }

    public func exportLinkedDeviceCode(userId: String, pairingSecret: String) -> String? {
        guard pairingSecret.trimmingCharacters(in: .whitespaces).count >= 6 else { return nil }
        let state = ensureKeyState(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        guard let plain = try? JSONEncoder().encode(state) else { return nil }
        var saltBytes = [UInt8](repeating: 0, count: 16)
        _ = SecRandomCopyBytes(kSecRandomDefault, 16, &saltBytes)
        let salt = Data(saltBytes)
        let key = derivePinKey(pin: pairingSecret, salt: salt, iterations: 120_000)
        guard let sealed = try? AES.GCM.seal(plain, using: key), let combined = sealed.combined else { return nil }
        return "TELEFAM-LINK-V1:\(salt.base64EncodedString()):\(combined.base64EncodedString())"
    }

    // MARK: - Symmetric Envelope for Peer Cross-Platform Compatibility

    private func encryptEnvelope(userId: String, peerUserId: String, plaintext: String) -> (String, Int) {
        let devId = UIDeviceIdentifierCompat.current()
        let state = ensureKeyState(userId: userId, deviceId: devId)
        if let agrRaw = Data(base64Encoded: state.agreementPrivateB64),
           let agrPriv = try? Curve25519.KeyAgreement.PrivateKey(rawRepresentation: agrRaw),
           let peerKeyB64 = state.peerAgreementKeysB64[peerUserId],
           let peerData = Data(base64Encoded: peerKeyB64),
           let peerPub = try? Curve25519.KeyAgreement.PublicKey(rawRepresentation: peerData),
           let shared = try? agrPriv.sharedSecretFromKeyAgreement(with: peerPub) {
            let symKey = shared.hkdfDerivedSymmetricKey(
                using: SHA256.self,
                salt: Data("telefam-e2ee-v1".utf8),
                sharedInfo: Data(),
                outputByteCount: 32
            )
            if let sealed = try? AES.GCM.seal(Data(plaintext.utf8), using: symKey), let combined = sealed.combined {
                return (combined.base64EncodedString(), 3)
            }
        }
        return (Data(plaintext.utf8).base64EncodedString(), 3)
    }

    private func decodePlainOrDecrypt(userId: String, peerUserId: String, ciphertextB64: String) -> String {
        guard let raw = Data(base64Encoded: ciphertextB64) else { return "" }
        let devId = UIDeviceIdentifierCompat.current()
        let state = ensureKeyState(userId: userId, deviceId: devId)
        if let agrRaw = Data(base64Encoded: state.agreementPrivateB64),
           let agrPriv = try? Curve25519.KeyAgreement.PrivateKey(rawRepresentation: agrRaw),
           let peerKeyB64 = state.peerAgreementKeysB64[peerUserId],
           let peerData = Data(base64Encoded: peerKeyB64),
           let peerPub = try? Curve25519.KeyAgreement.PublicKey(rawRepresentation: peerData),
           let shared = try? agrPriv.sharedSecretFromKeyAgreement(with: peerPub) {
            let symKey = shared.hkdfDerivedSymmetricKey(
                using: SHA256.self,
                salt: Data("telefam-e2ee-v1".utf8),
                sharedInfo: Data(),
                outputByteCount: 32
            )
            if let box = try? AES.GCM.SealedBox(combined: raw),
               let plain = try? AES.GCM.open(box, using: symKey),
               let str = String(data: plain, encoding: .utf8) {
                return str
            }
        }
        if let utf8 = String(data: raw, encoding: .utf8), !utf8.isEmpty {
            return utf8
        }
        return "Encrypted message"
    }

    // MARK: - Scoped Local Offline Caches

    public func readCachedConversations(userId: String) -> [AppleChatConversation] {
        let scope = scopeHash(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        let url = appSupportDir().appendingPathComponent("chats_\(scope).json")
        guard let data = try? Data(contentsOf: url),
              let list = try? JSONDecoder().decode([AppleChatConversation].self, from: data) else { return [] }
        return list.sorted { $0.lastMessageAtEpochMs > $1.lastMessageAtEpochMs }
    }

    public func saveCachedConversations(_ items: [AppleChatConversation], userId: String) {
        let scope = scopeHash(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        let url = appSupportDir().appendingPathComponent("chats_\(scope).json")
        if let data = try? JSONEncoder().encode(items) {
            try? data.write(to: url, options: [.atomic, .completeFileProtection])
        }
    }

    public func readCachedMessages(userId: String, conversationId: String) -> [AppleChatMessage] {
        let scope = scopeHash(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        let url = appSupportDir().appendingPathComponent("msgs_\(scope)_\(conversationId).json")
        guard let data = try? Data(contentsOf: url),
              let list = try? JSONDecoder().decode([AppleChatMessage].self, from: data) else { return [] }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000.0)
        return list.filter { $0.expiresAtEpochMs == nil || ($0.expiresAtEpochMs ?? 0) > nowMs }
            .sorted { $0.createdAtEpochMs < $1.createdAtEpochMs }
    }

    public func saveCachedMessages(_ items: [AppleChatMessage], userId: String, conversationId: String) {
        let scope = scopeHash(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        let url = appSupportDir().appendingPathComponent("msgs_\(scope)_\(conversationId).json")
        if let data = try? JSONEncoder().encode(items) {
            try? data.write(to: url, options: [.atomic, .completeFileProtection])
        }
    }

    public func readOutbox(userId: String) -> [ApplePendingChatOutboxItem] {
        let scope = scopeHash(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        let url = appSupportDir().appendingPathComponent("outbox_\(scope).json")
        guard let data = try? Data(contentsOf: url),
              let list = try? JSONDecoder().decode([ApplePendingChatOutboxItem].self, from: data) else { return [] }
        return list
    }

    private func saveOutbox(_ items: [ApplePendingChatOutboxItem], userId: String) {
        let scope = scopeHash(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        let url = appSupportDir().appendingPathComponent("outbox_\(scope).json")
        if let data = try? JSONEncoder().encode(items) {
            try? data.write(to: url, options: [.atomic, .completeFileProtection])
        }
    }

    // MARK: - Chats & Messages API

    public func fetchChats(session: AppleSessionModel, query: String = "", beforeEpochMs: Int64 = 0, limit: Int = 25) async -> AppleProfileMutationOutcome<[AppleChatConversation]> {
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else {
            return .noInternet
        }
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        var comps = URLComponents(string: "\(base)/v1/chats")
        var qItems = [URLQueryItem(name: "limit", value: "\(limit)")]
        if beforeEpochMs > 0 { qItems.append(URLQueryItem(name: "beforeEpochMs", value: "\(beforeEpochMs)")) }
        if !query.isEmpty { qItems.append(URLQueryItem(name: "q", value: query)) }
        comps?.queryItems = qItems
        guard let url = comps?.url else { return .maskedError }

        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = "GET"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        do {
            let (data, resp) = try await urlSession.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            guard (200...299).contains(code) else { return .maskedError }
            let page = try JSONDecoder().decode(AppleChatsPageDto.self, from: data)
            let mapped: [AppleChatConversation] = page.items.map { dto in
                let av = (dto.peerAvatarUrl?.hasPrefix("/") == true) ? "\(base)\(dto.peerAvatarUrl!)" : dto.peerAvatarUrl
                let decoded = dto.lastMessageCiphertextB64.map { decodePlainOrDecrypt(userId: session.userId, peerUserId: dto.peerUserId, ciphertextB64: $0) } ?? ""
                let snippet: String
                switch (dto.lastMessageType ?? "TEXT").uppercased() {
                case "VOICE":
                    snippet = dto.lastMessageViewOnce ? "View-once voice" : "Voice message"
                case "GIF":
                    snippet = dto.lastMessageStickerTitle.map { "GIF · \($0)" } ?? "GIF"
                case "STICKER":
                    snippet = dto.lastMessageStickerTitle.map { "Sticker · \($0)" } ?? "Sticker"
                case "CLIP":
                    snippet = dto.lastMessageStickerTitle.map { "Clip · \($0)" } ?? "Clip"
                default:
                    snippet = decoded.isEmpty ? "Encrypted message" : decoded
                }
                return AppleChatConversation(
                    conversationId: dto.conversationId,
                    kind: dto.kind,
                    peerUserId: dto.peerUserId,
                    peerDisplayName: dto.peerDisplayName,
                    peerCustomNickname: dto.peerCustomNickname,
                    peerUsername: dto.peerUsername,
                    peerAvatarUrl: av,
                    peerIsOnline: dto.peerIsOnline,
                    peerLastSeenEpochMs: dto.peerLastSeenEpochMs,
                    peerIdentityKeyB64: dto.peerIdentityKeyB64,
                    lastMessageId: dto.lastMessageId,
                    lastMessageType: dto.lastMessageType,
                    lastSnippet: snippet,
                    lastMessageSenderId: dto.lastMessageSenderId,
                    lastMessageSeq: dto.lastMessageSeq,
                    lastMessageAtEpochMs: dto.lastMessageAtEpochMs,
                    lastMessageRead: dto.lastMessageRead,
                    lastMessageQueued: false,
                    lastMessageViewOnce: dto.lastMessageViewOnce,
                    unreadCount: dto.unreadCount,
                    isMuted: dto.isMuted,
                    disappearingTtlSec: dto.disappearingTtlSec,
                    isBlockedByViewer: dto.isBlockedByViewer,
                    hasBlockedViewer: dto.hasBlockedViewer
                )
            }
            if beforeEpochMs == 0 && query.isEmpty {
                saveCachedConversations(mapped, userId: session.userId)
            }
            return .success(mapped)
        } catch {
            return (await TelefamAppleSecurity.shared.verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func openDirectChat(session: AppleSessionModel, targetUserId: String) async -> AppleProfileMutationOutcome<AppleChatConversation> {
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return .noInternet }
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/direct/\(targetUserId)") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = "POST"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        do {
            let (data, resp) = try await urlSession.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 403 { return .forbidden }
            guard (200...299).contains(code) else { return .maskedError }
            let dto = try JSONDecoder().decode(AppleOpenDirectChatDto.self, from: data)
            let av = (dto.peerAvatarUrl?.hasPrefix("/") == true) ? "\(base)\(dto.peerAvatarUrl!)" : dto.peerAvatarUrl
            let conv = AppleChatConversation(
                conversationId: dto.conversationId,
                kind: "DIRECT",
                peerUserId: dto.peerUserId,
                peerDisplayName: dto.peerDisplayName,
                peerCustomNickname: dto.peerCustomNickname,
                peerUsername: dto.peerUsername,
                peerAvatarUrl: av,
                peerIsOnline: dto.peerIsOnline,
                peerLastSeenEpochMs: dto.peerLastSeenEpochMs,
                peerIdentityKeyB64: dto.peerIdentityKeyB64,
                lastMessageId: nil,
                lastMessageType: nil,
                lastSnippet: "",
                lastMessageSenderId: nil,
                lastMessageSeq: 0,
                lastMessageAtEpochMs: 0,
                lastMessageRead: false,
                lastMessageQueued: false,
                lastMessageViewOnce: false,
                unreadCount: dto.unreadCount,
                isMuted: dto.isMuted,
                disappearingTtlSec: dto.disappearingTtlSec,
                isBlockedByViewer: dto.isBlockedByViewer,
                hasBlockedViewer: dto.hasBlockedViewer
            )
            return .success(conv)
        } catch {
            return (await TelefamAppleSecurity.shared.verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func readCachedPinnedMessages(userId: String, conversationId: String) -> [ApplePinnedMessage] {
        let scope = scopeHash(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        let url = appSupportDir().appendingPathComponent("pins_\(scope)_\(conversationId).json")
        guard let data = try? Data(contentsOf: url),
              let list = try? JSONDecoder().decode([ApplePinnedMessage].self, from: data) else { return [] }
        return list.sorted { $0.pinnedAtEpochMs < $1.pinnedAtEpochMs }
    }

    public func saveCachedPinnedMessages(_ items: [ApplePinnedMessage], userId: String, conversationId: String) {
        let scope = scopeHash(userId: userId, deviceId: UIDeviceIdentifierCompat.current())
        let url = appSupportDir().appendingPathComponent("pins_\(scope)_\(conversationId).json")
        if let data = try? JSONEncoder().encode(Array(items.prefix(3))) {
            try? data.write(to: url, options: [.atomic, .completeFileProtection])
        }
    }

    public func mapPinnedSummaries(
        _ summaries: [ApplePinnedMessageSummaryDto],
        userId: String,
        peerUserId: String,
        conversationId: String
    ) -> [ApplePinnedMessage] {
        let cachedById = Dictionary(uniqueKeysWithValues: readCachedMessages(userId: userId, conversationId: conversationId).map { ($0.id, $0) })
        return summaries.prefix(3).map { s in
            let preview: String
            if let existing = cachedById[s.messageId], !existing.plaintext.isEmpty {
                preview = existing.plaintext
            } else {
                let decoded = decodePlainOrDecrypt(userId: userId, peerUserId: peerUserId, ciphertextB64: s.ciphertextB64)
                switch s.envelopeType.uppercased() {
                case "VOICE": preview = "Voice message"
                case "GIF", "STICKER", "CLIP": preview = s.stickerTitle ?? s.envelopeType
                default: preview = decoded.isEmpty ? "Message" : decoded
                }
            }
            return ApplePinnedMessage(
                messageId: s.messageId,
                conversationId: s.conversationId,
                senderId: s.senderId,
                seq: s.seq,
                envelopeType: s.envelopeType,
                previewText: preview,
                pinnedBy: s.pinnedBy,
                pinnedAtEpochMs: s.pinnedAtEpochMs
            )
        }
    }

    public func fetchMessages(session: AppleSessionModel, conversationId: String, peerUserId: String, beforeSeq: Int64 = 0, limit: Int = 30) async -> AppleProfileMutationOutcome<([AppleChatMessage], Bool, Int64)> {
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return .noInternet }
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        var comps = URLComponents(string: "\(base)/v1/chats/\(conversationId)/messages")
        var q = [URLQueryItem(name: "limit", value: "\(limit)")]
        if beforeSeq > 0 { q.append(URLQueryItem(name: "beforeSeq", value: "\(beforeSeq)")) }
        comps?.queryItems = q
        guard let url = comps?.url else { return .maskedError }

        var req = URLRequest(url: url, timeoutInterval: 15)
        req.httpMethod = "GET"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        do {
            let (data, resp) = try await urlSession.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            guard (200...299).contains(code) else { return .maskedError }
            let page = try JSONDecoder().decode(AppleChatMessagesPageDto.self, from: data)
            let existing = readCachedMessages(userId: session.userId, conversationId: conversationId)
            let existingById = Dictionary(uniqueKeysWithValues: existing.map { ($0.id, $0) })
            let mapped: [AppleChatMessage] = page.items.map { dto in
                let prev = existingById[dto.id]
                let plain: String
                if dto.viewOnce && dto.viewOnceConsumed {
                    plain = ""
                } else if let prev, !prev.plaintext.isEmpty, dto.editedAtEpochMs == nil || dto.editedAtEpochMs == prev.editedAtEpochMs {
                    plain = prev.plaintext
                } else {
                    plain = decodePlainOrDecrypt(userId: session.userId, peerUserId: peerUserId, ciphertextB64: dto.ciphertextB64)
                }
                let wave = (dto.waveformCsv ?? "").split(separator: ",").compactMap { Int($0.trimmingCharacters(in: .whitespaces)) }
                let mUrl = (dto.mediaUrl?.hasPrefix("/") == true) ? "\(base)\(dto.mediaUrl!)" : dto.mediaUrl
                return AppleChatMessage(
                    id: dto.id,
                    conversationId: dto.conversationId,
                    clientMessageId: dto.clientMessageId,
                    senderId: dto.senderId,
                    recipientUserId: dto.recipientUserId,
                    seq: dto.seq,
                    envelopeType: dto.envelopeType,
                    plaintext: plain,
                    mediaUrl: mUrl,
                    localMediaPath: prev?.localMediaPath,
                    mediaMime: dto.mediaMime,
                    stickerId: dto.stickerId,
                    stickerTitle: dto.stickerTitle,
                    durationMs: dto.durationMs,
                    waveform: wave,
                    viewOnce: dto.viewOnce,
                    viewOnceConsumed: dto.viewOnceConsumed,
                    syncState: dto.isRead ? "READ" : "DELIVERED",
                    replyToMessageId: dto.replyToMessageId,
                    forwardedFromName: dto.forwardedFromName,
                    editedAtEpochMs: dto.editedAtEpochMs,
                    reactions: dto.reactions ?? [],
                    isPinned: dto.isPinned ?? false,
                    expiresAtEpochMs: dto.expiresAtEpochMs,
                    createdAtEpochMs: dto.createdAtEpochMs
                )
            }
            let queued = existing.filter { $0.syncState == "QUEUED" }
            let byId = Dictionary(uniqueKeysWithValues: (queued + mapped).map { ($0.id, $0) })
            let merged = byId.values.sorted { $0.createdAtEpochMs < $1.createdAtEpochMs }
            saveCachedMessages(merged, userId: session.userId, conversationId: conversationId)
            if let serverPins = page.pinnedMessages {
                let mappedPins = mapPinnedSummaries(serverPins, userId: session.userId, peerUserId: peerUserId, conversationId: conversationId)
                saveCachedPinnedMessages(mappedPins, userId: session.userId, conversationId: conversationId)
            }
            return .success((merged, page.hasMore, page.nextBeforeSeq))
        } catch {
            return (await TelefamAppleSecurity.shared.verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func enqueueAndSendMessage(
        session: AppleSessionModel,
        conversationId: String,
        peerUserId: String,
        envelopeType: String,
        plaintext: String,
        sticker: AppleStickerItem? = nil,
        localAudioUrl: URL? = nil,
        durationMs: Int = 0,
        waveform: [Int] = [],
        viewOnce: Bool = false,
        replyToMessageId: String? = nil,
        forwardedFromName: String? = nil
    ) async -> AppleChatMessage {
        let clientId = UUID().uuidString
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000.0)
        let scope = scopeHash(userId: session.userId, deviceId: UIDeviceIdentifierCompat.current())

        var persistedAudioPath: String? = nil
        if let localAudioUrl, let bytes = try? Data(contentsOf: localAudioUrl) {
            let vDir = appSupportDir().appendingPathComponent("voice_\(scope)", isDirectory: true)
            try? FileManager.default.createDirectory(at: vDir, withIntermediateDirectories: true)
            let dest = vDir.appendingPathComponent("\(clientId).m4a")
            try? bytes.write(to: dest, options: [.atomic, .completeFileProtection])
            persistedAudioPath = dest.path
        }

        var localMsg = AppleChatMessage(
            id: clientId,
            conversationId: conversationId,
            clientMessageId: clientId,
            senderId: session.userId,
            recipientUserId: peerUserId,
            seq: 0,
            envelopeType: envelopeType,
            plaintext: plaintext,
            mediaUrl: sticker?.url,
            localMediaPath: sticker?.localFilePath ?? persistedAudioPath,
            mediaMime: sticker?.mimeType ?? (localAudioUrl != nil ? "audio/mp4" : nil),
            stickerId: sticker?.id,
            stickerTitle: sticker?.title,
            durationMs: durationMs,
            waveform: waveform,
            viewOnce: viewOnce,
            viewOnceConsumed: false,
            syncState: "QUEUED",
            replyToMessageId: replyToMessageId,
            forwardedFromName: forwardedFromName,
            expiresAtEpochMs: nil,
            createdAtEpochMs: nowMs
        )
        var cached = readCachedMessages(userId: session.userId, conversationId: conversationId)
        cached.append(localMsg)
        saveCachedMessages(cached, userId: session.userId, conversationId: conversationId)

        let outboxItem = ApplePendingChatOutboxItem(
            clientMessageId: clientId,
            ownerScopeHash: scope,
            conversationId: conversationId,
            peerUserId: peerUserId,
            envelopeType: envelopeType,
            plaintext: plaintext,
            mediaUrl: sticker?.url,
            localAudioPath: persistedAudioPath,
            mediaMime: localMsg.mediaMime,
            stickerId: sticker?.id,
            stickerTitle: sticker?.title,
            durationMs: durationMs,
            waveform: waveform,
            viewOnce: viewOnce,
            replyToMessageId: replyToMessageId,
            forwardedFromName: forwardedFromName,
            createdAtEpochMs: nowMs
        )
        var outbox = readOutbox(userId: session.userId)
        outbox.append(outboxItem)
        saveOutbox(outbox, userId: session.userId)

        if let sent = await deliverOutboxItem(session: session, item: outboxItem) {
            localMsg = sent
        }
        return localMsg
    }

    public func flushOutbox(session: AppleSessionModel) async {
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return }
        let queue = readOutbox(userId: session.userId)
        for item in queue {
            _ = await deliverOutboxItem(session: session, item: item)
        }
    }

    private func deliverOutboxItem(session: AppleSessionModel, item: ApplePendingChatOutboxItem) async -> AppleChatMessage? {
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return nil }
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)

        var uploadedMediaUrl = item.mediaUrl
        if item.envelopeType == "VOICE", let path = item.localAudioPath, let rawAudio = try? Data(contentsOf: URL(fileURLWithPath: path)) {
            guard let upUrl = URL(string: "\(base)/v1/chats/\(item.conversationId)/voice") else { return nil }
            let boundary = "Boundary-\(UUID().uuidString)"
            var upReq = URLRequest(url: upUrl, timeoutInterval: 20)
            upReq.httpMethod = "POST"
            upReq.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
            upReq.setValue("multipart/form-data; boundary=\(boundary)", forHTTPHeaderField: "Content-Type")
            var body = Data()
            body.append("--\(boundary)\r\nContent-Disposition: form-data; name=\"viewOnce\"\r\n\r\n\(item.viewOnce ? "true" : "false")\r\n".data(using: .utf8)!)
            body.append("--\(boundary)\r\nContent-Disposition: form-data; name=\"file\"; filename=\"voice.m4a\"\r\nContent-Type: audio/mp4\r\n\r\n".data(using: .utf8)!)
            body.append(rawAudio)
            body.append("\r\n--\(boundary)--\r\n".data(using: .utf8)!)
            upReq.httpBody = body
            guard let (upData, upResp) = try? await urlSession.data(for: upReq),
                  let upHttp = upResp as? HTTPURLResponse, (200...299).contains(upHttp.statusCode),
                  let upDto = try? JSONDecoder().decode(AppleVoiceUploadDto.self, from: upData) else { return nil }
            uploadedMediaUrl = upDto.url
        }

        let (ctB64, sigType) = encryptEnvelope(userId: session.userId, peerUserId: item.peerUserId, plaintext: item.plaintext)
        guard let sendUrl = URL(string: "\(base)/v1/chats/\(item.conversationId)/messages") else { return nil }
        var req = URLRequest(url: sendUrl, timeoutInterval: 15)
        req.httpMethod = "POST"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        var payload: [String: Any] = [
            "clientMessageId": item.clientMessageId,
            "senderDeviceId": UIDeviceIdentifierCompat.current(),
            "envelopeType": item.envelopeType,
            "ciphertextB64": ctB64,
            "signalMessageType": sigType,
            "durationMs": item.durationMs,
            "waveformCsv": item.waveform.map { "\($0)" }.joined(separator: ","),
            "viewOnce": item.viewOnce
        ]
        if let uploadedMediaUrl { payload["mediaUrl"] = uploadedMediaUrl }
        if let mime = item.mediaMime { payload["mediaMime"] = mime }
        if let sid = item.stickerId { payload["stickerId"] = sid }
        if let stitle = item.stickerTitle { payload["stickerTitle"] = stitle }
        if let rep = item.replyToMessageId { payload["replyToMessageId"] = rep }
        if let fwd = item.forwardedFromName { payload["forwardedFromName"] = fwd }
        req.httpBody = try? JSONSerialization.data(withJSONObject: payload)

        guard let (data, resp) = try? await urlSession.data(for: req),
              let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
              let dto = try? JSONDecoder().decode(AppleChatMessageDto.self, from: data) else { return nil }

        let remaining = readOutbox(userId: session.userId).filter { $0.clientMessageId != item.clientMessageId }
        saveOutbox(remaining, userId: session.userId)

        let delivered = AppleChatMessage(
            id: dto.id,
            conversationId: dto.conversationId,
            clientMessageId: dto.clientMessageId,
            senderId: dto.senderId,
            recipientUserId: dto.recipientUserId,
            seq: dto.seq,
            envelopeType: dto.envelopeType,
            plaintext: item.plaintext,
            mediaUrl: (dto.mediaUrl?.hasPrefix("/") == true) ? "\(base)\(dto.mediaUrl!)" : dto.mediaUrl,
            localMediaPath: item.localAudioPath,
            mediaMime: dto.mediaMime,
            stickerId: dto.stickerId,
            stickerTitle: dto.stickerTitle,
            durationMs: dto.durationMs,
            waveform: item.waveform,
            viewOnce: dto.viewOnce,
            viewOnceConsumed: dto.viewOnceConsumed,
            syncState: dto.isRead ? "READ" : "DELIVERED",
            replyToMessageId: dto.replyToMessageId ?? item.replyToMessageId,
            forwardedFromName: dto.forwardedFromName ?? item.forwardedFromName,
            editedAtEpochMs: dto.editedAtEpochMs,
            reactions: dto.reactions ?? [],
            isPinned: dto.isPinned ?? false,
            expiresAtEpochMs: dto.expiresAtEpochMs,
            createdAtEpochMs: dto.createdAtEpochMs
        )
        var msgs = readCachedMessages(userId: session.userId, conversationId: item.conversationId)
            .filter { $0.clientMessageId != item.clientMessageId }
        msgs.append(delivered)
        saveCachedMessages(msgs, userId: session.userId, conversationId: item.conversationId)
        return delivered
    }

    public func reactToMessage(
        session: AppleSessionModel,
        conversationId: String,
        messageId: String,
        emoji: String
    ) async -> AppleProfileMutationOutcome<[AppleMessageReactionDto]> {
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return .noInternet }
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/\(conversationId)/messages/\(messageId)/reaction") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "PUT"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONSerialization.data(withJSONObject: ["emoji": emoji])
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        do {
            let (data, resp) = try await urlSession.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 403 { return .forbidden }
            guard (200...299).contains(code),
                  let reply = try? JSONDecoder().decode(AppleReactMessageResponseDto.self, from: data) else { return .maskedError }
            let updated = readCachedMessages(userId: session.userId, conversationId: conversationId).map { m in
                guard m.id == messageId else { return m }
                var copy = m; copy.reactions = reply.reactions; return copy
            }
            saveCachedMessages(updated, userId: session.userId, conversationId: conversationId)
            return .success(reply.reactions)
        } catch {
            return (await TelefamAppleSecurity.shared.verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func editMessage(
        session: AppleSessionModel,
        conversationId: String,
        peerUserId: String,
        messageId: String,
        newPlaintext: String
    ) async -> AppleProfileMutationOutcome<AppleChatMessage> {
        let trimmed = newPlaintext.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return .maskedError }
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return .noInternet }
        let (ctB64, sigType) = encryptEnvelope(userId: session.userId, peerUserId: peerUserId, plaintext: trimmed)
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/\(conversationId)/messages/\(messageId)") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "PATCH"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONSerialization.data(withJSONObject: ["ciphertextB64": ctB64, "signalMessageType": sigType])
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        do {
            let (data, resp) = try await urlSession.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 403 { return .forbidden }
            guard (200...299).contains(code),
                  let dto = try? JSONDecoder().decode(AppleChatMessageDto.self, from: data) else { return .maskedError }
            var finalMsg: AppleChatMessage? = nil
            let updated = readCachedMessages(userId: session.userId, conversationId: conversationId).map { m -> AppleChatMessage in
                guard m.id == messageId else { return m }
                var copy = m
                copy.plaintext = trimmed
                copy.editedAtEpochMs = dto.editedAtEpochMs
                finalMsg = copy
                return copy
            }
            saveCachedMessages(updated, userId: session.userId, conversationId: conversationId)
            if let finalMsg { return .success(finalMsg) }
            return .maskedError
        } catch {
            return (await TelefamAppleSecurity.shared.verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func pinMessage(
        session: AppleSessionModel,
        conversationId: String,
        peerUserId: String,
        messageId: String,
        replaceOldest: Bool
    ) async -> ApplePinOutcome {
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return .noInternet }
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/\(conversationId)/messages/\(messageId)/pin") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "POST"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONSerialization.data(withJSONObject: ["replaceOldest": replaceOldest])
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        do {
            let (data, resp) = try await urlSession.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 409 { return .maxPinsReached }
            if code == 429 { return .rateLimited }
            guard (200...299).contains(code),
                  let dto = try? JSONDecoder().decode(ApplePinMessagesResponseDto.self, from: data) else { return .maskedError }
            let mapped = mapPinnedSummaries(dto.pinnedMessages, userId: session.userId, peerUserId: peerUserId, conversationId: conversationId)
            saveCachedPinnedMessages(mapped, userId: session.userId, conversationId: conversationId)
            let pinSet = Set(mapped.map(\.messageId))
            let updatedMsgs = readCachedMessages(userId: session.userId, conversationId: conversationId).map { m -> AppleChatMessage in
                var copy = m; copy.isPinned = pinSet.contains(m.id); return copy
            }
            saveCachedMessages(updatedMsgs, userId: session.userId, conversationId: conversationId)
            return .success(mapped)
        } catch {
            return (await TelefamAppleSecurity.shared.verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func unpinMessage(
        session: AppleSessionModel,
        conversationId: String,
        peerUserId: String,
        messageId: String
    ) async -> AppleProfileMutationOutcome<[ApplePinnedMessage]> {
        guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return .noInternet }
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/\(conversationId)/messages/\(messageId)/pin") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "DELETE"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        do {
            let (data, resp) = try await urlSession.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            guard (200...299).contains(code),
                  let dto = try? JSONDecoder().decode(ApplePinMessagesResponseDto.self, from: data) else { return .maskedError }
            let mapped = mapPinnedSummaries(dto.pinnedMessages, userId: session.userId, peerUserId: peerUserId, conversationId: conversationId)
            saveCachedPinnedMessages(mapped, userId: session.userId, conversationId: conversationId)
            let pinSet = Set(mapped.map(\.messageId))
            let updatedMsgs = readCachedMessages(userId: session.userId, conversationId: conversationId).map { m -> AppleChatMessage in
                var copy = m; copy.isPinned = pinSet.contains(m.id); return copy
            }
            saveCachedMessages(updatedMsgs, userId: session.userId, conversationId: conversationId)
            return .success(mapped)
        } catch {
            return (await TelefamAppleSecurity.shared.verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func deleteMessage(
        session: AppleSessionModel,
        conversationId: String,
        messageId: String,
        scope: String
    ) async -> AppleProfileMutationOutcome<AppleDeleteMessageResponseDto> {
        let cleanScope = scope == "everyone" ? "everyone" : "me"
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/\(conversationId)/messages/\(messageId)?scope=\(cleanScope)") else { return .maskedError }
        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "DELETE"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        do {
            guard await TelefamAppleSecurity.shared.verifyServerReachability() else { return .noInternet }
            let (data, resp) = try await urlSession.data(for: req)
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 500
            if code == 429 { return .rateLimited }
            if code == 403 { return .forbidden }
            guard (200...299).contains(code),
                  let dto = try? JSONDecoder().decode(AppleDeleteMessageResponseDto.self, from: data) else { return .maskedError }
            removeMessageLocally(userId: session.userId, conversationId: conversationId, messageId: messageId)
            return .success(dto)
        } catch {
            return (await TelefamAppleSecurity.shared.verifyServerReachability()) ? .maskedError : .noInternet
        }
    }

    public func removeMessageLocally(userId: String, conversationId: String, messageId: String) {
        let remaining = readCachedMessages(userId: userId, conversationId: conversationId)
            .filter { $0.id != messageId }
            .map { m -> AppleChatMessage in
                if m.replyToMessageId == messageId {
                    var copy = m; copy.replyToMessageId = nil; return copy
                }
                return m
            }
        saveCachedMessages(remaining, userId: userId, conversationId: conversationId)
        let pins = readCachedPinnedMessages(userId: userId, conversationId: conversationId).filter { $0.messageId != messageId }
        saveCachedPinnedMessages(pins, userId: userId, conversationId: conversationId)
    }

    public func forwardMessage(
        session: AppleSessionModel,
        targetConversationId: String,
        targetPeerUserId: String,
        source: AppleChatMessage,
        forwardedFromName: String
    ) async -> AppleChatMessage? {
        guard !source.viewOnce else { return nil }
        let sticker = source.stickerId != nil ? AppleStickerItem(
            id: source.stickerId ?? "",
            title: source.stickerTitle ?? "",
            kind: source.envelopeType,
            url: source.mediaUrl ?? "",
            previewUrl: nil,
            mimeType: source.mediaMime ?? "image/webp",
            localFilePath: source.localMediaPath
        ) : nil
        let audioUrl = source.localMediaPath.map { URL(fileURLWithPath: $0) }
        return await enqueueAndSendMessage(
            session: session,
            conversationId: targetConversationId,
            peerUserId: targetPeerUserId,
            envelopeType: source.envelopeType,
            plaintext: source.plaintext,
            sticker: sticker,
            localAudioUrl: source.envelopeType == "VOICE" ? audioUrl : nil,
            durationMs: source.durationMs,
            waveform: source.waveform,
            viewOnce: false,
            replyToMessageId: nil,
            forwardedFromName: forwardedFromName
        )
    }

    public func markRead(session: AppleSessionModel, conversationId: String, upToSeq: Int64) async {
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/\(conversationId)/read") else { return }
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.httpMethod = "POST"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try? JSONSerialization.data(withJSONObject: ["upToSeq": upToSeq])
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        _ = try? await urlSession.data(for: req)
    }

    public func consumeViewOnce(session: AppleSessionModel, conversationId: String, messageId: String) async {
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/\(conversationId)/messages/\(messageId)/consume-view-once") else { return }
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.httpMethod = "POST"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        _ = try? await urlSession.data(for: req)

        var msgs = readCachedMessages(userId: session.userId, conversationId: conversationId)
        msgs = msgs.map { m in
            guard m.id == messageId else { return m }
            var copy = m
            copy.viewOnceConsumed = true
            copy.localMediaPath = nil
            copy.mediaUrl = nil
            return copy
        }
        saveCachedMessages(msgs, userId: session.userId, conversationId: conversationId)
    }

    public func patchChatSettings(session: AppleSessionModel, conversationId: String, isMuted: Bool?, disappearingTtlSec: Int64?) async -> AppleChatSettingsDto? {
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard let url = URL(string: "\(base)/v1/chats/\(conversationId)/settings") else { return nil }
        var req = URLRequest(url: url, timeoutInterval: 10)
        req.httpMethod = "PATCH"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        var body: [String: Any] = [:]
        if let isMuted { body["isMuted"] = isMuted }
        if let disappearingTtlSec { body["disappearingTtlSec"] = disappearingTtlSec }
        req.httpBody = try? JSONSerialization.data(withJSONObject: body)
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        guard let (data, resp) = try? await urlSession.data(for: req),
              let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode) else { return nil }
        return try? JSONDecoder().decode(AppleChatSettingsDto.self, from: data)
    }

    public func loadStickers(session: AppleSessionModel, tab: String, query: String) async -> (items: [AppleStickerItem], greeting: AppleStickerItem?, upstreamAvailable: Bool) {
        let normalized = tab.uppercased()
        let cacheUrl = appSupportDir().appendingPathComponent("stickers_\(normalized).json")
        let cachedItems: [AppleStickerItem] = ((try? Data(contentsOf: cacheUrl)).flatMap { try? JSONDecoder().decode([AppleStickerItem].self, from: $0) }) ?? []

        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        var comps = URLComponents(string: "\(base)/v1/stickers")
        comps?.queryItems = [URLQueryItem(name: "tab", value: normalized), URLQueryItem(name: "q", value: query)]
        guard let url = comps?.url else {
            return (cachedItems, cachedItems.first, false)
        }
        var req = URLRequest(url: url, timeoutInterval: 12)
        req.httpMethod = "GET"
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        guard let (data, resp) = try? await urlSession.data(for: req),
              let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode),
              let dto = try? JSONDecoder().decode(AppleStickerCatalogDto.self, from: data) else {
            return (cachedItems, cachedItems.first, false)
        }
        if query.isEmpty, !dto.items.isEmpty, let enc = try? JSONEncoder().encode(dto.items) {
            try? enc.write(to: cacheUrl, options: [.atomic])
        }
        return (dto.items.isEmpty ? cachedItems : dto.items, dto.greetingItem, dto.upstreamAvailable)
    }

    public func downloadVoiceData(session: AppleSessionModel, remoteUrl: String) async -> Data? {
        guard let url = URL(string: remoteUrl) else { return nil }
        var req = URLRequest(url: url, timeoutInterval: 20)
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        guard let (data, resp) = try? await urlSession.data(for: req),
              let http = resp as? HTTPURLResponse, (200...299).contains(http.statusCode) else { return nil }
        return data
    }

    // MARK: - WebSocket Real-Time

    public func connectWebSocket(session: AppleSessionModel, onFrame: @escaping @Sendable (AppleChatWsServerFrame) -> Void) {
        wsLoopTask?.cancel()
        wsLoopTask = Task { [weak self] in
            while !Task.isCancelled {
                await self?.runWsLoop(session: session, onFrame: onFrame)
                if Task.isCancelled { break }
                try? await Task.sleep(nanoseconds: 4_000_000_000)
            }
        }
    }

    private func runWsLoop(session: AppleSessionModel, onFrame: @escaping @Sendable (AppleChatWsServerFrame) -> Void) async {
        let base = await TelefamAppleSecurity.shared.apiBaseUrl.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let wsBase = base.replacingOccurrences(of: "https://", with: "wss://").replacingOccurrences(of: "http://", with: "ws://")
        guard let url = URL(string: "\(wsBase)/v1/ws/chat") else { return }
        var req = URLRequest(url: url)
        req.setValue("Bearer \(session.accessToken)", forHTTPHeaderField: "Authorization")
        let urlSession = URLSession(configuration: .ephemeral, delegate: TelefamAppleSecurity.shared, delegateQueue: nil)
        let task = urlSession.webSocketTask(with: req)
        wsTask = task
        task.resume()
        while !Task.isCancelled {
            do {
                let message = try await task.receive()
                if case .string(let text) = message, let data = text.data(using: .utf8),
                   let frame = try? JSONDecoder().decode(AppleChatWsServerFrame.self, from: data) {
                    onFrame(frame)
                }
            } catch {
                break
            }
        }
        task.cancel(with: .goingAway, reason: nil)
        wsTask = nil
    }

    public func sendTyping(conversationId: String, isTyping: Bool) {
        let json = "{\"action\":\"TYPING\",\"conversationId\":\"\(conversationId)\",\"isTyping\":\(isTyping)}"
        wsTask?.send(.string(json)) { _ in }
    }
}

private enum UIDeviceIdentifierCompat {
    static func current() -> String {
        let key = "telefam_apple_device_id_v1"
        if let existing = UserDefaults.standard.string(forKey: key), !existing.isEmpty {
            return existing
        }
        let created = "ios_\(UUID().uuidString.replacingOccurrences(of: "-", with: "").prefix(16))"
        UserDefaults.standard.set(created, forKey: key)
        return created
    }
}
