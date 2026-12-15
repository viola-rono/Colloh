package com.telefam.developersforrum.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.data.ChatConversationItem
import com.telefam.developersforrum.app.data.ChatMessageItem
import com.telefam.developersforrum.app.data.PeerDeviceBundleReply
import com.telefam.developersforrum.app.data.TelefamAuthRepository
import com.telefam.developersforrum.app.data.local.ChatMessageSyncState
import com.telefam.developersforrum.app.security.SignalE2eeManager
import com.telefam.developersforrum.app.security.TinkEncryptedVault
import com.telefam.developersforrum.app.ui.screens.TelefamChatsScreen
import com.telefam.developersforrum.app.ui.screens.TelefamConversationScreen
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ChatUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TelefamChatAndE2eeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `libsignal PQXDH session establishes and encrypts decrypts bidirectionally`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = TinkEncryptedVault(context)
        val aliceMgr = SignalE2eeManager(context, vault)
        val bobMgr = SignalE2eeManager(context, vault)

        val aliceId = "user-alice-1"
        val bobId = "user-bob-1"
        aliceMgr.ensureInitialized(aliceId, "dev-a1")
        val bobPublish = bobMgr.buildPublishBundlePayload(bobId, "dev-b1")

        val peerBundle = PeerDeviceBundleReply(
            userId = bobId,
            deviceId = bobPublish.deviceId,
            registrationId = bobPublish.registrationId,
            identityKeyB64 = bobPublish.identityKeyB64,
            signedPreKeyId = bobPublish.signedPreKeyId,
            signedPreKeyB64 = bobPublish.signedPreKeyB64,
            signedPreKeySigB64 = bobPublish.signedPreKeySigB64,
            oneTimePreKey = bobPublish.oneTimePreKeys.firstOrNull(),
            kyberPreKeyId = bobPublish.kyberPreKeyId,
            kyberPreKeyB64 = bobPublish.kyberPreKeyB64,
            kyberPreKeySigB64 = bobPublish.kyberPreKeySigB64
        )

        assertTrue(aliceMgr.establishSessionFromPeerBundles(aliceId, "dev-a1", bobId, listOf(peerBundle)))
        assertTrue(aliceMgr.hasSessionForPeer(aliceId, "dev-a1", bobId))

        val env1 = aliceMgr.encryptForPeer(aliceId, "dev-a1", bobId, "Hello Bob, E2EE works!")
        assertNotNull(env1)
        val plain1 = bobMgr.decryptFromPeer(bobId, "dev-b1", aliceId, env1!!.ciphertextB64, env1.signalMessageType)
        assertEquals("Hello Bob, E2EE works!", plain1)

        val replyEnv = bobMgr.encryptForPeer(bobId, "dev-b1", aliceId, "Loud and clear Alice!")
        assertNotNull(replyEnv)
        val plainReply = aliceMgr.decryptFromPeer(aliceId, "dev-a1", bobId, replyEnv!!.ciphertextB64, replyEnv.signalMessageType)
        assertEquals("Loud and clear Alice!", plainReply)
    }

    @Test
    fun `pin backup and linked device transfer restore identical signal identity across devices`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vault = TinkEncryptedVault(context)
        val mgr = SignalE2eeManager(context, vault)

        val userId = "user-recover-1"
        mgr.ensureInitialized(userId, "phone-old")
        val originalPub = mgr.getLocalIdentityKeyB64(userId, "phone-old")

        // 1. PIN-encrypted backup + recovery on new install
        val (blob, salt) = mgr.createPinBackupEnvelope(userId, "phone-old", "948201", iterations = 100_000)
        assertFalse(mgr.restoreFromPinBackup(userId, "phone-new", "000000", blob, salt, 100_000))
        assertTrue(mgr.restoreFromPinBackup(userId, "phone-new", "948201", blob, salt, 100_000))
        assertEquals(originalPub, mgr.getLocalIdentityKeyB64(userId, "phone-new"))

        // 2. Linked-device pairing transfer
        val transferCode = mgr.exportLinkedDeviceTransferCode(userId, "phone-old", "pair-secret-99")
        assertTrue(transferCode.startsWith("TELEFAM-LINK-V1:"))
        assertFalse(mgr.importLinkedDeviceTransferCode(userId, "tablet-2", transferCode, "wrong-secret"))
        assertTrue(mgr.importLinkedDeviceTransferCode(userId, "tablet-2", transferCode, "pair-secret-99"))
        assertEquals(originalPub, mgr.getLocalIdentityKeyB64(userId, "tablet-2"))

        // 3. Multi-account isolation on same device produces distinct scope hashes
        val scopeA = mgr.accountScopeHash("user-a", "same-dev")
        val scopeB = mgr.accountScopeHash("user-b", "same-dev")
        assertNotEquals(scopeA, scopeB)
    }

    @Test
    fun `voice AES-GCM encryption, safety number symmetry, chat sanitization, and waveform quantization`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val mgr = SignalE2eeManager(context, TinkEncryptedVault(context))

        val rawAudio = ByteArray(128) { (it * 7).toByte() }
        val (encBlob, meta) = mgr.encryptVoiceBytes(rawAudio)
        assertFalse(encBlob.contentEquals(rawAudio))
        val metaJson = mgr.encodeVoiceEnvelopeJson(meta)
        val decAudio = mgr.decryptVoiceBytes(encBlob, metaJson)
        assertArrayEquals(rawAudio, decAudio)

        // Symmetric 60-digit safety number regardless of caller order
        val codeAB = NativeCoreEngine.computeSafetyNumber60("uid-1", "keyA==", "uid-2", "keyB==")
        val codeBA = NativeCoreEngine.computeSafetyNumber60("uid-2", "keyB==", "uid-1", "keyA==")
        assertEquals(60, codeAB.length)
        assertTrue(codeAB.all { it in '0'..'9' })
        assertEquals(codeAB, codeBA)

        // Sanitization & waveform quantization
        val clean = NativeCoreEngine.sanitizeChatMessage("Hi <script>alert(1)</script>\u0007")
        assertFalse(clean.contains('<'))
        assertFalse(clean.contains('\u0007'))

        val bars = NativeCoreEngine.quantizeWaveform(intArrayOf(0, 50, 95, 20, 120, 10), 4)
        assertEquals(4, bars.size)
        assertTrue(bars.all { it in 12..100 })
    }

    @Test
    fun `chats screen renders filter pills, slim conversation row, and toggles search bar`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = TelefamViewModel(app, TelefamAuthRepository(app))
        val conv = ChatConversationItem(
            conversationId = "conv-1",
            peerUserId = "peer-1",
            peerDisplayName = "David Kiprotich",
            peerCustomNickname = null,
            peerUsername = "tele202020",
            peerAvatarUrl = null,
            peerIsOnline = true,
            peerLastSeenEpochMs = System.currentTimeMillis(),
            peerIdentityKeyB64 = null,
            lastSnippet = "Alright, see you later",
            lastMessageType = "TEXT",
            lastMessageSenderId = "peer-1",
            lastMessageAtEpochMs = System.currentTimeMillis(),
            lastMessageSeq = 1L,
            lastMessageRead = false,
            lastMessageQueued = false,
            lastMessageViewOnce = false,
            unreadCount = 2,
            isMuted = false,
            disappearingTtlSec = 0L,
            isBlockedByViewer = false,
            hasBlockedViewer = false
        )

        composeRule.setContent {
            val liveState by vm.chatState.collectAsState()
            TelefamTheme(darkTheme = true) {
                TelefamChatsScreen(
                    chatState = liveState.copy(conversations = listOf(conv), totalUnreadCount = 2),
                    currentUserId = "me-1",
                    viewModel = vm,
                    controller = vm.chatController
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chats_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("chats_tab_all").assertIsDisplayed()
        composeRule.onNodeWithTag("chats_tab_groups").assertIsDisplayed()
        composeRule.onNodeWithTag("chats_tab_channels").assertIsDisplayed()
        composeRule.onNodeWithTag("chat_row_conv-1").assertIsDisplayed()
        composeRule.onNodeWithText("David Kiprotich").assertIsDisplayed()
        composeRule.onNodeWithText("2").assertIsDisplayed()

        composeRule.onNodeWithTag("chats_search_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chats_search_input").assertIsDisplayed()
    }

    @Test
    fun `conversation screen renders empty greeting card and swaps gift attachment for send while typing`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = TelefamViewModel(app, TelefamAuthRepository(app))
        val conv = ChatConversationItem(
            conversationId = "conv-empty",
            peerUserId = "peer-2",
            peerDisplayName = "Grace Chebet",
            peerCustomNickname = null,
            peerUsername = "tele303030",
            peerAvatarUrl = null,
            peerIsOnline = false,
            peerLastSeenEpochMs = 0L,
            peerIdentityKeyB64 = null,
            lastSnippet = "",
            lastMessageType = "TEXT",
            lastMessageSenderId = null,
            lastMessageAtEpochMs = 0L,
            lastMessageSeq = 0L,
            lastMessageRead = false,
            lastMessageQueued = false,
            lastMessageViewOnce = false,
            unreadCount = 0,
            isMuted = false,
            disappearingTtlSec = 0L,
            isBlockedByViewer = false,
            hasBlockedViewer = false
        )

        composeRule.setContent {
            val liveState by vm.chatState.collectAsState()
            TelefamTheme(darkTheme = true) {
                TelefamConversationScreen(
                    chatState = liveState.copy(
                        activeConversationId = conv.conversationId,
                        activeConversation = conv,
                        messages = emptyList()
                    ),
                    currentUserId = "me-1",
                    viewModel = vm,
                    controller = vm.chatController
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_empty_greeting_card").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_gif_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_gift_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_attach_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_send_button").assertDoesNotExist()

        composeRule.onNodeWithTag("composer_message_input").performTextInput("Hi Grace")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("composer_send_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_gift_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_attach_button").assertDoesNotExist()
    }

    @Test
    fun `conversation screen renders typing composer state, view once voice badge, and blocked banner`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = TelefamViewModel(app, TelefamAuthRepository(app))
        val activeConv = ChatConversationItem(
            conversationId = "conv-2",
            peerUserId = "peer-3",
            peerDisplayName = "Allocious Kipkosgei",
            peerCustomNickname = null,
            peerUsername = "tele404040",
            peerAvatarUrl = null,
            peerIsOnline = true,
            peerLastSeenEpochMs = System.currentTimeMillis(),
            peerIdentityKeyB64 = null,
            lastSnippet = "Voice note",
            lastMessageType = "VOICE",
            lastMessageSenderId = "peer-3",
            lastMessageAtEpochMs = System.currentTimeMillis(),
            lastMessageSeq = 1L,
            lastMessageRead = false,
            lastMessageQueued = false,
            lastMessageViewOnce = true,
            unreadCount = 0,
            isMuted = false,
            disappearingTtlSec = 86400L,
            isBlockedByViewer = false,
            hasBlockedViewer = false
        )
        val viewOnceMsg = ChatMessageItem(
            id = "msg-v1",
            conversationId = "conv-2",
            clientMessageId = "c-v1",
            senderId = "peer-3",
            recipientUserId = "me-1",
            seq = 1L,
            envelopeType = "VOICE",
            plaintext = "",
            mediaUrl = null,
            localMediaPath = null,
            mediaMime = "audio/mp4",
            stickerId = null,
            stickerTitle = null,
            durationMs = 4500,
            waveform = listOf(20, 50, 80, 40, 60),
            viewOnce = true,
            viewOnceConsumed = false,
            syncState = ChatMessageSyncState.SENT,
            expiresAtEpochMs = null,
            createdAtEpochMs = System.currentTimeMillis()
        )

        composeRule.setContent {
            TelefamTheme(darkTheme = false) {
                TelefamConversationScreen(
                    chatState = ChatUiState(
                        activeConversationId = "conv-2",
                        activeConversation = activeConv,
                        messages = listOf(viewOnceMsg),
                        composerText = "Hello"
                    ),
                    currentUserId = "me-1",
                    viewModel = vm,
                    controller = vm.chatController
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("voice_bubble_msg-v1").assertIsDisplayed()
        composeRule.onNodeWithText("1").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_send_button").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_gift_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_attach_button").assertDoesNotExist()
        composeRule.onNodeWithTag("composer_message_input").performTextInput("!")
    }

    @Test
    fun `conversation screen locks composer and shows unblock banner when peer is blocked`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = TelefamViewModel(app, TelefamAuthRepository(app))
        val blockedConv = ChatConversationItem(
            conversationId = "conv-blocked",
            peerUserId = "peer-4",
            peerDisplayName = "Blocked User",
            peerCustomNickname = null,
            peerUsername = "tele505050",
            peerAvatarUrl = null,
            peerIsOnline = false,
            peerLastSeenEpochMs = 0L,
            peerIdentityKeyB64 = null,
            lastSnippet = "",
            lastMessageType = "TEXT",
            lastMessageSenderId = null,
            lastMessageAtEpochMs = 0L,
            lastMessageSeq = 0L,
            lastMessageRead = false,
            lastMessageQueued = false,
            lastMessageViewOnce = false,
            unreadCount = 0,
            isMuted = false,
            disappearingTtlSec = 0L,
            isBlockedByViewer = true,
            hasBlockedViewer = false
        )

        composeRule.setContent {
            TelefamTheme(darkTheme = true) {
                TelefamConversationScreen(
                    chatState = ChatUiState(
                        activeConversationId = blockedConv.conversationId,
                        activeConversation = blockedConv,
                        messages = emptyList()
                    ),
                    currentUserId = "me-1",
                    viewModel = vm,
                    controller = vm.chatController
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("chat_blocked_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("composer_message_input").assertDoesNotExist()
    }
}
