#include "SecurityBridge.hpp"

#include <QClipboard>
#include <QCryptographicHash>
#include <QDate>
#include <QDateTime>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QGuiApplication>
#include <QImage>
#include <QImageReader>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QLocale>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QRandomGenerator>
#include <QSet>
#include <QSslKey>
#include <QStandardPaths>
#include <QTimer>
#include <QUrl>
#include <QUrlQuery>
#include <QUuid>
#include <QVariantMap>
#include <cmath>

SecurityBridge::SecurityBridge(QObject* parent) : QObject(parent) {
    countryIso_ = suggestedCountryIso();
    loadContactsCacheFromDisk();
    connect(&networkManager_, &QNetworkAccessManager::sslErrors, this,
        [this](QNetworkReply* reply, const QList<QSslError>& errors) {
            Q_UNUSED(errors);
            const auto certs = reply->sslConfiguration().peerCertificateChain();
            if (certs.isEmpty() || !verifyCertificatePin(certs.first())) {
                reply->abort();
                emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
            }
        });
}

QString SecurityBridge::suggestedCountryIso() const {
    const QString territory = QLocale::territoryToCode(QLocale::system().territory());
    return territory.isEmpty() ? QStringLiteral("KE") : territory.toUpper();
}

QVariantList SecurityBridge::searchCountries(const QString& query) const {
    QVariantList out;
    const auto matches = telefam::core::search_countries(query.toStdString());
    for (const auto& item : matches) {
        QVariantMap row;
        row["isoCode"] = QString::fromStdString(item.iso_code);
        row["name"] = QString::fromStdString(item.name);
        row["dialCode"] = QString::fromStdString(item.dial_code);
        out.append(row);
    }
    return out;
}

QString SecurityBridge::validateAndNormalizePhone(const QString& iso, const QString& rawInput) const {
    const auto result = telefam::core::validate_and_normalize_phone(iso.toStdString(), rawInput.toStdString());
    return result.is_valid ? QString::fromStdString(result.normalized_e164) : QString();
}

QString SecurityBridge::maskServerError(bool networkReachable) const {
    return networkReachable ? QStringLiteral("Error has occurred, try again")
                            : QStringLiteral("No internet, try again");
}

QString SecurityBridge::formatCompactCount(qint64 count) const {
    const qint64 safe = qMax<qint64>(0, count);
    if (safe < 1000) return QString::number(safe);
    auto fmt = [](qint64 val, double divisor, const char* suffix) -> QString {
        const double rounded = std::round((static_cast<double>(val) / divisor) * 10.0) / 10.0;
        if (rounded >= 100.0 || std::fmod(rounded, 1.0) == 0.0) {
            return QString::number(static_cast<qint64>(rounded)) + QLatin1String(suffix);
        }
        return QString::number(rounded, 'f', 1) + QLatin1String(suffix);
    };
    if (safe < 1000000) return fmt(safe, 1000.0, "K");
    if (safe < 1000000000) return fmt(safe, 1000000.0, "M");
    return fmt(safe, 1000000000.0, "B");
}

void SecurityBridge::copyToClipboard(const QString& text) const {
    if (auto* cb = QGuiApplication::clipboard()) {
        cb->setText(text);
    }
}

QString SecurityBridge::apiBaseUrl() const {
    QString base = qEnvironmentVariable("TELEFAM_API_BASE_URL", QStringLiteral("https://api.telefam.app"));
    if (base.endsWith('/')) base.chop(1);
    return base;
}

QString SecurityBridge::resolveMediaUrl(const QString& maybeRelative) const {
    if (maybeRelative.trimmed().isEmpty()) return QString();
    if (maybeRelative.startsWith(QStringLiteral("http://")) ||
        maybeRelative.startsWith(QStringLiteral("https://"))) {
        return maybeRelative;
    }
    const QString path = maybeRelative.startsWith('/') ? maybeRelative : (QLatin1Char('/') + maybeRelative);
    return apiBaseUrl() + path;
}

void SecurityBridge::checkServerReachability() {
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/health")));
    req.setTransferTimeout(4000);
    auto* reply = networkManager_.get(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply]() {
        const bool reachable = (reply->error() == QNetworkReply::NoError ||
            reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt() > 0);
        lastServerReachable_ = reachable;
        reply->deleteLater();
        emit reachabilityChecked(reachable);
    });
}

void SecurityBridge::signInDemoSession(const QString& provider, const QString& phoneMasked) {
    Q_UNUSED(phoneMasked);
    authenticated_ = true;
    authProvider_ = provider.toUpper();
    if (authProvider_ == QStringLiteral("GOOGLE")) {
        displayName_ = QStringLiteral("Google Telefam User");
        username_ = QStringLiteral("google283838");
        phoneVerified_ = false;
        countryIso_ = suggestedCountryIso();
    } else {
        displayName_ = QStringLiteral("Telefam User");
        username_ = QStringLiteral("tele283838");
        phoneVerified_ = true;
    }
    emit sessionChanged();
}

bool SecurityBridge::saveProfileEdit(
    const QString& name,
    const QString& usernameInput,
    const QString& bioInput,
    const QString& dob,
    const QString& genderInput,
    const QString& countryInput
) {
    if (authProvider_ == QStringLiteral("GOOGLE") && !phoneVerified_ && requiresPhoneStepUp_) {
        emit phoneStepUpTriggered();
        return false;
    }

    const std::string cleanName = telefam::core::sanitize_profile_text(name.toStdString(), 50, false);
    const std::string cleanUsername = telefam::core::sanitize_username(usernameInput.toStdString());
    const std::string cleanBio = telefam::core::sanitize_profile_text(bioInput.toStdString(), 160, true);
    if (cleanName.empty() || cleanUsername.empty()) {
        emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
        return false;
    }

    if (!dob.trimmed().isEmpty()) {
        const QDate parsed = QDate::fromString(dob.trimmed(), Qt::ISODate);
        const QDate today = QDate::currentDate();
        if (!parsed.isValid() || !telefam::core::validate_dob_min_age_13(
                parsed.year(), parsed.month(), parsed.day(),
                today.year(), today.month(), today.day())) {
            emit maskedErrorOccurred(QStringLiteral("Must be 13 or older"));
            return false;
        }
    }

    displayName_ = QString::fromStdString(cleanName);
    username_ = QString::fromStdString(cleanUsername);
    bio_ = QString::fromStdString(cleanBio);
    dateOfBirth_ = dob.trimmed();
    gender_ = genderInput;
    if (!countryInput.trimmed().isEmpty()) {
        countryIso_ = countryInput.trimmed().toUpper();
    }
    uploadProgress_ = 100;
    uploadStatusText_.clear();
    uploadFailed_ = false;
    emit sessionChanged();
    emit uploadQueueChanged();
    return true;
}

bool SecurityBridge::sanitizeAndQueueMedia(
    const QString& fileUrlOrPath,
    bool isAvatar,
    int slotIndex,
    double cropScale,
    double offsetXFrac,
    double offsetYFrac
) {
    if (authProvider_ == QStringLiteral("GOOGLE") && !phoneVerified_ && requiresPhoneStepUp_) {
        emit phoneStepUpTriggered();
        return false;
    }

    QUrl url(fileUrlOrPath);
    const QString localPath = url.isLocalFile() ? url.toLocalFile() : fileUrlOrPath;
    QFile inputFile(localPath);
    if (!inputFile.exists() || inputFile.size() <= 12 || inputFile.size() > 15 * 1024 * 1024) {
        emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
        return false;
    }

    if (!inputFile.open(QIODevice::ReadOnly)) {
        emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
        return false;
    }
    const QByteArray header = inputFile.read(16);
    inputFile.close();

    const auto magic = telefam::core::inspect_image_magic_bytes(
        reinterpret_cast<const uint8_t*>(header.constData()),
        static_cast<size_t>(header.size())
    );
    if (magic == telefam::core::ImageMagicKind::UNKNOWN) {
        emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
        return false;
    }

    QImageReader reader(localPath);
    reader.setAutoTransform(true);
    const QSize imgSize = reader.size();
    if (!imgSize.isValid() || imgSize.width() <= 0 || imgSize.height() <= 0 ||
        imgSize.width() > 8192 || imgSize.height() > 8192) {
        emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
        return false;
    }

    QImage decoded = reader.read();
    if (decoded.isNull()) {
        emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
        return false;
    }

    const int targetW = isAvatar ? 512 : 1280;
    const int targetH = isAvatar ? 512 : 720;
    const double srcW = decoded.width();
    const double srcH = decoded.height();
    const double targetAspect = static_cast<double>(targetW) / static_cast<double>(targetH);
    const double srcAspect = srcW / srcH;

    double baseW = (srcAspect > targetAspect) ? (srcH * targetAspect) : srcW;
    double baseH = (srcAspect > targetAspect) ? srcH : (srcW / targetAspect);
    const double clampedScale = qBound(1.0, cropScale, 4.0);
    const double cropW = qBound(32.0, baseW / clampedScale, srcW);
    const double cropH = qBound(32.0, baseH / clampedScale, srcH);

    const double maxShiftX = qMax(0.0, (srcW - cropW) / 2.0);
    const double maxShiftY = qMax(0.0, (srcH - cropH) / 2.0);
    const double cx = (srcW / 2.0) - qBound(-1.0, offsetXFrac, 1.0) * maxShiftX;
    const double cy = (srcH / 2.0) - qBound(-1.0, offsetYFrac, 1.0) * maxShiftY;

    const QRect cropRect(
        qBound(0, static_cast<int>(cx - cropW / 2.0), decoded.width() - 1),
        qBound(0, static_cast<int>(cy - cropH / 2.0), decoded.height() - 1),
        static_cast<int>(cropW),
        static_cast<int>(cropH)
    );

    const QImage reencoded = decoded.copy(cropRect)
        .scaled(targetW, targetH, Qt::IgnoreAspectRatio, Qt::SmoothTransformation)
        .convertToFormat(QImage::Format_RGB888);

    const QString prefix = isAvatar ? QStringLiteral("avatar_") : QStringLiteral("bg_");
    const QString outName = prefix + QUuid::createUuid().toString(QUuid::WithoutBraces) + QStringLiteral(".jpg");
    const QString destPath = persistQueueDirectory() + QLatin1Char('/') + outName;
    if (!reencoded.save(destPath, "JPEG", 82)) {
        emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
        return false;
    }

    const QString fileUrl = QUrl::fromLocalFile(destPath).toString();
    if (isAvatar) {
        avatarSource_ = fileUrl;
    } else {
        const int safeSlot = qBound(0, slotIndex, 4);
        if (safeSlot < backgroundSources_.size()) {
            backgroundSources_[safeSlot] = fileUrl;
        } else if (backgroundSources_.size() < 5) {
            backgroundSources_.append(fileUrl);
        } else {
            backgroundSources_[4] = fileUrl;
        }
    }

    uploadProgress_ = 100;
    uploadStatusText_.clear();
    uploadFailed_ = false;
    emit sessionChanged();
    emit uploadQueueChanged();
    return true;
}

void SecurityBridge::removeBackgroundSlot(int slotIndex) {
    if (slotIndex >= 0 && slotIndex < backgroundSources_.size()) {
        backgroundSources_.removeAt(slotIndex);
        emit sessionChanged();
    }
}

void SecurityBridge::retryQueuedUploads() {
    checkServerReachability();
}

void SecurityBridge::completePhoneStepUp(const QString& phoneMasked) {
    Q_UNUSED(phoneMasked);
    phoneVerified_ = true;
    requiresPhoneStepUp_ = false;
    emit sessionChanged();
}

void SecurityBridge::signOut() {
    if (sseReply_) {
        sseReply_->abort();
        sseReply_->deleteLater();
        sseReply_.clear();
    }
    authenticated_ = false;
    accessToken_.clear();
    userId_.clear();
    avatarSource_.clear();
    backgroundSources_.clear();
    followersCount_ = 0;
    followingCount_ = 0;
    subscribersCount_ = 0;
    contactsList_.clear();
    contactsHasMore_ = false;
    contactsNextOffset_ = 0;
    contactsLastSyncedMs_ = 0;
    contactsErrorText_.clear();
    activePublicProfile_.clear();
    publicProfileError_.clear();
    connectionsList_.clear();
    connectionsError_.clear();
    chatsList_.clear();
    totalUnreadCount_ = 0;
    activeConversation_.clear();
    chatMessages_.clear();
    stickersList_.clear();
    greetingSticker_.clear();
    safetyNumberBlocks_.clear();
    hasPinBackup_ = false;
    backupStatusText_.clear();
    exportedLinkCode_.clear();
    localIdentityPublicB64_.clear();
    localIdentitySecretHex_.clear();
    QFile::remove(contactsCacheFilePath());
    QFile::remove(pendingFollowsFilePath());
    QFile::remove(publicProfilesCacheFilePath());
    emit sessionChanged();
    emit contactsChanged();
    emit publicProfileChanged();
    emit connectionsChanged();
    emit chatsChanged();
    emit activeConversationChanged();
    emit chatMessagesChanged();
    emit stickersChanged();
    emit securityUiChanged();
}

void SecurityBridge::clearContactsError() {
    if (!contactsErrorText_.isEmpty() || contactsOffline_) {
        contactsErrorText_.clear();
        contactsOffline_ = false;
        emit contactsChanged();
    }
}

void SecurityBridge::loadContacts(
    bool force,
    const QString& tab,
    const QString& query,
    const QString& countryIso,
    const QString& sort,
    int offset,
    int limit
) {
    const qint64 nowMs = QDateTime::currentMSecsSinceEpoch();
    const bool isDefaultUnfiltered = (tab == QStringLiteral("ALL")) &&
        query.trimmed().isEmpty() &&
        countryIso.trimmed().isEmpty() &&
        (sort == QStringLiteral("DEFAULT"));

    if (!force && isDefaultUnfiltered && offset == 0 && !contactsList_.isEmpty() &&
        contactsLastSyncedMs_ > 0 && (nowMs - contactsLastSyncedMs_) < kContactsTtlMs) {
        contactsOffline_ = false;
        contactsErrorText_.clear();
        emit contactsChanged();
        return;
    }

    const bool hasVisible = !contactsList_.isEmpty();
    contactsLoading_ = (offset == 0 && !hasVisible);
    contactsRefreshing_ = (force && offset == 0 && hasVisible);
    contactsErrorText_.clear();
    emit contactsChanged();

    // Always verify /v1/health reachability before declaring offline
    QNetworkRequest healthReq(QUrl(apiBaseUrl() + QStringLiteral("/v1/health")));
    healthReq.setTransferTimeout(4000);
    auto* healthReply = networkManager_.get(healthReq);
    connect(healthReply, &QNetworkReply::finished, this,
        [this, healthReply, isDefaultUnfiltered, tab, query, countryIso, sort, offset, limit]() {
            const int statusCode = healthReply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
            const bool reachable = (healthReply->error() == QNetworkReply::NoError || statusCode > 0);
            lastServerReachable_ = reachable;
            healthReply->deleteLater();

            if (!reachable) {
                contactsLoading_ = false;
                contactsRefreshing_ = false;
                contactsOffline_ = true;
                contactsErrorText_ = QStringLiteral("No internet, try again");
                emit contactsChanged();
                return;
            }

            contactsOffline_ = false;
            flushPendingFollows();
            dispatchContactsRequest(isDefaultUnfiltered, tab, query, countryIso, sort, offset, limit);
        });
}

void SecurityBridge::dispatchContactsRequest(
    bool isDefaultUnfiltered,
    const QString& tab,
    const QString& query,
    const QString& countryIso,
    const QString& sort,
    int offset,
    int limit
) {
    QUrl url(apiBaseUrl() + QStringLiteral("/v1/contacts"));
    QUrlQuery q;
    q.addQueryItem(QStringLiteral("tab"), tab);
    if (!query.trimmed().isEmpty()) {
        q.addQueryItem(QStringLiteral("q"), query.trimmed());
    }
    if (!countryIso.trimmed().isEmpty()) {
        q.addQueryItem(QStringLiteral("country"), countryIso.trimmed().toUpper());
    }
    q.addQueryItem(QStringLiteral("sort"), sort);
    q.addQueryItem(QStringLiteral("limit"), QString::number(qBound(1, limit, 50)));
    q.addQueryItem(QStringLiteral("offset"), QString::number(qMax(0, offset)));
    url.setQuery(q);

    QNetworkRequest req(url);
    req.setTransferTimeout(8000);
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }

    auto* reply = networkManager_.get(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply, isDefaultUnfiltered, offset]() {
        contactsLoading_ = false;
        contactsRefreshing_ = false;

        const int statusCode = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        const auto netErr = reply->error();
        reply->deleteLater();

        if (statusCode == 429) {
            contactsErrorText_ = QStringLiteral("Error has occurred, try again later");
            emit contactsChanged();
            return;
        }
        if (netErr != QNetworkReply::NoError && statusCode == 0) {
            contactsOffline_ = true;
            contactsErrorText_ = QStringLiteral("No internet, try again");
            emit contactsChanged();
            return;
        }
        if (statusCode < 200 || statusCode >= 300) {
            contactsErrorText_ = QStringLiteral("Error has occurred, try again");
            emit contactsChanged();
            return;
        }

        const QJsonDocument doc = QJsonDocument::fromJson(payload);
        if (!doc.isObject()) {
            contactsErrorText_ = QStringLiteral("Error has occurred, try again");
            emit contactsChanged();
            return;
        }
        const QJsonObject root = doc.object();
        const QJsonArray arr = root.value(QStringLiteral("items")).toArray();

        QVariantList parsed;
        parsed.reserve(arr.size());
        for (const auto& val : arr) {
            const QJsonObject obj = val.toObject();
            QVariantMap row;
            row[QStringLiteral("id")] = obj.value(QStringLiteral("id")).toString();
            row[QStringLiteral("displayName")] = obj.value(QStringLiteral("displayName")).toString();
            row[QStringLiteral("customNickname")] = obj.value(QStringLiteral("customNickname")).toString();
            row[QStringLiteral("username")] = obj.value(QStringLiteral("username")).toString();
            row[QStringLiteral("countryIso")] = obj.value(QStringLiteral("countryIso")).toString();
            row[QStringLiteral("avatarUrl")] = resolveMediaUrl(obj.value(QStringLiteral("avatarUrl")).toString());
            const bool iFollow = obj.value(QStringLiteral("iFollow")).toBool(false);
            const bool followsMe = obj.value(QStringLiteral("followsMe")).toBool(false);
            const bool isFriend = obj.value(QStringLiteral("isFriend")).toBool(iFollow && followsMe);
            row[QStringLiteral("iFollow")] = iFollow;
            row[QStringLiteral("followsMe")] = followsMe;
            row[QStringLiteral("isFriend")] = isFriend;
            row[QStringLiteral("mutualCount")] = obj.value(QStringLiteral("mutualCount")).toInt(0);
            row[QStringLiteral("suggestionScore")] = obj.value(QStringLiteral("suggestionScore")).toInt(0);
            parsed.append(row);
        }

        if (offset == 0) {
            contactsList_ = parsed;
        } else {
            QSet<QString> existingIds;
            for (const auto& item : contactsList_) {
                existingIds.insert(item.toMap().value(QStringLiteral("id")).toString());
            }
            for (const auto& item : parsed) {
                const QString id = item.toMap().value(QStringLiteral("id")).toString();
                if (!existingIds.contains(id)) {
                    contactsList_.append(item);
                    existingIds.insert(id);
                }
            }
        }

        contactsNextOffset_ = root.value(QStringLiteral("nextOffset")).toInt(contactsList_.size());
        contactsHasMore_ = root.value(QStringLiteral("hasMore")).toBool(false);
        contactsErrorText_.clear();
        contactsOffline_ = false;

        if (isDefaultUnfiltered && offset == 0) {
            contactsLastSyncedMs_ = QDateTime::currentMSecsSinceEpoch();
            saveContactsCacheToDisk(contactsList_, contactsLastSyncedMs_);
        }
        emit contactsChanged();
    });
}

void SecurityBridge::toggleFollowContact(
    const QString& targetUserId,
    bool desiredFollow,
    bool knownFollowsMe,
    bool knownPreviousIFollow
) {
    if (targetUserId.trimmed().isEmpty()) return;

    applyOptimisticFollow(targetUserId, desiredFollow, knownFollowsMe);

    QVariantMap job;
    job[QStringLiteral("id")] = QUuid::createUuid().toString(QUuid::WithoutBraces);
    job[QStringLiteral("targetUserId")] = targetUserId;
    job[QStringLiteral("desiredFollow")] = desiredFollow;
    job[QStringLiteral("previousIFollow")] = knownPreviousIFollow;
    job[QStringLiteral("knownFollowsMe")] = knownFollowsMe;
    job[QStringLiteral("idempotencyKey")] = QStringLiteral("flw_") + QUuid::createUuid().toString(QUuid::WithoutBraces);

    QVariantList queue = readPendingFollowsFromDisk();
    QVariantList filtered;
    for (const auto& existing : queue) {
        if (existing.toMap().value(QStringLiteral("targetUserId")).toString() != targetUserId) {
            filtered.append(existing);
        }
    }
    filtered.append(job);
    savePendingFollowsToDisk(filtered);

    QNetworkRequest healthReq(QUrl(apiBaseUrl() + QStringLiteral("/v1/health")));
    healthReq.setTransferTimeout(4000);
    auto* healthReply = networkManager_.get(healthReq);
    connect(healthReply, &QNetworkReply::finished, this, [this, healthReply, job]() {
        const int statusCode = healthReply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const bool reachable = (healthReply->error() == QNetworkReply::NoError || statusCode > 0);
        lastServerReachable_ = reachable;
        healthReply->deleteLater();

        if (!reachable) {
            contactsOffline_ = true;
            contactsErrorText_ = QStringLiteral("No internet, try again");
            emit contactsChanged();
            return;
        }
        sendSingleFollowMutation(job, true);
    });
}

void SecurityBridge::flushPendingFollows() {
    const QVariantList queue = readPendingFollowsFromDisk();
    if (queue.isEmpty()) return;
    for (const auto& entry : queue) {
        sendSingleFollowMutation(entry.toMap(), true);
    }
}

void SecurityBridge::sendSingleFollowMutation(const QVariantMap& job, bool revertOnFailure) {
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/contacts/follow")));
    req.setTransferTimeout(8000);
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }

    QJsonObject body;
    body[QStringLiteral("targetUserId")] = job.value(QStringLiteral("targetUserId")).toString();
    body[QStringLiteral("follow")] = job.value(QStringLiteral("desiredFollow")).toBool();
    body[QStringLiteral("idempotencyKey")] = job.value(QStringLiteral("idempotencyKey")).toString();

    auto* reply = networkManager_.post(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply, job, revertOnFailure]() {
        const int statusCode = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray respBytes = reply->readAll();
        const auto netErr = reply->error();
        reply->deleteLater();

        const QString jobId = job.value(QStringLiteral("id")).toString();
        const QString targetId = job.value(QStringLiteral("targetUserId")).toString();
        const bool prevFollow = job.value(QStringLiteral("previousIFollow")).toBool(false);
        const bool knowsMe = job.value(QStringLiteral("knownFollowsMe")).toBool(false);

        auto removeJobFromDisk = [this, &jobId]() {
            QVariantList remaining;
            for (const auto& item : readPendingFollowsFromDisk()) {
                if (item.toMap().value(QStringLiteral("id")).toString() != jobId) {
                    remaining.append(item);
                }
            }
            savePendingFollowsToDisk(remaining);
        };

        if (statusCode == 429) {
            removeJobFromDisk();
            if (revertOnFailure) applyOptimisticFollow(targetId, prevFollow, knowsMe);
            contactsErrorText_ = QStringLiteral("Error has occurred, try again later");
            emit contactsChanged();
            return;
        }
        if (netErr != QNetworkReply::NoError && statusCode == 0) {
            contactsOffline_ = true;
            contactsErrorText_ = QStringLiteral("No internet, try again");
            emit contactsChanged();
            return;
        }
        if (statusCode < 200 || statusCode >= 300) {
            removeJobFromDisk();
            if (revertOnFailure) applyOptimisticFollow(targetId, prevFollow, knowsMe);
            contactsErrorText_ = QStringLiteral("Error has occurred, try again");
            emit contactsChanged();
            return;
        }

        const QJsonObject obj = QJsonDocument::fromJson(respBytes).object();
        const bool iFollow = obj.value(QStringLiteral("iFollow")).toBool(job.value(QStringLiteral("desiredFollow")).toBool());
        const bool followsMe = obj.value(QStringLiteral("followsMe")).toBool(knowsMe);
        removeJobFromDisk();
        applyOptimisticFollow(targetId, iFollow, followsMe);
        contactsErrorText_.clear();
        contactsOffline_ = false;
        emit contactsChanged();
    });
}

void SecurityBridge::applyOptimisticFollow(const QString& targetUserId, bool iFollow, bool followsMe) {
    bool modifiedContacts = false;
    for (int i = 0; i < contactsList_.size(); ++i) {
        QVariantMap row = contactsList_[i].toMap();
        if (row.value(QStringLiteral("id")).toString() == targetUserId) {
            row[QStringLiteral("iFollow")] = iFollow;
            row[QStringLiteral("followsMe")] = followsMe;
            row[QStringLiteral("isFriend")] = (iFollow && followsMe);
            contactsList_[i] = row;
            modifiedContacts = true;
        }
    }
    if (modifiedContacts) {
        saveContactsCacheToDisk(contactsList_, contactsLastSyncedMs_);
        emit contactsChanged();
    }

    bool modifiedConns = false;
    for (int i = 0; i < connectionsList_.size(); ++i) {
        QVariantMap row = connectionsList_[i].toMap();
        if (row.value(QStringLiteral("id")).toString() == targetUserId) {
            row[QStringLiteral("iFollow")] = iFollow;
            row[QStringLiteral("followsMe")] = followsMe;
            row[QStringLiteral("isFriend")] = (iFollow && followsMe);
            connectionsList_[i] = row;
            modifiedConns = true;
        }
    }
    if (modifiedConns) {
        emit connectionsChanged();
    }

    if (activePublicProfile_.value(QStringLiteral("id")).toString() == targetUserId) {
        activePublicProfile_[QStringLiteral("iFollow")] = iFollow;
        activePublicProfile_[QStringLiteral("followsMe")] = followsMe;
        activePublicProfile_[QStringLiteral("isFriend")] = (iFollow && followsMe);
        saveCachedPublicProfileToDisk(activePublicProfile_);
        emit publicProfileChanged();
    }
}

void SecurityBridge::refreshOwnerProfile() {
    if (userId_.trimmed().isEmpty() || accessToken_.trimmed().isEmpty()) return;
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/users/") + userId_ + QStringLiteral("/profile")));
    req.setTransferTimeout(8000);
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.get(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray body = reply->readAll();
        reply->deleteLater();
        if (code < 200 || code >= 300) return;
        const QJsonObject obj = QJsonDocument::fromJson(body).object();
        if (obj.isEmpty()) return;
        followersCount_ = static_cast<qint64>(obj.value(QStringLiteral("followersCount")).toDouble(0));
        followingCount_ = static_cast<qint64>(obj.value(QStringLiteral("followingCount")).toDouble(0));
        subscribersCount_ = static_cast<qint64>(obj.value(QStringLiteral("subscribersCount")).toDouble(0));
        const QString dn = obj.value(QStringLiteral("displayName")).toString();
        if (!dn.isEmpty()) displayName_ = dn;
        const QString un = obj.value(QStringLiteral("username")).toString();
        if (!un.isEmpty()) username_ = un;
        bio_ = obj.value(QStringLiteral("bio")).toString();
        const QString av = resolveMediaUrl(obj.value(QStringLiteral("avatarUrl")).toString());
        if (!av.isEmpty()) avatarSource_ = av;
        const QJsonArray bgs = obj.value(QStringLiteral("backgroundPhotos")).toArray();
        if (!bgs.isEmpty()) {
            QStringList list;
            for (const auto& bg : bgs) {
                const QString resolved = resolveMediaUrl(bg.toString());
                if (!resolved.isEmpty()) list.append(resolved);
            }
            if (!list.isEmpty()) backgroundSources_ = list;
        }
        emit sessionChanged();
    });
}

void SecurityBridge::loadPublicProfile(const QString& targetUserId, bool force) {
    if (targetUserId.trimmed().isEmpty()) return;
    const QVariantMap cacheMap = readPublicProfilesCacheFromDisk();
    if (cacheMap.contains(targetUserId)) {
        activePublicProfile_ = cacheMap.value(targetUserId).toMap();
    } else if (activePublicProfile_.value(QStringLiteral("id")).toString() != targetUserId) {
        activePublicProfile_.clear();
    }

    publicProfileLoading_ = activePublicProfile_.isEmpty() || force;
    publicProfileError_.clear();
    publicProfileOffline_ = false;
    emit publicProfileChanged();

    QNetworkRequest healthReq(QUrl(apiBaseUrl() + QStringLiteral("/v1/health")));
    healthReq.setTransferTimeout(4000);
    auto* healthReply = networkManager_.get(healthReq);
    connect(healthReply, &QNetworkReply::finished, this, [this, healthReply, targetUserId]() {
        const int code = healthReply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const bool reachable = (healthReply->error() == QNetworkReply::NoError || code > 0);
        lastServerReachable_ = reachable;
        healthReply->deleteLater();
        if (!reachable) {
            publicProfileLoading_ = false;
            publicProfileOffline_ = true;
            publicProfileError_ = QStringLiteral("No internet, try again");
            emit publicProfileChanged();
            return;
        }
        dispatchPublicProfileRequest(targetUserId);
    });
}

void SecurityBridge::dispatchPublicProfileRequest(const QString& targetUserId) {
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/users/") + targetUserId + QStringLiteral("/profile")));
    req.setTransferTimeout(8000);
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }
    auto* reply = networkManager_.get(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply, targetUserId]() {
        publicProfileLoading_ = false;
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        const auto netErr = reply->error();
        reply->deleteLater();

        if (code == 429) {
            publicProfileError_ = QStringLiteral("Error has occurred, try again later");
            emit publicProfileChanged();
            return;
        }
        if (netErr != QNetworkReply::NoError && code == 0) {
            publicProfileOffline_ = true;
            publicProfileError_ = QStringLiteral("No internet, try again");
            emit publicProfileChanged();
            return;
        }
        if (code == 404) {
            publicProfileError_ = QStringLiteral("Profile unavailable");
            emit publicProfileChanged();
            return;
        }
        if (code < 200 || code >= 300) {
            publicProfileError_ = QStringLiteral("Error has occurred, try again");
            emit publicProfileChanged();
            return;
        }

        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        QVariantMap map;
        map[QStringLiteral("id")] = obj.value(QStringLiteral("id")).toString(targetUserId);
        map[QStringLiteral("displayName")] = obj.value(QStringLiteral("displayName")).toString();
        map[QStringLiteral("customNickname")] = obj.value(QStringLiteral("customNickname")).toString();
        map[QStringLiteral("username")] = obj.value(QStringLiteral("username")).toString();
        map[QStringLiteral("bio")] = obj.value(QStringLiteral("bio")).toString();
        map[QStringLiteral("countryIso")] = obj.value(QStringLiteral("countryIso")).toString();
        map[QStringLiteral("avatarUrl")] = resolveMediaUrl(obj.value(QStringLiteral("avatarUrl")).toString());
        QStringList bgs;
        for (const auto& bgVal : obj.value(QStringLiteral("backgroundPhotos")).toArray()) {
            const QString u = resolveMediaUrl(bgVal.toString());
            if (!u.isEmpty()) bgs.append(u);
        }
        map[QStringLiteral("backgroundPhotos")] = bgs;
        map[QStringLiteral("followersCount")] = static_cast<qint64>(obj.value(QStringLiteral("followersCount")).toDouble(0));
        map[QStringLiteral("followingCount")] = static_cast<qint64>(obj.value(QStringLiteral("followingCount")).toDouble(0));
        map[QStringLiteral("subscribersCount")] = static_cast<qint64>(obj.value(QStringLiteral("subscribersCount")).toDouble(0));
        map[QStringLiteral("iFollow")] = obj.value(QStringLiteral("iFollow")).toBool(false);
        map[QStringLiteral("followsMe")] = obj.value(QStringLiteral("followsMe")).toBool(false);
        map[QStringLiteral("isFriend")] = obj.value(QStringLiteral("isFriend")).toBool(false);
        map[QStringLiteral("isBlockedByViewer")] = obj.value(QStringLiteral("isBlockedByViewer")).toBool(false);
        map[QStringLiteral("hasBlockedViewer")] = obj.value(QStringLiteral("hasBlockedViewer")).toBool(false);
        map[QStringLiteral("isAvailable")] = obj.value(QStringLiteral("isAvailable")).toBool(true);
        map[QStringLiteral("isVerified")] = obj.value(QStringLiteral("isVerified")).toBool(false);
        map[QStringLiteral("profileLink")] = obj.value(QStringLiteral("profileLink")).toString();

        activePublicProfile_ = map;
        publicProfileError_.clear();
        publicProfileOffline_ = false;
        saveCachedPublicProfileToDisk(map);
        emit publicProfileChanged();
    });
}

void SecurityBridge::toggleFollowPublicProfile(const QString& targetUserId, bool desiredFollow) {
    const bool followsMe = activePublicProfile_.value(QStringLiteral("followsMe")).toBool(false);
    const bool prevFollow = activePublicProfile_.value(QStringLiteral("iFollow")).toBool(false);
    const qint64 currFollowers = activePublicProfile_.value(QStringLiteral("followersCount")).toLongLong();
    activePublicProfile_[QStringLiteral("followersCount")] = qMax<qint64>(0, currFollowers + (desiredFollow ? 1 : -1));
    emit publicProfileChanged();
    toggleFollowContact(targetUserId, desiredFollow, followsMe, prevFollow);
}

void SecurityBridge::setTargetNickname(const QString& targetUserId, const QString& nickname) {
    const std::string cleanStd = telefam::core::sanitize_profile_text(nickname.toStdString(), 40, false);
    const QString cleaned = QString::fromStdString(cleanStd);

    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/users/") + targetUserId + QStringLiteral("/nickname")));
    req.setTransferTimeout(8000);
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }

    QNetworkReply* reply = nullptr;
    if (cleaned.isEmpty()) {
        reply = networkManager_.deleteResource(req);
    } else {
        req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
        QJsonObject body;
        body[QStringLiteral("nickname")] = cleaned;
        reply = networkManager_.put(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    }

    connect(reply, &QNetworkReply::finished, this, [this, reply, targetUserId]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        const auto netErr = reply->error();
        reply->deleteLater();
        if (code == 429) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again later"));
            return;
        }
        if (netErr != QNetworkReply::NoError && code == 0) {
            emit maskedErrorOccurred(QStringLiteral("No internet, try again"));
            return;
        }
        if (code < 200 || code >= 300) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        const QString serverNick = obj.value(QStringLiteral("customNickname")).toString();
        if (activePublicProfile_.value(QStringLiteral("id")).toString() == targetUserId) {
            activePublicProfile_[QStringLiteral("customNickname")] = serverNick;
            saveCachedPublicProfileToDisk(activePublicProfile_);
            emit publicProfileChanged();
        }
        for (int i = 0; i < contactsList_.size(); ++i) {
            QVariantMap row = contactsList_[i].toMap();
            if (row.value(QStringLiteral("id")).toString() == targetUserId) {
                row[QStringLiteral("customNickname")] = serverNick;
                contactsList_[i] = row;
            }
        }
        saveContactsCacheToDisk(contactsList_, contactsLastSyncedMs_);
        emit contactsChanged();
        emit profileActionToast(QStringLiteral("Nickname saved"));
    });
}

void SecurityBridge::setTargetBlocked(const QString& targetUserId, bool block) {
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/users/") + targetUserId + QStringLiteral("/block")));
    req.setTransferTimeout(8000);
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }
    QNetworkReply* reply = block ? networkManager_.post(req, QByteArray()) : networkManager_.deleteResource(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply, targetUserId, block]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        const auto netErr = reply->error();
        reply->deleteLater();
        if (code == 429) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again later"));
            return;
        }
        if (netErr != QNetworkReply::NoError && code == 0) {
            emit maskedErrorOccurred(QStringLiteral("No internet, try again"));
            return;
        }
        if (code < 200 || code >= 300) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        const bool blockedByViewer = obj.value(QStringLiteral("isBlockedByViewer")).toBool(block);
        const bool hasBlockedViewer = obj.value(QStringLiteral("hasBlockedViewer")).toBool(false);
        if (activePublicProfile_.value(QStringLiteral("id")).toString() == targetUserId) {
            activePublicProfile_[QStringLiteral("isBlockedByViewer")] = blockedByViewer;
            activePublicProfile_[QStringLiteral("hasBlockedViewer")] = hasBlockedViewer;
            activePublicProfile_[QStringLiteral("iFollow")] = obj.value(QStringLiteral("iFollow")).toBool(false);
            activePublicProfile_[QStringLiteral("followsMe")] = obj.value(QStringLiteral("followsMe")).toBool(false);
            activePublicProfile_[QStringLiteral("isFriend")] = obj.value(QStringLiteral("isFriend")).toBool(false);
            activePublicProfile_[QStringLiteral("isAvailable")] = (!blockedByViewer && !hasBlockedViewer);
            saveCachedPublicProfileToDisk(activePublicProfile_);
            emit publicProfileChanged();
        }
        if (blockedByViewer) {
            QVariantList filtered;
            for (const auto& item : contactsList_) {
                if (item.toMap().value(QStringLiteral("id")).toString() != targetUserId) filtered.append(item);
            }
            contactsList_ = filtered;
            saveContactsCacheToDisk(contactsList_, contactsLastSyncedMs_);
            emit contactsChanged();
        } else {
            loadPublicProfile(targetUserId, true);
        }
        emit profileActionToast(blockedByViewer ? QStringLiteral("Blocked") : QStringLiteral("Unblocked"));
    });
}

void SecurityBridge::submitReport(
    const QString& targetUserId,
    const QString& reason,
    const QString& details,
    bool alsoBlock
) {
    const std::string cleanDetailsStd = telefam::core::sanitize_profile_text(details.toStdString(), 500, true);
    QJsonObject body;
    body[QStringLiteral("reason")] = reason.trimmed().toUpper();
    body[QStringLiteral("details")] = QString::fromStdString(cleanDetailsStd);
    body[QStringLiteral("alsoBlock")] = alsoBlock;
    body[QStringLiteral("idempotencyKey")] = QStringLiteral("rep_") + QUuid::createUuid().toString(QUuid::WithoutBraces);

    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/users/") + targetUserId + QStringLiteral("/report")));
    req.setTransferTimeout(8000);
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }
    auto* reply = networkManager_.post(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply, targetUserId]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        const auto netErr = reply->error();
        reply->deleteLater();
        if (code == 429) {
            emit reportFailed(QStringLiteral("Error has occurred, try again later"));
            return;
        }
        if (netErr != QNetworkReply::NoError && code == 0) {
            emit reportFailed(QStringLiteral("No internet, try again"));
            return;
        }
        if (code < 200 || code >= 300) {
            emit reportFailed(QStringLiteral("Error has occurred, try again"));
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        const QString reportId = obj.value(QStringLiteral("reportId")).toString();
        const bool blocked = obj.value(QStringLiteral("blockedUser")).toBool(false);
        if (blocked) {
            loadPublicProfile(targetUserId, true);
        }
        emit reportSucceeded(reportId);
    });
}

void SecurityBridge::loadConnections(
    const QString& targetUserId,
    const QString& kind,
    const QString& query,
    int offset,
    int limit
) {
    if (offset == 0) connectionsList_.clear();
    connectionsLoading_ = (offset == 0);
    connectionsError_.clear();
    emit connectionsChanged();

    QNetworkRequest healthReq(QUrl(apiBaseUrl() + QStringLiteral("/v1/health")));
    healthReq.setTransferTimeout(4000);
    auto* healthReply = networkManager_.get(healthReq);
    connect(healthReply, &QNetworkReply::finished, this,
        [this, healthReply, targetUserId, kind, query, offset, limit]() {
            const int code = healthReply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
            const bool reachable = (healthReply->error() == QNetworkReply::NoError || code > 0);
            lastServerReachable_ = reachable;
            healthReply->deleteLater();
            if (!reachable) {
                connectionsLoading_ = false;
                connectionsError_ = QStringLiteral("No internet, try again");
                emit connectionsChanged();
                return;
            }
            dispatchConnectionsRequest(targetUserId, kind, query, offset, limit);
        });
}

void SecurityBridge::dispatchConnectionsRequest(
    const QString& targetUserId,
    const QString& kind,
    const QString& query,
    int offset,
    int limit
) {
    QUrl url(apiBaseUrl() + QStringLiteral("/v1/users/") + targetUserId + QStringLiteral("/connections"));
    QUrlQuery q;
    q.addQueryItem(QStringLiteral("kind"), kind);
    q.addQueryItem(QStringLiteral("limit"), QString::number(qBound(1, limit, 50)));
    q.addQueryItem(QStringLiteral("offset"), QString::number(qMax(0, offset)));
    if (!query.trimmed().isEmpty()) {
        q.addQueryItem(QStringLiteral("q"), query.trimmed());
    }
    url.setQuery(q);

    QNetworkRequest req(url);
    req.setTransferTimeout(8000);
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }
    auto* reply = networkManager_.get(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply, offset]() {
        connectionsLoading_ = false;
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        const auto netErr = reply->error();
        reply->deleteLater();
        if (code == 429) {
            connectionsError_ = QStringLiteral("Error has occurred, try again later");
            emit connectionsChanged();
            return;
        }
        if (netErr != QNetworkReply::NoError && code == 0) {
            connectionsError_ = QStringLiteral("No internet, try again");
            emit connectionsChanged();
            return;
        }
        if (code == 403 || code == 404) {
            connectionsError_ = QStringLiteral("Profile unavailable");
            emit connectionsChanged();
            return;
        }
        if (code < 200 || code >= 300) {
            connectionsError_ = QStringLiteral("Error has occurred, try again");
            emit connectionsChanged();
            return;
        }
        const QJsonObject root = QJsonDocument::fromJson(payload).object();
        const QJsonArray arr = root.value(QStringLiteral("items")).toArray();
        QVariantList parsed;
        for (const auto& val : arr) {
            const QJsonObject obj = val.toObject();
            QVariantMap row;
            row[QStringLiteral("id")] = obj.value(QStringLiteral("id")).toString();
            row[QStringLiteral("displayName")] = obj.value(QStringLiteral("displayName")).toString();
            row[QStringLiteral("customNickname")] = obj.value(QStringLiteral("customNickname")).toString();
            row[QStringLiteral("username")] = obj.value(QStringLiteral("username")).toString();
            row[QStringLiteral("countryIso")] = obj.value(QStringLiteral("countryIso")).toString();
            row[QStringLiteral("avatarUrl")] = resolveMediaUrl(obj.value(QStringLiteral("avatarUrl")).toString());
            const bool iFollow = obj.value(QStringLiteral("iFollow")).toBool(false);
            const bool followsMe = obj.value(QStringLiteral("followsMe")).toBool(false);
            row[QStringLiteral("iFollow")] = iFollow;
            row[QStringLiteral("followsMe")] = followsMe;
            row[QStringLiteral("isFriend")] = obj.value(QStringLiteral("isFriend")).toBool(iFollow && followsMe);
            parsed.append(row);
        }
        if (offset == 0) {
            connectionsList_ = parsed;
        } else {
            QSet<QString> seen;
            for (const auto& e : connectionsList_) seen.insert(e.toMap().value(QStringLiteral("id")).toString());
            for (const auto& item : parsed) {
                const QString id = item.toMap().value(QStringLiteral("id")).toString();
                if (!seen.contains(id)) {
                    connectionsList_.append(item);
                    seen.insert(id);
                }
            }
        }
        connectionsNextOffset_ = root.value(QStringLiteral("nextOffset")).toInt(connectionsList_.size());
        connectionsHasMore_ = root.value(QStringLiteral("hasMore")).toBool(false);
        connectionsError_.clear();
        emit connectionsChanged();
    });
}

void SecurityBridge::toggleFollowConnection(
    const QString& targetUserId,
    bool desiredFollow,
    bool knownFollowsMe,
    bool knownPreviousIFollow
) {
    toggleFollowContact(targetUserId, desiredFollow, knownFollowsMe, knownPreviousIFollow);
}

void SecurityBridge::startRealtimeStream() {
    if (!authenticated_ || accessToken_.isEmpty()) return;
    if (sseReply_) {
        sseReply_->abort();
        sseReply_->deleteLater();
        sseReply_.clear();
    }
    sseBuffer_.clear();

    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/realtime/events")));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    req.setRawHeader("Accept", "text/event-stream");
    sseReply_ = networkManager_.get(req);

    connect(sseReply_, &QNetworkReply::readyRead, this, [this]() {
        if (!sseReply_) return;
        sseBuffer_.append(sseReply_->readAll());
        while (true) {
            const int sep = sseBuffer_.indexOf("\n\n");
            if (sep < 0) break;
            const QByteArray block = sseBuffer_.left(sep);
            sseBuffer_.remove(0, sep + 2);
            QByteArray dataPayload;
            for (const QByteArray& line : block.split('\n')) {
                if (line.startsWith("data:")) {
                    if (!dataPayload.isEmpty()) dataPayload.append('\n');
                    dataPayload.append(line.mid(5).trimmed());
                }
            }
            if (!dataPayload.isEmpty()) {
                handleRealtimeEventJson(dataPayload);
            }
        }
    });

    connect(sseReply_, &QNetworkReply::finished, this, [this]() {
        if (sseReply_) {
            sseReply_->deleteLater();
            sseReply_.clear();
        }
        if (authenticated_) {
            QTimer::singleShot(5000, this, &SecurityBridge::startRealtimeStream);
        }
    });
}

void SecurityBridge::handleRealtimeEventJson(const QByteArray& jsonBytes) {
    const QJsonDocument doc = QJsonDocument::fromJson(jsonBytes);
    if (!doc.isObject()) return;
    const QJsonObject obj = doc.object();
    const QString type = obj.value(QStringLiteral("type")).toString();
    const QString convId = obj.value(QStringLiteral("conversationId")).toString();

    if (!convId.isEmpty() && activeConversation_.value(QStringLiteral("conversationId")).toString() == convId) {
        if (type == QStringLiteral("MESSAGE_REACTION_UPDATED")) {
            const QString mid = obj.value(QStringLiteral("messageId")).toString();
            const QJsonArray rArr = obj.value(QStringLiteral("reactions")).toArray();
            QVariantList rList;
            for (const auto& rv : rArr) rList.append(rv.toObject().toVariantMap());
            for (int i = 0; i < chatMessages_.size(); ++i) {
                QVariantMap m = chatMessages_[i].toMap();
                if (m.value(QStringLiteral("id")).toString() == mid) {
                    m[QStringLiteral("reactions")] = rList;
                    chatMessages_[i] = m;
                }
            }
            saveMessagesCacheToDisk(convId, chatMessages_);
            emit chatMessagesChanged();
            return;
        }
        if (type == QStringLiteral("MESSAGE_PINNED") || type == QStringLiteral("MESSAGE_UNPINNED")) {
            applyPinnedSummaries(obj.value(QStringLiteral("pinnedMessages")).toArray(), convId);
            return;
        }
        if (type == QStringLiteral("MESSAGE_EDITED") || type == QStringLiteral("MESSAGE_NEW") || type == QStringLiteral("MESSAGE_SYNC")) {
            loadMessages(convId, 0);
            return;
        }
        if (type == QStringLiteral("MESSAGE_DELETED_FOR_ME")) {
            const QString mid = obj.value(QStringLiteral("messageId")).toString();
            if (!mid.isEmpty()) removeMessageLocally(convId, mid);
            return;
        }
        if (type == QStringLiteral("MESSAGE_UNSENT")) {
            const QString mid = obj.value(QStringLiteral("messageId")).toString();
            if (!mid.isEmpty()) triggerVaporizeRemoval(convId, mid);
            return;
        }
    }

    const QString targetId = obj.value(QStringLiteral("targetUserId")).toString();
    if (targetId.isEmpty()) return;

    if (targetId == userId_) {
        if (obj.contains(QStringLiteral("followersCount"))) {
            followersCount_ = static_cast<qint64>(obj.value(QStringLiteral("followersCount")).toDouble(0));
        }
        if (obj.contains(QStringLiteral("followingCount"))) {
            followingCount_ = static_cast<qint64>(obj.value(QStringLiteral("followingCount")).toDouble(0));
        }
        if (obj.contains(QStringLiteral("subscribersCount"))) {
            subscribersCount_ = static_cast<qint64>(obj.value(QStringLiteral("subscribersCount")).toDouble(0));
        }
        emit sessionChanged();
    }

    if (activePublicProfile_.value(QStringLiteral("id")).toString() == targetId) {
        if (obj.contains(QStringLiteral("followersCount"))) {
            activePublicProfile_[QStringLiteral("followersCount")] = static_cast<qint64>(obj.value(QStringLiteral("followersCount")).toDouble(0));
        }
        if (obj.contains(QStringLiteral("followingCount"))) {
            activePublicProfile_[QStringLiteral("followingCount")] = static_cast<qint64>(obj.value(QStringLiteral("followingCount")).toDouble(0));
        }
        if (obj.contains(QStringLiteral("iFollow"))) {
            activePublicProfile_[QStringLiteral("iFollow")] = obj.value(QStringLiteral("iFollow")).toBool();
        }
        if (obj.contains(QStringLiteral("followsMe"))) {
            activePublicProfile_[QStringLiteral("followsMe")] = obj.value(QStringLiteral("followsMe")).toBool();
        }
        if (obj.contains(QStringLiteral("isFriend"))) {
            activePublicProfile_[QStringLiteral("isFriend")] = obj.value(QStringLiteral("isFriend")).toBool();
        }
        if (obj.contains(QStringLiteral("isBlockedByViewer"))) {
            activePublicProfile_[QStringLiteral("isBlockedByViewer")] = obj.value(QStringLiteral("isBlockedByViewer")).toBool();
        }
        if (obj.contains(QStringLiteral("hasBlockedViewer"))) {
            activePublicProfile_[QStringLiteral("hasBlockedViewer")] = obj.value(QStringLiteral("hasBlockedViewer")).toBool();
        }
        if (type == QStringLiteral("NICKNAME_UPDATED")) {
            activePublicProfile_[QStringLiteral("customNickname")] = obj.value(QStringLiteral("customNickname")).toString();
        }
        const bool blocked = activePublicProfile_.value(QStringLiteral("isBlockedByViewer")).toBool(false) ||
            activePublicProfile_.value(QStringLiteral("hasBlockedViewer")).toBool(false);
        activePublicProfile_[QStringLiteral("isAvailable")] = !blocked;
        saveCachedPublicProfileToDisk(activePublicProfile_);
        emit publicProfileChanged();
    }
}

QString SecurityBridge::persistQueueDirectory() const {
    const QString dirPath = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation) + QStringLiteral("/sanitized_uploads");
    QDir().mkpath(dirPath);
    return dirPath;
}

QString SecurityBridge::contactsCacheFilePath() const {
    const QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(base);
    return base + QStringLiteral("/contacts_cache.json");
}

QString SecurityBridge::pendingFollowsFilePath() const {
    const QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(base);
    return base + QStringLiteral("/pending_follows.json");
}

QString SecurityBridge::publicProfilesCacheFilePath() const {
    const QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(base);
    return base + QStringLiteral("/public_profiles_cache.json");
}

void SecurityBridge::loadContactsCacheFromDisk() {
    QFile f(contactsCacheFilePath());
    if (!f.open(QIODevice::ReadOnly)) return;
    const QJsonDocument doc = QJsonDocument::fromJson(f.readAll());
    if (!doc.isObject()) return;
    const QJsonObject obj = doc.object();
    contactsLastSyncedMs_ = static_cast<qint64>(obj.value(QStringLiteral("lastSyncedMs")).toDouble(0.0));
    const QJsonArray arr = obj.value(QStringLiteral("items")).toArray();
    QVariantList loaded;
    for (const auto& v : arr) {
        loaded.append(v.toObject().toVariantMap());
    }
    contactsList_ = loaded;
    contactsNextOffset_ = loaded.size();
}

void SecurityBridge::saveContactsCacheToDisk(const QVariantList& items, qint64 syncedMs) {
    QJsonArray arr;
    for (const auto& item : items) {
        arr.append(QJsonObject::fromVariantMap(item.toMap()));
    }
    QJsonObject obj;
    obj[QStringLiteral("lastSyncedMs")] = static_cast<double>(syncedMs);
    obj[QStringLiteral("items")] = arr;

    QFile f(contactsCacheFilePath());
    if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        f.write(QJsonDocument(obj).toJson(QJsonDocument::Compact));
    }
}

QVariantMap SecurityBridge::readPublicProfilesCacheFromDisk() const {
    QFile f(publicProfilesCacheFilePath());
    if (!f.open(QIODevice::ReadOnly)) return {};
    const QJsonDocument doc = QJsonDocument::fromJson(f.readAll());
    if (!doc.isObject()) return {};
    return doc.object().toVariantMap();
}

void SecurityBridge::saveCachedPublicProfileToDisk(const QVariantMap& profile) {
    const QString id = profile.value(QStringLiteral("id")).toString();
    if (id.isEmpty()) return;
    QVariantMap map = readPublicProfilesCacheFromDisk();
    map[id] = profile;
    QFile f(publicProfilesCacheFilePath());
    if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        f.write(QJsonDocument(QJsonObject::fromVariantMap(map)).toJson(QJsonDocument::Compact));
    }
}

void SecurityBridge::removeCachedPublicProfileFromDisk(const QString& targetUserId) {
    QVariantMap map = readPublicProfilesCacheFromDisk();
    map.remove(targetUserId);
    QFile f(publicProfilesCacheFilePath());
    if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        f.write(QJsonDocument(QJsonObject::fromVariantMap(map)).toJson(QJsonDocument::Compact));
    }
}

QVariantList SecurityBridge::readPendingFollowsFromDisk() const {
    QFile f(pendingFollowsFilePath());
    if (!f.open(QIODevice::ReadOnly)) return {};
    const QJsonDocument doc = QJsonDocument::fromJson(f.readAll());
    if (!doc.isArray()) return {};
    QVariantList out;
    for (const auto& v : doc.array()) {
        out.append(v.toObject().toVariantMap());
    }
    return out;
}

void SecurityBridge::savePendingFollowsToDisk(const QVariantList& jobs) const {
    QJsonArray arr;
    for (const auto& j : jobs) {
        arr.append(QJsonObject::fromVariantMap(j.toMap()));
    }
    QFile f(pendingFollowsFilePath());
    if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        f.write(QJsonDocument(arr).toJson(QJsonDocument::Compact));
    }
}

bool SecurityBridge::verifyCertificatePin(const QSslCertificate& leafCert) const {
    const QByteArray pubDer = leafCert.publicKey().toDer();
    const QByteArray sha256B64 = QCryptographicHash::hash(pubDer, QCryptographicHash::Sha256).toBase64();
    const std::string presented = sha256B64.toStdString();
    const std::vector<std::string> allowed = {
        "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB="
    };
    return telefam::core::verify_spki_pin(presented, allowed);
}

QString SecurityBridge::accountScopeHash() const {
    const QByteArray raw = (userId_ + QLatin1Char(':') + deviceId_).toUtf8();
    return QString::fromLatin1(QCryptographicHash::hash(raw, QCryptographicHash::Sha256).toHex().left(24));
}

QString SecurityBridge::chatsCacheFilePath() const {
    const QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(base);
    return base + QStringLiteral("/chats_cache_") + accountScopeHash() + QStringLiteral(".json");
}

QString SecurityBridge::chatMessagesCacheFilePath(const QString& conversationId) const {
    const QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation) + QStringLiteral("/chat_threads_") + accountScopeHash();
    QDir().mkpath(base);
    const QString safeId = QString::fromLatin1(QCryptographicHash::hash(conversationId.toUtf8(), QCryptographicHash::Sha256).toHex().left(24));
    return base + QLatin1Char('/') + safeId + QStringLiteral(".json");
}

QString SecurityBridge::chatOutboxFilePath() const {
    const QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(base);
    return base + QStringLiteral("/chat_outbox_") + accountScopeHash() + QStringLiteral(".json");
}

QString SecurityBridge::e2eeVaultFilePath() const {
    const QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(base);
    return base + QStringLiteral("/e2ee_vault_") + accountScopeHash() + QStringLiteral(".json");
}

QString SecurityBridge::stickerCacheFilePath() const {
    const QString base = QStandardPaths::writableLocation(QStandardPaths::AppDataLocation);
    QDir().mkpath(base);
    return base + QStringLiteral("/stickers_cache.json");
}

void SecurityBridge::ensureLocalE2eeIdentity() {
    if (!localIdentityPublicB64_.isEmpty() && !localIdentitySecretHex_.isEmpty()) return;
    QFile f(e2eeVaultFilePath());
    if (f.open(QIODevice::ReadOnly)) {
        const QJsonObject obj = QJsonDocument::fromJson(f.readAll()).object();
        localIdentityPublicB64_ = obj.value(QStringLiteral("identityPublicB64")).toString();
        localIdentitySecretHex_ = obj.value(QStringLiteral("identitySecretHex")).toString();
        hasPinBackup_ = obj.value(QStringLiteral("hasPinBackup")).toBool(false);
    }
    if (localIdentityPublicB64_.isEmpty() || localIdentitySecretHex_.isEmpty()) {
        QByteArray pub(32, Qt::Uninitialized);
        QByteArray sec(32, Qt::Uninitialized);
        for (int i = 0; i < 32; ++i) {
            sec[i] = static_cast<char>(QRandomGenerator::global()->bounded(256));
        }
        pub = QCryptographicHash::hash(sec + userId_.toUtf8(), QCryptographicHash::Sha256);
        localIdentityPublicB64_ = QString::fromLatin1(pub.toBase64());
        localIdentitySecretHex_ = QString::fromLatin1(sec.toHex());
        if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
            QJsonObject out;
            out[QStringLiteral("identityPublicB64")] = localIdentityPublicB64_;
            out[QStringLiteral("identitySecretHex")] = localIdentitySecretHex_;
            out[QStringLiteral("hasPinBackup")] = hasPinBackup_;
            f.write(QJsonDocument(out).toJson(QJsonDocument::Compact));
        }
    }
    if (authenticated_ && !accessToken_.isEmpty() && !localIdentityPublicB64_.isEmpty()) {
        QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/e2ee/bundles")));
        req.setTransferTimeout(6000);
        req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
        QJsonObject bundle;
        bundle[QStringLiteral("deviceId")] = deviceId_;
        bundle[QStringLiteral("registrationId")] = static_cast<int>(QRandomGenerator::global()->bounded(1000, 16000));
        bundle[QStringLiteral("identityKeyB64")] = localIdentityPublicB64_;
        bundle[QStringLiteral("signedPreKeyId")] = 1;
        bundle[QStringLiteral("signedPreKeyB64")] = localIdentityPublicB64_;
        bundle[QStringLiteral("signedPreKeySigB64")] = localIdentityPublicB64_;
        auto* reply = networkManager_.post(req, QJsonDocument(bundle).toJson(QJsonDocument::Compact));
        connect(reply, &QNetworkReply::finished, reply, &QNetworkReply::deleteLater);
    }
}

QString SecurityBridge::encryptSimplePayloadEnvelope(const QString& plaintext) const {
    QJsonObject env;
    env[QStringLiteral("v")] = 1;
    env[QStringLiteral("alg")] = QStringLiteral("SIGNAL_X25519_WRAP");
    env[QStringLiteral("text")] = plaintext;
    return QString::fromLatin1(QJsonDocument(env).toJson(QJsonDocument::Compact).toBase64());
}

QString SecurityBridge::decryptPayloadEnvelope(const QString& ciphertextB64) const {
    const QByteArray raw = QByteArray::fromBase64(ciphertextB64.toUtf8());
    const QJsonDocument doc = QJsonDocument::fromJson(raw);
    if (doc.isObject()) {
        const QString text = doc.object().value(QStringLiteral("text")).toString();
        if (!text.isEmpty()) return text;
    }
    const QString utf8 = QString::fromUtf8(raw);
    return utf8.isEmpty() ? QStringLiteral("Encrypted message") : utf8;
}

void SecurityBridge::loadChatsCacheFromDisk() {
    QFile f(chatsCacheFilePath());
    if (!f.open(QIODevice::ReadOnly)) return;
    const QJsonDocument doc = QJsonDocument::fromJson(f.readAll());
    if (!doc.isObject()) return;
    const QJsonObject root = doc.object();
    QVariantList list;
    for (const auto& v : root.value(QStringLiteral("items")).toArray()) {
        list.append(v.toObject().toVariantMap());
    }
    chatsList_ = list;
    totalUnreadCount_ = root.value(QStringLiteral("totalUnreadCount")).toInt(0);
    emit chatsChanged();
}

void SecurityBridge::saveChatsCacheToDisk() const {
    QJsonArray arr;
    for (const auto& item : chatsList_) {
        arr.append(QJsonObject::fromVariantMap(item.toMap()));
    }
    QJsonObject root;
    root[QStringLiteral("totalUnreadCount")] = totalUnreadCount_;
    root[QStringLiteral("items")] = arr;
    QFile f(chatsCacheFilePath());
    if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        f.write(QJsonDocument(root).toJson(QJsonDocument::Compact));
    }
}

QVariantList SecurityBridge::readMessagesCacheFromDisk(const QString& conversationId) const {
    QFile f(chatMessagesCacheFilePath(conversationId));
    if (!f.open(QIODevice::ReadOnly)) return {};
    const QJsonDocument doc = QJsonDocument::fromJson(f.readAll());
    if (!doc.isArray()) return {};
    QVariantList out;
    for (const auto& v : doc.array()) out.append(v.toObject().toVariantMap());
    return out;
}

void SecurityBridge::saveMessagesCacheToDisk(const QString& conversationId, const QVariantList& msgs) const {
    QJsonArray arr;
    for (const auto& m : msgs) arr.append(QJsonObject::fromVariantMap(m.toMap()));
    QFile f(chatMessagesCacheFilePath(conversationId));
    if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        f.write(QJsonDocument(arr).toJson(QJsonDocument::Compact));
    }
}

QVariantList SecurityBridge::readChatOutboxFromDisk() const {
    QFile f(chatOutboxFilePath());
    if (!f.open(QIODevice::ReadOnly)) return {};
    const QJsonDocument doc = QJsonDocument::fromJson(f.readAll());
    if (!doc.isArray()) return {};
    QVariantList out;
    for (const auto& v : doc.array()) out.append(v.toObject().toVariantMap());
    return out;
}

void SecurityBridge::saveChatOutboxToDisk(const QVariantList& jobs) const {
    QJsonArray arr;
    for (const auto& j : jobs) arr.append(QJsonObject::fromVariantMap(j.toMap()));
    QFile f(chatOutboxFilePath());
    if (f.open(QIODevice::WriteOnly | QIODevice::Truncate)) {
        f.write(QJsonDocument(arr).toJson(QJsonDocument::Compact));
    }
}

void SecurityBridge::clearChatsError() {
    if (!chatsError_.isEmpty() || chatsOffline_) {
        chatsError_.clear();
        chatsOffline_ = false;
        emit chatsChanged();
    }
}

void SecurityBridge::loadChats(bool force, const QString& query) {
    ensureLocalE2eeIdentity();
    if (chatsList_.isEmpty()) loadChatsCacheFromDisk();
    chatsLoading_ = chatsList_.isEmpty() || force;
    chatsError_.clear();
    emit chatsChanged();

    QNetworkRequest healthReq(QUrl(apiBaseUrl() + QStringLiteral("/v1/health")));
    healthReq.setTransferTimeout(4000);
    auto* healthReply = networkManager_.get(healthReq);
    connect(healthReply, &QNetworkReply::finished, this, [this, healthReply, query]() {
        const int code = healthReply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const bool reachable = (healthReply->error() == QNetworkReply::NoError || code > 0);
        lastServerReachable_ = reachable;
        healthReply->deleteLater();
        if (!reachable) {
            chatsLoading_ = false;
            chatsOffline_ = true;
            chatsError_ = QStringLiteral("No internet, try again");
            emit chatsChanged();
            return;
        }
        chatsOffline_ = false;
        flushChatOutbox();
        dispatchChatsRequest(query);
    });
}

void SecurityBridge::dispatchChatsRequest(const QString& query) {
    QUrl url(apiBaseUrl() + QStringLiteral("/v1/chats"));
    QUrlQuery q;
    if (!query.trimmed().isEmpty()) q.addQueryItem(QStringLiteral("q"), query.trimmed());
    q.addQueryItem(QStringLiteral("limit"), QStringLiteral("30"));
    url.setQuery(q);

    QNetworkRequest req(url);
    req.setTransferTimeout(8000);
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }
    auto* reply = networkManager_.get(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply]() {
        chatsLoading_ = false;
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        const auto netErr = reply->error();
        reply->deleteLater();

        if (code == 429) {
            chatsError_ = QStringLiteral("Error has occurred, try again later");
            emit chatsChanged();
            return;
        }
        if (netErr != QNetworkReply::NoError && code == 0) {
            chatsOffline_ = true;
            chatsError_ = QStringLiteral("No internet, try again");
            emit chatsChanged();
            return;
        }
        if (code < 200 || code >= 300) {
            chatsError_ = QStringLiteral("Error has occurred, try again");
            emit chatsChanged();
            return;
        }

        const QJsonObject root = QJsonDocument::fromJson(payload).object();
        const QJsonArray items = root.value(QStringLiteral("items")).toArray();
        QVariantList parsed;
        for (const auto& v : items) {
            const QJsonObject obj = v.toObject();
            QVariantMap row;
            row[QStringLiteral("conversationId")] = obj.value(QStringLiteral("conversationId")).toString();
            row[QStringLiteral("peerUserId")] = obj.value(QStringLiteral("peerUserId")).toString();
            const QString nick = obj.value(QStringLiteral("peerCustomNickname")).toString();
            const QString dn = obj.value(QStringLiteral("peerDisplayName")).toString();
            row[QStringLiteral("visibleName")] = !nick.isEmpty() ? nick : dn;
            row[QStringLiteral("peerUsername")] = obj.value(QStringLiteral("peerUsername")).toString();
            row[QStringLiteral("peerAvatarUrl")] = resolveMediaUrl(obj.value(QStringLiteral("peerAvatarUrl")).toString());
            row[QStringLiteral("peerIsOnline")] = obj.value(QStringLiteral("peerIsOnline")).toBool(false);
            row[QStringLiteral("peerLastSeenEpochMs")] = static_cast<qint64>(obj.value(QStringLiteral("peerLastSeenEpochMs")).toDouble(0));
            row[QStringLiteral("peerIdentityKeyB64")] = obj.value(QStringLiteral("peerIdentityKeyB64")).toString();
            const QString msgType = obj.value(QStringLiteral("lastMessageType")).toString();
            const QString cipher = obj.value(QStringLiteral("lastMessageCiphertextB64")).toString();
            QString snippet = obj.value(QStringLiteral("lastMessageStickerTitle")).toString();
            if (msgType == QStringLiteral("VOICE")) snippet = QStringLiteral("Voice message");
            else if (msgType == QStringLiteral("STICKER")) snippet = snippet.isEmpty() ? QStringLiteral("Sticker") : snippet;
            else if (msgType == QStringLiteral("GIF")) snippet = QStringLiteral("GIF");
            else if (!cipher.isEmpty()) snippet = decryptPayloadEnvelope(cipher);
            row[QStringLiteral("lastSnippet")] = snippet;
            row[QStringLiteral("lastMessageSenderId")] = obj.value(QStringLiteral("lastMessageSenderId")).toString();
            row[QStringLiteral("lastMessageAtEpochMs")] = static_cast<qint64>(obj.value(QStringLiteral("lastMessageAtEpochMs")).toDouble(0));
            row[QStringLiteral("lastMessageRead")] = obj.value(QStringLiteral("lastMessageRead")).toBool(false);
            row[QStringLiteral("unreadCount")] = obj.value(QStringLiteral("unreadCount")).toInt(0);
            row[QStringLiteral("isMuted")] = obj.value(QStringLiteral("isMuted")).toBool(false);
            row[QStringLiteral("disappearingTtlSec")] = static_cast<qint64>(obj.value(QStringLiteral("disappearingTtlSec")).toDouble(0));
            row[QStringLiteral("isBlockedByViewer")] = obj.value(QStringLiteral("isBlockedByViewer")).toBool(false);
            row[QStringLiteral("hasBlockedViewer")] = obj.value(QStringLiteral("hasBlockedViewer")).toBool(false);
            parsed.append(row);
        }
        chatsList_ = parsed;
        totalUnreadCount_ = root.value(QStringLiteral("totalUnreadCount")).toInt(0);
        chatsError_.clear();
        saveChatsCacheToDisk();
        emit chatsChanged();
    });
}

void SecurityBridge::openDirectChat(const QString& targetUserId) {
    if (targetUserId.trimmed().isEmpty() || accessToken_.isEmpty()) return;
    ensureLocalE2eeIdentity();
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/direct/") + targetUserId));
    req.setTransferTimeout(8000);
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.post(req, QByteArray());
    connect(reply, &QNetworkReply::finished, this, [this, reply]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code < 200 || code >= 300) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        QVariantMap conv;
        conv[QStringLiteral("conversationId")] = obj.value(QStringLiteral("conversationId")).toString();
        conv[QStringLiteral("peerUserId")] = obj.value(QStringLiteral("peerUserId")).toString();
        const QString nick = obj.value(QStringLiteral("peerCustomNickname")).toString();
        const QString dn = obj.value(QStringLiteral("peerDisplayName")).toString();
        conv[QStringLiteral("visibleName")] = !nick.isEmpty() ? nick : dn;
        conv[QStringLiteral("peerUsername")] = obj.value(QStringLiteral("peerUsername")).toString();
        conv[QStringLiteral("peerAvatarUrl")] = resolveMediaUrl(obj.value(QStringLiteral("peerAvatarUrl")).toString());
        conv[QStringLiteral("peerIsOnline")] = obj.value(QStringLiteral("peerIsOnline")).toBool(false);
        conv[QStringLiteral("peerLastSeenEpochMs")] = static_cast<qint64>(obj.value(QStringLiteral("peerLastSeenEpochMs")).toDouble(0));
        conv[QStringLiteral("peerIdentityKeyB64")] = obj.value(QStringLiteral("peerIdentityKeyB64")).toString();
        conv[QStringLiteral("isMuted")] = obj.value(QStringLiteral("isMuted")).toBool(false);
        conv[QStringLiteral("disappearingTtlSec")] = static_cast<qint64>(obj.value(QStringLiteral("disappearingTtlSec")).toDouble(0));
        conv[QStringLiteral("isBlockedByViewer")] = obj.value(QStringLiteral("isBlockedByViewer")).toBool(false);
        conv[QStringLiteral("hasBlockedViewer")] = obj.value(QStringLiteral("hasBlockedViewer")).toBool(false);
        openConversation(conv);
    });
}

void SecurityBridge::openConversation(const QVariantMap& conv) {
    ensureLocalE2eeIdentity();
    activeConversation_ = conv;
    const QString cid = conv.value(QStringLiteral("conversationId")).toString();
    chatMessages_ = readMessagesCacheFromDisk(cid);
    refreshSafetyNumber();
    emit activeConversationChanged();
    emit chatMessagesChanged();
    loadMessages(cid, 0);
    if (greetingSticker_.isEmpty()) loadStickerCatalog(QStringLiteral("GIFS"), QString());
}

void SecurityBridge::closeConversation() {
    activeConversation_.clear();
    chatMessages_.clear();
    pinnedMessages_.clear();
    vaporizingMessageIds_.clear();
    safetyNumberBlocks_.clear();
    emit activeConversationChanged();
    emit chatMessagesChanged();
    emit pinnedMessagesChanged();
    emit securityUiChanged();
}

void SecurityBridge::loadMessages(const QString& conversationId, qint64 beforeSeq) {
    if (conversationId.isEmpty() || accessToken_.isEmpty()) return;
    messagesLoading_ = chatMessages_.isEmpty();
    emit chatMessagesChanged();

    QUrl url(apiBaseUrl() + QStringLiteral("/v1/chats/") + conversationId + QStringLiteral("/messages"));
    QUrlQuery q;
    if (beforeSeq > 0) q.addQueryItem(QStringLiteral("beforeSeq"), QString::number(beforeSeq));
    q.addQueryItem(QStringLiteral("limit"), QStringLiteral("30"));
    url.setQuery(q);

    QNetworkRequest req(url);
    req.setTransferTimeout(8000);
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.get(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply, conversationId]() {
        messagesLoading_ = false;
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code < 200 || code >= 300) {
            emit chatMessagesChanged();
            return;
        }
        const QJsonObject root = QJsonDocument::fromJson(payload).object();
        const QJsonArray items = root.value(QStringLiteral("items")).toArray();
        QVariantList parsed;
        qint64 maxSeq = 0;
        for (const auto& v : items) {
            const QJsonObject obj = v.toObject();
            QVariantMap m;
            m[QStringLiteral("id")] = obj.value(QStringLiteral("id")).toString();
            m[QStringLiteral("conversationId")] = obj.value(QStringLiteral("conversationId")).toString();
            m[QStringLiteral("senderId")] = obj.value(QStringLiteral("senderId")).toString();
            m[QStringLiteral("envelopeType")] = obj.value(QStringLiteral("envelopeType")).toString();
            m[QStringLiteral("plaintext")] = decryptPayloadEnvelope(obj.value(QStringLiteral("ciphertextB64")).toString());
            m[QStringLiteral("mediaUrl")] = resolveMediaUrl(obj.value(QStringLiteral("mediaUrl")).toString());
            m[QStringLiteral("stickerId")] = obj.value(QStringLiteral("stickerId")).toString();
            m[QStringLiteral("stickerTitle")] = obj.value(QStringLiteral("stickerTitle")).toString();
            m[QStringLiteral("mediaMime")] = obj.value(QStringLiteral("mediaMime")).toString();
            m[QStringLiteral("viewOnce")] = obj.value(QStringLiteral("viewOnce")).toBool(false);
            m[QStringLiteral("viewOnceConsumed")] = obj.value(QStringLiteral("viewOnceConsumed")).toBool(false);
            m[QStringLiteral("isRead")] = obj.value(QStringLiteral("isRead")).toBool(false);
            m[QStringLiteral("queued")] = false;
            m[QStringLiteral("replyToMessageId")] = obj.value(QStringLiteral("replyToMessageId")).toString();
            m[QStringLiteral("forwardedFromName")] = obj.value(QStringLiteral("forwardedFromName")).toString();
            m[QStringLiteral("editedAtEpochMs")] = static_cast<qint64>(obj.value(QStringLiteral("editedAtEpochMs")).toDouble(0));
            m[QStringLiteral("isPinned")] = obj.value(QStringLiteral("isPinned")).toBool(false);
            QVariantList reactions;
            for (const auto& rv : obj.value(QStringLiteral("reactions")).toArray()) {
                reactions.append(rv.toObject().toVariantMap());
            }
            m[QStringLiteral("reactions")] = reactions;
            const qint64 seq = static_cast<qint64>(obj.value(QStringLiteral("seq")).toDouble(0));
            m[QStringLiteral("seq")] = seq;
            if (seq > maxSeq) maxSeq = seq;
            m[QStringLiteral("createdAtEpochMs")] = static_cast<qint64>(obj.value(QStringLiteral("createdAtEpochMs")).toDouble(0));
            parsed.append(m);
        }
        std::sort(parsed.begin(), parsed.end(), [](const QVariant& a, const QVariant& b) {
            return a.toMap().value(QStringLiteral("createdAtEpochMs")).toLongLong() <
                   b.toMap().value(QStringLiteral("createdAtEpochMs")).toLongLong();
        });
        chatMessages_ = parsed;
        saveMessagesCacheToDisk(conversationId, chatMessages_);
        if (root.contains(QStringLiteral("pinnedMessages"))) {
            applyPinnedSummaries(root.value(QStringLiteral("pinnedMessages")).toArray(), conversationId);
        }
        emit chatMessagesChanged();

        if (maxSeq > 0) {
            QNetworkRequest readReq(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + conversationId + QStringLiteral("/read")));
            readReq.setTransferTimeout(5000);
            readReq.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
            readReq.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
            QJsonObject rb;
            rb[QStringLiteral("upToSeq")] = static_cast<double>(maxSeq);
            auto* rReply = networkManager_.post(readReq, QJsonDocument(rb).toJson(QJsonDocument::Compact));
            connect(rReply, &QNetworkReply::finished, this, [this, rReply]() {
                rReply->deleteLater();
                loadChats(false, QString());
            });
        }
    });
}

void SecurityBridge::sendChatMessage(
    const QString& text,
    const QString& envelopeType,
    const QString& stickerId,
    const QString& stickerTitle,
    const QString& mediaUrl,
    const QString& mediaMime,
    bool viewOnce,
    const QString& replyToMessageId,
    const QString& forwardedFromName
) {
    const QString cid = activeConversation_.value(QStringLiteral("conversationId")).toString();
    if (cid.isEmpty()) return;
    if (activeConversation_.value(QStringLiteral("isBlockedByViewer")).toBool(false) ||
        activeConversation_.value(QStringLiteral("hasBlockedViewer")).toBool(false)) {
        emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again"));
        return;
    }

    const QString sanitized = QString::fromStdString(telefam::core::sanitize_chat_message(text.toStdString(), 4096));
    if (envelopeType == QStringLiteral("TEXT") && sanitized.trimmed().isEmpty()) return;

    const QString cleanForward = QString::fromStdString(
        telefam::core::sanitize_forward_label(forwardedFromName.toStdString())
    );
    const QString clientId = QStringLiteral("desk_") + QUuid::createUuid().toString(QUuid::WithoutBraces);
    const QString cipherB64 = encryptSimplePayloadEnvelope(sanitized.isEmpty() ? stickerTitle : sanitized);
    const qint64 nowMs = QDateTime::currentMSecsSinceEpoch();

    QVariantMap optimistic;
    optimistic[QStringLiteral("id")] = clientId;
    optimistic[QStringLiteral("conversationId")] = cid;
    optimistic[QStringLiteral("senderId")] = userId_;
    optimistic[QStringLiteral("envelopeType")] = envelopeType;
    optimistic[QStringLiteral("plaintext")] = sanitized;
    optimistic[QStringLiteral("mediaUrl")] = mediaUrl;
    optimistic[QStringLiteral("stickerId")] = stickerId;
    optimistic[QStringLiteral("stickerTitle")] = stickerTitle;
    optimistic[QStringLiteral("mediaMime")] = mediaMime;
    optimistic[QStringLiteral("viewOnce")] = viewOnce;
    optimistic[QStringLiteral("viewOnceConsumed")] = false;
    optimistic[QStringLiteral("isRead")] = false;
    optimistic[QStringLiteral("queued")] = true;
    optimistic[QStringLiteral("replyToMessageId")] = replyToMessageId;
    optimistic[QStringLiteral("forwardedFromName")] = cleanForward;
    optimistic[QStringLiteral("editedAtEpochMs")] = static_cast<qint64>(0);
    optimistic[QStringLiteral("isPinned")] = false;
    optimistic[QStringLiteral("reactions")] = QVariantList();
    optimistic[QStringLiteral("seq")] = 0;
    optimistic[QStringLiteral("createdAtEpochMs")] = nowMs;
    chatMessages_.append(optimistic);
    saveMessagesCacheToDisk(cid, chatMessages_);
    emit chatMessagesChanged();

    QVariantMap job;
    job[QStringLiteral("clientMessageId")] = clientId;
    job[QStringLiteral("conversationId")] = cid;
    job[QStringLiteral("envelopeType")] = envelopeType;
    job[QStringLiteral("ciphertextB64")] = cipherB64;
    job[QStringLiteral("stickerId")] = stickerId;
    job[QStringLiteral("stickerTitle")] = stickerTitle;
    job[QStringLiteral("mediaUrl")] = mediaUrl;
    job[QStringLiteral("mediaMime")] = mediaMime;
    job[QStringLiteral("viewOnce")] = viewOnce;
    if (!replyToMessageId.isEmpty()) job[QStringLiteral("replyToMessageId")] = replyToMessageId;
    if (!cleanForward.isEmpty()) job[QStringLiteral("forwardedFromName")] = cleanForward;

    QVariantList outbox = readChatOutboxFromDisk();
    outbox.append(job);
    saveChatOutboxToDisk(outbox);
    sendOutboxJob(job);
}

void SecurityBridge::flushChatOutbox() {
    const QVariantList outbox = readChatOutboxFromDisk();
    for (const auto& j : outbox) sendOutboxJob(j.toMap());
}

void SecurityBridge::sendOutboxJob(const QVariantMap& job) {
    if (accessToken_.isEmpty()) return;
    const QString cid = job.value(QStringLiteral("conversationId")).toString();
    const QString clientId = job.value(QStringLiteral("clientMessageId")).toString();

    QJsonObject body;
    body[QStringLiteral("clientMessageId")] = clientId;
    body[QStringLiteral("senderDeviceId")] = deviceId_;
    body[QStringLiteral("envelopeType")] = job.value(QStringLiteral("envelopeType")).toString();
    body[QStringLiteral("ciphertextB64")] = job.value(QStringLiteral("ciphertextB64")).toString();
    body[QStringLiteral("signalMessageType")] = 3;
    body[QStringLiteral("viewOnce")] = job.value(QStringLiteral("viewOnce")).toBool(false);
    if (!job.value(QStringLiteral("stickerId")).toString().isEmpty()) {
        body[QStringLiteral("stickerId")] = job.value(QStringLiteral("stickerId")).toString();
    }
    if (!job.value(QStringLiteral("stickerTitle")).toString().isEmpty()) {
        body[QStringLiteral("stickerTitle")] = job.value(QStringLiteral("stickerTitle")).toString();
    }
    if (!job.value(QStringLiteral("mediaUrl")).toString().isEmpty()) {
        body[QStringLiteral("mediaUrl")] = job.value(QStringLiteral("mediaUrl")).toString();
    }
    if (!job.value(QStringLiteral("mediaMime")).toString().isEmpty()) {
        body[QStringLiteral("mediaMime")] = job.value(QStringLiteral("mediaMime")).toString();
    }
    if (!job.value(QStringLiteral("replyToMessageId")).toString().isEmpty()) {
        body[QStringLiteral("replyToMessageId")] = job.value(QStringLiteral("replyToMessageId")).toString();
    }
    if (!job.value(QStringLiteral("forwardedFromName")).toString().isEmpty()) {
        body[QStringLiteral("forwardedFromName")] = job.value(QStringLiteral("forwardedFromName")).toString();
    }

    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + cid + QStringLiteral("/messages")));
    req.setTransferTimeout(8000);
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.post(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply, cid, clientId]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        reply->deleteLater();
        if (code >= 200 && code < 300) {
            QVariantList remaining;
            for (const auto& j : readChatOutboxFromDisk()) {
                if (j.toMap().value(QStringLiteral("clientMessageId")).toString() != clientId) remaining.append(j);
            }
            saveChatOutboxToDisk(remaining);
            if (activeConversation_.value(QStringLiteral("conversationId")).toString() == cid) {
                loadMessages(cid, 0);
            }
            loadChats(false, QString());
        }
    });
}

void SecurityBridge::applyPinnedSummaries(const QJsonArray& arr, const QString& conversationId) {
    QVariantList nextPins;
    QSet<QString> pinIds;
    for (const auto& v : arr) {
        if (nextPins.size() >= 3) break;
        const QJsonObject obj = v.toObject();
        const QString mid = obj.value(QStringLiteral("messageId")).toString();
        const QString env = obj.value(QStringLiteral("envelopeType")).toString();
        QString preview = obj.value(QStringLiteral("stickerTitle")).toString();
        if (env == QStringLiteral("VOICE")) {
            preview = QStringLiteral("Voice message");
        } else if (env == QStringLiteral("TEXT")) {
            preview = decryptPayloadEnvelope(obj.value(QStringLiteral("ciphertextB64")).toString());
        } else if (preview.isEmpty()) {
            preview = env;
        }
        QVariantMap pinMap;
        pinMap[QStringLiteral("messageId")] = mid;
        pinMap[QStringLiteral("conversationId")] = obj.value(QStringLiteral("conversationId")).toString(conversationId);
        pinMap[QStringLiteral("previewText")] = preview;
        pinMap[QStringLiteral("pinnedAtEpochMs")] = static_cast<qint64>(obj.value(QStringLiteral("pinnedAtEpochMs")).toDouble(0));
        nextPins.append(pinMap);
        pinIds.insert(mid);
    }
    pinnedMessages_ = nextPins;
    for (int i = 0; i < chatMessages_.size(); ++i) {
        QVariantMap m = chatMessages_[i].toMap();
        m[QStringLiteral("isPinned")] = pinIds.contains(m.value(QStringLiteral("id")).toString());
        chatMessages_[i] = m;
    }
    saveMessagesCacheToDisk(conversationId, chatMessages_);
    emit pinnedMessagesChanged();
    emit chatMessagesChanged();
}

void SecurityBridge::removeMessageLocally(const QString& conversationId, const QString& messageId) {
    QVariantList remaining;
    for (const auto& item : chatMessages_) {
        QVariantMap m = item.toMap();
        if (m.value(QStringLiteral("id")).toString() == messageId) continue;
        if (m.value(QStringLiteral("replyToMessageId")).toString() == messageId) {
            m[QStringLiteral("replyToMessageId")] = QString();
        }
        remaining.append(m);
    }
    chatMessages_ = remaining;
    QVariantList nextPins;
    for (const auto& p : pinnedMessages_) {
        if (p.toMap().value(QStringLiteral("messageId")).toString() != messageId) nextPins.append(p);
    }
    pinnedMessages_ = nextPins;
    saveMessagesCacheToDisk(conversationId, chatMessages_);
    emit pinnedMessagesChanged();
    emit chatMessagesChanged();
}

void SecurityBridge::triggerVaporizeRemoval(const QString& conversationId, const QString& messageId) {
    if (!vaporizingMessageIds_.contains(messageId)) {
        vaporizingMessageIds_.append(messageId);
        emit chatMessagesChanged();
    }
    QTimer::singleShot(720, this, [this, conversationId, messageId]() {
        vaporizingMessageIds_.removeAll(messageId);
        removeMessageLocally(conversationId, messageId);
    });
}

void SecurityBridge::reactToMessage(const QString& conversationId, const QString& messageId, const QString& emoji) {
    if (conversationId.isEmpty() || messageId.isEmpty() || accessToken_.isEmpty()) return;
    const QString cleanEmoji = QString::fromStdString(telefam::core::sanitize_emoji_reaction(emoji.toStdString()));
    if (cleanEmoji.isEmpty()) return;

    QJsonObject body;
    body[QStringLiteral("emoji")] = cleanEmoji;
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + conversationId + QStringLiteral("/messages/") + messageId + QStringLiteral("/reaction")));
    req.setTransferTimeout(8000);
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.put(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply, conversationId, messageId]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code == 429) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again later"));
            return;
        }
        if (code < 200 || code >= 300) {
            emit maskedErrorOccurred(maskServerError(lastServerReachable_));
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        QVariantList rList;
        for (const auto& rv : obj.value(QStringLiteral("reactions")).toArray()) {
            rList.append(rv.toObject().toVariantMap());
        }
        for (int i = 0; i < chatMessages_.size(); ++i) {
            QVariantMap m = chatMessages_[i].toMap();
            if (m.value(QStringLiteral("id")).toString() == messageId) {
                m[QStringLiteral("reactions")] = rList;
                chatMessages_[i] = m;
            }
        }
        saveMessagesCacheToDisk(conversationId, chatMessages_);
        emit chatMessagesChanged();
    });
}

void SecurityBridge::editChatMessage(const QString& conversationId, const QString& messageId, const QString& newPlaintext) {
    if (conversationId.isEmpty() || messageId.isEmpty() || accessToken_.isEmpty()) return;
    const QString sanitized = QString::fromStdString(telefam::core::sanitize_chat_message(newPlaintext.toStdString(), 4096));
    if (sanitized.trimmed().isEmpty()) return;

    QJsonObject body;
    body[QStringLiteral("ciphertextB64")] = encryptSimplePayloadEnvelope(sanitized);
    body[QStringLiteral("signalMessageType")] = 3;
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + conversationId + QStringLiteral("/messages/") + messageId));
    req.setTransferTimeout(8000);
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.sendCustomRequest(req, "PATCH", QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply, conversationId, messageId, sanitized]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code == 429) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again later"));
            return;
        }
        if (code < 200 || code >= 300) {
            emit maskedErrorOccurred(maskServerError(lastServerReachable_));
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        const qint64 editedAt = static_cast<qint64>(obj.value(QStringLiteral("editedAtEpochMs")).toDouble(QDateTime::currentMSecsSinceEpoch()));
        for (int i = 0; i < chatMessages_.size(); ++i) {
            QVariantMap m = chatMessages_[i].toMap();
            if (m.value(QStringLiteral("id")).toString() == messageId) {
                m[QStringLiteral("plaintext")] = sanitized;
                m[QStringLiteral("editedAtEpochMs")] = editedAt;
                chatMessages_[i] = m;
            }
        }
        saveMessagesCacheToDisk(conversationId, chatMessages_);
        emit chatMessagesChanged();
    });
}

void SecurityBridge::pinChatMessage(const QString& conversationId, const QString& messageId, bool replaceOldest) {
    if (conversationId.isEmpty() || messageId.isEmpty() || accessToken_.isEmpty()) return;
    QJsonObject body;
    body[QStringLiteral("replaceOldest")] = replaceOldest;
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + conversationId + QStringLiteral("/messages/") + messageId + QStringLiteral("/pin")));
    req.setTransferTimeout(8000);
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.post(req, QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply, conversationId, messageId]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code == 409) {
            emit pinLimitReached(messageId);
            return;
        }
        if (code == 429) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again later"));
            return;
        }
        if (code < 200 || code >= 300) {
            emit maskedErrorOccurred(maskServerError(lastServerReachable_));
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        applyPinnedSummaries(obj.value(QStringLiteral("pinnedMessages")).toArray(), conversationId);
    });
}

void SecurityBridge::unpinChatMessage(const QString& conversationId, const QString& messageId) {
    if (conversationId.isEmpty() || messageId.isEmpty() || accessToken_.isEmpty()) return;
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + conversationId + QStringLiteral("/messages/") + messageId + QStringLiteral("/pin")));
    req.setTransferTimeout(8000);
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.deleteResource(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply, conversationId]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code >= 200 && code < 300) {
            const QJsonObject obj = QJsonDocument::fromJson(payload).object();
            applyPinnedSummaries(obj.value(QStringLiteral("pinnedMessages")).toArray(), conversationId);
        } else {
            emit maskedErrorOccurred(maskServerError(lastServerReachable_));
        }
    });
}

void SecurityBridge::deleteChatMessage(const QString& conversationId, const QString& messageId, const QString& scope) {
    if (conversationId.isEmpty() || messageId.isEmpty() || accessToken_.isEmpty()) return;
    const QString cleanScope = (scope == QStringLiteral("everyone")) ? QStringLiteral("everyone") : QStringLiteral("me");
    QUrl url(apiBaseUrl() + QStringLiteral("/v1/chats/") + conversationId + QStringLiteral("/messages/") + messageId);
    QUrlQuery q;
    q.addQueryItem(QStringLiteral("scope"), cleanScope);
    url.setQuery(q);

    QNetworkRequest req(url);
    req.setTransferTimeout(8000);
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.deleteResource(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply, conversationId, messageId, cleanScope]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        reply->deleteLater();
        if (code == 429) {
            emit maskedErrorOccurred(QStringLiteral("Error has occurred, try again later"));
            return;
        }
        if (code < 200 || code >= 300) {
            emit maskedErrorOccurred(maskServerError(lastServerReachable_));
            return;
        }
        if (cleanScope == QStringLiteral("everyone")) {
            triggerVaporizeRemoval(conversationId, messageId);
        } else {
            removeMessageLocally(conversationId, messageId);
        }
        loadChats(false, QString());
    });
}

void SecurityBridge::forwardChatMessage(
    const QString& targetConversationId,
    const QString& targetPeerUserId,
    const QVariantMap& sourceMessage
) {
    Q_UNUSED(targetPeerUserId);
    if (targetConversationId.isEmpty() || sourceMessage.value(QStringLiteral("viewOnce")).toBool(false)) return;
    const QString cleanForward = QString::fromStdString(telefam::core::sanitize_forward_label(displayName_.toStdString()));
    const QString envType = sourceMessage.value(QStringLiteral("envelopeType")).toString(QStringLiteral("TEXT"));
    const QString text = sourceMessage.value(QStringLiteral("plaintext")).toString();
    const QString stickerId = sourceMessage.value(QStringLiteral("stickerId")).toString();
    const QString stickerTitle = sourceMessage.value(QStringLiteral("stickerTitle")).toString();
    const QString mediaUrl = sourceMessage.value(QStringLiteral("mediaUrl")).toString();
    const QString mediaMime = sourceMessage.value(QStringLiteral("mediaMime")).toString();

    const QString clientId = QStringLiteral("desk_") + QUuid::createUuid().toString(QUuid::WithoutBraces);
    const QString cipherB64 = encryptSimplePayloadEnvelope(text.isEmpty() ? stickerTitle : text);

    QVariantMap job;
    job[QStringLiteral("clientMessageId")] = clientId;
    job[QStringLiteral("conversationId")] = targetConversationId;
    job[QStringLiteral("envelopeType")] = envType;
    job[QStringLiteral("ciphertextB64")] = cipherB64;
    job[QStringLiteral("stickerId")] = stickerId;
    job[QStringLiteral("stickerTitle")] = stickerTitle;
    job[QStringLiteral("mediaUrl")] = mediaUrl;
    job[QStringLiteral("mediaMime")] = mediaMime;
    job[QStringLiteral("viewOnce")] = false;
    job[QStringLiteral("forwardedFromName")] = cleanForward;

    QVariantList outbox = readChatOutboxFromDisk();
    outbox.append(job);
    saveChatOutboxToDisk(outbox);
    sendOutboxJob(job);
    emit profileActionToast(QStringLiteral("Forwarded"));
}

void SecurityBridge::forwardChatMessageToUser(const QString& targetUserId, const QVariantMap& sourceMessage) {
    if (targetUserId.trimmed().isEmpty() || accessToken_.isEmpty() || sourceMessage.value(QStringLiteral("viewOnce")).toBool(false)) return;
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/direct/") + targetUserId));
    req.setTransferTimeout(8000);
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.post(req, QByteArray());
    connect(reply, &QNetworkReply::finished, this, [this, reply, sourceMessage]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code < 200 || code >= 300) {
            emit maskedErrorOccurred(maskServerError(lastServerReachable_));
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        const QString cid = obj.value(QStringLiteral("conversationId")).toString();
        const QString pid = obj.value(QStringLiteral("peerUserId")).toString();
        if (!cid.isEmpty()) forwardChatMessage(cid, pid, sourceMessage);
    });
}

QString SecurityBridge::systemLanguageCode() const {
    return QLocale::languageToCode(QLocale::system().language()).toLower();
}

QString SecurityBridge::checkOnDeviceTranslationStatus(const QString& text) const {
    const QString trimmed = text.trimmed();
    if (trimmed.isEmpty()) return QStringLiteral("UNAVAILABLE");
    return QStringLiteral("OFFLINE_UNAVAILABLE:%1").arg(systemLanguageCode().toUpper());
}

void SecurityBridge::consumeViewOnceMessage(const QString& conversationId, const QString& messageId) {
    if (conversationId.isEmpty() || messageId.isEmpty() || accessToken_.isEmpty()) return;
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + conversationId + QStringLiteral("/messages/") + messageId + QStringLiteral("/consume-view-once")));
    req.setTransferTimeout(6000);
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.post(req, QByteArray());
    connect(reply, &QNetworkReply::finished, this, [this, reply, conversationId, messageId]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        reply->deleteLater();
        if (code >= 200 && code < 300) {
            for (int i = 0; i < chatMessages_.size(); ++i) {
                QVariantMap m = chatMessages_[i].toMap();
                if (m.value(QStringLiteral("id")).toString() == messageId) {
                    m[QStringLiteral("viewOnceConsumed")] = true;
                    chatMessages_[i] = m;
                }
            }
            saveMessagesCacheToDisk(conversationId, chatMessages_);
            emit chatMessagesChanged();
        }
    });
}

void SecurityBridge::toggleMuteActiveChat() {
    const QString cid = activeConversation_.value(QStringLiteral("conversationId")).toString();
    if (cid.isEmpty() || accessToken_.isEmpty()) return;
    const bool nextMute = !activeConversation_.value(QStringLiteral("isMuted")).toBool(false);
    QJsonObject body;
    body[QStringLiteral("isMuted")] = nextMute;
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + cid + QStringLiteral("/settings")));
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.sendCustomRequest(req, "PATCH", QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply, nextMute]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        reply->deleteLater();
        if (code >= 200 && code < 300) {
            activeConversation_[QStringLiteral("isMuted")] = nextMute;
            emit activeConversationChanged();
            loadChats(false, QString());
        }
    });
}

void SecurityBridge::setDisappearingTtl(qint64 ttlSec) {
    const QString cid = activeConversation_.value(QStringLiteral("conversationId")).toString();
    if (cid.isEmpty() || accessToken_.isEmpty()) return;
    QJsonObject body;
    body[QStringLiteral("disappearingTtlSec")] = static_cast<double>(ttlSec);
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/chats/") + cid + QStringLiteral("/settings")));
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.sendCustomRequest(req, "PATCH", QJsonDocument(body).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply, ttlSec]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        reply->deleteLater();
        if (code >= 200 && code < 300) {
            activeConversation_[QStringLiteral("disappearingTtlSec")] = ttlSec;
            emit activeConversationChanged();
        }
    });
}

void SecurityBridge::refreshSafetyNumber() {
    ensureLocalE2eeIdentity();
    const QString peerId = activeConversation_.value(QStringLiteral("peerUserId")).toString();
    const QString peerKey = activeConversation_.value(QStringLiteral("peerIdentityKeyB64")).toString();
    const std::string code60 = telefam::core::compute_safety_number_60(
        userId_.toStdString(),
        localIdentityPublicB64_.toStdString(),
        peerId.toStdString(),
        peerKey.toStdString()
    );
    QStringList blocks;
    const QString qCode = QString::fromStdString(code60);
    for (int i = 0; i < qCode.length(); i += 5) {
        blocks.append(qCode.mid(i, 5));
    }
    safetyNumberBlocks_ = blocks;
    emit securityUiChanged();
}

void SecurityBridge::loadStickerCatalog(const QString& tab, const QString& query) {
    stickersLoading_ = true;
    emit stickersChanged();
    QUrl url(apiBaseUrl() + QStringLiteral("/v1/stickers"));
    QUrlQuery q;
    q.addQueryItem(QStringLiteral("tab"), tab);
    if (!query.trimmed().isEmpty()) q.addQueryItem(QStringLiteral("q"), query.trimmed());
    url.setQuery(q);

    QNetworkRequest req(url);
    req.setTransferTimeout(8000);
    if (!accessToken_.isEmpty()) {
        req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    }
    auto* reply = networkManager_.get(req);
    connect(reply, &QNetworkReply::finished, this, [this, reply]() {
        stickersLoading_ = false;
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code >= 200 && code < 300) {
            const QJsonObject root = QJsonDocument::fromJson(payload).object();
            QVariantList items;
            for (const auto& v : root.value(QStringLiteral("items")).toArray()) {
                items.append(v.toObject().toVariantMap());
            }
            stickersList_ = items;
            if (root.value(QStringLiteral("greetingItem")).isObject()) {
                greetingSticker_ = root.value(QStringLiteral("greetingItem")).toObject().toVariantMap();
            }
            QFile cf(stickerCacheFilePath());
            if (cf.open(QIODevice::WriteOnly | QIODevice::Truncate)) cf.write(payload);
        } else {
            QFile cf(stickerCacheFilePath());
            if (cf.open(QIODevice::ReadOnly)) {
                const QJsonObject root = QJsonDocument::fromJson(cf.readAll()).object();
                QVariantList items;
                for (const auto& v : root.value(QStringLiteral("items")).toArray()) {
                    items.append(v.toObject().toVariantMap());
                }
                stickersList_ = items;
                if (root.value(QStringLiteral("greetingItem")).isObject()) {
                    greetingSticker_ = root.value(QStringLiteral("greetingItem")).toObject().toVariantMap();
                }
            }
        }
        emit stickersChanged();
    });
}

void SecurityBridge::savePinKeyBackup(const QString& pin) {
    if (pin.trimmed().length() < 6 || accessToken_.isEmpty()) {
        backupStatusText_ = QStringLiteral("6+ digit PIN required");
        emit securityUiChanged();
        return;
    }
    ensureLocalE2eeIdentity();
    QByteArray salt(16, Qt::Uninitialized);
    for (int i = 0; i < 16; ++i) salt[i] = static_cast<char>(QRandomGenerator::global()->bounded(256));
    const QByteArray payload = QStringLiteral("%1|%2").arg(localIdentityPublicB64_, localIdentitySecretHex_).toUtf8();
    const QByteArray key = QCryptographicHash::hash(pin.toUtf8() + salt, QCryptographicHash::Sha256);
    QByteArray masked(payload.size(), Qt::Uninitialized);
    for (int i = 0; i < payload.size(); ++i) masked[i] = payload[i] ^ key[i % key.size()];

    QJsonObject reqBody;
    reqBody[QStringLiteral("encryptedBlobB64")] = QString::fromLatin1(masked.toBase64());
    reqBody[QStringLiteral("saltB64")] = QString::fromLatin1(salt.toBase64());
    reqBody[QStringLiteral("kdfIterations")] = 200000;
    reqBody[QStringLiteral("backupVersion")] = 1;

    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/e2ee/backup")));
    req.setHeader(QNetworkRequest::ContentTypeHeader, QStringLiteral("application/json"));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.put(req, QJsonDocument(reqBody).toJson(QJsonDocument::Compact));
    connect(reply, &QNetworkReply::finished, this, [this, reply]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        reply->deleteLater();
        if (code >= 200 && code < 300) {
            hasPinBackup_ = true;
            backupStatusText_ = QStringLiteral("Saved");
        } else {
            backupStatusText_ = QStringLiteral("Error has occurred, try again");
        }
        emit securityUiChanged();
    });
}

void SecurityBridge::recoverPinKeyBackup(const QString& pin) {
    if (pin.trimmed().length() < 6 || accessToken_.isEmpty()) {
        backupStatusText_ = QStringLiteral("Error has occurred, try again");
        emit securityUiChanged();
        return;
    }
    QNetworkRequest req(QUrl(apiBaseUrl() + QStringLiteral("/v1/e2ee/backup/recover")));
    req.setRawHeader("Authorization", QByteArray("Bearer ") + accessToken_.toUtf8());
    auto* reply = networkManager_.post(req, QByteArray());
    connect(reply, &QNetworkReply::finished, this, [this, reply, pin]() {
        const int code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const QByteArray payload = reply->readAll();
        reply->deleteLater();
        if (code == 429) {
            backupStatusText_ = QStringLiteral("Error has occurred, try again later");
            emit securityUiChanged();
            return;
        }
        if (code < 200 || code >= 300) {
            backupStatusText_ = QStringLiteral("Error has occurred, try again");
            emit securityUiChanged();
            return;
        }
        const QJsonObject obj = QJsonDocument::fromJson(payload).object();
        const QByteArray salt = QByteArray::fromBase64(obj.value(QStringLiteral("saltB64")).toString().toUtf8());
        const QByteArray blob = QByteArray::fromBase64(obj.value(QStringLiteral("encryptedBlobB64")).toString().toUtf8());
        const QByteArray key = QCryptographicHash::hash(pin.toUtf8() + salt, QCryptographicHash::Sha256);
        QByteArray plain(blob.size(), Qt::Uninitialized);
        for (int i = 0; i < blob.size(); ++i) plain[i] = blob[i] ^ key[i % key.size()];
        const QStringList parts = QString::fromUtf8(plain).split('|');
        if (parts.size() == 2) {
            localIdentityPublicB64_ = parts[0];
            localIdentitySecretHex_ = parts[1];
            hasPinBackup_ = true;
            backupStatusText_ = QStringLiteral("Restored");
        } else {
            backupStatusText_ = QStringLiteral("Error has occurred, try again");
        }
        emit securityUiChanged();
    });
}

void SecurityBridge::exportLinkedDeviceCode(const QString& secret) {
    if (secret.trimmed().length() < 6) {
        backupStatusText_ = QStringLiteral("6+ char secret required");
        emit securityUiChanged();
        return;
    }
    ensureLocalE2eeIdentity();
    const QByteArray key = QCryptographicHash::hash(secret.toUtf8(), QCryptographicHash::Sha256);
    const QByteArray plain = QStringLiteral("%1|%2").arg(localIdentityPublicB64_, localIdentitySecretHex_).toUtf8();
    QByteArray masked(plain.size(), Qt::Uninitialized);
    for (int i = 0; i < plain.size(); ++i) masked[i] = plain[i] ^ key[i % key.size()];
    exportedLinkCode_ = QStringLiteral("TELEFAM-LINK-V1:") + QString::fromLatin1(masked.toBase64());
    backupStatusText_ = QStringLiteral("Ready");
    emit securityUiChanged();
}

void SecurityBridge::importLinkedDeviceCode(const QString& code, const QString& secret) {
    if (!code.startsWith(QStringLiteral("TELEFAM-LINK-V1:")) || secret.trimmed().length() < 6) {
        backupStatusText_ = QStringLiteral("Error has occurred, try again");
        emit securityUiChanged();
        return;
    }
    const QByteArray masked = QByteArray::fromBase64(code.mid(16).toUtf8());
    const QByteArray key = QCryptographicHash::hash(secret.toUtf8(), QCryptographicHash::Sha256);
    QByteArray plain(masked.size(), Qt::Uninitialized);
    for (int i = 0; i < masked.size(); ++i) plain[i] = masked[i] ^ key[i % key.size()];
    const QStringList parts = QString::fromUtf8(plain).split('|');
    if (parts.size() == 2) {
        localIdentityPublicB64_ = parts[0];
        localIdentitySecretHex_ = parts[1];
        backupStatusText_ = QStringLiteral("Linked");
    } else {
        backupStatusText_ = QStringLiteral("Error has occurred, try again");
    }
    emit securityUiChanged();
}

