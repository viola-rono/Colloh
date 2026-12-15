package com.telefam.developersforrum.app

import com.telefam.developersforrum.app.data.TelefamAuthRepository
import com.telefam.developersforrum.app.data.local.CachedContactEntity
import com.telefam.developersforrum.app.data.local.ContactsSyncMetaEntity
import com.telefam.developersforrum.app.data.local.FollowSyncStatus
import com.telefam.developersforrum.app.data.local.PendingFollowEntity
import com.telefam.developersforrum.app.ui.viewmodel.ContactsFilterTab
import com.telefam.developersforrum.app.ui.viewmodel.ContactsSortMode
import com.telefam.developersforrum.app.ui.viewmodel.HomeTab
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import org.junit.Assert.*
import org.junit.Test

class TelefamContactsCujTest {

    private fun sampleUsers(): List<CachedContactEntity> = listOf(
        CachedContactEntity(
            id = "u-1",
            displayName = "Collins Rono",
            username = "tele12524243",
            countryIso = "KE",
            avatarUrl = null,
            iFollow = false,
            followsMe = true,
            isFriend = false,
            mutualCount = 2,
            suggestionScore = 80,
            cachedOrderIndex = 0
        ),
        CachedContactEntity(
            id = "u-2",
            displayName = "Maxine Lavoo",
            username = "tele42062219",
            countryIso = "US",
            avatarUrl = null,
            iFollow = true,
            followsMe = true,
            isFriend = true,
            mutualCount = 5,
            suggestionScore = 95,
            cachedOrderIndex = 1
        ),
        CachedContactEntity(
            id = "u-3",
            displayName = "Amina Noor",
            username = "tele99887766",
            countryIso = "TZ",
            avatarUrl = null,
            iFollow = true,
            followsMe = false,
            isFriend = false,
            mutualCount = 0,
            suggestionScore = 60,
            cachedOrderIndex = 2
        ),
        CachedContactEntity(
            id = "u-4",
            displayName = "David Ochieng",
            username = "tele55443322",
            countryIso = "KE",
            avatarUrl = null,
            iFollow = false,
            followsMe = false,
            isFriend = false,
            mutualCount = 1,
            suggestionScore = 70,
            cachedOrderIndex = 3
        )
    )

    @Test
    fun `contacts hourly refresh TTL is strictly one hour`() {
        assertEquals(3_600_000L, TelefamAuthRepository.CONTACTS_REFRESH_TTL_MS)
        val meta = ContactsSyncMetaEntity(metaKey = "DEFAULT", lastSyncedEpochMs = 1_000L, serverEpochMs = 1_000L)
        assertTrue((3_601_000L - meta.lastSyncedEpochMs) >= TelefamAuthRepository.CONTACTS_REFRESH_TTL_MS)
        assertFalse((1_800_000L - meta.lastSyncedEpochMs) >= TelefamAuthRepository.CONTACTS_REFRESH_TTL_MS)
    }

    @Test
    fun `displayedContacts filters by tab, search query, country, mutual, and sorts accurately`() {
        val users = sampleUsers()

        val followersOnly = TelefamUiState(
            cachedContacts = users,
            contactsTab = ContactsFilterTab.FOLLOWERS
        ).displayedContacts
        assertEquals(listOf("u-2", "u-1"), followersOnly.map { it.id })

        val followingOnly = TelefamUiState(
            cachedContacts = users,
            contactsTab = ContactsFilterTab.FOLLOWING
        ).displayedContacts
        assertEquals(listOf("u-2", "u-3"), followingOnly.map { it.id })

        val searchByCountryName = TelefamUiState(
            cachedContacts = users,
            contactsSearchQuery = "kenya"
        ).displayedContacts
        assertEquals(listOf("u-1", "u-4"), searchByCountryName.map { it.id })

        val searchByUsername = TelefamUiState(
            cachedContacts = users,
            contactsSearchQuery = "tele42062219"
        ).displayedContacts
        assertEquals(listOf("u-2"), searchByUsername.map { it.id })

        val filterByCountryAndNameSort = TelefamUiState(
            cachedContacts = users,
            contactsCountryFilter = "KE",
            contactsSort = ContactsSortMode.NAME
        ).displayedContacts
        assertEquals(listOf("u-1", "u-4"), filterByCountryAndNameSort.map { it.id })

        val mutualSort = TelefamUiState(
            cachedContacts = users,
            contactsSort = ContactsSortMode.MUTUAL
        ).displayedContacts
        assertEquals(listOf("u-2", "u-1", "u-4", "u-3"), mutualSort.map { it.id })
    }

    @Test
    fun `contacts follow states, pending queue, and error states hold invariants`() {
        val users = sampleUsers()
        val u1 = users.first { it.id == "u-1" }
        val u2 = users.first { it.id == "u-2" }
        val u3 = users.first { it.id == "u-3" }
        val u4 = users.first { it.id == "u-4" }

        // Follow Back
        assertTrue(!u1.iFollow && u1.followsMe && !u1.isFriend)
        // Friends
        assertTrue(u2.iFollow && u2.followsMe && u2.isFriend)
        // Following
        assertTrue(u3.iFollow && !u3.followsMe && !u3.isFriend)
        // Follow
        assertTrue(!u4.iFollow && !u4.followsMe && !u4.isFriend)

        val pending = PendingFollowEntity(
            id = "flw-1",
            targetUserId = "u-4",
            desiredFollow = true,
            previousIFollow = false,
            previousIsFriend = false,
            idempotencyKey = "flw_key_12345678",
            status = FollowSyncStatus.QUEUED
        )
        assertEquals(FollowSyncStatus.QUEUED, pending.status)

        val rateLimitedUi = TelefamUiState(
            isAuthenticated = true,
            showContactsScreen = true,
            activeTab = HomeTab.HOME,
            cachedContacts = users,
            contactsBannerError = TelefamBannerError.RATE_LIMITED,
            pendingFollowSyncCount = 1
        )
        assertEquals(TelefamBannerError.RATE_LIMITED, rateLimitedUi.contactsBannerError)
        assertEquals(HomeTab.HOME, rateLimitedUi.activeTab)
        assertEquals(4, rateLimitedUi.displayedContacts.size)
    }
}
