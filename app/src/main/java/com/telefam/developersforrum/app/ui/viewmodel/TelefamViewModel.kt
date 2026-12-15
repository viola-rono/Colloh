package com.telefam.developersforrum.app.ui.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.firebase.auth.PhoneAuthProvider
import com.telefam.developersforrum.app.core.CountryOption
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.core.ProfileFormatters
import com.telefam.developersforrum.app.data.GoogleSignInOutcome
import com.telefam.developersforrum.app.data.OtpDispatchOutcome
import com.telefam.developersforrum.app.data.ProfileSyncWorker
import com.telefam.developersforrum.app.data.RealtimeEventReply
import com.telefam.developersforrum.app.data.TelefamAuthRepository
import com.telefam.developersforrum.app.data.TelefamOutcome
import com.telefam.developersforrum.app.data.local.CachedConnectionEntity
import com.telefam.developersforrum.app.data.local.CachedContactEntity
import com.telefam.developersforrum.app.data.local.CachedPublicProfileEntity
import com.telefam.developersforrum.app.data.local.PendingUploadEntity
import com.telefam.developersforrum.app.security.CropViewportParams
import com.telefam.developersforrum.app.security.DeviceIntegrityReport
import com.telefam.developersforrum.app.security.VaultSessionState
import kotlinx.coroutines.Job
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

enum class AuthStep {
    PHONE_ENTRY,
    OTP_VERIFY
}

enum class HomeTab {
    HOME,
    REELS,
    POST,
    CHATS,
    PROFILE
}

enum class ProfileContentTab {
    POSTS,
    REPOSTS,
    LOCKED,
    SAVED
}

enum class ContactsFilterTab {
    ALL,
    FOLLOWERS,
    FOLLOWING
}

enum class ContactsSortMode {
    DEFAULT,
    NAME,
    COUNTRY,
    MUTUAL
}

enum class ConnectionKind {
    FOLLOWERS,
    FOLLOWING,
    SUBSCRIBERS
}

enum class PublicProfileTab {
    POSTS,
    REELS,
    REPOST
}

sealed interface ProfileStackRoute {
    data class PublicProfile(val userId: String) : ProfileStackRoute
    data class ConnectionsList(
        val targetUserId: String,
        val title: String,
        val kind: ConnectionKind
    ) : ProfileStackRoute
}

enum class TelefamBannerError {
    NONE,
    NO_INTERNET,
    GENERIC_ERROR,
    INVALID_PHONE,
    RATE_LIMITED
}

data class CropDraftState(
    val stagedFile: File,
    val previewBitmap: Bitmap,
    val isAvatar: Boolean,
    val slotIndex: Int
)

data class TelefamUiState(
    val isAuthenticated: Boolean = false,
    val session: VaultSessionState? = null,
    val authStep: AuthStep = AuthStep.PHONE_ENTRY,
    val selectedCountry: CountryOption = NativeCoreEngine.defaultCountry,
    val countryQuery: String = "",
    val phoneInput: String = "",
    val isPhoneFormatValid: Boolean = false,
    val formattedE164: String = "",
    val otpDigits: List<String> = List(6) { "" },
    val resendSecondsRemaining: Int = 0,
    val isLoading: Boolean = false,
    val bannerError: TelefamBannerError = TelefamBannerError.NONE,
    val integrityReport: DeviceIntegrityReport = DeviceIntegrityReport("TRUSTED", false, null),
    val activeTab: HomeTab = HomeTab.HOME,
    val activeProfileTab: ProfileContentTab = ProfileContentTab.POSTS,
    val isSyncingOfflineProfile: Boolean = false,
    val activeComingSoonTitle: String? = null,
    val pendingUploads: List<PendingUploadEntity> = emptyList(),
    val cropDraft: CropDraftState? = null,
    val showEditProfileSheet: Boolean = false,
    val showBackgroundManagerSheet: Boolean = false,
    val isSavingProfile: Boolean = false,
    val profileBannerError: TelefamBannerError = TelefamBannerError.NONE,
    val showPhoneStepUpModal: Boolean = false,
    val stepUpAuthStep: AuthStep = AuthStep.PHONE_ENTRY,
    val stepUpCountry: CountryOption = NativeCoreEngine.defaultCountry,
    val stepUpCountryQuery: String = "",
    val stepUpPhoneInput: String = "",
    val isStepUpPhoneValid: Boolean = false,
    val stepUpFormattedE164: String = "",
    val stepUpOtpDigits: List<String> = List(6) { "" },
    val stepUpResendSecondsRemaining: Int = 0,
    val isStepUpLoading: Boolean = false,
    val stepUpError: TelefamBannerError = TelefamBannerError.NONE,
    val showContactsScreen: Boolean = false,
    val contactsTab: ContactsFilterTab = ContactsFilterTab.ALL,
    val contactsSort: ContactsSortMode = ContactsSortMode.DEFAULT,
    val contactsCountryFilter: String? = null,
    val contactsMutualOnlyFilter: Boolean = false,
    val contactsSearchQuery: String = "",
    val showContactsFilterSheet: Boolean = false,
    val cachedContacts: List<CachedContactEntity> = emptyList(),
    val remoteContactsPageItems: List<CachedContactEntity>? = null,
    val contactsHasMore: Boolean = false,
    val contactsNextOffset: Int = 0,
    val isContactsInitialLoading: Boolean = false,
    val isContactsRefreshing: Boolean = false,
    val isContactsLoadingMore: Boolean = false,
    val contactsBannerError: TelefamBannerError = TelefamBannerError.NONE,
    val mutatingFollowUserIds: Set<String> = emptySet(),
    val pendingFollowSyncCount: Int = 0,
    val profileNavStack: List<ProfileStackRoute> = emptyList(),
    val activePublicProfile: CachedPublicProfileEntity? = null,
    val activePublicProfileBackgroundUrls: List<String> = emptyList(),
    val activePublicProfileTab: PublicProfileTab = PublicProfileTab.POSTS,
    val isPublicProfileLoading: Boolean = false,
    val isPublicProfileRefreshing: Boolean = false,
    val publicProfileError: TelefamBannerError = TelefamBannerError.NONE,
    val isMutatingPublicProfileBlock: Boolean = false,
    val showNicknameDialog: Boolean = false,
    val nicknameDraft: String = "",
    val isSavingNickname: Boolean = false,
    val showBlockConfirmDialog: Boolean = false,
    val showReportModal: Boolean = false,
    val reportStep: Int = 1,
    val reportReason: String = "",
    val reportDetails: String = "",
    val reportAlsoBlock: Boolean = false,
    val isSubmittingReport: Boolean = false,
    val reportError: TelefamBannerError = TelefamBannerError.NONE,
    val reportReferenceId: String? = null,
    val profileActionToastMessage: String? = null,
    val connectionsKind: ConnectionKind = ConnectionKind.FOLLOWERS,
    val connectionsSearchQuery: String = "",
    val connectionsItems: List<CachedConnectionEntity> = emptyList(),
    val remoteConnectionsPageItems: List<CachedConnectionEntity>? = null,
    val isConnectionsLoading: Boolean = false,
    val isConnectionsRefreshing: Boolean = false,
    val isConnectionsLoadingMore: Boolean = false,
    val connectionsHasMore: Boolean = false,
    val connectionsNextOffset: Int = 0,
    val connectionsTotalCount: Long = 0L,
    val connectionsError: TelefamBannerError = TelefamBannerError.NONE
) {
    val isSensitiveActionBlocked: Boolean get() = integrityReport.suspectedTamper
    val filteredCountries: List<CountryOption> get() = NativeCoreEngine.searchCountries(countryQuery)
    val filteredStepUpCountries: List<CountryOption> get() = NativeCoreEngine.searchCountries(stepUpCountryQuery)

    val displayedContacts: List<CachedContactEntity>
        get() {
            val baseList = remoteContactsPageItems ?: cachedContacts
            val q = contactsSearchQuery.trim().lowercase()
            return baseList
                .asSequence()
                .filter { item ->
                    when (contactsTab) {
                        ContactsFilterTab.ALL -> true
                        ContactsFilterTab.FOLLOWERS -> item.followsMe
                        ContactsFilterTab.FOLLOWING -> item.iFollow
                    }
                }
                .filter { item ->
                    !contactsMutualOnlyFilter || item.isFriend || item.followsMe || item.mutualCount > 0
                }
                .filter { item ->
                    contactsCountryFilter == null || item.countryIso.equals(contactsCountryFilter, ignoreCase = true)
                }
                .filter { item ->
                    if (q.isBlank()) true
                    else {
                        val countryName = item.countryIso?.let { iso ->
                            runCatching { Locale.Builder().setRegion(iso).build().getDisplayCountry(Locale.ENGLISH).lowercase() }.getOrNull()
                        }.orEmpty()
                        item.displayName.lowercase().contains(q) ||
                            (item.customNickname?.lowercase()?.contains(q) == true) ||
                            item.username.lowercase().contains(q) ||
                            (item.countryIso?.lowercase()?.contains(q) == true) ||
                            countryName.contains(q)
                    }
                }
                .let { seq ->
                    if (remoteContactsPageItems != null && !contactsMutualOnlyFilter) seq.toList()
                    else when (contactsSort) {
                        ContactsSortMode.DEFAULT -> seq.sortedByDescending { it.suggestionScore }.toList()
                        ContactsSortMode.NAME -> seq.sortedBy {
                            ProfileFormatters.resolveVisibleDisplayName(it.displayName, it.customNickname).lowercase()
                        }.toList()
                        ContactsSortMode.COUNTRY -> seq.sortedBy { it.countryIso ?: "ZZ" }.toList()
                        ContactsSortMode.MUTUAL -> seq.sortedWith(
                            compareByDescending<CachedContactEntity> { it.mutualCount }
                                .thenByDescending { it.followsMe }
                                .thenByDescending { it.suggestionScore }
                        ).toList()
                    }
                }
        }

    val displayedConnections: List<CachedConnectionEntity>
        get() {
            val base = remoteConnectionsPageItems ?: connectionsItems
            val q = connectionsSearchQuery.trim().lowercase()
            return if (q.isBlank()) base
            else base.filter { item ->
                item.displayName.lowercase().contains(q) ||
                    (item.customNickname?.lowercase()?.contains(q) == true) ||
                    item.username.lowercase().contains(q)
            }
        }
}

class TelefamViewModel(
    application: Application,
    private val repository: TelefamAuthRepository
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(TelefamUiState())
    val uiState: StateFlow<TelefamUiState> = _uiState.asStateFlow()

    private var verificationId: String? = null
    private var resendToken: PhoneAuthProvider.ForceResendingToken? = null
    private var countdownJob: Job? = null

    private var stepUpVerificationId: String? = null
    private var stepUpResendToken: PhoneAuthProvider.ForceResendingToken? = null
    private var stepUpCountdownJob: Job? = null
    private var contactsSearchJob: Job? = null
    private var connectionsSearchJob: Job? = null
    private var activeProfileObserverJob: Job? = null
    private var activeConnectionsObserverJob: Job? = null
    private var activeReportIdempotencyKey: String? = null

    val chatController: TelefamChatController = TelefamChatController(
        appContext = application.applicationContext,
        scope = viewModelScope,
        chatRepo = repository.createChatRepository(),
        currentUserIdProvider = { _uiState.value.session?.userId },
        isSensitiveBlockedProvider = { _uiState.value.isSensitiveActionBlocked }
    )
    val chatState: StateFlow<ChatUiState> = chatController.state

    init {
        val suggested = NativeCoreEngine.suggestInitialCountry(application.applicationContext)
        val cached = repository.readCachedSession()
        val cachedCountry = cached?.countryIso?.let { NativeCoreEngine.countryByIso(it) } ?: suggested
        _uiState.update {
            it.copy(
                selectedCountry = suggested,
                stepUpCountry = cachedCountry,
                isAuthenticated = cached != null && cached.refreshToken.isNotBlank(),
                session = cached,
                showPhoneStepUpModal = cached?.requiresPhoneStepUp == true
            )
        }
        if (cached != null && cached.refreshToken.isNotBlank()) {
            chatController.startSession()
        }

        viewModelScope.launch {
            repository.observePendingUploads().collect { queue ->
                _uiState.update { it.copy(pendingUploads = queue) }
            }
        }

        viewModelScope.launch {
            repository.observeCachedContacts().collect { rows ->
                _uiState.update { state ->
                    val syncedRemote = state.remoteContactsPageItems?.map { remoteItem ->
                        val localOverride = rows.firstOrNull { it.id == remoteItem.id }
                        if (localOverride != null) {
                            remoteItem.copy(
                                customNickname = localOverride.customNickname,
                                iFollow = localOverride.iFollow,
                                followsMe = localOverride.followsMe,
                                isFriend = localOverride.isFriend
                            )
                        } else remoteItem
                    }
                    state.copy(
                        cachedContacts = rows,
                        remoteContactsPageItems = syncedRemote
                    )
                }
            }
        }

        viewModelScope.launch {
            repository.observePendingFollowCount().collect { cnt ->
                _uiState.update { it.copy(pendingFollowSyncCount = cnt) }
            }
        }

        repository.startConnectivityAutoSync(
            onProfileUpdated = { updatedSession ->
                _uiState.update {
                    it.copy(
                        session = updatedSession,
                        showPhoneStepUpModal = updatedSession.requiresPhoneStepUp || it.showPhoneStepUpModal
                    )
                }
            },
            onContactsSynced = {
                if (_uiState.value.showContactsScreen) {
                    loadContacts(force = true, isPullToRefresh = false)
                }
                when (val top = _uiState.value.profileNavStack.lastOrNull()) {
                    is ProfileStackRoute.PublicProfile -> refreshPublicProfile(top.userId, force = true, isPullToRefresh = false)
                    is ProfileStackRoute.ConnectionsList -> loadConnections(top.targetUserId, _uiState.value.connectionsKind, force = true, isPullToRefresh = false)
                    null -> Unit
                }
            },
            onRealtimeEvent = { event ->
                handleRealtimeEventUi(event)
            }
        )

        viewModelScope.launch {
            val report = repository.evaluateIntegrity()
            _uiState.update { it.copy(integrityReport = report) }
            if (cached != null && cached.refreshToken.isNotBlank()) {
                syncProfileSilently()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        chatController.resetOnSignOut()
        repository.stopConnectivityAutoSync()
        _uiState.value.cropDraft?.let { draft ->
            runCatching {
                if (!draft.previewBitmap.isRecycled) draft.previewBitmap.recycle()
                draft.stagedFile.delete()
            }
        }
    }

    fun attemptSilentSignIn(activityContext: Context) {
        if (_uiState.value.isAuthenticated) return
        viewModelScope.launch {
            when (val res = repository.attemptSilentGoogleSignIn(activityContext)) {
                is GoogleSignInOutcome.Success -> {
                    val country = res.session.countryIso?.let { NativeCoreEngine.countryByIso(it) }
                        ?: _uiState.value.selectedCountry
                    _uiState.update {
                        it.copy(
                            isAuthenticated = true,
                            session = res.session,
                            stepUpCountry = country,
                            showPhoneStepUpModal = res.session.requiresPhoneStepUp,
                            bannerError = TelefamBannerError.NONE
                        )
                    }
                    chatController.startSession()
                }
                else -> Unit
            }
        }
    }

    fun updateCountryQuery(query: String) {
        _uiState.update { it.copy(countryQuery = query) }
    }

    fun selectCountry(country: CountryOption) {
        val normalized = NativeCoreEngine.validateAndNormalizePhone(country, _uiState.value.phoneInput)
        _uiState.update {
            it.copy(
                selectedCountry = country,
                countryQuery = "",
                isPhoneFormatValid = normalized != null,
                formattedE164 = normalized.orEmpty(),
                bannerError = TelefamBannerError.NONE
            )
        }
    }

    fun updatePhoneInput(input: String) {
        val filtered = input.filter { it.isDigit() || it == ' ' || it == '-' }.take(18)
        val normalized = NativeCoreEngine.validateAndNormalizePhone(_uiState.value.selectedCountry, filtered)
        _uiState.update {
            it.copy(
                phoneInput = filtered,
                isPhoneFormatValid = normalized != null,
                formattedE164 = normalized.orEmpty(),
                bannerError = TelefamBannerError.NONE
            )
        }
    }

    fun sendOtp(activityContext: Context) {
        val current = _uiState.value
        if (current.isLoading || current.isSensitiveActionBlocked) return
        val normalized = NativeCoreEngine.validateAndNormalizePhone(current.selectedCountry, current.phoneInput)
        if (normalized == null) {
            _uiState.update { it.copy(bannerError = TelefamBannerError.INVALID_PHONE) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, bannerError = TelefamBannerError.NONE) }
            when (
                val outcome = repository.requestPhoneOtp(
                    activityContext = activityContext,
                    e164Phone = normalized,
                    suggestedCountryIso = current.selectedCountry.isoCode,
                    resendToken = if (current.authStep == AuthStep.OTP_VERIFY) resendToken else null
                )
            ) {
                is OtpDispatchOutcome.CodeSent -> {
                    verificationId = outcome.verificationId
                    resendToken = outcome.resendToken
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            authStep = AuthStep.OTP_VERIFY,
                            formattedE164 = outcome.normalizedE164,
                            otpDigits = List(6) { "" },
                            bannerError = TelefamBannerError.NONE
                        )
                    }
                    startCountdown(30)
                }
                is OtpDispatchOutcome.AutoVerified -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isAuthenticated = true,
                            session = outcome.session,
                            bannerError = TelefamBannerError.NONE
                        )
                    }
                    chatController.startSession()
                }
                is OtpDispatchOutcome.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            bannerError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                    startCountdown(outcome.retryAfterSeconds.coerceAtMost(3600L).toInt())
                }
                OtpDispatchOutcome.NoInternet -> {
                    _uiState.update { it.copy(isLoading = false, bannerError = TelefamBannerError.NO_INTERNET) }
                }
                OtpDispatchOutcome.MaskedError -> {
                    _uiState.update { it.copy(isLoading = false, bannerError = TelefamBannerError.GENERIC_ERROR) }
                }
            }
        }
    }

    fun updateOtpDigit(index: Int, value: String) {
        if (index !in 0..5) return
        val digitsOnly = value.filter { it.isDigit() }
        _uiState.update { state ->
            val mutable = state.otpDigits.toMutableList()
            if (digitsOnly.length > 1) {
                digitsOnly.take(6).forEachIndexed { idx, ch ->
                    mutable[idx] = ch.toString()
                }
            } else {
                mutable[index] = digitsOnly
            }
            state.copy(otpDigits = mutable, bannerError = TelefamBannerError.NONE)
        }
    }

    fun verifyOtp() {
        val current = _uiState.value
        if (current.isLoading || current.isSensitiveActionBlocked) return
        val code = current.otpDigits.joinToString("")
        val vId = verificationId
        if (code.length != 6 || vId.isNullOrBlank()) {
            _uiState.update { it.copy(bannerError = TelefamBannerError.GENERIC_ERROR) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, bannerError = TelefamBannerError.NONE) }
            when (val res = repository.verifyOtpCode(vId, code, current.selectedCountry.isoCode)) {
                is TelefamOutcome.Success -> {
                    countdownJob?.cancel()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isAuthenticated = true,
                            session = res.data,
                            bannerError = TelefamBannerError.NONE
                        )
                    }
                    chatController.startSession()
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update { it.copy(isLoading = false, bannerError = TelefamBannerError.NO_INTERNET) }
                }
                else -> {
                    _uiState.update { it.copy(isLoading = false, bannerError = TelefamBannerError.GENERIC_ERROR) }
                }
            }
        }
    }

    fun changePhoneNumber() {
        countdownJob?.cancel()
        verificationId = null
        resendToken = null
        _uiState.update {
            it.copy(
                authStep = AuthStep.PHONE_ENTRY,
                otpDigits = List(6) { "" },
                resendSecondsRemaining = 0,
                bannerError = TelefamBannerError.NONE
            )
        }
    }

    fun signInWithGoogle(activityContext: Context) {
        val current = _uiState.value
        if (current.isLoading || current.isSensitiveActionBlocked) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, bannerError = TelefamBannerError.NONE) }
            when (val res = repository.signInWithGoogleInteractive(activityContext)) {
                is GoogleSignInOutcome.Success -> {
                    val country = res.session.countryIso?.let { NativeCoreEngine.countryByIso(it) }
                        ?: current.selectedCountry
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isAuthenticated = true,
                            session = res.session,
                            stepUpCountry = country,
                            showPhoneStepUpModal = res.session.requiresPhoneStepUp,
                            bannerError = TelefamBannerError.NONE
                        )
                    }
                    chatController.startSession()
                }
                GoogleSignInOutcome.Cancelled -> {
                    _uiState.update { it.copy(isLoading = false) }
                }
                GoogleSignInOutcome.NoInternet -> {
                    _uiState.update { it.copy(isLoading = false, bannerError = TelefamBannerError.NO_INTERNET) }
                }
                GoogleSignInOutcome.MaskedError -> {
                    _uiState.update { it.copy(isLoading = false, bannerError = TelefamBannerError.GENERIC_ERROR) }
                }
            }
        }
    }

    fun selectTab(tab: HomeTab) {
        _uiState.update { it.copy(activeTab = tab) }
        if (tab == HomeTab.CHATS) {
            chatController.refreshChats(isPullToRefresh = false)
        }
    }

    fun openDirectChatFromProfile(targetUserId: String) {
        chatController.openDirectChatWithUser(targetUserId) { err ->
            _uiState.update { it.copy(publicProfileError = err) }
        }
    }

    fun selectProfileTab(tab: ProfileContentTab) {
        _uiState.update { it.copy(activeProfileTab = tab) }
    }

    fun openComingSoon(title: String) {
        _uiState.update { it.copy(activeComingSoonTitle = title) }
    }

    fun dismissComingSoon() {
        _uiState.update { it.copy(activeComingSoonTitle = null) }
    }

    fun openContacts() {
        _uiState.update {
            it.copy(
                showContactsScreen = true,
                contactsBannerError = TelefamBannerError.NONE
            )
        }
        loadContacts(force = false, isPullToRefresh = false)
    }

    fun closeContacts() {
        contactsSearchJob?.cancel()
        _uiState.update {
            it.copy(
                showContactsScreen = false,
                showContactsFilterSheet = false,
                contactsBannerError = TelefamBannerError.NONE
            )
        }
    }

    fun handleContactsBack(): Boolean {
        val st = _uiState.value
        if (st.showContactsFilterSheet) {
            _uiState.update { it.copy(showContactsFilterSheet = false) }
            return true
        }
        if (st.contactsSearchQuery.isNotBlank() ||
            st.contactsCountryFilter != null ||
            st.contactsMutualOnlyFilter ||
            st.contactsTab != ContactsFilterTab.ALL
        ) {
            _uiState.update {
                it.copy(
                    contactsTab = ContactsFilterTab.ALL,
                    contactsSearchQuery = "",
                    contactsCountryFilter = null,
                    contactsMutualOnlyFilter = false,
                    remoteContactsPageItems = null,
                    contactsBannerError = TelefamBannerError.NONE
                )
            }
            loadContacts(force = false, isPullToRefresh = false)
            return true
        }
        closeContacts()
        return true
    }

    fun selectContactsTab(tab: ContactsFilterTab) {
        _uiState.update {
            it.copy(
                contactsTab = tab,
                remoteContactsPageItems = if (tab == ContactsFilterTab.ALL && it.contactsSearchQuery.isBlank() && it.contactsCountryFilter == null && it.contactsSort == ContactsSortMode.DEFAULT) null else it.remoteContactsPageItems,
                contactsBannerError = TelefamBannerError.NONE
            )
        }
        loadContacts(force = tab != ContactsFilterTab.ALL, isPullToRefresh = false)
    }

    fun selectContactsSort(sort: ContactsSortMode) {
        _uiState.update {
            it.copy(
                contactsSort = sort,
                remoteContactsPageItems = if (sort == ContactsSortMode.DEFAULT && it.contactsTab == ContactsFilterTab.ALL && it.contactsSearchQuery.isBlank() && it.contactsCountryFilter == null) null else it.remoteContactsPageItems,
                contactsBannerError = TelefamBannerError.NONE
            )
        }
        loadContacts(force = sort != ContactsSortMode.DEFAULT, isPullToRefresh = false)
    }

    fun updateContactsSearchQuery(query: String) {
        val clean = query.take(48)
        _uiState.update {
            it.copy(
                contactsSearchQuery = clean,
                remoteContactsPageItems = if (clean.isBlank() && it.contactsTab == ContactsFilterTab.ALL && it.contactsCountryFilter == null && it.contactsSort == ContactsSortMode.DEFAULT) null else it.remoteContactsPageItems,
                contactsBannerError = TelefamBannerError.NONE
            )
        }
        contactsSearchJob?.cancel()
        contactsSearchJob = viewModelScope.launch {
            delay(280L)
            loadContacts(force = clean.isNotBlank(), isPullToRefresh = false)
        }
    }

    fun openContactsFilterSheet() {
        _uiState.update { it.copy(showContactsFilterSheet = true) }
    }

    fun dismissContactsFilterSheet() {
        _uiState.update { it.copy(showContactsFilterSheet = false) }
    }

    fun applyContactsFilter(countryIso: String?, mutualOnly: Boolean) {
        _uiState.update {
            it.copy(
                contactsCountryFilter = countryIso,
                contactsMutualOnlyFilter = mutualOnly,
                showContactsFilterSheet = false,
                remoteContactsPageItems = if (countryIso == null && it.contactsTab == ContactsFilterTab.ALL && it.contactsSearchQuery.isBlank() && it.contactsSort == ContactsSortMode.DEFAULT) null else it.remoteContactsPageItems,
                contactsBannerError = TelefamBannerError.NONE
            )
        }
        loadContacts(force = countryIso != null, isPullToRefresh = false)
    }

    fun refreshContactsByPull() {
        loadContacts(force = true, isPullToRefresh = true)
    }

    fun loadContacts(force: Boolean, isPullToRefresh: Boolean) {
        val st = _uiState.value
        val isDefaultUnfiltered = st.contactsTab == ContactsFilterTab.ALL &&
            st.contactsSearchQuery.isBlank() &&
            st.contactsCountryFilter == null &&
            st.contactsSort == ContactsSortMode.DEFAULT

        viewModelScope.launch {
            val hasVisibleCache = st.cachedContacts.isNotEmpty()
            _uiState.update {
                it.copy(
                    isContactsInitialLoading = !isPullToRefresh && !hasVisibleCache,
                    isContactsRefreshing = isPullToRefresh,
                    contactsBannerError = TelefamBannerError.NONE
                )
            }
            when (
                val res = repository.refreshContacts(
                    force = force,
                    tab = st.contactsTab.name,
                    query = st.contactsSearchQuery,
                    countryIso = st.contactsCountryFilter,
                    sort = st.contactsSort.name,
                    offset = 0,
                    limit = 20
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isContactsInitialLoading = false,
                            isContactsRefreshing = false,
                            remoteContactsPageItems = if (isDefaultUnfiltered) null else res.data.items,
                            contactsNextOffset = res.data.nextOffset,
                            contactsHasMore = res.data.hasMore,
                            contactsBannerError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            isContactsInitialLoading = false,
                            isContactsRefreshing = false,
                            contactsBannerError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            isContactsInitialLoading = false,
                            isContactsRefreshing = false,
                            contactsBannerError = TelefamBannerError.RATE_LIMITED
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            isContactsInitialLoading = false,
                            isContactsRefreshing = false,
                            contactsBannerError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun loadNextContactsPage() {
        val st = _uiState.value
        if (st.isContactsLoadingMore || !st.contactsHasMore || st.isContactsInitialLoading) return
        val isDefaultUnfiltered = st.contactsTab == ContactsFilterTab.ALL &&
            st.contactsSearchQuery.isBlank() &&
            st.contactsCountryFilter == null &&
            st.contactsSort == ContactsSortMode.DEFAULT

        viewModelScope.launch {
            _uiState.update { it.copy(isContactsLoadingMore = true) }
            when (
                val res = repository.refreshContacts(
                    force = true,
                    tab = st.contactsTab.name,
                    query = st.contactsSearchQuery,
                    countryIso = st.contactsCountryFilter,
                    sort = st.contactsSort.name,
                    offset = st.contactsNextOffset,
                    limit = 20
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update { current ->
                        val mergedRemote = if (isDefaultUnfiltered) null else {
                            val prev = current.remoteContactsPageItems.orEmpty()
                            val existingIds = prev.mapTo(HashSet()) { it.id }
                            prev + res.data.items.filterNot { it.id in existingIds }
                        }
                        current.copy(
                            isContactsLoadingMore = false,
                            remoteContactsPageItems = mergedRemote,
                            contactsNextOffset = res.data.nextOffset,
                            contactsHasMore = res.data.hasMore
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            isContactsLoadingMore = false,
                            contactsBannerError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                else -> {
                    _uiState.update { it.copy(isContactsLoadingMore = false) }
                }
            }
        }
    }

    fun toggleFollowContact(contact: CachedContactEntity) {
        val st = _uiState.value
        if (contact.id in st.mutatingFollowUserIds || st.isSensitiveActionBlocked) return
        val desiredFollow = !contact.iFollow

        // Optimistic update immediately for both Room cache and filtered remote slice
        _uiState.update { current ->
            val updatedRemote = current.remoteContactsPageItems?.map { item ->
                if (item.id == contact.id) {
                    item.copy(iFollow = desiredFollow, isFriend = desiredFollow && item.followsMe)
                } else item
            }
            current.copy(
                mutatingFollowUserIds = current.mutatingFollowUserIds + contact.id,
                remoteContactsPageItems = updatedRemote,
                contactsBannerError = TelefamBannerError.NONE
            )
        }

        viewModelScope.launch {
            when (
                val res = repository.toggleFollow(
                    targetUserId = contact.id,
                    desiredFollow = desiredFollow,
                    knownFollowsMe = contact.followsMe,
                    knownPreviousIFollow = contact.iFollow
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update { current ->
                        val updatedRemote = current.remoteContactsPageItems?.map { item ->
                            if (item.id == res.data.targetUserId) {
                                item.copy(
                                    iFollow = res.data.iFollow,
                                    followsMe = res.data.followsMe,
                                    isFriend = res.data.isFriend
                                )
                            } else item
                        }
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - contact.id,
                            remoteContactsPageItems = updatedRemote,
                            contactsBannerError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    // Keep optimistic queued state; background monitor / WorkManager will sync automatically when reachable
                    _uiState.update { current ->
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - contact.id,
                            contactsBannerError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update { current ->
                        val revertedRemote = current.remoteContactsPageItems?.map { item ->
                            if (item.id == contact.id) {
                                item.copy(iFollow = contact.iFollow, isFriend = contact.isFriend)
                            } else item
                        }
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - contact.id,
                            remoteContactsPageItems = revertedRemote,
                            contactsBannerError = TelefamBannerError.RATE_LIMITED
                        )
                    }
                }
                else -> {
                    _uiState.update { current ->
                        val revertedRemote = current.remoteContactsPageItems?.map { item ->
                            if (item.id == contact.id) {
                                item.copy(iFollow = contact.iFollow, isFriend = contact.isFriend)
                            } else item
                        }
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - contact.id,
                            remoteContactsPageItems = revertedRemote,
                            contactsBannerError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun dismissContactsError() {
        _uiState.update { it.copy(contactsBannerError = TelefamBannerError.NONE) }
    }

    fun openEditProfile() {
        _uiState.update {
            it.copy(
                showEditProfileSheet = true,
                profileBannerError = TelefamBannerError.NONE
            )
        }
    }

    fun dismissEditProfile() {
        _uiState.update {
            it.copy(
                showEditProfileSheet = false,
                profileBannerError = TelefamBannerError.NONE
            )
        }
    }

    fun openBackgroundSheet() {
        _uiState.update { it.copy(showBackgroundManagerSheet = true) }
    }

    fun dismissBackgroundSheet() {
        _uiState.update { it.copy(showBackgroundManagerSheet = false) }
    }

    fun pickImageForCrop(uri: Uri, isAvatar: Boolean, slotIndex: Int) {
        if (_uiState.value.isSensitiveActionBlocked) return
        viewModelScope.launch {
            _uiState.update { it.copy(profileBannerError = TelefamBannerError.NONE) }
            val staged = repository.stageMediaForCrop(uri)
            if (staged == null) {
                _uiState.update { it.copy(profileBannerError = TelefamBannerError.GENERIC_ERROR) }
                return@launch
            }
            _uiState.update {
                it.copy(
                    cropDraft = CropDraftState(
                        stagedFile = staged.first,
                        previewBitmap = staged.second,
                        isAvatar = isAvatar,
                        slotIndex = slotIndex.coerceIn(0, 4)
                    )
                )
            }
        }
    }

    fun dismissCropDraft() {
        val draft = _uiState.value.cropDraft ?: return
        _uiState.update { it.copy(cropDraft = null) }
        runCatching {
            if (!draft.previewBitmap.isRecycled) draft.previewBitmap.recycle()
            draft.stagedFile.delete()
        }
    }

    fun confirmCroppedUpload(crop: CropViewportParams) {
        val draft = _uiState.value.cropDraft ?: return
        _uiState.update { it.copy(cropDraft = null, profileBannerError = TelefamBannerError.NONE) }
        viewModelScope.launch {
            if (!draft.previewBitmap.isRecycled) {
                runCatching { draft.previewBitmap.recycle() }
            }
            when (
                val outcome = repository.enqueueCroppedMediaUpload(
                    stagedFile = draft.stagedFile,
                    isAvatar = draft.isAvatar,
                    slotIndex = draft.slotIndex,
                    crop = crop
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update { it.copy(session = outcome.data, profileBannerError = TelefamBannerError.NONE) }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            session = repository.readCachedSession() ?: it.session,
                            profileBannerError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                TelefamOutcome.StepUpPhoneRequired -> {
                    _uiState.update {
                        it.copy(
                            session = repository.readCachedSession() ?: it.session,
                            showPhoneStepUpModal = true,
                            profileBannerError = TelefamBannerError.NONE
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            session = repository.readCachedSession() ?: it.session,
                            profileBannerError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun removeBackgroundPhoto(slotIndex: Int) {
        if (_uiState.value.isSensitiveActionBlocked) return
        viewModelScope.launch {
            when (val outcome = repository.enqueueRemoveBackgroundPhoto(slotIndex)) {
                is TelefamOutcome.Success -> {
                    _uiState.update { it.copy(session = outcome.data, profileBannerError = TelefamBannerError.NONE) }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            session = repository.readCachedSession() ?: it.session,
                            profileBannerError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                TelefamOutcome.StepUpPhoneRequired -> {
                    _uiState.update {
                        it.copy(
                            session = repository.readCachedSession() ?: it.session,
                            showPhoneStepUpModal = true
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            session = repository.readCachedSession() ?: it.session,
                            profileBannerError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun saveProfileEdit(
        displayName: String,
        username: String,
        bio: String,
        dateOfBirth: String?,
        gender: String?,
        countryIso: String?
    ) {
        if (_uiState.value.isSavingProfile || _uiState.value.isSensitiveActionBlocked) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingProfile = true, profileBannerError = TelefamBannerError.NONE) }
            when (
                val outcome = repository.enqueueProfileUpdate(
                    displayName = displayName,
                    username = username,
                    bio = bio,
                    dateOfBirth = dateOfBirth,
                    gender = gender,
                    countryIso = countryIso
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isSavingProfile = false,
                            session = outcome.data,
                            showEditProfileSheet = false,
                            profileBannerError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            isSavingProfile = false,
                            session = repository.readCachedSession() ?: it.session,
                            showEditProfileSheet = false,
                            profileBannerError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                TelefamOutcome.StepUpPhoneRequired -> {
                    _uiState.update {
                        it.copy(
                            isSavingProfile = false,
                            session = repository.readCachedSession() ?: it.session,
                            showEditProfileSheet = false,
                            showPhoneStepUpModal = true
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            isSavingProfile = false,
                            profileBannerError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun retryUpload() {
        viewModelScope.launch {
            val updated = repository.retryPendingUploads()
            if (updated != null) {
                _uiState.update {
                    it.copy(
                        session = updated,
                        showPhoneStepUpModal = updated.requiresPhoneStepUp || it.showPhoneStepUpModal,
                        profileBannerError = TelefamBannerError.NONE
                    )
                }
            }
        }
    }

    fun dismissUploadError(id: String) {
        viewModelScope.launch {
            repository.dismissFailedUpload(id)
        }
    }

    fun openPhoneStepUpModal() {
        val suggested = _uiState.value.session?.countryIso?.let { NativeCoreEngine.countryByIso(it) }
            ?: _uiState.value.selectedCountry
        _uiState.update {
            it.copy(
                showPhoneStepUpModal = true,
                stepUpAuthStep = AuthStep.PHONE_ENTRY,
                stepUpCountry = suggested,
                stepUpCountryQuery = "",
                stepUpPhoneInput = "",
                isStepUpPhoneValid = false,
                stepUpOtpDigits = List(6) { "" },
                stepUpError = TelefamBannerError.NONE
            )
        }
    }

    fun dismissPhoneStepUpModal() {
        stepUpCountdownJob?.cancel()
        stepUpVerificationId = null
        stepUpResendToken = null
        _uiState.update {
            it.copy(
                showPhoneStepUpModal = false,
                stepUpAuthStep = AuthStep.PHONE_ENTRY,
                stepUpError = TelefamBannerError.NONE
            )
        }
    }

    fun updateStepUpCountryQuery(query: String) {
        _uiState.update { it.copy(stepUpCountryQuery = query) }
    }

    fun selectStepUpCountry(country: CountryOption) {
        val normalized = NativeCoreEngine.validateAndNormalizePhone(country, _uiState.value.stepUpPhoneInput)
        _uiState.update {
            it.copy(
                stepUpCountry = country,
                stepUpCountryQuery = "",
                isStepUpPhoneValid = normalized != null,
                stepUpFormattedE164 = normalized.orEmpty(),
                stepUpError = TelefamBannerError.NONE
            )
        }
    }

    fun updateStepUpPhoneInput(input: String) {
        val filtered = input.filter { it.isDigit() || it == ' ' || it == '-' }.take(18)
        val normalized = NativeCoreEngine.validateAndNormalizePhone(_uiState.value.stepUpCountry, filtered)
        _uiState.update {
            it.copy(
                stepUpPhoneInput = filtered,
                isStepUpPhoneValid = normalized != null,
                stepUpFormattedE164 = normalized.orEmpty(),
                stepUpError = TelefamBannerError.NONE
            )
        }
    }

    fun sendStepUpOtp(activityContext: Context) {
        val current = _uiState.value
        if (current.isStepUpLoading || current.isSensitiveActionBlocked) return
        val normalized = NativeCoreEngine.validateAndNormalizePhone(current.stepUpCountry, current.stepUpPhoneInput)
        if (normalized == null) {
            _uiState.update { it.copy(stepUpError = TelefamBannerError.INVALID_PHONE) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isStepUpLoading = true, stepUpError = TelefamBannerError.NONE) }
            when (
                val outcome = repository.requestPhoneOtp(
                    activityContext = activityContext,
                    e164Phone = normalized,
                    suggestedCountryIso = current.stepUpCountry.isoCode,
                    resendToken = if (current.stepUpAuthStep == AuthStep.OTP_VERIFY) stepUpResendToken else null
                )
            ) {
                is OtpDispatchOutcome.CodeSent -> {
                    stepUpVerificationId = outcome.verificationId
                    stepUpResendToken = outcome.resendToken
                    _uiState.update {
                        it.copy(
                            isStepUpLoading = false,
                            stepUpAuthStep = AuthStep.OTP_VERIFY,
                            stepUpFormattedE164 = outcome.normalizedE164,
                            stepUpOtpDigits = List(6) { "" },
                            stepUpError = TelefamBannerError.NONE
                        )
                    }
                    startStepUpCountdown(30)
                }
                is OtpDispatchOutcome.RateLimited -> {
                    _uiState.update {
                        it.copy(isStepUpLoading = false, stepUpError = TelefamBannerError.GENERIC_ERROR)
                    }
                    startStepUpCountdown(outcome.retryAfterSeconds.coerceAtMost(3600L).toInt())
                }
                OtpDispatchOutcome.NoInternet -> {
                    _uiState.update { it.copy(isStepUpLoading = false, stepUpError = TelefamBannerError.NO_INTERNET) }
                }
                else -> {
                    _uiState.update { it.copy(isStepUpLoading = false, stepUpError = TelefamBannerError.GENERIC_ERROR) }
                }
            }
        }
    }

    fun updateStepUpOtpDigit(index: Int, value: String) {
        if (index !in 0..5) return
        val digitsOnly = value.filter { it.isDigit() }
        _uiState.update { state ->
            val mutable = state.stepUpOtpDigits.toMutableList()
            if (digitsOnly.length > 1) {
                digitsOnly.take(6).forEachIndexed { idx, ch -> mutable[idx] = ch.toString() }
            } else {
                mutable[index] = digitsOnly
            }
            state.copy(stepUpOtpDigits = mutable, stepUpError = TelefamBannerError.NONE)
        }
    }

    fun verifyStepUpOtp() {
        val current = _uiState.value
        if (current.isStepUpLoading || current.isSensitiveActionBlocked) return
        val code = current.stepUpOtpDigits.joinToString("")
        val vId = stepUpVerificationId
        if (code.length != 6 || vId.isNullOrBlank()) {
            _uiState.update { it.copy(stepUpError = TelefamBannerError.GENERIC_ERROR) }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isStepUpLoading = true, stepUpError = TelefamBannerError.NONE) }
            when (val res = repository.linkVerifiedPhoneOtp(vId, code, current.stepUpCountry.isoCode)) {
                is TelefamOutcome.Success -> {
                    stepUpCountdownJob?.cancel()
                    stepUpVerificationId = null
                    stepUpResendToken = null
                    _uiState.update {
                        it.copy(
                            isStepUpLoading = false,
                            session = res.data,
                            showPhoneStepUpModal = false,
                            stepUpAuthStep = AuthStep.PHONE_ENTRY,
                            stepUpOtpDigits = List(6) { "" },
                            stepUpError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update { it.copy(isStepUpLoading = false, stepUpError = TelefamBannerError.NO_INTERNET) }
                }
                else -> {
                    _uiState.update { it.copy(isStepUpLoading = false, stepUpError = TelefamBannerError.GENERIC_ERROR) }
                }
            }
        }
    }

    fun changeStepUpPhone() {
        stepUpCountdownJob?.cancel()
        stepUpVerificationId = null
        stepUpResendToken = null
        _uiState.update {
            it.copy(
                stepUpAuthStep = AuthStep.PHONE_ENTRY,
                stepUpOtpDigits = List(6) { "" },
                stepUpResendSecondsRemaining = 0,
                stepUpError = TelefamBannerError.NONE
            )
        }
    }

    fun syncProfileSilently() {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncingOfflineProfile = true) }
            when (val res = repository.syncProfileOrScheduleBackground()) {
                is TelefamOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isSyncingOfflineProfile = false,
                            session = res.data,
                            showPhoneStepUpModal = res.data.requiresPhoneStepUp || it.showPhoneStepUpModal
                        )
                    }
                }
                TelefamOutcome.StepUpPhoneRequired -> {
                    _uiState.update {
                        it.copy(
                            isSyncingOfflineProfile = false,
                            showPhoneStepUpModal = true
                        )
                    }
                }
                else -> {
                    ProfileSyncWorker.scheduleWhenConnected(getApplication())
                    _uiState.update { it.copy(isSyncingOfflineProfile = false) }
                }
            }
        }
    }

    fun openUserProfile(targetUserId: String) {
        val cleanId = targetUserId.trim()
        if (cleanId.isBlank()) return
        val ownerId = _uiState.value.session?.userId
        if (!ownerId.isNullOrBlank() && cleanId == ownerId) {
            _uiState.update {
                it.copy(
                    profileNavStack = emptyList(),
                    showContactsScreen = false,
                    activeTab = HomeTab.PROFILE
                )
            }
            syncProfileSilently()
            return
        }
        val top = _uiState.value.profileNavStack.lastOrNull()
        if (top is ProfileStackRoute.PublicProfile && top.userId == cleanId) return

        val contactSeed = _uiState.value.displayedContacts.firstOrNull { it.id == cleanId }
            ?: _uiState.value.cachedContacts.firstOrNull { it.id == cleanId }
        val connectionSeed = _uiState.value.connectionsItems.firstOrNull { it.peerUserId == cleanId }
        val seededEntity = contactSeed?.let { c ->
            CachedPublicProfileEntity(
                userId = c.id,
                displayName = c.displayName,
                customNickname = c.customNickname,
                username = c.username,
                countryIso = c.countryIso,
                avatarUrl = c.avatarUrl,
                iFollow = c.iFollow,
                followsMe = c.followsMe,
                isFriend = c.isFriend,
                profileLink = "https://telefam.app/@${c.username}"
            )
        } ?: connectionSeed?.let { c ->
            CachedPublicProfileEntity(
                userId = c.peerUserId,
                displayName = c.displayName,
                customNickname = c.customNickname,
                username = c.username,
                countryIso = c.countryIso,
                avatarUrl = c.avatarUrl,
                iFollow = c.iFollow,
                followsMe = c.followsMe,
                isFriend = c.isFriend,
                profileLink = "https://telefam.app/@${c.username}"
            )
        }

        val route = ProfileStackRoute.PublicProfile(cleanId)
        _uiState.update {
            it.copy(
                profileNavStack = it.profileNavStack + route,
                activePublicProfile = seededEntity,
                activePublicProfileBackgroundUrls = emptyList(),
                activePublicProfileTab = PublicProfileTab.POSTS,
                publicProfileError = TelefamBannerError.NONE,
                showNicknameDialog = false,
                showBlockConfirmDialog = false,
                showReportModal = false
            )
        }
        observePublicProfileRoute(cleanId)
        refreshPublicProfile(cleanId, force = true, isPullToRefresh = false)
    }

    fun openConnectionsList(
        targetUserId: String,
        title: String,
        kind: ConnectionKind
    ) {
        val cleanId = targetUserId.trim()
        if (cleanId.isBlank()) return
        val route = ProfileStackRoute.ConnectionsList(cleanId, title, kind)
        _uiState.update {
            it.copy(
                profileNavStack = it.profileNavStack + route,
                connectionsKind = kind,
                connectionsSearchQuery = "",
                remoteConnectionsPageItems = null,
                connectionsItems = emptyList(),
                connectionsHasMore = false,
                connectionsNextOffset = 0,
                connectionsError = TelefamBannerError.NONE
            )
        }
        observeConnectionsRoute(cleanId, kind)
        loadConnections(cleanId, kind, force = true, isPullToRefresh = false)
    }

    fun popProfileNavStack() {
        val currentStack = _uiState.value.profileNavStack
        if (currentStack.isEmpty()) return
        val nextStack = currentStack.dropLast(1)
        _uiState.update {
            it.copy(
                profileNavStack = nextStack,
                showNicknameDialog = false,
                showBlockConfirmDialog = false,
                showReportModal = false,
                publicProfileError = TelefamBannerError.NONE,
                connectionsError = TelefamBannerError.NONE
            )
        }
        when (val top = nextStack.lastOrNull()) {
            is ProfileStackRoute.PublicProfile -> {
                observePublicProfileRoute(top.userId)
                refreshPublicProfile(top.userId, force = false, isPullToRefresh = false)
            }
            is ProfileStackRoute.ConnectionsList -> {
                _uiState.update { it.copy(connectionsKind = top.kind, remoteConnectionsPageItems = null) }
                observeConnectionsRoute(top.targetUserId, top.kind)
                loadConnections(top.targetUserId, top.kind, force = false, isPullToRefresh = false)
            }
            null -> {
                activeProfileObserverJob?.cancel()
                activeConnectionsObserverJob?.cancel()
            }
        }
    }

    private fun observePublicProfileRoute(userId: String) {
        activeProfileObserverJob?.cancel()
        activeProfileObserverJob = viewModelScope.launch {
            repository.observePublicProfile(userId).collect { cached ->
                if (cached != null) {
                    val urls = repository.decodeBackgroundPhotosJson(cached.backgroundPhotosJson)
                    _uiState.update { st ->
                        if ((st.profileNavStack.lastOrNull() as? ProfileStackRoute.PublicProfile)?.userId == userId) {
                            st.copy(
                                activePublicProfile = cached,
                                activePublicProfileBackgroundUrls = urls
                            )
                        } else st
                    }
                }
            }
        }
    }

    private fun observeConnectionsRoute(targetUserId: String, kind: ConnectionKind) {
        activeConnectionsObserverJob?.cancel()
        activeConnectionsObserverJob = viewModelScope.launch {
            repository.observeConnections(targetUserId, kind.name).collect { rows ->
                _uiState.update { st ->
                    val top = st.profileNavStack.lastOrNull() as? ProfileStackRoute.ConnectionsList
                    if (top != null && top.targetUserId == targetUserId && st.connectionsKind == kind) {
                        val syncedRemote = st.remoteConnectionsPageItems?.map { r ->
                            val local = rows.firstOrNull { it.peerUserId == r.peerUserId }
                            if (local != null) {
                                r.copy(
                                    customNickname = local.customNickname,
                                    iFollow = local.iFollow,
                                    followsMe = local.followsMe,
                                    isFriend = local.isFriend
                                )
                            } else r
                        }
                        st.copy(connectionsItems = rows, remoteConnectionsPageItems = syncedRemote)
                    } else st
                }
            }
        }
    }

    fun selectPublicProfileTab(tab: PublicProfileTab) {
        _uiState.update { it.copy(activePublicProfileTab = tab) }
    }

    fun refreshActivePublicProfileByPull() {
        val top = _uiState.value.profileNavStack.lastOrNull() as? ProfileStackRoute.PublicProfile ?: return
        refreshPublicProfile(top.userId, force = true, isPullToRefresh = true)
    }

    fun refreshPublicProfile(targetUserId: String, force: Boolean, isPullToRefresh: Boolean) {
        viewModelScope.launch {
            val cached = repository.getCachedPublicProfileSnapshot(targetUserId)
            val hasSeed = cached != null || _uiState.value.activePublicProfile?.userId == targetUserId
            _uiState.update {
                it.copy(
                    isPublicProfileLoading = !isPullToRefresh && !hasSeed,
                    isPublicProfileRefreshing = isPullToRefresh,
                    publicProfileError = TelefamBannerError.NONE
                )
            }
            when (val res = repository.refreshPublicProfile(targetUserId, force = force)) {
                is TelefamOutcome.Success -> {
                    val urls = repository.decodeBackgroundPhotosJson(res.data.backgroundPhotosJson)
                    _uiState.update { st ->
                        if ((st.profileNavStack.lastOrNull() as? ProfileStackRoute.PublicProfile)?.userId == targetUserId) {
                            st.copy(
                                activePublicProfile = res.data,
                                activePublicProfileBackgroundUrls = urls,
                                isPublicProfileLoading = false,
                                isPublicProfileRefreshing = false,
                                publicProfileError = TelefamBannerError.NONE
                            )
                        } else {
                            st.copy(isPublicProfileLoading = false, isPublicProfileRefreshing = false)
                        }
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            isPublicProfileLoading = false,
                            isPublicProfileRefreshing = false,
                            publicProfileError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            isPublicProfileLoading = false,
                            isPublicProfileRefreshing = false,
                            publicProfileError = TelefamBannerError.RATE_LIMITED
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            isPublicProfileLoading = false,
                            isPublicProfileRefreshing = false,
                            publicProfileError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun toggleFollowPublicProfile() {
        val profile = _uiState.value.activePublicProfile ?: return
        val st = _uiState.value
        if (profile.userId in st.mutatingFollowUserIds ||
            st.isSensitiveActionBlocked ||
            profile.isBlockedByViewer ||
            profile.hasBlockedViewer ||
            !profile.isAvailable
        ) return

        val desiredFollow = !profile.iFollow
        val delta = if (desiredFollow) 1L else -1L
        _uiState.update { current ->
            current.copy(
                mutatingFollowUserIds = current.mutatingFollowUserIds + profile.userId,
                activePublicProfile = current.activePublicProfile?.let {
                    if (it.userId == profile.userId) {
                        it.copy(
                            iFollow = desiredFollow,
                            isFriend = desiredFollow && it.followsMe,
                            followersCount = (it.followersCount + delta).coerceAtLeast(0L)
                        )
                    } else it
                },
                publicProfileError = TelefamBannerError.NONE
            )
        }

        viewModelScope.launch {
            when (
                val res = repository.toggleFollow(
                    targetUserId = profile.userId,
                    desiredFollow = desiredFollow,
                    knownFollowsMe = profile.followsMe,
                    knownPreviousIFollow = profile.iFollow
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update { current ->
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - profile.userId,
                            activePublicProfile = current.activePublicProfile?.let {
                                if (it.userId == res.data.targetUserId) {
                                    it.copy(
                                        iFollow = res.data.iFollow,
                                        followsMe = res.data.followsMe,
                                        isFriend = res.data.isFriend
                                    )
                                } else it
                            },
                            publicProfileError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            mutatingFollowUserIds = it.mutatingFollowUserIds - profile.userId,
                            publicProfileError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update { current ->
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - profile.userId,
                            activePublicProfile = profile,
                            publicProfileError = TelefamBannerError.RATE_LIMITED
                        )
                    }
                }
                else -> {
                    _uiState.update { current ->
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - profile.userId,
                            activePublicProfile = profile,
                            publicProfileError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun toggleFollowConnectionItem(item: CachedConnectionEntity) {
        val st = _uiState.value
        if (item.peerUserId in st.mutatingFollowUserIds || st.isSensitiveActionBlocked) return
        if (item.peerUserId == st.session?.userId) return
        val desiredFollow = !item.iFollow

        _uiState.update { current ->
            val updatedRemote = current.remoteConnectionsPageItems?.map { row ->
                if (row.peerUserId == item.peerUserId) {
                    row.copy(iFollow = desiredFollow, isFriend = desiredFollow && row.followsMe)
                } else row
            }
            current.copy(
                mutatingFollowUserIds = current.mutatingFollowUserIds + item.peerUserId,
                remoteConnectionsPageItems = updatedRemote,
                connectionsError = TelefamBannerError.NONE
            )
        }

        viewModelScope.launch {
            when (
                val res = repository.toggleFollow(
                    targetUserId = item.peerUserId,
                    desiredFollow = desiredFollow,
                    knownFollowsMe = item.followsMe,
                    knownPreviousIFollow = item.iFollow
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update { current ->
                        val updatedRemote = current.remoteConnectionsPageItems?.map { row ->
                            if (row.peerUserId == res.data.targetUserId) {
                                row.copy(
                                    iFollow = res.data.iFollow,
                                    followsMe = res.data.followsMe,
                                    isFriend = res.data.isFriend
                                )
                            } else row
                        }
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - item.peerUserId,
                            remoteConnectionsPageItems = updatedRemote,
                            connectionsError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            mutatingFollowUserIds = it.mutatingFollowUserIds - item.peerUserId,
                            connectionsError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update { current ->
                        val reverted = current.remoteConnectionsPageItems?.map { row ->
                            if (row.peerUserId == item.peerUserId) item else row
                        }
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - item.peerUserId,
                            remoteConnectionsPageItems = reverted,
                            connectionsError = TelefamBannerError.RATE_LIMITED
                        )
                    }
                }
                else -> {
                    _uiState.update { current ->
                        val reverted = current.remoteConnectionsPageItems?.map { row ->
                            if (row.peerUserId == item.peerUserId) item else row
                        }
                        current.copy(
                            mutatingFollowUserIds = current.mutatingFollowUserIds - item.peerUserId,
                            remoteConnectionsPageItems = reverted,
                            connectionsError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun selectConnectionsKind(kind: ConnectionKind) {
        val top = _uiState.value.profileNavStack.lastOrNull() as? ProfileStackRoute.ConnectionsList ?: return
        val updatedStack = _uiState.value.profileNavStack.dropLast(1) + top.copy(kind = kind)
        _uiState.update {
            it.copy(
                profileNavStack = updatedStack,
                connectionsKind = kind,
                remoteConnectionsPageItems = null,
                connectionsItems = emptyList(),
                connectionsHasMore = false,
                connectionsNextOffset = 0,
                connectionsError = TelefamBannerError.NONE
            )
        }
        observeConnectionsRoute(top.targetUserId, kind)
        loadConnections(top.targetUserId, kind, force = true, isPullToRefresh = false)
    }

    fun updateConnectionsSearchQuery(query: String) {
        val clean = query.take(48)
        val top = _uiState.value.profileNavStack.lastOrNull() as? ProfileStackRoute.ConnectionsList ?: return
        _uiState.update {
            it.copy(
                connectionsSearchQuery = clean,
                remoteConnectionsPageItems = if (clean.isBlank()) null else it.remoteConnectionsPageItems,
                connectionsError = TelefamBannerError.NONE
            )
        }
        connectionsSearchJob?.cancel()
        connectionsSearchJob = viewModelScope.launch {
            delay(280L)
            loadConnections(top.targetUserId, _uiState.value.connectionsKind, force = clean.isNotBlank(), isPullToRefresh = false)
        }
    }

    fun refreshConnectionsByPull() {
        val top = _uiState.value.profileNavStack.lastOrNull() as? ProfileStackRoute.ConnectionsList ?: return
        loadConnections(top.targetUserId, _uiState.value.connectionsKind, force = true, isPullToRefresh = true)
    }

    fun loadConnections(
        targetUserId: String,
        kind: ConnectionKind,
        force: Boolean,
        isPullToRefresh: Boolean
    ) {
        val query = _uiState.value.connectionsSearchQuery
        viewModelScope.launch {
            val cached = repository.getCachedConnectionsSnapshot(targetUserId, kind.name)
            val hasVisibleCache = cached.isNotEmpty()
            _uiState.update {
                it.copy(
                    connectionsItems = if (hasVisibleCache && it.connectionsItems.isEmpty()) cached else it.connectionsItems,
                    isConnectionsLoading = !isPullToRefresh && !hasVisibleCache,
                    isConnectionsRefreshing = isPullToRefresh,
                    connectionsError = TelefamBannerError.NONE
                )
            }
            when (
                val res = repository.refreshConnections(
                    targetUserId = targetUserId,
                    kind = kind.name,
                    query = query,
                    offset = 0,
                    limit = 20,
                    force = force
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isConnectionsLoading = false,
                            isConnectionsRefreshing = false,
                            remoteConnectionsPageItems = if (query.isBlank()) null else res.data.items,
                            connectionsNextOffset = res.data.nextOffset,
                            connectionsHasMore = res.data.hasMore,
                            connectionsTotalCount = res.data.totalCount,
                            connectionsError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            isConnectionsLoading = false,
                            isConnectionsRefreshing = false,
                            connectionsError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            isConnectionsLoading = false,
                            isConnectionsRefreshing = false,
                            connectionsError = TelefamBannerError.RATE_LIMITED
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            isConnectionsLoading = false,
                            isConnectionsRefreshing = false,
                            connectionsError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun loadNextConnectionsPage() {
        val st = _uiState.value
        val top = st.profileNavStack.lastOrNull() as? ProfileStackRoute.ConnectionsList ?: return
        if (st.isConnectionsLoadingMore || !st.connectionsHasMore || st.isConnectionsLoading) return
        viewModelScope.launch {
            _uiState.update { it.copy(isConnectionsLoadingMore = true) }
            when (
                val res = repository.refreshConnections(
                    targetUserId = top.targetUserId,
                    kind = st.connectionsKind.name,
                    query = st.connectionsSearchQuery,
                    offset = st.connectionsNextOffset,
                    limit = 20,
                    force = true
                )
            ) {
                is TelefamOutcome.Success -> {
                    _uiState.update { current ->
                        val mergedRemote = if (st.connectionsSearchQuery.isBlank()) null else {
                            val prev = current.remoteConnectionsPageItems.orEmpty()
                            val existing = prev.mapTo(HashSet()) { it.peerUserId }
                            prev + res.data.items.filterNot { it.peerUserId in existing }
                        }
                        current.copy(
                            isConnectionsLoadingMore = false,
                            remoteConnectionsPageItems = mergedRemote,
                            connectionsNextOffset = res.data.nextOffset,
                            connectionsHasMore = res.data.hasMore
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(isConnectionsLoadingMore = false, connectionsError = TelefamBannerError.NO_INTERNET)
                    }
                }
                else -> {
                    _uiState.update { it.copy(isConnectionsLoadingMore = false) }
                }
            }
        }
    }

    fun openNicknameDialog() {
        val currentNick = _uiState.value.activePublicProfile?.customNickname.orEmpty()
        _uiState.update {
            it.copy(
                showNicknameDialog = true,
                nicknameDraft = currentNick,
                publicProfileError = TelefamBannerError.NONE
            )
        }
    }

    fun updateNicknameDraft(value: String) {
        _uiState.update { it.copy(nicknameDraft = value.take(40)) }
    }

    fun dismissNicknameDialog() {
        _uiState.update { it.copy(showNicknameDialog = false) }
    }

    fun saveNickname(clear: Boolean = false) {
        val target = _uiState.value.activePublicProfile ?: return
        if (_uiState.value.isSavingNickname || _uiState.value.isSensitiveActionBlocked) return
        val clean = if (clear) "" else ProfileFormatters.sanitizeNicknameInput(_uiState.value.nicknameDraft)
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingNickname = true, publicProfileError = TelefamBannerError.NONE) }
            when (val res = repository.setTargetNickname(target.userId, clean)) {
                is TelefamOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isSavingNickname = false,
                            showNicknameDialog = false,
                            activePublicProfile = it.activePublicProfile?.copy(customNickname = res.data),
                            publicProfileError = TelefamBannerError.NONE
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            isSavingNickname = false,
                            showNicknameDialog = false,
                            publicProfileError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update {
                        it.copy(isSavingNickname = false, publicProfileError = TelefamBannerError.RATE_LIMITED)
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(isSavingNickname = false, publicProfileError = TelefamBannerError.GENERIC_ERROR)
                    }
                }
            }
        }
    }

    fun openBlockConfirmDialog() {
        _uiState.update { it.copy(showBlockConfirmDialog = true) }
    }

    fun dismissBlockConfirmDialog() {
        _uiState.update { it.copy(showBlockConfirmDialog = false) }
    }

    fun confirmToggleBlock(block: Boolean) {
        val target = _uiState.value.activePublicProfile ?: return
        if (_uiState.value.isMutatingPublicProfileBlock || _uiState.value.isSensitiveActionBlocked) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    showBlockConfirmDialog = false,
                    isMutatingPublicProfileBlock = true,
                    publicProfileError = TelefamBannerError.NONE
                )
            }
            when (val res = repository.setTargetBlocked(target.userId, block)) {
                is TelefamOutcome.Success -> {
                    _uiState.update {
                        it.copy(
                            isMutatingPublicProfileBlock = false,
                            activePublicProfile = it.activePublicProfile?.copy(
                                isBlockedByViewer = res.data.isBlockedByViewer,
                                hasBlockedViewer = res.data.hasBlockedViewer,
                                isAvailable = !res.data.isBlockedByViewer && !res.data.hasBlockedViewer,
                                iFollow = res.data.iFollow,
                                followsMe = res.data.followsMe,
                                isFriend = res.data.isFriend
                            ),
                            publicProfileError = TelefamBannerError.NONE
                        )
                    }
                    if (!block) {
                        refreshPublicProfile(target.userId, force = true, isPullToRefresh = false)
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update {
                        it.copy(
                            isMutatingPublicProfileBlock = false,
                            publicProfileError = TelefamBannerError.NO_INTERNET
                        )
                    }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            isMutatingPublicProfileBlock = false,
                            publicProfileError = TelefamBannerError.RATE_LIMITED
                        )
                    }
                }
                else -> {
                    _uiState.update {
                        it.copy(
                            isMutatingPublicProfileBlock = false,
                            publicProfileError = TelefamBannerError.GENERIC_ERROR
                        )
                    }
                }
            }
        }
    }

    fun openReportModal() {
        activeReportIdempotencyKey = "rpt_${UUID.randomUUID().toString().replace("-", "")}"
        _uiState.update {
            it.copy(
                showReportModal = true,
                reportStep = 1,
                reportReason = "",
                reportDetails = "",
                reportAlsoBlock = false,
                isSubmittingReport = false,
                reportError = TelefamBannerError.NONE,
                reportReferenceId = null
            )
        }
    }

    fun dismissReportModal() {
        activeReportIdempotencyKey = null
        _uiState.update {
            it.copy(
                showReportModal = false,
                isSubmittingReport = false,
                reportError = TelefamBannerError.NONE
            )
        }
    }

    fun selectReportReason(reason: String) {
        if (!ProfileFormatters.isValidReportReason(reason)) return
        _uiState.update { it.copy(reportReason = reason, reportError = TelefamBannerError.NONE) }
    }

    fun updateReportDetails(details: String) {
        _uiState.update {
            it.copy(
                reportDetails = ProfileFormatters.sanitizeReportDetailsInput(details),
                reportError = TelefamBannerError.NONE
            )
        }
    }

    fun toggleReportAlsoBlock(alsoBlock: Boolean) {
        _uiState.update { it.copy(reportAlsoBlock = alsoBlock) }
    }

    fun advanceReportStep() {
        val st = _uiState.value
        if (st.reportStep == 1 && !ProfileFormatters.isValidReportReason(st.reportReason)) return
        if (st.reportStep < 3) {
            _uiState.update { it.copy(reportStep = it.reportStep + 1, reportError = TelefamBannerError.NONE) }
        }
    }

    fun previousReportStep() {
        val st = _uiState.value
        if (st.reportStep in 2..3 && !st.isSubmittingReport) {
            _uiState.update { it.copy(reportStep = it.reportStep - 1, reportError = TelefamBannerError.NONE) }
        }
    }

    fun submitReport() {
        val st = _uiState.value
        val target = st.activePublicProfile ?: return
        if (st.isSubmittingReport || st.isSensitiveActionBlocked) return
        if (!ProfileFormatters.isValidReportReason(st.reportReason)) return
        val idemKey = activeReportIdempotencyKey
            ?: "rpt_${UUID.randomUUID().toString().replace("-", "")}".also { activeReportIdempotencyKey = it }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingReport = true, reportError = TelefamBannerError.NONE) }
            when (
                val res = repository.submitUserReport(
                    targetUserId = target.userId,
                    reason = st.reportReason,
                    details = st.reportDetails,
                    alsoBlock = st.reportAlsoBlock,
                    idempotencyKey = idemKey
                )
            ) {
                is TelefamOutcome.Success -> {
                    activeReportIdempotencyKey = null
                    _uiState.update { current ->
                        current.copy(
                            isSubmittingReport = false,
                            reportStep = 4,
                            reportReferenceId = res.data.reportId,
                            reportError = TelefamBannerError.NONE,
                            activePublicProfile = if (res.data.blockedUser) {
                                current.activePublicProfile?.copy(
                                    isBlockedByViewer = true,
                                    isAvailable = false,
                                    iFollow = false,
                                    followsMe = false,
                                    isFriend = false
                                )
                            } else current.activePublicProfile
                        )
                    }
                }
                TelefamOutcome.NoInternet -> {
                    _uiState.update { it.copy(isSubmittingReport = false, reportError = TelefamBannerError.NO_INTERNET) }
                }
                is TelefamOutcome.RateLimited -> {
                    _uiState.update { it.copy(isSubmittingReport = false, reportError = TelefamBannerError.RATE_LIMITED) }
                }
                else -> {
                    _uiState.update { it.copy(isSubmittingReport = false, reportError = TelefamBannerError.GENERIC_ERROR) }
                }
            }
        }
    }

    fun showProfileActionToast(message: String) {
        _uiState.update { it.copy(profileActionToastMessage = message) }
    }

    fun dismissProfileActionToast() {
        _uiState.update { it.copy(profileActionToastMessage = null) }
    }

    fun dismissPublicProfileError() {
        _uiState.update { it.copy(publicProfileError = TelefamBannerError.NONE) }
    }

    fun dismissConnectionsError() {
        _uiState.update { it.copy(connectionsError = TelefamBannerError.NONE) }
    }

    private fun handleRealtimeEventUi(event: RealtimeEventReply) {
        val top = _uiState.value.profileNavStack.lastOrNull()
        when (top) {
            is ProfileStackRoute.PublicProfile -> {
                if (event.targetUserId == top.userId && event.type == "BLOCK_UPDATED") {
                    refreshPublicProfile(top.userId, force = true, isPullToRefresh = false)
                }
            }
            is ProfileStackRoute.ConnectionsList -> {
                if (event.targetUserId == top.targetUserId && (event.type == "FOLLOW_UPDATED" || event.type == "BLOCK_UPDATED")) {
                    loadConnections(top.targetUserId, _uiState.value.connectionsKind, force = true, isPullToRefresh = false)
                }
            }
            null -> Unit
        }
    }

    fun signOut() {
        viewModelScope.launch {
            activeProfileObserverJob?.cancel()
            activeConnectionsObserverJob?.cancel()
            chatController.resetOnSignOut()
            repository.signOut()
            _uiState.update {
                TelefamUiState(
                    selectedCountry = it.selectedCountry,
                    stepUpCountry = it.selectedCountry,
                    integrityReport = it.integrityReport
                )
            }
        }
    }

    private fun startCountdown(seconds: Int) {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            var remaining = seconds
            while (remaining >= 0) {
                _uiState.update { it.copy(resendSecondsRemaining = remaining) }
                if (remaining == 0) break
                delay(1000L)
                remaining -= 1
            }
        }
    }

    private fun startStepUpCountdown(seconds: Int) {
        stepUpCountdownJob?.cancel()
        stepUpCountdownJob = viewModelScope.launch {
            var remaining = seconds
            while (remaining >= 0) {
                _uiState.update { it.copy(stepUpResendSecondsRemaining = remaining) }
                if (remaining == 0) break
                delay(1000L)
                remaining -= 1
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as Application
                TelefamViewModel(app, TelefamAuthRepository(app.applicationContext))
            }
        }
    }
}
