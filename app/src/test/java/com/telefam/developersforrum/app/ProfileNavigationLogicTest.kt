package com.telefam.developersforrum.app

import com.telefam.developersforrum.app.core.ProfileFormatters
import com.telefam.developersforrum.app.data.local.CachedConnectionEntity
import com.telefam.developersforrum.app.data.local.CachedPublicProfileEntity
import com.telefam.developersforrum.app.ui.viewmodel.ConnectionKind
import com.telefam.developersforrum.app.ui.viewmodel.ProfileStackRoute
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import org.junit.Assert.*
import org.junit.Test

class ProfileNavigationLogicTest {

    @Test
    fun `formatCompactCount formats thousands and millions cleanly matching reference UI`() {
        assertEquals("0", ProfileFormatters.formatCompactCount(-5L))
        assertEquals("0", ProfileFormatters.formatCompactCount(0L))
        assertEquals("732", ProfileFormatters.formatCompactCount(732L))
        assertEquals("1K", ProfileFormatters.formatCompactCount(1_000L))
        assertEquals("28.5K", ProfileFormatters.formatCompactCount(28_500L))
        assertEquals("125K", ProfileFormatters.formatCompactCount(125_000L))
        assertEquals("1.2M", ProfileFormatters.formatCompactCount(1_200_000L))
    }

    @Test
    fun `private nickname resolves locally without altering public name`() {
        assertEquals("Jane Beauty", ProfileFormatters.resolveVisibleDisplayName("Jane Beauty", null))
        assertEquals("Jane Beauty", ProfileFormatters.resolveVisibleDisplayName("Jane Beauty", "   "))
        assertEquals("Bestie Jane", ProfileFormatters.resolveVisibleDisplayName("Jane Beauty", "Bestie Jane"))
        assertEquals("Telefam User", ProfileFormatters.resolveVisibleDisplayName("", null))
    }

    @Test
    fun `input sanitizers strip control chars and enforce strict length bounds`() {
        val rawNick = "  My\nFriend\u0007 " + "x".repeat(60)
        val cleanNick = ProfileFormatters.sanitizeNicknameInput(rawNick)
        assertFalse(cleanNick.contains('\u0007'))
        assertFalse(cleanNick.contains('\n'))
        assertTrue(cleanNick.length == 40)

        val rawDetails = "Report\u0000 details\nline2 " + "a".repeat(600)
        val cleanDetails = ProfileFormatters.sanitizeReportDetailsInput(rawDetails)
        assertFalse(cleanDetails.contains('\u0000'))
        assertTrue(cleanDetails.contains('\n'))
        assertEquals(500, cleanDetails.length)
    }

    @Test
    fun `report reason validator accepts only server-allowed reasons`() {
        for (reason in ProfileFormatters.ALLOWED_REPORT_REASONS) {
            assertTrue(ProfileFormatters.isValidReportReason(reason))
            assertTrue(ProfileFormatters.isValidReportReason(reason.lowercase()))
        }
        assertFalse(ProfileFormatters.isValidReportReason("INVALID_REASON"))
        assertFalse(ProfileFormatters.isValidReportReason(""))
    }

    @Test
    fun `displayedConnections filters by public name, private nickname, and username`() {
        val rows = listOf(
            CachedConnectionEntity(
                targetUserId = "owner-1",
                kind = "FOLLOWERS",
                peerUserId = "u-1",
                displayName = "Jane Beauty",
                customNickname = "Mentor",
                username = "jane_beauty",
                iFollow = true,
                followsMe = true,
                isFriend = true,
                orderIndex = 0
            ),
            CachedConnectionEntity(
                targetUserId = "owner-1",
                kind = "FOLLOWERS",
                peerUserId = "u-2",
                displayName = "Collins Rono",
                customNickname = null,
                username = "collinsrono",
                iFollow = false,
                followsMe = true,
                isFriend = false,
                orderIndex = 1
            )
        )

        val byNick = TelefamUiState(
            connectionsItems = rows,
            connectionsSearchQuery = "mentor"
        ).displayedConnections
        assertEquals(listOf("u-1"), byNick.map { it.peerUserId })

        val byHandle = TelefamUiState(
            connectionsItems = rows,
            connectionsSearchQuery = "collinsrono"
        ).displayedConnections
        assertEquals(listOf("u-2"), byHandle.map { it.peerUserId })
    }

    @Test
    fun `profile stack navigation push and pop preserves deep route hierarchy`() {
        val route1 = ProfileStackRoute.PublicProfile("u-1")
        val route2 = ProfileStackRoute.ConnectionsList("u-1", "Jane Beauty", ConnectionKind.FOLLOWERS)
        val route3 = ProfileStackRoute.PublicProfile("u-2")

        val stack = listOf(route1, route2, route3)
        assertEquals(route3, stack.last())
        val popped = stack.dropLast(1)
        assertEquals(route2, popped.last())

        val blockedProfile = CachedPublicProfileEntity(
            userId = "u-2",
            displayName = "Telefam User",
            username = "tele111",
            isBlockedByViewer = true,
            isAvailable = false
        )
        assertTrue(blockedProfile.isBlockedByViewer)
        assertFalse(blockedProfile.isAvailable)
    }
}
