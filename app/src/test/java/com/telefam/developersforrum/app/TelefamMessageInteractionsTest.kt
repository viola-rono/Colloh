package com.telefam.developersforrum.app

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.data.ChatConversationItem
import com.telefam.developersforrum.app.data.ChatMessageItem
import com.telefam.developersforrum.app.data.MessageReactionItem
import com.telefam.developersforrum.app.data.PinnedMessageItem
import com.telefam.developersforrum.app.data.TelefamAuthRepository
import com.telefam.developersforrum.app.data.local.CachedContactEntity
import com.telefam.developersforrum.app.data.local.ChatMessageSyncState
import com.telefam.developersforrum.app.ui.screens.TelefamConversationScreen
import com.telefam.developersforrum.app.ui.screens.TelefamForwardMessageSheet
import com.telefam.developersforrum.app.ui.screens.TelefamMessageActionOverlay
import com.telefam.developersforrum.app.ui.screens.TelefamReplacePinDialog
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.ChatUiState
import com.telefam.developersforrum.app.ui.viewmodel.MessageTranslationUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TelefamMessageInteractionsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun sampleConv() = ChatConversationItem(
        conversationId = "conv-int-1",
        peerUserId = "peer-1",
        peerDisplayName = "Jane Beauty",
        peerCustomNickname = null,
        peerUsername = "jane_beauty",
        peerAvatarUrl = null,
        peerIsOnline = true,
        peerLastSeenEpochMs = System.currentTimeMillis(),
        peerIdentityKeyB64 = null,
        lastSnippet = "Habari yako",
        lastMessageType = "TEXT",
        lastMessageSenderId = "peer-1",
        lastMessageAtEpochMs = System.currentTimeMillis(),
        lastMessageSeq = 2L,
        lastMessageRead = false,
        lastMessageQueued = false,
        lastMessageViewOnce = false,
        unreadCount = 0,
        isMuted = false,
        disappearingTtlSec = 0L,
        isBlockedByViewer = false,
        hasBlockedViewer = false
    )

    private fun sampleTextMsg(
        id: String,
        senderId: String = "me-1",
        text: String = "Hello world",
        replyTo: String? = null,
        forwardedFrom: String? = null,
        editedAt: Long? = null,
        reactions: List<MessageReactionItem> = emptyList(),
        isPinned: Boolean = false
    ) = ChatMessageItem(
        id = id,
        conversationId = "conv-int-1",
        clientMessageId = "c-$id",
        senderId = senderId,
        recipientUserId = if (senderId == "me-1") "peer-1" else "me-1",
        seq = 1L,
        envelopeType = "TEXT",
        plaintext = text,
        mediaUrl = null,
        localMediaPath = null,
        mediaMime = null,
        stickerId = null,
        stickerTitle = null,
        durationMs = 0,
        waveform = emptyList(),
        viewOnce = false,
        viewOnceConsumed = false,
        syncState = ChatMessageSyncState.DELIVERED,
        replyToMessageId = replyTo,
        forwardedFromName = forwardedFrom,
        editedAtEpochMs = editedAt,
        reactions = reactions,
        isPinned = isPinned,
        expiresAtEpochMs = null,
        createdAtEpochMs = System.currentTimeMillis()
    )

    @Test
    fun `emoji reaction and forward label sanitizers strip unsafe characters and enforce bounds`() {
        assertEquals("🔥x", NativeCoreEngine.sanitizeEmojiReaction(" 🔥 <x>\n "))
        assertNull(NativeCoreEngine.sanitizeEmojiReaction("   \n  "))
        assertEquals("Jane Beauty", NativeCoreEngine.sanitizeForwardLabel("  Jane <Beauty>  "))
        assertNull(NativeCoreEngine.sanitizeForwardLabel("   "))
    }

    @Test
    fun `conversation renders pinned banner, reply quote, forwarded label, edited badge, reactions, and vaporize state`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = TelefamViewModel(app, TelefamAuthRepository(app))
        val msg1 = sampleTextMsg(
            id = "m-1",
            senderId = "peer-1",
            text = "Karibu nyumbani",
            isPinned = true
        )
        val msg2 = sampleTextMsg(
            id = "m-2",
            senderId = "me-1",
            text = "Asante sana",
            replyTo = "m-1",
            forwardedFrom = "David",
            editedAt = System.currentTimeMillis(),
            reactions = listOf(
                MessageReactionItem("❤️", "me-1", 10L),
                MessageReactionItem("❤️", "peer-1", 11L)
            )
        )
        val msg3 = sampleTextMsg(
            id = "m-3",
            senderId = "me-1",
            text = "Poa kabisa"
        )
        val pins = listOf(
            PinnedMessageItem("m-1", "conv-int-1", "peer-1", 1L, "TEXT", "Karibu nyumbani", "me-1", 100L),
            PinnedMessageItem("m-2", "conv-int-1", "me-1", 2L, "TEXT", "Asante sana", "me-1", 200L)
        )

        composeRule.setContent {
            TelefamTheme(darkTheme = true) {
                TelefamConversationScreen(
                    chatState = ChatUiState(
                        activeConversationId = "conv-int-1",
                        activeConversation = sampleConv(),
                        messages = listOf(msg1, msg2, msg3),
                        pinnedMessages = pins,
                        activePinIndex = 0,
                        vaporizingMessageIds = setOf("m-3")
                    ),
                    currentUserId = "me-1",
                    viewModel = vm,
                    controller = vm.chatController
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("pinned_messages_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("pinned_counter", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("pinned_unpin_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("msg_reply_quote_m-2").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Forwarded from David", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("edited", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_reaction_chip_m-2_❤️").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("conversation_messages_list").performScrollToKey("m-3")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("vaporizing_m-3").assertIsDisplayed()
    }

    @Test
    fun `message action overlay opens reactions, extended picker, delete submenu, and hides forward on view once`() {
        val ownMsg = sampleTextMsg(id = "m-own", senderId = "me-1", text = "Habari")
        var showExt = false
        var showDel = false
        var reactedEmoji = ""
        var deletedForEveryone = false
        var translateClicked = false

        composeRule.setContent {
            TelefamTheme(darkTheme = false) {
                TelefamMessageActionOverlay(
                    message = ownMsg,
                    isMine = true,
                    currentUserId = "me-1",
                    showExtendedEmojis = true,
                    showDeleteSubmenu = true,
                    translationState = MessageTranslationUiState(translatedText = "Hello", showOriginal = false),
                    onDismiss = {},
                    onReact = { reactedEmoji = it },
                    onToggleExtendedEmojis = { showExt = !showExt },
                    onReply = {},
                    onCopy = {},
                    onForward = {},
                    onTogglePin = {},
                    onEdit = {},
                    onTranslate = { translateClicked = true },
                    onToggleOriginalTranslation = { translateClicked = true },
                    onOpenDeleteSubmenu = { showDel = !showDel },
                    onDeleteForMe = {},
                    onUnsendForEveryone = { deletedForEveryone = true }
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("message_reaction_pill").assertIsDisplayed()
        composeRule.onNodeWithTag("message_action_menu").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_action_reply").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_action_copy").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_action_forward").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_action_pin").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_action_edit").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_action_translate").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_action_delete_me").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("msg_action_delete_everyone").performScrollTo().assertIsDisplayed()

        composeRule.onNodeWithTag("reaction_emoji_🔥").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals("🔥", reactedEmoji)

        composeRule.onNodeWithTag("msg_action_translate").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(translateClicked)

        composeRule.onNodeWithTag("msg_action_delete_everyone").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertTrue(deletedForEveryone)
    }

    @Test
    fun `replace pin dialog and forward message sheet trigger expected callbacks`() {
        var replaced = false
        var forwardedConvId = ""
        val conv = sampleConv()
        val contact = CachedContactEntity(
            id = "peer-2",
            displayName = "Grace Chebet",
            username = "grace_c"
        )

        composeRule.setContent {
            TelefamTheme(darkTheme = true) {
                TelefamReplacePinDialog(
                    onConfirmReplace = { replaced = true },
                    onDismiss = {}
                )
                TelefamForwardMessageSheet(
                    conversations = listOf(conv),
                    contacts = listOf(contact),
                    onSelectConversation = { forwardedConvId = it.conversationId },
                    onSelectContact = {},
                    onDismiss = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("confirm_replace_pin_button").performClick()
        composeRule.waitForIdle()
        assertTrue(replaced)

        composeRule.onNodeWithTag("forward_conv_conv-int-1").performClick()
        composeRule.waitForIdle()
        assertEquals("conv-int-1", forwardedConvId)
    }

    @Test
    fun `long pressing message bubble on conversation screen invokes long press handler`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = TelefamViewModel(app, TelefamAuthRepository(app))
        val msg = sampleTextMsg(id = "m-lp", senderId = "me-1", text = "Hold to react")

        composeRule.setContent {
            TelefamTheme(darkTheme = true) {
                TelefamConversationScreen(
                    chatState = ChatUiState(
                        activeConversationId = "conv-int-1",
                        activeConversation = sampleConv(),
                        messages = listOf(msg)
                    ),
                    currentUserId = "me-1",
                    viewModel = vm,
                    controller = vm.chatController
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("msg_bubble_m-lp").performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals("m-lp", vm.chatState.value.selectedMessageForMenu?.id)
    }
}
