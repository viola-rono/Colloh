#pragma once

#include <QObject>
#include <QString>
#include <QStringList>
#include <QVariantList>
#include <QVariantMap>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QPointer>
#include <QSslConfiguration>
#include "telefam_core.hpp"

class SecurityBridge : public QObject {
    Q_OBJECT
    Q_PROPERTY(bool isAuthenticated READ isAuthenticated NOTIFY sessionChanged)
    Q_PROPERTY(QString userId READ userId NOTIFY sessionChanged)
    Q_PROPERTY(QString displayName READ displayName NOTIFY sessionChanged)
    Q_PROPERTY(QString username READ username NOTIFY sessionChanged)
    Q_PROPERTY(QString bio READ bio NOTIFY sessionChanged)
    Q_PROPERTY(QString dateOfBirth READ dateOfBirth NOTIFY sessionChanged)
    Q_PROPERTY(QString gender READ gender NOTIFY sessionChanged)
    Q_PROPERTY(QString countryIso READ countryIso NOTIFY sessionChanged)
    Q_PROPERTY(QString avatarSource READ avatarSource NOTIFY sessionChanged)
    Q_PROPERTY(QStringList backgroundSources READ backgroundSources NOTIFY sessionChanged)
    Q_PROPERTY(QString authProvider READ authProvider NOTIFY sessionChanged)
    Q_PROPERTY(bool phoneVerified READ phoneVerified NOTIFY sessionChanged)
    Q_PROPERTY(bool requiresPhoneStepUp READ requiresPhoneStepUp NOTIFY sessionChanged)
    Q_PROPERTY(qint64 followersCount READ followersCount NOTIFY sessionChanged)
    Q_PROPERTY(qint64 followingCount READ followingCount NOTIFY sessionChanged)
    Q_PROPERTY(qint64 subscribersCount READ subscribersCount NOTIFY sessionChanged)
    Q_PROPERTY(int uploadProgress READ uploadProgress NOTIFY uploadQueueChanged)
    Q_PROPERTY(QString uploadStatusText READ uploadStatusText NOTIFY uploadQueueChanged)
    Q_PROPERTY(bool uploadFailed READ uploadFailed NOTIFY uploadQueueChanged)
    Q_PROPERTY(QString suggestedCountryIso READ suggestedCountryIso CONSTANT)

    Q_PROPERTY(QVariantList contactsList READ contactsList NOTIFY contactsChanged)
    Q_PROPERTY(bool contactsLoading READ contactsLoading NOTIFY contactsChanged)
    Q_PROPERTY(bool contactsRefreshing READ contactsRefreshing NOTIFY contactsChanged)
    Q_PROPERTY(bool contactsOffline READ contactsOffline NOTIFY contactsChanged)
    Q_PROPERTY(QString contactsErrorText READ contactsErrorText NOTIFY contactsChanged)
    Q_PROPERTY(bool contactsHasMore READ contactsHasMore NOTIFY contactsChanged)
    Q_PROPERTY(int contactsNextOffset READ contactsNextOffset NOTIFY contactsChanged)

    Q_PROPERTY(QVariantMap activePublicProfile READ activePublicProfile NOTIFY publicProfileChanged)
    Q_PROPERTY(bool publicProfileLoading READ publicProfileLoading NOTIFY publicProfileChanged)
    Q_PROPERTY(bool publicProfileOffline READ publicProfileOffline NOTIFY publicProfileChanged)
    Q_PROPERTY(QString publicProfileError READ publicProfileError NOTIFY publicProfileChanged)

    Q_PROPERTY(QVariantList connectionsList READ connectionsList NOTIFY connectionsChanged)
    Q_PROPERTY(bool connectionsLoading READ connectionsLoading NOTIFY connectionsChanged)
    Q_PROPERTY(QString connectionsError READ connectionsError NOTIFY connectionsChanged)
    Q_PROPERTY(bool connectionsHasMore READ connectionsHasMore NOTIFY connectionsChanged)
    Q_PROPERTY(int connectionsNextOffset READ connectionsNextOffset NOTIFY connectionsChanged)

    Q_PROPERTY(QVariantList chatsList READ chatsList NOTIFY chatsChanged)
    Q_PROPERTY(bool chatsLoading READ chatsLoading NOTIFY chatsChanged)
    Q_PROPERTY(bool chatsOffline READ chatsOffline NOTIFY chatsChanged)
    Q_PROPERTY(QString chatsError READ chatsError NOTIFY chatsChanged)
    Q_PROPERTY(int totalUnreadCount READ totalUnreadCount NOTIFY chatsChanged)
    Q_PROPERTY(QVariantMap activeConversation READ activeConversation NOTIFY activeConversationChanged)
    Q_PROPERTY(QVariantList chatMessages READ chatMessages NOTIFY chatMessagesChanged)
    Q_PROPERTY(QVariantList pinnedMessages READ pinnedMessages NOTIFY pinnedMessagesChanged)
    Q_PROPERTY(QStringList vaporizingMessageIds READ vaporizingMessageIds NOTIFY chatMessagesChanged)
    Q_PROPERTY(bool messagesLoading READ messagesLoading NOTIFY chatMessagesChanged)
    Q_PROPERTY(QVariantList stickersList READ stickersList NOTIFY stickersChanged)
    Q_PROPERTY(bool stickersLoading READ stickersLoading NOTIFY stickersChanged)
    Q_PROPERTY(QVariantMap greetingSticker READ greetingSticker NOTIFY stickersChanged)
    Q_PROPERTY(QStringList safetyNumberBlocks READ safetyNumberBlocks NOTIFY securityUiChanged)
    Q_PROPERTY(bool hasPinBackup READ hasPinBackup NOTIFY securityUiChanged)
    Q_PROPERTY(QString backupStatusText READ backupStatusText NOTIFY securityUiChanged)
    Q_PROPERTY(QString exportedLinkCode READ exportedLinkCode NOTIFY securityUiChanged)

public:
    explicit SecurityBridge(QObject* parent = nullptr);

    bool isAuthenticated() const { return authenticated_; }
    QString userId() const { return userId_; }
    QString displayName() const { return displayName_; }
    QString username() const { return username_; }
    QString bio() const { return bio_; }
    QString dateOfBirth() const { return dateOfBirth_; }
    QString gender() const { return gender_; }
    QString countryIso() const { return countryIso_; }
    QString avatarSource() const { return avatarSource_; }
    QStringList backgroundSources() const { return backgroundSources_; }
    QString authProvider() const { return authProvider_; }
    bool phoneVerified() const { return phoneVerified_; }
    bool requiresPhoneStepUp() const { return requiresPhoneStepUp_; }
    qint64 followersCount() const { return followersCount_; }
    qint64 followingCount() const { return followingCount_; }
    qint64 subscribersCount() const { return subscribersCount_; }
    int uploadProgress() const { return uploadProgress_; }
    QString uploadStatusText() const { return uploadStatusText_; }
    bool uploadFailed() const { return uploadFailed_; }
    QString suggestedCountryIso() const;

    QVariantList contactsList() const { return contactsList_; }
    bool contactsLoading() const { return contactsLoading_; }
    bool contactsRefreshing() const { return contactsRefreshing_; }
    bool contactsOffline() const { return contactsOffline_; }
    QString contactsErrorText() const { return contactsErrorText_; }
    bool contactsHasMore() const { return contactsHasMore_; }
    int contactsNextOffset() const { return contactsNextOffset_; }

    QVariantMap activePublicProfile() const { return activePublicProfile_; }
    bool publicProfileLoading() const { return publicProfileLoading_; }
    bool publicProfileOffline() const { return publicProfileOffline_; }
    QString publicProfileError() const { return publicProfileError_; }

    QVariantList connectionsList() const { return connectionsList_; }
    bool connectionsLoading() const { return connectionsLoading_; }
    QString connectionsError() const { return connectionsError_; }
    bool connectionsHasMore() const { return connectionsHasMore_; }
    int connectionsNextOffset() const { return connectionsNextOffset_; }

    QVariantList chatsList() const { return chatsList_; }
    bool chatsLoading() const { return chatsLoading_; }
    bool chatsOffline() const { return chatsOffline_; }
    QString chatsError() const { return chatsError_; }
    int totalUnreadCount() const { return totalUnreadCount_; }
    QVariantMap activeConversation() const { return activeConversation_; }
    QVariantList chatMessages() const { return chatMessages_; }
    QVariantList pinnedMessages() const { return pinnedMessages_; }
    QStringList vaporizingMessageIds() const { return vaporizingMessageIds_; }
    bool messagesLoading() const { return messagesLoading_; }
    QVariantList stickersList() const { return stickersList_; }
    bool stickersLoading() const { return stickersLoading_; }
    QVariantMap greetingSticker() const { return greetingSticker_; }
    QStringList safetyNumberBlocks() const { return safetyNumberBlocks_; }
    bool hasPinBackup() const { return hasPinBackup_; }
    QString backupStatusText() const { return backupStatusText_; }
    QString exportedLinkCode() const { return exportedLinkCode_; }

    Q_INVOKABLE QVariantList searchCountries(const QString& query) const;
    Q_INVOKABLE QString validateAndNormalizePhone(const QString& iso, const QString& rawInput) const;
    Q_INVOKABLE QString maskServerError(bool networkReachable) const;
    Q_INVOKABLE QString formatCompactCount(qint64 count) const;
    Q_INVOKABLE void copyToClipboard(const QString& text) const;
    Q_INVOKABLE void checkServerReachability();
    Q_INVOKABLE void signInDemoSession(const QString& provider, const QString& phoneMasked = QString());
    Q_INVOKABLE bool saveProfileEdit(
        const QString& name,
        const QString& username,
        const QString& bio,
        const QString& dob,
        const QString& gender,
        const QString& countryIso
    );
    Q_INVOKABLE bool sanitizeAndQueueMedia(
        const QString& fileUrlOrPath,
        bool isAvatar,
        int slotIndex,
        double cropScale,
        double offsetXFrac,
        double offsetYFrac
    );
    Q_INVOKABLE void removeBackgroundSlot(int slotIndex);
    Q_INVOKABLE void retryQueuedUploads();
    Q_INVOKABLE void completePhoneStepUp(const QString& phoneMasked);
    Q_INVOKABLE void signOut();

    Q_INVOKABLE void loadContacts(
        bool force,
        const QString& tab,
        const QString& query,
        const QString& countryIso,
        const QString& sort,
        int offset = 0,
        int limit = 20
    );
    Q_INVOKABLE void toggleFollowContact(
        const QString& targetUserId,
        bool desiredFollow,
        bool knownFollowsMe,
        bool knownPreviousIFollow
    );
    Q_INVOKABLE void flushPendingFollows();
    Q_INVOKABLE void clearContactsError();

    Q_INVOKABLE void refreshOwnerProfile();
    Q_INVOKABLE void loadPublicProfile(const QString& targetUserId, bool force = false);
    Q_INVOKABLE void toggleFollowPublicProfile(const QString& targetUserId, bool desiredFollow);
    Q_INVOKABLE void setTargetNickname(const QString& targetUserId, const QString& nickname);
    Q_INVOKABLE void setTargetBlocked(const QString& targetUserId, bool block);
    Q_INVOKABLE void submitReport(
        const QString& targetUserId,
        const QString& reason,
        const QString& details,
        bool alsoBlock
    );
    Q_INVOKABLE void loadConnections(
        const QString& targetUserId,
        const QString& kind,
        const QString& query,
        int offset = 0,
        int limit = 20
    );
    Q_INVOKABLE void toggleFollowConnection(
        const QString& targetUserId,
        bool desiredFollow,
        bool knownFollowsMe,
        bool knownPreviousIFollow
    );
    Q_INVOKABLE void startRealtimeStream();

    Q_INVOKABLE void loadChats(bool force = false, const QString& query = QString());
    Q_INVOKABLE void openDirectChat(const QString& targetUserId);
    Q_INVOKABLE void openConversation(const QVariantMap& conv);
    Q_INVOKABLE void closeConversation();
    Q_INVOKABLE void loadMessages(const QString& conversationId, qint64 beforeSeq = 0);
    Q_INVOKABLE void sendChatMessage(
        const QString& text,
        const QString& envelopeType = QStringLiteral("TEXT"),
        const QString& stickerId = QString(),
        const QString& stickerTitle = QString(),
        const QString& mediaUrl = QString(),
        const QString& mediaMime = QString(),
        bool viewOnce = false,
        const QString& replyToMessageId = QString(),
        const QString& forwardedFromName = QString()
    );
    Q_INVOKABLE void flushChatOutbox();
    Q_INVOKABLE void reactToMessage(const QString& conversationId, const QString& messageId, const QString& emoji);
    Q_INVOKABLE void editChatMessage(const QString& conversationId, const QString& messageId, const QString& newPlaintext);
    Q_INVOKABLE void pinChatMessage(const QString& conversationId, const QString& messageId, bool replaceOldest = false);
    Q_INVOKABLE void unpinChatMessage(const QString& conversationId, const QString& messageId);
    Q_INVOKABLE void deleteChatMessage(const QString& conversationId, const QString& messageId, const QString& scope);
    Q_INVOKABLE void forwardChatMessage(
        const QString& targetConversationId,
        const QString& targetPeerUserId,
        const QVariantMap& sourceMessage
    );
    Q_INVOKABLE void forwardChatMessageToUser(const QString& targetUserId, const QVariantMap& sourceMessage);
    Q_INVOKABLE QString systemLanguageCode() const;
    Q_INVOKABLE QString checkOnDeviceTranslationStatus(const QString& text) const;
    Q_INVOKABLE void consumeViewOnceMessage(const QString& conversationId, const QString& messageId);
    Q_INVOKABLE void toggleMuteActiveChat();
    Q_INVOKABLE void setDisappearingTtl(qint64 ttlSec);
    Q_INVOKABLE void refreshSafetyNumber();
    Q_INVOKABLE void loadStickerCatalog(const QString& tab, const QString& query = QString());
    Q_INVOKABLE void savePinKeyBackup(const QString& pin);
    Q_INVOKABLE void recoverPinKeyBackup(const QString& pin);
    Q_INVOKABLE void exportLinkedDeviceCode(const QString& secret);
    Q_INVOKABLE void importLinkedDeviceCode(const QString& code, const QString& secret);
    Q_INVOKABLE void clearChatsError();

signals:
    void sessionChanged();
    void uploadQueueChanged();
    void reachabilityChecked(bool reachable);
    void maskedErrorOccurred(const QString& message);
    void phoneStepUpTriggered();
    void contactsChanged();
    void publicProfileChanged();
    void connectionsChanged();
    void profileActionToast(const QString& message);
    void reportSucceeded(const QString& reportId);
    void reportFailed(const QString& errorMessage);
    void chatsChanged();
    void activeConversationChanged();
    void chatMessagesChanged();
    void pinnedMessagesChanged();
    void pinLimitReached(const QString& messageId);
    void stickersChanged();
    void securityUiChanged();

private:
    bool verifyCertificatePin(const QSslCertificate& leafCert) const;
    QString persistQueueDirectory() const;
    QString apiBaseUrl() const;
    QString resolveMediaUrl(const QString& maybeRelative) const;
    QString contactsCacheFilePath() const;
    QString pendingFollowsFilePath() const;
    QString publicProfilesCacheFilePath() const;
    QString accountScopeHash() const;
    QString chatsCacheFilePath() const;
    QString chatMessagesCacheFilePath(const QString& conversationId) const;
    QString chatOutboxFilePath() const;
    QString e2eeVaultFilePath() const;
    QString stickerCacheFilePath() const;
    void loadContactsCacheFromDisk();
    void saveContactsCacheToDisk(const QVariantList& items, qint64 syncedMs);
    QVariantMap readPublicProfilesCacheFromDisk() const;
    void saveCachedPublicProfileToDisk(const QVariantMap& profile);
    void removeCachedPublicProfileFromDisk(const QString& targetUserId);
    QVariantList readPendingFollowsFromDisk() const;
    void savePendingFollowsToDisk(const QVariantList& jobs) const;
    void loadChatsCacheFromDisk();
    void saveChatsCacheToDisk() const;
    QVariantList readMessagesCacheFromDisk(const QString& conversationId) const;
    void saveMessagesCacheToDisk(const QString& conversationId, const QVariantList& msgs) const;
    QVariantList readChatOutboxFromDisk() const;
    void saveChatOutboxToDisk(const QVariantList& jobs) const;
    void ensureLocalE2eeIdentity();
    QString encryptSimplePayloadEnvelope(const QString& plaintext) const;
    QString decryptPayloadEnvelope(const QString& ciphertextB64) const;
    void dispatchChatsRequest(const QString& query);
    void sendOutboxJob(const QVariantMap& job);
    void applyPinnedSummaries(const QJsonArray& arr, const QString& conversationId);
    void removeMessageLocally(const QString& conversationId, const QString& messageId);
    void triggerVaporizeRemoval(const QString& conversationId, const QString& messageId);
    void applyOptimisticFollow(const QString& targetUserId, bool iFollow, bool followsMe);
    void dispatchContactsRequest(
        bool isDefaultUnfiltered,
        const QString& tab,
        const QString& query,
        const QString& countryIso,
        const QString& sort,
        int offset,
        int limit
    );
    void dispatchPublicProfileRequest(const QString& targetUserId);
    void dispatchConnectionsRequest(
        const QString& targetUserId,
        const QString& kind,
        const QString& query,
        int offset,
        int limit
    );
    void sendSingleFollowMutation(const QVariantMap& job, bool revertOnFailure);
    void handleRealtimeEventJson(const QByteArray& jsonBytes);

    QNetworkAccessManager networkManager_;
    QPointer<QNetworkReply> sseReply_;
    QByteArray sseBuffer_;

    bool authenticated_ = false;
    QString accessToken_;
    QString userId_;
    QString deviceId_ = QStringLiteral("desktop-qt-1");
    QString displayName_ = "Telefam User";
    QString username_ = "tele283838";
    QString bio_;
    QString dateOfBirth_;
    QString gender_;
    QString countryIso_ = "KE";
    QString avatarSource_;
    QStringList backgroundSources_;
    QString authProvider_ = "PHONE";
    bool phoneVerified_ = false;
    bool requiresPhoneStepUp_ = false;
    qint64 followersCount_ = 0;
    qint64 followingCount_ = 0;
    qint64 subscribersCount_ = 0;
    int uploadProgress_ = 0;
    QString uploadStatusText_;
    bool uploadFailed_ = false;
    bool lastServerReachable_ = true;

    QVariantList contactsList_;
    bool contactsLoading_ = false;
    bool contactsRefreshing_ = false;
    bool contactsOffline_ = false;
    QString contactsErrorText_;
    bool contactsHasMore_ = false;
    int contactsNextOffset_ = 0;
    qint64 contactsLastSyncedMs_ = 0;
    static constexpr qint64 kContactsTtlMs = 3600000LL;

    QVariantMap activePublicProfile_;
    bool publicProfileLoading_ = false;
    bool publicProfileOffline_ = false;
    QString publicProfileError_;

    QVariantList connectionsList_;
    bool connectionsLoading_ = false;
    QString connectionsError_;
    bool connectionsHasMore_ = false;
    int connectionsNextOffset_ = 0;

    QVariantList chatsList_;
    bool chatsLoading_ = false;
    bool chatsOffline_ = false;
    QString chatsError_;
    int totalUnreadCount_ = 0;
    QVariantMap activeConversation_;
    QVariantList chatMessages_;
    QVariantList pinnedMessages_;
    QStringList vaporizingMessageIds_;
    bool messagesLoading_ = false;
    QVariantList stickersList_;
    bool stickersLoading_ = false;
    QVariantMap greetingSticker_;
    QStringList safetyNumberBlocks_;
    bool hasPinBackup_ = false;
    QString backupStatusText_;
    QString exportedLinkCode_;
    QString localIdentityPublicB64_;
    QString localIdentitySecretHex_;
};

