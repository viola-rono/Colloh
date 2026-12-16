import SwiftUI
import TelefamShared
#if os(iOS)
import UIKit
import AVFoundation
import NaturalLanguage
#endif
#if os(iOS) && canImport(Translation)
import Translation
#endif

public struct TelefamConversationView: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.dismiss) private var dismiss

    public let session: AppleSessionModel
    @State public var conversation: AppleChatConversation
    public var onOpenComingSoon: (String) -> Void
    public var onOpenProfile: (String) -> Void

    @State private var messages: [AppleChatMessage] = []
    @State private var pinnedMessages: [ApplePinnedMessage] = []
    @State private var activePinIndex: Int = 0
    @State private var highlightedMessageId: String? = nil
    @State private var scrollToMessageId: String? = nil

    @State private var composerText: String = ""
    @State private var peerIsTyping: Bool = false
    @State private var showStickerDrawer: Bool = false
    @State private var stickerTab: String = "GIFS"
    @State private var stickerQuery: String = ""
    @State private var stickers: [AppleStickerItem] = []
    @State private var greetingSticker: AppleStickerItem? = nil
    @State private var isScreenCaptured: Bool = false

    @State private var replyTarget: AppleChatMessage? = nil
    @State private var editingMessage: AppleChatMessage? = nil
    @State private var selectedMenuMessage: AppleChatMessage? = nil
    @State private var showExtendedEmojiSheet: Bool = false
    @State private var showDeleteSubmenu: Bool = false
    @State private var pendingReplacePinMessageId: String? = nil
    @State private var forwardSourceMessage: AppleChatMessage? = nil
    @State private var forwardChats: [AppleChatConversation] = []
    @State private var forwardContacts: [AppleContactUser] = []
    @State private var vaporizingMessageIds: Set<String> = []
    @State private var actionToast: String? = nil

    @State private var translationSourceText: String = ""
    @State private var showTranslationSheet: Bool = false

    @State private var showSafetySheet: Bool = false
    @State private var safetyBlocks: [String] = []
    @State private var showDisappearingDialog: Bool = false
    @State private var showBackupSheet: Bool = false
    @State private var showSharedMedia: Bool = false
    @State private var pinInput: String = ""
    @State private var pairingSecret: String = ""
    @State private var exportedCode: String? = nil
    @State private var backupToast: String? = nil

    @State private var isRecording: Bool = false
    @State private var recordStartDate: Date? = nil
    @State private var draftAudioUrl: URL? = nil
    @State private var draftDurationMs: Int = 0
    @State private var draftViewOnce: Bool = false
    @State private var playingMsgId: String? = nil

    #if os(iOS)
    @State private var recorder: AVAudioRecorder? = nil
    @State private var player: AVAudioPlayer? = nil
    #endif

    public init(
        session: AppleSessionModel,
        conversation: AppleChatConversation,
        onOpenComingSoon: @escaping (String) -> Void,
        onOpenProfile: @escaping (String) -> Void
    ) {
        self.session = session
        self._conversation = State(initialValue: conversation)
        self.onOpenComingSoon = onOpenComingSoon
        self.onOpenProfile = onOpenProfile
    }

    public var body: some View {
        ZStack {
            TelefamChatDoodleBackground()
                .ignoresSafeArea()

            VStack(spacing: 0) {
                floatingTopBar

                ApplePinnedMessagesBanner(
                    pins: pinnedMessages,
                    activeIndex: activePinIndex,
                    onCycleAndJump: {
                        guard !pinnedMessages.isEmpty else { return }
                        let idx = min(activePinIndex, pinnedMessages.count - 1)
                        let targetId = pinnedMessages[idx].messageId
                        activePinIndex = (idx + 1) % pinnedMessages.count
                        jumpAndHighlight(messageId: targetId)
                    },
                    onUnpin: { mid in
                        Task { await unpinMessage(mid) }
                    }
                )

                if messages.isEmpty {
                    Spacer()
                    emptyGreetingCard
                    Spacer()
                } else {
                    let messageLookup = Dictionary(uniqueKeysWithValues: messages.map { ($0.id, $0) })
                    ScrollViewReader { proxy in
                        ScrollView {
                            LazyVStack(spacing: 6) {
                                ForEach(messages) { msg in
                                    let isMine = msg.senderId == session.userId
                                    let replyOriginal = msg.replyToMessageId.flatMap { messageLookup[$0] }
                                    AppleVaporizeMessageWrapper(
                                        messageId: msg.id,
                                        isVaporizing: vaporizingMessageIds.contains(msg.id),
                                        isMine: isMine
                                    ) {
                                        messageRow(msg, replyOriginal: replyOriginal)
                                    }
                                    .id(msg.id)
                                }
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 10)
                        }
                        .onChange(of: messages.count) { _, _ in
                            if scrollToMessageId == nil, let last = messages.last {
                                withAnimation { proxy.scrollTo(last.id, anchor: .bottom) }
                            }
                        }
                        .onChange(of: scrollToMessageId) { _, targetId in
                            if let targetId {
                                withAnimation(.easeInOut(duration: 0.25)) {
                                    proxy.scrollTo(targetId, anchor: .center)
                                }
                                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                                    scrollToMessageId = nil
                                }
                            }
                        }
                    }
                }

                if showStickerDrawer {
                    stickerDrawer
                }

                AppleComposerContextBar(
                    replyTarget: replyTarget,
                    editingMessage: editingMessage,
                    peerName: conversation.visibleName,
                    currentUserId: session.userId,
                    onDismiss: {
                        replyTarget = nil
                        if editingMessage != nil {
                            editingMessage = nil
                            composerText = ""
                        }
                    }
                )

                bottomBar
            }

            if let actionToast {
                VStack {
                    Spacer()
                    Text(actionToast)
                        .font(.custom("Inter", size: 13).weight(.semibold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 9)
                        .background(TelefamColors.chatPurple.opacity(0.95))
                        .clipShape(Capsule())
                        .padding(.bottom, 86)
                }
                .transition(.opacity)
                .allowsHitTesting(false)
            }

            if let selected = selectedMenuMessage {
                AppleMessageActionOverlay(
                    message: selected,
                    isMine: selected.senderId == session.userId,
                    currentUserId: session.userId,
                    showExtendedEmojis: showExtendedEmojiSheet,
                    showDeleteSubmenu: showDeleteSubmenu,
                    onDismiss: dismissMessageMenu,
                    onReact: { emoji in
                        Task { await toggleReaction(message: selected, emoji: emoji) }
                    },
                    onReply: {
                        editingMessage = nil
                        replyTarget = selected
                        dismissMessageMenu()
                    },
                    onCopy: {
                        #if os(iOS)
                        UIPasteboard.general.string = selected.plaintext
                        #endif
                        dismissMessageMenu()
                        showToast("Copied")
                    },
                    onForward: {
                        dismissMessageMenu()
                        openForwardSheet(for: selected)
                    },
                    onTogglePin: {
                        dismissMessageMenu()
                        Task {
                            if selected.isPinned {
                                await unpinMessage(selected.id)
                            } else {
                                await requestPin(selected.id, replaceOldest: false)
                            }
                        }
                    },
                    onEdit: {
                        replyTarget = nil
                        editingMessage = selected
                        composerText = selected.plaintext
                        dismissMessageMenu()
                    },
                    onTranslate: {
                        dismissMessageMenu()
                        translateMessageToDeviceLocale(selected)
                    },
                    onDeleteForMe: {
                        dismissMessageMenu()
                        Task { await deleteMessage(selected.id, scope: "me") }
                    },
                    onDeleteForEveryone: {
                        dismissMessageMenu()
                        Task { await deleteMessage(selected.id, scope: "everyone") }
                    }
                )
            }

            if isScreenCaptured {
                Color.black
                    .ignoresSafeArea()
                    .overlay(
                        VStack(spacing: 12) {
                            Image(systemName: "lock.shield.fill")
                                .font(.system(size: 40))
                                .foregroundStyle(TelefamColors.chatPurple)
                            Text("Protected Chat")
                                .font(.custom("Inter", size: 18).weight(.bold))
                                .foregroundStyle(.white)
                        }
                    )
            }
        }
        .navigationBarBackButtonHidden(true)
        .onAppear {
            #if os(iOS)
            isScreenCaptured = UIScreen.main.isCaptured
            #endif
        }
        #if os(iOS)
        .onReceive(NotificationCenter.default.publisher(for: UIScreen.capturedDidChangeNotification)) { _ in
            isScreenCaptured = UIScreen.main.isCaptured
        }
        #endif
        .task(id: conversation.conversationId) {
            messages = await TelefamChatEngine.shared.readCachedMessages(userId: session.userId, conversationId: conversation.conversationId)
            pinnedMessages = await TelefamChatEngine.shared.readCachedPinnedMessages(userId: session.userId, conversationId: conversation.conversationId)
            let (_, greeting, _) = await TelefamChatEngine.shared.loadStickers(session: session, tab: "STICKERS", query: "")
            greetingSticker = greeting
            await refreshThreadAndPins()
            await TelefamChatEngine.shared.connectWebSocket(session: session) { frame in
                Task { @MainActor in
                    await handleIncomingWsFrame(frame)
                }
            }
        }
        .sheet(isPresented: $showSafetySheet) { safetyNumberSheet }
        .sheet(isPresented: $showBackupSheet) { backupSheet }
        .sheet(isPresented: $showSharedMedia) { sharedMediaSheet }
        .sheet(item: $forwardSourceMessage) { source in
            AppleForwardMessageSheet(
                conversations: forwardChats,
                contacts: forwardContacts,
                onSelectConversation: { target in
                    Task { await forwardMessage(source, targetConversationId: target.conversationId, targetPeerUserId: target.peerUserId) }
                },
                onSelectContact: { contact in
                    Task { await forwardToContact(source, contactId: contact.id) }
                }
            )
        }
        .alert("Pin limit reached (3/3)", isPresented: Binding(
            get: { pendingReplacePinMessageId != nil },
            set: { if !$0 { pendingReplacePinMessageId = nil } }
        )) {
            Button("Replace oldest") {
                if let targetId = pendingReplacePinMessageId {
                    pendingReplacePinMessageId = nil
                    Task { await requestPin(targetId, replaceOldest: true) }
                }
            }
            Button("Cancel", role: .cancel) { pendingReplacePinMessageId = nil }
        }
        .confirmationDialog("Disappearing messages", isPresented: $showDisappearingDialog) {
            Button("Off") { Task { await setDisappearing(0) } }
            Button("24 hours") { Task { await setDisappearing(86_400) } }
            Button("7 days") { Task { await setDisappearing(604_800) } }
            Button("30 days") { Task { await setDisappearing(2_592_000) } }
            Button("Cancel", role: .cancel) {}
        }
        .modifier(AppleTranslationPresentationModifier(isPresented: $showTranslationSheet, text: translationSourceText))
    }

    private func refreshThreadAndPins() async {
        let res = await TelefamChatEngine.shared.fetchMessages(
            session: session,
            conversationId: conversation.conversationId,
            peerUserId: conversation.peerUserId
        )
        if case .success(let tuple) = res {
            messages = tuple.0
            pinnedMessages = await TelefamChatEngine.shared.readCachedPinnedMessages(
                userId: session.userId,
                conversationId: conversation.conversationId
            )
            if let maxSeq = messages.map(\.seq).max(), maxSeq > 0 {
                await TelefamChatEngine.shared.markRead(session: session, conversationId: conversation.conversationId, upToSeq: maxSeq)
            }
        }
    }

    private func handleIncomingWsFrame(_ frame: AppleChatWsServerFrame) async {
        guard frame.conversationId == conversation.conversationId else { return }
        switch frame.type {
        case "MESSAGE_NEW", "MESSAGE_SYNC", "MESSAGE_EDITED":
            await refreshThreadAndPins()
        case "MESSAGE_REACTION_UPDATED":
            if let mid = frame.messageId, let reactions = frame.reactions {
                messages = messages.map { m in
                    guard m.id == mid else { return m }
                    var c = m; c.reactions = reactions; return c
                }
                await TelefamChatEngine.shared.saveCachedMessages(messages, userId: session.userId, conversationId: conversation.conversationId)
            }
        case "MESSAGE_PINNED", "MESSAGE_UNPINNED":
            if let summaries = frame.pinnedMessages {
                let mapped = await TelefamChatEngine.shared.mapPinnedSummaries(
                    summaries,
                    userId: session.userId,
                    peerUserId: conversation.peerUserId,
                    conversationId: conversation.conversationId
                )
                await TelefamChatEngine.shared.saveCachedPinnedMessages(mapped, userId: session.userId, conversationId: conversation.conversationId)
                pinnedMessages = mapped
                let pinSet = Set(mapped.map(\.messageId))
                messages = messages.map { m in
                    var c = m; c.isPinned = pinSet.contains(m.id); return c
                }
                await TelefamChatEngine.shared.saveCachedMessages(messages, userId: session.userId, conversationId: conversation.conversationId)
            }
        case "MESSAGE_DELETED_FOR_ME":
            if let mid = frame.messageId {
                await TelefamChatEngine.shared.removeMessageLocally(userId: session.userId, conversationId: conversation.conversationId, messageId: mid)
                messages.removeAll { $0.id == mid }
                pinnedMessages.removeAll { $0.messageId == mid }
            }
        case "MESSAGE_UNSENT":
            if let mid = frame.messageId {
                await triggerVaporizeRemoval(messageId: mid)
            }
        case "TYPING_UPDATED":
            if frame.actorUserId != session.userId {
                peerIsTyping = frame.isTyping ?? false
            }
        case "VIEW_ONCE_CONSUMED":
            if let mid = frame.consumedMessageId {
                messages = messages.map { m in
                    guard m.id == mid else { return m }
                    var c = m; c.viewOnceConsumed = true; return c
                }
            }
        case "CHAT_SETTINGS_UPDATED":
            if let ttl = frame.disappearingTtlSec { conversation.disappearingTtlSec = ttl }
        case "BLOCK_UPDATED":
            if let b = frame.isBlockedByViewer { conversation.isBlockedByViewer = b }
            if let hb = frame.hasBlockedViewer { conversation.hasBlockedViewer = hb }
        default:
            break
        }
    }

    private func triggerVaporizeRemoval(messageId: String) async {
        guard !vaporizingMessageIds.contains(messageId) else { return }
        vaporizingMessageIds.insert(messageId)
        try? await Task.sleep(nanoseconds: 720_000_000)
        await TelefamChatEngine.shared.removeMessageLocally(
            userId: session.userId,
            conversationId: conversation.conversationId,
            messageId: messageId
        )
        vaporizingMessageIds.remove(messageId)
        messages.removeAll { $0.id == messageId }
        pinnedMessages.removeAll { $0.messageId == messageId }
        if replyTarget?.id == messageId { replyTarget = nil }
        if editingMessage?.id == messageId { editingMessage = nil; composerText = "" }
    }

    private func dismissMessageMenu() {
        selectedMenuMessage = nil
        showExtendedEmojiSheet = false
        showDeleteSubmenu = false
    }

    private func jumpAndHighlight(messageId: String) {
        scrollToMessageId = messageId
        highlightedMessageId = messageId
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.4) {
            if highlightedMessageId == messageId { highlightedMessageId = nil }
        }
    }

    private func showToast(_ text: String) {
        withAnimation { actionToast = text }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.0) {
            if actionToast == text {
                withAnimation { actionToast = nil }
            }
        }
    }

    private func toggleReaction(message: AppleChatMessage, emoji: String) async {
        dismissMessageMenu()
        let prev = message.reactions
        var optimistic = prev.filter { $0.userId != session.userId }
        let already = prev.contains { $0.userId == session.userId && $0.emoji == emoji }
        if !already {
            optimistic.append(AppleMessageReactionDto(emoji: emoji, userId: session.userId, updatedAtEpochMs: Int64(Date().timeIntervalSince1970 * 1000)))
        }
        messages = messages.map { m in
            guard m.id == message.id else { return m }
            var c = m; c.reactions = optimistic; return c
        }
        let res = await TelefamChatEngine.shared.reactToMessage(
            session: session,
            conversationId: conversation.conversationId,
            messageId: message.id,
            emoji: emoji
        )
        switch res {
        case .success(let serverList):
            messages = messages.map { m in
                guard m.id == message.id else { return m }
                var c = m; c.reactions = serverList; return c
            }
        case .noInternet:
            rollbackReactions(messageId: message.id, previous: prev)
            showToast("No internet, try again")
        case .rateLimited:
            rollbackReactions(messageId: message.id, previous: prev)
            showToast("Error has occurred, try again later")
        default:
            rollbackReactions(messageId: message.id, previous: prev)
            showToast("Error has occurred, try again")
        }
    }

    private func rollbackReactions(messageId: String, previous: [AppleMessageReactionDto]) {
        messages = messages.map { m in
            guard m.id == messageId else { return m }
            var c = m; c.reactions = previous; return c
        }
    }

    private func requestPin(_ messageId: String, replaceOldest: Bool) async {
        let outcome = await TelefamChatEngine.shared.pinMessage(
            session: session,
            conversationId: conversation.conversationId,
            peerUserId: conversation.peerUserId,
            messageId: messageId,
            replaceOldest: replaceOldest
        )
        switch outcome {
        case .success(let pins):
            pinnedMessages = pins
            activePinIndex = 0
            let pinSet = Set(pins.map(\.messageId))
            messages = messages.map { m in
                var c = m; c.isPinned = pinSet.contains(m.id); return c
            }
        case .maxPinsReached:
            pendingReplacePinMessageId = messageId
        case .noInternet:
            showToast("No internet, try again")
        case .rateLimited:
            showToast("Error has occurred, try again later")
        case .maskedError:
            showToast("Error has occurred, try again")
        }
    }

    private func unpinMessage(_ messageId: String) async {
        let res = await TelefamChatEngine.shared.unpinMessage(
            session: session,
            conversationId: conversation.conversationId,
            peerUserId: conversation.peerUserId,
            messageId: messageId
        )
        if case .success(let pins) = res {
            pinnedMessages = pins
            activePinIndex = 0
            let pinSet = Set(pins.map(\.messageId))
            messages = messages.map { m in
                var c = m; c.isPinned = pinSet.contains(m.id); return c
            }
        } else if case .noInternet = res {
            showToast("No internet, try again")
        }
    }

    private func deleteMessage(_ messageId: String, scope: String) async {
        let res = await TelefamChatEngine.shared.deleteMessage(
            session: session,
            conversationId: conversation.conversationId,
            messageId: messageId,
            scope: scope
        )
        switch res {
        case .success:
            if scope == "everyone" {
                await triggerVaporizeRemoval(messageId: messageId)
            } else {
                messages.removeAll { $0.id == messageId }
                pinnedMessages.removeAll { $0.messageId == messageId }
            }
        case .noInternet:
            showToast("No internet, try again")
        case .rateLimited:
            showToast("Error has occurred, try again later")
        default:
            showToast("Error has occurred, try again")
        }
    }

    private func openForwardSheet(for source: AppleChatMessage) {
        guard !source.viewOnce else { return }
        forwardSourceMessage = source
        Task {
            forwardChats = await TelefamChatEngine.shared.readCachedConversations(userId: session.userId)
            if case .success(let remoteChats) = await TelefamChatEngine.shared.fetchChats(session: session) {
                forwardChats = remoteChats
            }
            if case .success(let page) = await TelefamAppleSecurity.shared.fetchContacts(accessToken: session.accessToken) {
                forwardContacts = page.items
            }
        }
    }

    private func forwardMessage(_ source: AppleChatMessage, targetConversationId: String, targetPeerUserId: String) async {
        let sent = await TelefamChatEngine.shared.forwardMessage(
            session: session,
            targetConversationId: targetConversationId,
            targetPeerUserId: targetPeerUserId,
            source: source,
            forwardedFromName: session.displayName
        )
        if sent != nil {
            if targetConversationId == conversation.conversationId {
                messages = await TelefamChatEngine.shared.readCachedMessages(userId: session.userId, conversationId: conversation.conversationId)
            }
            showToast("Forwarded")
        }
    }

    private func forwardToContact(_ source: AppleChatMessage, contactId: String) async {
        let res = await TelefamChatEngine.shared.openDirectChat(session: session, targetUserId: contactId)
        if case .success(let conv) = res {
            await forwardMessage(source, targetConversationId: conv.conversationId, targetPeerUserId: conv.peerUserId)
        } else {
            showToast("Error has occurred, try again")
        }
    }

    private func translateMessageToDeviceLocale(_ msg: AppleChatMessage) {
        let text = msg.plaintext.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return }
        #if os(iOS)
        let recognizer = NLLanguageRecognizer()
        recognizer.processString(text)
        let detected = recognizer.dominantLanguage?.rawValue
        let deviceLang = Locale.current.language.languageCode?.identifier ?? "en"
        if let detected, detected == deviceLang {
            showToast("Already in device language")
            return
        }
        #if canImport(Translation)
        if #available(iOS 17.4, *) {
            translationSourceText = text
            showTranslationSheet = true
            return
        }
        #endif
        showToast("Translation unavailable offline")
        #else
        showToast("Translation unavailable")
        #endif
    }

    private var floatingTopBar: some View {
        HStack(spacing: 8) {
            Button { dismiss() } label: {
                Image(systemName: "chevron.left")
                    .font(.system(size: 16, weight: .bold))
                    .foregroundStyle(TelefamColors.textPrimary(scheme))
                    .frame(width: 42, height: 42)
                    .background(TelefamColors.surface(scheme).opacity(0.92))
                    .clipShape(Circle())
            }

            HStack(spacing: 8) {
                ZStack(alignment: .bottomTrailing) {
                    Circle()
                        .fill(TelefamColors.chatPurpleTint)
                        .frame(width: 34, height: 34)
                        .overlay(
                            Text(String(conversation.visibleName.prefix(1)).uppercased())
                                .font(.custom("Inter", size: 14).weight(.bold))
                                .foregroundStyle(TelefamColors.chatPurple)
                        )
                    if conversation.peerIsOnline {
                        Circle()
                            .fill(TelefamColors.onlineGreen)
                            .frame(width: 10, height: 10)
                            .overlay(Circle().stroke(TelefamColors.surface(scheme), lineWidth: 1.5))
                    }
                }
                VStack(alignment: .leading, spacing: 1) {
                    Text(conversation.visibleName.uppercased())
                        .font(.custom("Inter", size: 13).weight(.bold))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                        .lineLimit(1)
                    HStack(spacing: 4) {
                        Text(peerIsTyping ? "typing…" : (conversation.peerIsOnline ? "online" : "last seen recently"))
                            .font(.custom("Inter", size: 11))
                            .foregroundStyle(peerIsTyping ? TelefamColors.chatPurple : TelefamColors.muted(scheme))
                        Image(systemName: "lock.fill")
                            .font(.system(size: 9))
                            .foregroundStyle(TelefamColors.chatPurple)
                    }
                }
                Spacer()
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 6)
            .background(TelefamColors.surface(scheme).opacity(0.92))
            .clipShape(Capsule())
            .onTapGesture { onOpenProfile(conversation.peerUserId) }

            HStack(spacing: 4) {
                Button { onOpenComingSoon("Call") } label: {
                    Image(systemName: "phone.fill")
                        .font(.system(size: 15))
                        .foregroundStyle(TelefamColors.textPrimary(scheme))
                        .frame(width: 36, height: 36)
                }

                Menu {
                    Button { showSharedMedia = true } label: { Label("Media, links, docs", systemImage: "folder") }
                    Button {
                        Task {
                            if let updated = await TelefamChatEngine.shared.patchChatSettings(session: session, conversationId: conversation.conversationId, isMuted: !conversation.isMuted, disappearingTtlSec: nil) {
                                conversation.isMuted = updated.isMuted
                            }
                        }
                    } label: { Label(conversation.isMuted ? "Unmute" : "Mute", systemImage: conversation.isMuted ? "bell" : "bell.slash") }
                    Button { showDisappearingDialog = true } label: { Label("Disappearing messages", systemImage: "timer") }
                    Button {
                        Task {
                            let code = await TelefamChatEngine.shared.computeSafetyNumber60(
                                localUserId: session.userId,
                                deviceId: "ios",
                                remoteUserId: conversation.peerUserId,
                                remoteIdentityB64: conversation.peerIdentityKeyB64
                            ) ?? String(repeating: "0", count: 60)
                            safetyBlocks = stride(from: 0, to: code.count, by: 5).map { idx in
                                let s = code.index(code.startIndex, offsetBy: idx)
                                let e = code.index(s, offsetBy: min(5, code.distance(from: s, to: code.endIndex)))
                                return String(code[s..<e])
                            }
                            showSafetySheet = true
                        }
                    } label: { Label("Verify End-to-End Encryption", systemImage: "checkmark.shield") }
                    Button { showBackupSheet = true } label: { Label("Encrypted Key Backup", systemImage: "key") }
                    Divider()
                    Button(role: conversation.isBlockedByViewer ? nil : .destructive) {
                        Task {
                            let res = await TelefamAppleSecurity.shared.mutateBlock(accessToken: session.accessToken, targetUserId: conversation.peerUserId, block: !conversation.isBlockedByViewer)
                            if case .success(let r) = res {
                                conversation.isBlockedByViewer = r.isBlockedByViewer
                                conversation.hasBlockedViewer = r.hasBlockedViewer
                            }
                        }
                    } label: { Label(conversation.isBlockedByViewer ? "Unblock" : "Block", systemImage: "hand.raised") }
                    Button { onOpenProfile(conversation.peerUserId) } label: { Label("Report", systemImage: "flag") }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 16, weight: .bold))
                        .foregroundStyle(TelefamColors.chatPurple)
                        .frame(width: 36, height: 36)
                }
            }
            .padding(.horizontal, 6)
            .padding(.vertical, 3)
            .background(TelefamColors.surface(scheme).opacity(0.92))
            .clipShape(Capsule())
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 8)
    }

    private var emptyGreetingCard: some View {
        VStack(spacing: 10) {
            Text("No messages here yet...")
                .font(.custom("Inter", size: 17).weight(.bold))
                .foregroundStyle(TelefamColors.textPrimary(scheme))
            Text("Send a message or tap the greeting below.")
                .font(.custom("Inter", size: 12.5))
                .foregroundStyle(TelefamColors.muted(scheme))
                .multilineTextAlignment(.center)
            Button {
                if let greetingSticker {
                    Task { await sendSticker(greetingSticker) }
                } else {
                    showStickerDrawer = true
                }
            } label: {
                if let urlStr = greetingSticker?.url, let url = URL(string: urlStr) {
                    AsyncImage(url: url) { phase in
                        if let img = phase.image {
                            img.resizable().scaledToFit()
                        } else {
                            ProgressView().tint(TelefamColors.chatPurple)
                        }
                    }
                    .frame(width: 112, height: 112)
                } else {
                    Image(systemName: "hand.wave.fill")
                        .font(.system(size: 46))
                        .foregroundStyle(TelefamColors.chatPurple)
                        .frame(width: 96, height: 96)
                }
            }
        }
        .padding(22)
        .background(TelefamColors.surface(scheme).opacity(0.90))
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .padding(.horizontal, 36)
    }

    private func messageRow(_ msg: AppleChatMessage, replyOriginal: AppleChatMessage?) -> some View {
        let mine = msg.senderId == session.userId
        let isHighlighted = highlightedMessageId == msg.id
        let isMediaSticker = ["STICKER", "GIF", "CLIP"].contains(msg.envelopeType)

        return HStack {
            if mine { Spacer(minLength: 48) }
            VStack(alignment: mine ? .trailing : .leading, spacing: 3) {
                if isMediaSticker {
                    VStack(alignment: mine ? .trailing : .leading, spacing: 3) {
                        if let fwd = msg.forwardedFromName {
                            forwardedHeader(fwd, color: TelefamColors.chatPurple)
                        }
                        if let urlStr = msg.mediaUrl, let url = URL(string: urlStr) {
                            AsyncImage(url: url) { phase in
                                if let img = phase.image { img.resizable().scaledToFit() }
                                else { ProgressView().tint(TelefamColors.chatPurple) }
                            }
                            .frame(width: 140, height: 140)
                        }
                        HStack(spacing: 4) {
                            if msg.isPinned {
                                Image(systemName: "pin.fill")
                                    .font(.system(size: 9))
                                    .foregroundStyle(TelefamColors.chatPurple)
                            }
                            Text(formatTime(msg.createdAtEpochMs))
                                .font(.custom("Inter", size: 10))
                                .foregroundStyle(TelefamColors.muted(scheme))
                        }
                    }
                    .padding(4)
                    .overlay(
                        RoundedRectangle(cornerRadius: 14)
                            .stroke(isHighlighted ? TelefamColors.chatPurple : .clear, lineWidth: 1.5)
                    )
                    .contentShape(Rectangle())
                    .onLongPressGesture { selectedMenuMessage = msg }
                } else {
                    VStack(alignment: .leading, spacing: 4) {
                        if let fwd = msg.forwardedFromName {
                            forwardedHeader(fwd, color: mine ? Color.white.opacity(0.85) : TelefamColors.chatPurple)
                        }
                        if msg.replyToMessageId != nil {
                            let replyAuthor: String = {
                                guard let orig = replyOriginal else { return conversation.visibleName }
                                return orig.senderId == session.userId ? "You" : conversation.visibleName
                            }()
                            let replySnippet: String = {
                                guard let orig = replyOriginal else { return String((msg.replyToMessageId ?? "").prefix(8)) }
                                if orig.envelopeType == "VOICE" { return "Voice message" }
                                if orig.envelopeType != "TEXT" { return orig.stickerTitle ?? orig.envelopeType }
                                return orig.plaintext
                            }()
                            HStack(spacing: 6) {
                                RoundedRectangle(cornerRadius: 2)
                                    .fill(mine ? Color.white : TelefamColors.chatPurple)
                                    .frame(width: 2.5, height: 22)
                                VStack(alignment: .leading, spacing: 1) {
                                    Text(replyAuthor)
                                        .font(.custom("Inter", size: 11).weight(.bold))
                                        .foregroundStyle(mine ? .white : TelefamColors.chatPurple)
                                        .lineLimit(1)
                                    Text(replySnippet)
                                        .font(.custom("Inter", size: 11))
                                        .foregroundStyle(mine ? Color.white.opacity(0.85) : TelefamColors.muted(scheme))
                                        .lineLimit(1)
                                }
                            }
                            .padding(.horizontal, 8)
                            .padding(.vertical, 5)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .background(mine ? Color.white.opacity(0.16) : TelefamColors.chatPurple.opacity(0.10))
                            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                            .onTapGesture {
                                if let orig = replyOriginal { jumpAndHighlight(messageId: orig.id) }
                            }
                        }

                        if msg.envelopeType == "VOICE" {
                            voiceBubbleContent(msg, mine: mine)
                        } else {
                            Text(msg.plaintext)
                                .font(.custom("Inter", size: 15))
                                .foregroundStyle(mine ? .white : TelefamColors.textPrimary(scheme))
                        }

                        HStack(spacing: 4) {
                            Spacer(minLength: 0)
                            if msg.isPinned {
                                Image(systemName: "pin.fill")
                                    .font(.system(size: 9))
                                    .foregroundStyle(mine ? Color.white.opacity(0.78) : TelefamColors.muted(scheme))
                            }
                            if msg.editedAtEpochMs != nil {
                                Text("edited")
                                    .font(.custom("Inter", size: 10))
                                    .foregroundStyle(mine ? Color.white.opacity(0.78) : TelefamColors.muted(scheme))
                            }
                            Text(formatTime(msg.createdAtEpochMs))
                                .font(.custom("Inter", size: 10))
                                .foregroundStyle(mine ? Color.white.opacity(0.78) : TelefamColors.muted(scheme))
                            if mine {
                                Image(systemName: msg.syncState == "QUEUED" ? "clock" : (msg.syncState == "READ" ? "checkmark.circle.fill" : "checkmark"))
                                    .font(.system(size: 10, weight: .bold))
                                    .foregroundStyle(Color.white.opacity(0.85))
                            }
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 8)
                    .background(mine ? TelefamColors.chatPurple : TelefamColors.chatBubbleReceived(scheme))
                    .overlay(
                        RoundedRectangle(cornerRadius: 18, style: .continuous)
                            .stroke(isHighlighted ? (mine ? .white : TelefamColors.chatPurple) : .clear, lineWidth: 1.8)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
                    .contentShape(Rectangle())
                    .onLongPressGesture { selectedMenuMessage = msg }
                }

                if !msg.reactions.isEmpty {
                    let grouped = Dictionary(grouping: msg.reactions, by: \.emoji)
                    let orderedKeys = Array(Set(msg.reactions.map(\.emoji)))
                    AppleReactionFlowLayout(spacing: 4) {
                        ForEach(orderedKeys, id: \.self) { emoji in
                            let list = grouped[emoji] ?? []
                            let iReacted = list.contains { $0.userId == session.userId }
                            Button {
                                Task { await toggleReaction(message: msg, emoji: emoji) }
                            } label: {
                                HStack(spacing: 3) {
                                    Text(emoji).font(.system(size: 13))
                                    if list.count > 1 {
                                        Text("\(list.count)")
                                            .font(.custom("Inter", size: 11).weight(.semibold))
                                            .foregroundStyle(iReacted ? TelefamColors.chatPurple : TelefamColors.textPrimary(scheme))
                                    }
                                }
                                .padding(.horizontal, 7)
                                .padding(.vertical, 3)
                                .background(iReacted ? TelefamColors.chatPurple.opacity(0.22) : TelefamColors.surface(scheme).opacity(0.92))
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .stroke(iReacted ? TelefamColors.chatPurple : TelefamColors.border(scheme), lineWidth: 0.8)
                                )
                                .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .frame(maxWidth: 260, alignment: mine ? .trailing : .leading)
                }
            }
            if !mine { Spacer(minLength: 48) }
        }
    }

    private func forwardedHeader(_ name: String, color: Color) -> some View {
        HStack(spacing: 4) {
            Image(systemName: "arrowshape.turn.up.forward")
                .font(.system(size: 10, weight: .semibold))
                .foregroundStyle(color)
            Text("Forwarded from \(name)")
                .font(.custom("Inter", size: 10.5).weight(.medium))
                .foregroundStyle(color)
                .lineLimit(1)
        }
    }

    private func voiceBubbleContent(_ msg: AppleChatMessage, mine: Bool) -> some View {
        let fg: Color = mine ? .white : TelefamColors.chatPurple
        let locked = msg.viewOnceConsumed || (msg.viewOnce && mine)
        return Button {
            guard !locked else { return }
            Task { await togglePlayVoice(msg) }
        } label: {
            HStack(spacing: 8) {
                Image(systemName: msg.viewOnceConsumed ? "checkmark.circle.fill" : ((msg.viewOnce && mine) ? "lock.fill" : (playingMsgId == msg.id ? "pause.fill" : "play.fill")))
                    .foregroundStyle(fg)
                    .frame(width: 30, height: 30)
                    .background(fg.opacity(0.18))
                    .clipShape(Circle())
                if msg.viewOnceConsumed {
                    Text("Opened").font(.custom("Inter", size: 13).weight(.medium)).foregroundStyle(mine ? .white : TelefamColors.textPrimary(scheme))
                } else if msg.viewOnce && mine {
                    Text("View-once voice").font(.custom("Inter", size: 13).weight(.medium)).foregroundStyle(.white)
                } else {
                    Text(formatDuration(msg.durationMs)).font(.custom("Inter", size: 13).weight(.medium)).foregroundStyle(mine ? .white : TelefamColors.textPrimary(scheme))
                }
                if msg.viewOnce {
                    Text("1")
                        .font(.custom("Inter", size: 10).weight(.bold))
                        .foregroundStyle(fg)
                        .frame(width: 18, height: 18)
                        .overlay(Circle().stroke(fg, lineWidth: 1.5))
                }
            }
        }
        .buttonStyle(.plain)
    }

    @ViewBuilder
    private var bottomBar: some View {
        if conversation.isBlockedByViewer || conversation.hasBlockedViewer {
            HStack {
                Image(systemName: "hand.raised.fill").foregroundStyle(TelefamColors.chatPurple)
                Text("Conversation blocked").font(.custom("Inter", size: 14).weight(.medium))
                Spacer()
                if conversation.isBlockedByViewer {
                    Button("Unblock") {
                        Task {
                            let res = await TelefamAppleSecurity.shared.mutateBlock(accessToken: session.accessToken, targetUserId: conversation.peerUserId, block: false)
                            if case .success(let r) = res {
                                conversation.isBlockedByViewer = r.isBlockedByViewer
                            }
                        }
                    }
                    .font(.custom("Inter", size: 14).weight(.bold))
                    .foregroundStyle(TelefamColors.chatPurple)
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
            .background(TelefamColors.surface(scheme).opacity(0.95))
            .clipShape(Capsule())
            .padding(10)
        } else if draftAudioUrl != nil {
            HStack(spacing: 8) {
                HStack(spacing: 10) {
                    Button {
                        if let u = draftAudioUrl { try? FileManager.default.removeItem(at: u) }
                        draftAudioUrl = nil
                    } label: { Image(systemName: "trash.fill").foregroundStyle(TelefamColors.crimson) }
                    Text(formatDuration(draftDurationMs)).font(.custom("Inter", size: 13).weight(.semibold))
                    Spacer()
                    Button { draftViewOnce.toggle() } label: {
                        Text("1")
                            .font(.custom("Inter", size: 12).weight(.bold))
                            .foregroundStyle(draftViewOnce ? .white : TelefamColors.chatPurple)
                            .frame(width: 26, height: 26)
                            .background(draftViewOnce ? TelefamColors.chatPurple : .clear)
                            .overlay(Circle().stroke(TelefamColors.chatPurple, lineWidth: 1.5))
                            .clipShape(Circle())
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
                .background(TelefamColors.surface(scheme).opacity(0.95))
                .clipShape(Capsule())

                Button { Task { await sendVoiceDraft() } } label: {
                    Image(systemName: "paperplane.fill")
                        .foregroundStyle(.white)
                        .frame(width: 44, height: 44)
                        .background(TelefamColors.chatPurple)
                        .clipShape(Circle())
                }
            }
            .padding(10)
        } else {
            HStack(spacing: 8) {
                HStack(spacing: 8) {
                    if editingMessage == nil {
                        Button {
                            showStickerDrawer.toggle()
                            if showStickerDrawer { Task { await loadCurrentStickers() } }
                        } label: {
                            Text("GIF")
                                .font(.custom("Inter", size: 10).weight(.bold))
                                .foregroundStyle(showStickerDrawer ? .white : TelefamColors.muted(scheme))
                                .frame(width: 32, height: 24)
                                .background(showStickerDrawer ? TelefamColors.chatPurple : .clear)
                                .overlay(RoundedRectangle(cornerRadius: 6).stroke(showStickerDrawer ? TelefamColors.chatPurple : TelefamColors.muted(scheme), lineWidth: 1.5))
                                .clipShape(RoundedRectangle(cornerRadius: 6))
                        }
                    }

                    TextField("Message", text: $composerText)
                        .textFieldStyle(.plain)
                        .onChange(of: composerText) { _, val in
                            Task { await TelefamChatEngine.shared.sendTyping(conversationId: conversation.conversationId, isTyping: !val.isEmpty) }
                        }

                    if composerText.isEmpty && editingMessage == nil {
                        Button { onOpenComingSoon("Gift") } label: {
                            Image(systemName: "gift").foregroundStyle(TelefamColors.muted(scheme))
                        }
                        Button { onOpenComingSoon("Attachment") } label: {
                            Image(systemName: "paperclip").foregroundStyle(TelefamColors.muted(scheme))
                        }
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .background(TelefamColors.surface(scheme).opacity(0.95))
                .clipShape(Capsule())

                if !composerText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || editingMessage != nil {
                    Button { Task { await sendText() } } label: {
                        Image(systemName: editingMessage != nil ? "checkmark" : "paperplane.fill")
                            .foregroundStyle(.white)
                            .frame(width: 44, height: 44)
                            .background(TelefamColors.chatPurple)
                            .clipShape(Circle())
                    }
                } else {
                    Image(systemName: isRecording ? "waveform" : "mic.fill")
                        .foregroundStyle(.white)
                        .frame(width: 44, height: 44)
                        .background(isRecording ? TelefamColors.crimson : TelefamColors.chatPurple)
                        .clipShape(Circle())
                        .gesture(
                            DragGesture(minimumDistance: 0)
                                .onChanged { _ in
                                    if !isRecording { startRecording() }
                                }
                                .onEnded { _ in
                                    finishRecording()
                                }
                        )
                }
            }
            .padding(10)
        }
    }

    private var stickerDrawer: some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                ForEach(["GIFS", "STICKERS", "CLIPS"], id: \.self) { t in
                    let label = t == "GIFS" ? "GIFs" : (t == "STICKERS" ? "Stickers" : "Clips")
                    Button {
                        stickerTab = t
                        Task { await loadCurrentStickers() }
                    } label: {
                        Text(label)
                            .font(.custom("Inter", size: 12.5).weight(.semibold))
                            .foregroundStyle(stickerTab == t ? .white : TelefamColors.textPrimary(scheme))
                            .frame(maxWidth: .infinity, minHeight: 32)
                            .background(stickerTab == t ? TelefamColors.chatPurple : TelefamColors.surface(scheme))
                            .clipShape(Capsule())
                    }
                }
            }
            ScrollView {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 84))], spacing: 8) {
                    ForEach(stickers) { item in
                        Button {
                            Task { await sendSticker(item) }
                        } label: {
                            if let url = URL(string: item.url) {
                                AsyncImage(url: url) { phase in
                                    if let img = phase.image { img.resizable().scaledToFit() }
                                    else { ProgressView().tint(TelefamColors.chatPurple) }
                                }
                                .frame(height: 82)
                            }
                        }
                    }
                }
            }
            .frame(height: 190)
        }
        .padding(12)
        .background(TelefamColors.background(scheme).opacity(0.97))
        .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
        .padding(.horizontal, 8)
    }

    private var safetyNumberSheet: some View {
        NavigationStack {
            VStack(spacing: 16) {
                Image(systemName: "checkmark.shield.fill")
                    .font(.system(size: 36))
                    .foregroundStyle(TelefamColors.chatPurple)
                Text(conversation.visibleName)
                    .font(.custom("Inter", size: 18).weight(.bold))
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                    ForEach(Array(safetyBlocks.enumerated()), id: \.offset) { _, block in
                        Text(block)
                            .font(.system(size: 14, weight: .bold, design: .monospaced))
                            .padding(.vertical, 8)
                            .frame(maxWidth: .infinity)
                            .background(TelefamColors.chatPurpleTint.opacity(scheme == .dark ? 0.2 : 1.0))
                            .clipShape(RoundedRectangle(cornerRadius: 8))
                    }
                }
                Spacer()
            }
            .padding()
            .navigationTitle("End-to-End Encryption")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { showSafetySheet = false } } }
        }
    }

    private var backupSheet: some View {
        NavigationStack {
            VStack(spacing: 12) {
                SecureField("6+ digit PIN", text: $pinInput).textFieldStyle(.roundedBorder)
                HStack {
                    Button("Save Backup") {
                        Task {
                            let ok = await TelefamChatEngine.shared.createAndUploadPinBackup(session: session, pin: pinInput)
                            backupToast = ok ? "Saved" : "Error has occurred, try again"
                        }
                    }
                    .buttonStyle(.borderedProminent).tint(TelefamColors.chatPurple)

                    Button("Recover") {
                        Task {
                            let ok = await TelefamChatEngine.shared.recoverPinBackup(session: session, pin: pinInput)
                            backupToast = ok ? "Restored" : "Error has occurred, try again"
                        }
                    }
                    .buttonStyle(.bordered)
                }
                Divider()
                SecureField("Pairing secret", text: $pairingSecret).textFieldStyle(.roundedBorder)
                Button("Generate Transfer Code") {
                    Task {
                        exportedCode = await TelefamChatEngine.shared.exportLinkedDeviceCode(userId: session.userId, pairingSecret: pairingSecret)
                    }
                }
                if let exportedCode {
                    Text(exportedCode).font(.caption).lineLimit(3)
                }
                if let backupToast {
                    Text(backupToast).foregroundStyle(TelefamColors.chatPurple)
                }
                Spacer()
            }
            .padding()
            .navigationTitle("Encrypted Key Backup")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { showBackupSheet = false } } }
        }
    }

    private var sharedMediaSheet: some View {
        NavigationStack {
            let mediaItems = messages.filter { ["GIF", "STICKER", "CLIP", "VOICE"].contains($0.envelopeType) }
            List(mediaItems) { item in
                HStack {
                    Image(systemName: item.envelopeType == "VOICE" ? "mic.fill" : "sparkles")
                        .foregroundStyle(TelefamColors.chatPurple)
                    Text(item.stickerTitle ?? item.plaintext)
                    Spacer()
                    Text(formatTime(item.createdAtEpochMs)).font(.caption).foregroundStyle(TelefamColors.muted(scheme))
                }
            }
            .navigationTitle("Media, links, docs")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { showSharedMedia = false } } }
        }
    }

    private func sendText() async {
        let trimmed = composerText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        if let editing = editingMessage {
            composerText = ""
            editingMessage = nil
            let res = await TelefamChatEngine.shared.editMessage(
                session: session,
                conversationId: conversation.conversationId,
                peerUserId: conversation.peerUserId,
                messageId: editing.id,
                newPlaintext: trimmed
            )
            switch res {
            case .success(let updated):
                messages = messages.map { $0.id == updated.id ? updated : $0 }
            case .noInternet:
                showToast("No internet, try again")
            case .rateLimited:
                showToast("Error has occurred, try again later")
            default:
                showToast("Error has occurred, try again")
            }
            return
        }

        let repId = replyTarget?.id
        replyTarget = nil
        composerText = ""
        let sent = await TelefamChatEngine.shared.enqueueAndSendMessage(
            session: session,
            conversationId: conversation.conversationId,
            peerUserId: conversation.peerUserId,
            envelopeType: "TEXT",
            plaintext: trimmed,
            replyToMessageId: repId
        )
        messages = await TelefamChatEngine.shared.readCachedMessages(userId: session.userId, conversationId: conversation.conversationId)
        if messages.isEmpty { messages = [sent] }
    }

    private func sendSticker(_ item: AppleStickerItem) async {
        showStickerDrawer = false
        let repId = replyTarget?.id
        replyTarget = nil
        let type = stickerTab == "GIFS" ? "GIF" : (stickerTab == "CLIPS" ? "CLIP" : "STICKER")
        _ = await TelefamChatEngine.shared.enqueueAndSendMessage(
            session: session,
            conversationId: conversation.conversationId,
            peerUserId: conversation.peerUserId,
            envelopeType: type,
            plaintext: item.title,
            sticker: item,
            replyToMessageId: repId
        )
        messages = await TelefamChatEngine.shared.readCachedMessages(userId: session.userId, conversationId: conversation.conversationId)
    }

    private func sendVoiceDraft() async {
        guard let url = draftAudioUrl else { return }
        let dur = draftDurationMs
        let vo = draftViewOnce
        let repId = replyTarget?.id
        replyTarget = nil
        draftAudioUrl = nil
        _ = await TelefamChatEngine.shared.enqueueAndSendMessage(
            session: session,
            conversationId: conversation.conversationId,
            peerUserId: conversation.peerUserId,
            envelopeType: "VOICE",
            plaintext: vo ? "View-once voice" : "Voice message",
            localAudioUrl: url,
            durationMs: dur,
            waveform: Array(repeating: 45, count: 20),
            viewOnce: vo,
            replyToMessageId: repId
        )
        try? FileManager.default.removeItem(at: url)
        messages = await TelefamChatEngine.shared.readCachedMessages(userId: session.userId, conversationId: conversation.conversationId)
    }

    private func loadCurrentStickers() async {
        let res = await TelefamChatEngine.shared.loadStickers(session: session, tab: stickerTab, query: stickerQuery)
        stickers = res.items
    }

    private func setDisappearing(_ ttl: Int64) async {
        if let updated = await TelefamChatEngine.shared.patchChatSettings(session: session, conversationId: conversation.conversationId, isMuted: nil, disappearingTtlSec: ttl) {
            conversation.disappearingTtlSec = updated.disappearingTtlSec
        }
    }

    private func startRecording() {
        #if os(iOS)
        let audioSession = AVAudioSession.sharedInstance()
        try? audioSession.setCategory(.playAndRecord, mode: .default)
        try? audioSession.setActive(true)
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("tf_rec_\(UUID().uuidString).m4a")
        let settings: [String: Any] = [
            AVFormatIDKey: Int(kAudioFormatMPEG4AAC),
            AVSampleRateKey: 44100,
            AVNumberOfChannelsKey: 1,
            AVEncoderAudioQualityKey: AVAudioQuality.medium.rawValue
        ]
        if let rec = try? AVAudioRecorder(url: url, settings: settings) {
            rec.record()
            recorder = rec
            recordStartDate = Date()
            isRecording = true
        }
        #endif
    }

    private func finishRecording() {
        #if os(iOS)
        isRecording = false
        let elapsed = Int((Date().timeIntervalSince(recordStartDate ?? Date())) * 1000.0)
        guard let rec = recorder else { return }
        let url = rec.url
        rec.stop()
        recorder = nil
        if elapsed >= 350 {
            draftAudioUrl = url
            draftDurationMs = elapsed
            draftViewOnce = false
        } else {
            try? FileManager.default.removeItem(at: url)
        }
        #endif
    }

    private func togglePlayVoice(_ msg: AppleChatMessage) async {
        #if os(iOS)
        if playingMsgId == msg.id {
            player?.stop()
            playingMsgId = nil
            if msg.viewOnce {
                await TelefamChatEngine.shared.consumeViewOnce(session: session, conversationId: conversation.conversationId, messageId: msg.id)
                messages = await TelefamChatEngine.shared.readCachedMessages(userId: session.userId, conversationId: conversation.conversationId)
            }
            return
        }
        var audioData: Data? = nil
        if let local = msg.localMediaPath, let d = try? Data(contentsOf: URL(fileURLWithPath: local)) {
            audioData = d
        } else if let remote = msg.mediaUrl {
            audioData = await TelefamChatEngine.shared.downloadVoiceData(session: session, remoteUrl: remote)
        }
        guard let audioData, let p = try? AVAudioPlayer(data: audioData) else { return }
        player = p
        playingMsgId = msg.id
        p.play()
        DispatchQueue.main.asyncAfter(deadline: .now() + p.duration + 0.15) {
            if playingMsgId == msg.id {
                playingMsgId = nil
                if msg.viewOnce {
                    Task {
                        await TelefamChatEngine.shared.consumeViewOnce(session: session, conversationId: conversation.conversationId, messageId: msg.id)
                        messages = await TelefamChatEngine.shared.readCachedMessages(userId: session.userId, conversationId: conversation.conversationId)
                    }
                }
            }
        }
        #endif
    }

    private func formatTime(_ ms: Int64) -> String {
        let df = DateFormatter()
        df.dateFormat = "h:mm a"
        return df.string(from: Date(timeIntervalSince1970: Double(ms) / 1000.0))
    }

    private func formatDuration(_ ms: Int) -> String {
        let s = max(0, ms / 1000)
        return String(format: "%d:%02d", s / 60, s % 60)
    }
}

private struct AppleTranslationPresentationModifier: ViewModifier {
    @Binding var isPresented: Bool
    let text: String

    func body(content: Content) -> some View {
        #if os(iOS) && canImport(Translation)
        if #available(iOS 17.4, *) {
            content.translationPresentation(isPresented: $isPresented, text: text)
        } else {
            content
        }
        #else
        content
        #endif
    }
}

public struct TelefamChatDoodleBackground: View {
    @Environment(\.colorScheme) private var scheme

    public init() {}

    public var body: some View {
        Canvas { ctx, size in
            let bg = scheme == .dark ? Color(red: 0.043, green: 0.043, blue: 0.059) : Color(red: 0.961, green: 0.953, blue: 1.0)
            let strokeColor = scheme == .dark
                ? TelefamColors.chatPurple.opacity(0.14)
                : TelefamColors.chatPurple.opacity(0.11)
            ctx.fill(Path(CGRect(origin: .zero, size: size)), with: .color(bg))

            let step: CGFloat = 112
            let cols = Int(size.width / step) + 2
            let rows = Int(size.height / step) + 2
            for r in 0..<rows {
                for c in 0..<cols {
                    let cx = CGFloat(c) * step + (r % 2 == 0 ? 22 : 66)
                    let cy = CGFloat(r) * step + 34
                    let rect = CGRect(x: cx - 12, y: cy - 9, width: 24, height: 18)
                    let kind = (r * 5 + c * 3) % 4
                    switch kind {
                    case 0:
                        ctx.stroke(Path(roundedRect: rect, cornerRadius: 6), with: .color(strokeColor), lineWidth: 1.3)
                    case 1:
                        ctx.stroke(Path(ellipseIn: CGRect(x: cx - 11, y: cy - 11, width: 22, height: 22)), with: .color(strokeColor), lineWidth: 1.3)
                    case 2:
                        var p = Path()
                        p.move(to: CGPoint(x: cx - 11, y: cy + 8))
                        p.addLine(to: CGPoint(x: cx + 11, y: cy))
                        p.addLine(to: CGPoint(x: cx - 11, y: cy - 8))
                        p.closeSubpath()
                        ctx.stroke(p, with: .color(strokeColor), lineWidth: 1.3)
                    default:
                        var p = Path()
                        p.move(to: CGPoint(x: cx - 8, y: cy))
                        p.addLine(to: CGPoint(x: cx + 8, y: cy))
                        p.move(to: CGPoint(x: cx, y: cy - 8))
                        p.addLine(to: CGPoint(x: cx, y: cy + 8))
                        ctx.stroke(p, with: .color(strokeColor), lineWidth: 1.3)
                    }
                }
            }
        }
    }
}
