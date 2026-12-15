import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: userProfileRoot
    required property var bridge
    required property string targetUserId
    signal backRequested()
    signal openConnectionsRequested(string targetUserId, string kind, string displayTitle)
    signal comingSoonRequested(string title)

    property int activeBgIndex: 0
    property int selectedTab: 0 // 0=Posts, 1=Reels, 2=Repost
    property string toastText: ""

    property int reportStep: 0
    property string reportReason: "SPAM"
    property bool reportSubmitting: false
    property string reportError: ""
    property string reportSuccessId: ""

    readonly property var profileData: bridge.activePublicProfile
    readonly property bool isAvailable: profileData && (profileData.isAvailable !== false)
    readonly property var bgPhotos: (isAvailable && profileData && profileData.backgroundPhotos) ? profileData.backgroundPhotos : []
    readonly property string visibleName: {
        if (!profileData) return "Telefam User"
        var nick = (profileData.customNickname || "").trim()
        if (nick.length > 0) return nick
        var pub = (profileData.displayName || "").trim()
        return pub.length > 0 ? pub : "Telefam User"
    }

    onTargetUserIdChanged: {
        if (targetUserId.length > 0) {
            bridge.loadPublicProfile(targetUserId, false)
        }
    }

    Component.onCompleted: {
        if (targetUserId.length > 0) {
            bridge.loadPublicProfile(targetUserId, false)
        }
    }

    Connections {
        target: bridge
        function onProfileActionToast(msg) {
            userProfileRoot.toastText = msg
            toastHideTimer.restart()
        }
        function onReportSucceeded(repId) {
            userProfileRoot.reportSubmitting = false
            userProfileRoot.reportSuccessId = repId
            userProfileRoot.reportStep = 3
        }
        function onReportFailed(errMsg) {
            userProfileRoot.reportSubmitting = false
            userProfileRoot.reportError = errMsg
        }
    }

    Timer {
        id: toastHideTimer
        interval: 2600
        repeat: false
        onTriggered: userProfileRoot.toastText = ""
    }

    Timer {
        interval: 5000
        repeat: true
        running: userProfileRoot.bgPhotos.length > 1
        onTriggered: {
            if (userProfileRoot.bgPhotos.length > 0) {
                userProfileRoot.activeBgIndex = (userProfileRoot.activeBgIndex + 1) % userProfileRoot.bgPhotos.length
            }
        }
    }

    ScrollView {
        anchors.fill: parent
        contentWidth: availableWidth

        ColumnLayout {
            width: Math.min(parent.width, 840)
            anchors.horizontalCenter: parent.horizontalCenter
            spacing: 0

            // Cover + floating Back & 3-dots Menu + Overlapping Avatar + Identity
            Item {
                Layout.fillWidth: true
                height: 274

                Item {
                    id: coverArea
                    width: parent.width
                    height: 204
                    clip: true

                    TelefamLiveMotionCover {
                        anchors.fill: parent
                        visible: userProfileRoot.bgPhotos.length === 0
                    }

                    Image {
                        anchors.fill: parent
                        fillMode: Image.PreserveAspectCrop
                        visible: userProfileRoot.bgPhotos.length > 0
                        source: userProfileRoot.bgPhotos.length > 0
                            ? userProfileRoot.bgPhotos[userProfileRoot.activeBgIndex % userProfileRoot.bgPhotos.length]
                            : ""
                    }

                    // Top floating controls: Back < & 3-dots Menu
                    RowLayout {
                        anchors.top: parent.top
                        anchors.left: parent.left
                        anchors.right: parent.right
                        anchors.margins: 14

                        Button {
                            width: 40
                            height: 40
                            background: Rectangle { radius: 20; color: "#73000000" }
                            contentItem: Text {
                                text: "<"
                                color: "white"
                                font.family: TelefamTheme.fontFamily
                                font.pixelSize: 18
                                font.bold: true
                                horizontalAlignment: Text.AlignHCenter
                                verticalAlignment: Text.AlignVCenter
                            }
                            onClicked: userProfileRoot.backRequested()
                        }

                        Item { Layout.fillWidth: true }

                        Button {
                            width: 40
                            height: 40
                            background: Rectangle { radius: 20; color: "#73000000" }
                            contentItem: Text {
                                text: "\u22EE"
                                color: "white"
                                font.family: TelefamTheme.fontFamily
                                font.pixelSize: 18
                                font.bold: true
                                horizontalAlignment: Text.AlignHCenter
                                verticalAlignment: Text.AlignVCenter
                            }
                            onClicked: overflowMenu.open()

                            Menu {
                                id: overflowMenu
                                MenuItem {
                                    text: "Copy profile link"
                                    enabled: userProfileRoot.isAvailable
                                    onTriggered: {
                                        var link = (userProfileRoot.profileData && userProfileRoot.profileData.profileLink)
                                            ? userProfileRoot.profileData.profileLink
                                            : ("https://telefam.app/@" + ((userProfileRoot.profileData && userProfileRoot.profileData.username) || ""))
                                        bridge.copyToClipboard(link)
                                        userProfileRoot.toastText = "Link copied"
                                        toastHideTimer.restart()
                                    }
                                }
                                MenuItem {
                                    text: "Set nickname"
                                    enabled: userProfileRoot.isAvailable
                                    onTriggered: {
                                        nicknameField.text = (userProfileRoot.profileData && userProfileRoot.profileData.customNickname) || ""
                                        nicknamePopup.open()
                                    }
                                }
                                MenuItem {
                                    text: (userProfileRoot.profileData && userProfileRoot.profileData.isBlockedByViewer) ? "Unblock" : "Block"
                                    onTriggered: blockConfirmPopup.open()
                                }
                                MenuItem {
                                    text: "Report"
                                    onTriggered: {
                                        userProfileRoot.reportStep = 0
                                        userProfileRoot.reportReason = "SPAM"
                                        reportDetailsArea.text = ""
                                        reportAlsoBlockCheck.checked = false
                                        userProfileRoot.reportError = ""
                                        userProfileRoot.reportSuccessId = ""
                                        reportPopup.open()
                                    }
                                }
                            }
                        }
                    }
                }

                // Avatar + Name + @username row
                RowLayout {
                    anchors.left: parent.left
                    anchors.right: parent.right
                    anchors.top: coverArea.bottom
                    anchors.topMargin: -42
                    anchors.leftMargin: 16
                    anchors.rightMargin: 16
                    spacing: 14

                    Rectangle {
                        width: 110
                        height: 110
                        radius: 55
                        color: TelefamTheme.crimson
                        border.width: 4
                        border.color: TelefamTheme.background
                        clip: true

                        Image {
                            anchors.fill: parent
                            fillMode: Image.PreserveAspectCrop
                            visible: userProfileRoot.isAvailable && userProfileRoot.profileData && (userProfileRoot.profileData.avatarUrl || "").length > 0
                            source: (userProfileRoot.isAvailable && userProfileRoot.profileData && userProfileRoot.profileData.avatarUrl) ? userProfileRoot.profileData.avatarUrl : ""
                        }

                        Text {
                            anchors.centerIn: parent
                            visible: !(userProfileRoot.isAvailable && userProfileRoot.profileData && (userProfileRoot.profileData.avatarUrl || "").length > 0)
                            text: userProfileRoot.visibleName.charAt(0).toUpperCase()
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 38
                            font.bold: true
                            color: "white"
                        }
                    }

                    ColumnLayout {
                        Layout.fillWidth: true
                        Layout.topMargin: 48
                        spacing: 3

                        Text {
                            Layout.fillWidth: true
                            text: userProfileRoot.visibleName
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 22
                            font.bold: true
                            color: TelefamTheme.textPrimary
                            elide: Text.ElideRight
                        }

                        Text {
                            Layout.fillWidth: true
                            text: "@" + ((userProfileRoot.profileData && userProfileRoot.profileData.username) || "")
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 14
                            color: TelefamTheme.textMuted
                            elide: Text.ElideRight
                        }

                        Text {
                            visible: userProfileRoot.profileData && (userProfileRoot.profileData.customNickname || "").trim().length > 0
                            text: "Nickname visible only to you"
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 11
                            font.bold: true
                            color: TelefamTheme.crimson
                        }
                    }
                }
            }

            // Bio
            Text {
                visible: userProfileRoot.isAvailable && userProfileRoot.profileData && (userProfileRoot.profileData.bio || "").length > 0
                Layout.fillWidth: true
                Layout.leftMargin: 16
                Layout.rightMargin: 16
                Layout.topMargin: 8
                text: (userProfileRoot.profileData && userProfileRoot.profileData.bio) || ""
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 14
                color: TelefamTheme.textPrimary
                wrapMode: Text.WordWrap
            }

            // Toast / Error banners
            Rectangle {
                visible: bridge.publicProfileError.length > 0
                Layout.fillWidth: true
                Layout.margins: 16
                height: 44
                radius: 10
                color: TelefamTheme.crimsonTint
                border.width: 1
                border.color: TelefamTheme.crimson

                RowLayout {
                    anchors.fill: parent
                    anchors.margins: 10
                    Text {
                        Layout.fillWidth: true
                        text: bridge.publicProfileError
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 13
                        color: TelefamTheme.textPrimary
                    }
                    Button {
                        text: "Retry"
                        flat: true
                        onClicked: bridge.loadPublicProfile(userProfileRoot.targetUserId, true)
                    }
                }
            }

            Rectangle {
                visible: userProfileRoot.toastText.length > 0
                Layout.alignment: Qt.AlignHCenter
                Layout.topMargin: 8
                width: toastLabel.implicitWidth + 28
                height: 32
                radius: 16
                color: "#16A34A"
                Text {
                    id: toastLabel
                    anchors.centerIn: parent
                    text: userProfileRoot.toastText
                    color: "white"
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 12
                    font.bold: true
                }
            }

            // Unavailable / Blocked view
            ColumnLayout {
                visible: userProfileRoot.profileData && !userProfileRoot.isAvailable
                Layout.fillWidth: true
                Layout.margins: 32
                spacing: 12

                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: (userProfileRoot.profileData && userProfileRoot.profileData.isBlockedByViewer)
                        ? "You blocked this user"
                        : "Profile unavailable"
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 17
                    font.bold: true
                    color: TelefamTheme.textPrimary
                }

                Button {
                    Layout.alignment: Qt.AlignHCenter
                    visible: userProfileRoot.profileData && userProfileRoot.profileData.isBlockedByViewer
                    text: "Unblock"
                    onClicked: blockConfirmPopup.open()
                }
            }

            // 3-Column Clickable Stats
            RowLayout {
                visible: userProfileRoot.isAvailable
                Layout.fillWidth: true
                Layout.margins: 16
                spacing: 0

                Button {
                    Layout.fillWidth: true
                    flat: true
                    contentItem: ColumnLayout {
                        spacing: 2
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: bridge.formatCompactCount((userProfileRoot.profileData && userProfileRoot.profileData.followersCount) || 0)
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 18
                            font.bold: true
                            color: TelefamTheme.textPrimary
                        }
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: "Followers"
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 12
                            color: TelefamTheme.textMuted
                        }
                    }
                    onClicked: userProfileRoot.openConnectionsRequested(userProfileRoot.targetUserId, "FOLLOWERS", userProfileRoot.visibleName)
                }

                Rectangle { width: 1; height: 30; color: TelefamTheme.border }

                Button {
                    Layout.fillWidth: true
                    flat: true
                    contentItem: ColumnLayout {
                        spacing: 2
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: bridge.formatCompactCount((userProfileRoot.profileData && userProfileRoot.profileData.followingCount) || 0)
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 18
                            font.bold: true
                            color: TelefamTheme.textPrimary
                        }
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: "Following"
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 12
                            color: TelefamTheme.textMuted
                        }
                    }
                    onClicked: userProfileRoot.openConnectionsRequested(userProfileRoot.targetUserId, "FOLLOWING", userProfileRoot.visibleName)
                }

                Rectangle { width: 1; height: 30; color: TelefamTheme.border }

                Button {
                    Layout.fillWidth: true
                    flat: true
                    contentItem: ColumnLayout {
                        spacing: 2
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: bridge.formatCompactCount((userProfileRoot.profileData && userProfileRoot.profileData.subscribersCount) || 0)
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 18
                            font.bold: true
                            color: TelefamTheme.textPrimary
                        }
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: "Subscribers"
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 12
                            color: TelefamTheme.textMuted
                        }
                    }
                    onClicked: userProfileRoot.openConnectionsRequested(userProfileRoot.targetUserId, "SUBSCRIBERS", userProfileRoot.visibleName)
                }
            }

            // 3 Action Pills: Follow | Message (Coming Soon) | Subscribe (Coming Soon)
            RowLayout {
                visible: userProfileRoot.isAvailable
                Layout.fillWidth: true
                Layout.leftMargin: 16
                Layout.rightMargin: 16
                spacing: 10

                Button {
                    Layout.fillWidth: true
                    height: 42
                    property bool iFollow: !!(userProfileRoot.profileData && userProfileRoot.profileData.iFollow)
                    property bool followsMe: !!(userProfileRoot.profileData && userProfileRoot.profileData.followsMe)
                    property bool isFriend: !!(userProfileRoot.profileData && (userProfileRoot.profileData.isFriend || (iFollow && followsMe)))
                    text: isFriend ? "Friends" : ((!iFollow && followsMe) ? "Follow Back" : (iFollow ? "Following" : "Follow"))
                    background: Rectangle {
                        radius: 21
                        color: parent.isFriend ? "#16A34A" : (parent.iFollow ? TelefamTheme.surface : TelefamTheme.crimson)
                        border.width: parent.iFollow && !parent.isFriend ? 1 : 0
                        border.color: TelefamTheme.border
                    }
                    contentItem: Text {
                        text: parent.text
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 13
                        font.bold: true
                        color: (parent.iFollow && !parent.isFriend) ? TelefamTheme.textPrimary : "white"
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                    }
                    onClicked: bridge.toggleFollowPublicProfile(userProfileRoot.targetUserId, !iFollow)
                }

                Button {
                    Layout.fillWidth: true
                    height: 42
                    text: "Message"
                    background: Rectangle {
                        radius: 21
                        color: TelefamTheme.surface
                        border.width: 1
                        border.color: TelefamTheme.border
                    }
                    contentItem: Text {
                        text: parent.text
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 13
                        font.bold: true
                        color: TelefamTheme.textPrimary
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                    }
                    onClicked: bridge.openDirectChat(userProfileRoot.targetUserId)
                }

                Button {
                    Layout.fillWidth: true
                    height: 42
                    text: "Subscribe"
                    background: Rectangle { radius: 21; color: TelefamTheme.crimson }
                    contentItem: Text {
                        text: parent.text
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 13
                        font.bold: true
                        color: "white"
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                    }
                    onClicked: userProfileRoot.comingSoonRequested("Subscribe")
                }
            }

            // Content Tabs: Posts | Reels | Repost
            RowLayout {
                visible: userProfileRoot.isAvailable
                Layout.fillWidth: true
                Layout.margins: 16
                spacing: 10

                Repeater {
                    model: ["Posts", "Reels", "Repost"]
                    Button {
                        Layout.fillWidth: true
                        height: 38
                        text: modelData
                        background: Rectangle {
                            radius: 19
                            color: userProfileRoot.selectedTab === index ? TelefamTheme.crimson : TelefamTheme.surface
                            border.width: userProfileRoot.selectedTab === index ? 0 : 1
                            border.color: TelefamTheme.border
                        }
                        contentItem: Text {
                            text: parent.text
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 13
                            font.bold: true
                            color: userProfileRoot.selectedTab === index ? "white" : TelefamTheme.textPrimary
                            horizontalAlignment: Text.AlignHCenter
                            verticalAlignment: Text.AlignVCenter
                        }
                        onClicked: userProfileRoot.selectedTab = index
                    }
                }
            }

            // Posts, Reels & Repost Coming Soon card with 3D Clapperboard icon
            ColumnLayout {
                visible: userProfileRoot.isAvailable
                Layout.fillWidth: true
                Layout.topMargin: 18
                Layout.bottomMargin: 32
                spacing: 12

                Rectangle {
                    Layout.alignment: Qt.AlignHCenter
                    width: 84
                    height: 68
                    radius: 14
                    gradient: Gradient {
                        GradientStop { position: 0.0; color: "#2D303D" }
                        GradientStop { position: 1.0; color: "#14161D" }
                    }
                    border.width: 1
                    border.color: "#383C4A"

                    Rectangle {
                        width: parent.width
                        height: 15
                        radius: 6
                        color: "#1B1D26"
                        rotation: -8
                        anchors.top: parent.top
                        anchors.topMargin: -8
                    }
                    Text {
                        anchors.centerIn: parent
                        text: "\u25B6"
                        font.pixelSize: 24
                        color: TelefamTheme.crimson
                    }
                }

                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: "Posts, Reels & Repost"
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 19
                    font.bold: true
                    color: TelefamTheme.textPrimary
                }

                Rectangle {
                    Layout.alignment: Qt.AlignHCenter
                    width: 180
                    height: 38
                    radius: 19
                    color: TelefamTheme.crimson
                    Text {
                        anchors.centerIn: parent
                        text: "Coming Soon"
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 15
                        font.bold: true
                        color: "white"
                    }
                }
            }
        }
    }

    // Set Private Nickname Popup
    Popup {
        id: nicknamePopup
        anchors.centerIn: parent
        width: 360
        height: 210
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 10
            Text { text: "Set Nickname"; font.family: TelefamTheme.fontFamily; font.pixelSize: 17; font.bold: true }
            Text { text: "Visible only to you."; font.family: TelefamTheme.fontFamily; font.pixelSize: 12; color: TelefamTheme.textMuted }
            TextField {
                id: nicknameField
                Layout.fillWidth: true
                placeholderText: "Nickname"
                maximumLength: 40
            }
            RowLayout {
                Layout.fillWidth: true
                Button { text: "Cancel"; flat: true; onClicked: nicknamePopup.close() }
                Item { Layout.fillWidth: true }
                Button {
                    text: "Save"
                    onClicked: {
                        bridge.setTargetNickname(userProfileRoot.targetUserId, nicknameField.text)
                        nicknamePopup.close()
                    }
                }
            }
        }
    }

    // Block / Unblock Confirm Popup
    Popup {
        id: blockConfirmPopup
        anchors.centerIn: parent
        width: 360
        height: 190
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 10
            Text {
                text: (userProfileRoot.profileData && userProfileRoot.profileData.isBlockedByViewer) ? "Unblock User" : "Block User"
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 17
                font.bold: true
            }
            Text {
                Layout.fillWidth: true
                text: (userProfileRoot.profileData && userProfileRoot.profileData.isBlockedByViewer)
                    ? "Allow this user to view your profile and connect?"
                    : "Blocking severs follows and hides profiles mutually."
                wrapMode: Text.WordWrap
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 13
                color: TelefamTheme.textMuted
            }
            RowLayout {
                Layout.fillWidth: true
                Button { text: "Cancel"; flat: true; onClicked: blockConfirmPopup.close() }
                Item { Layout.fillWidth: true }
                Button {
                    text: (userProfileRoot.profileData && userProfileRoot.profileData.isBlockedByViewer) ? "Unblock" : "Block"
                    onClicked: {
                        var currentlyBlocked = !!(userProfileRoot.profileData && userProfileRoot.profileData.isBlockedByViewer)
                        bridge.setTargetBlocked(userProfileRoot.targetUserId, !currentlyBlocked)
                        blockConfirmPopup.close()
                    }
                }
            }
        }
    }

    // Multi-step Report Popup
    Popup {
        id: reportPopup
        anchors.centerIn: parent
        width: 420
        height: 420
        modal: true

        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 10

            Text {
                text: "Report"
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 18
                font.bold: true
            }

            // Step 0: Reason selection
            ColumnLayout {
                visible: userProfileRoot.reportStep === 0
                Layout.fillWidth: true
                Layout.fillHeight: true
                spacing: 6
                Repeater {
                    model: [
                        { k: "SPAM", l: "Spam or misleading activity" },
                        { k: "HARASSMENT", l: "Harassment or abuse" },
                        { k: "IMPERSONATION", l: "Impersonation" },
                        { k: "INAPPROPRIATE_CONTENT", l: "Inappropriate content" },
                        { k: "SCAM_OR_FRAUD", l: "Scam or fraud" },
                        { k: "OTHER", l: "Other" }
                    ]
                    RadioButton {
                        text: modelData.l
                        checked: userProfileRoot.reportReason === modelData.k
                        onClicked: userProfileRoot.reportReason = modelData.k
                    }
                }
                Item { Layout.fillHeight: true }
                RowLayout {
                    Layout.fillWidth: true
                    Button { text: "Cancel"; flat: true; onClicked: reportPopup.close() }
                    Item { Layout.fillWidth: true }
                    Button { text: "Next"; onClicked: userProfileRoot.reportStep = 1 }
                }
            }

            // Step 1: Details + Also Block
            ColumnLayout {
                visible: userProfileRoot.reportStep === 1
                Layout.fillWidth: true
                Layout.fillHeight: true
                spacing: 8
                TextArea {
                    id: reportDetailsArea
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    placeholderText: "Details (optional, max 500)"
                    wrapMode: Text.WordWrap
                    onTextChanged: {
                        if (text.length > 500) text = text.slice(0, 500)
                    }
                }
                CheckBox {
                    id: reportAlsoBlockCheck
                    text: "Also block this user"
                }
                RowLayout {
                    Layout.fillWidth: true
                    Button { text: "Back"; flat: true; onClicked: userProfileRoot.reportStep = 0 }
                    Item { Layout.fillWidth: true }
                    Button { text: "Next"; onClicked: userProfileRoot.reportStep = 2 }
                }
            }

            // Step 2: Review & Submit
            ColumnLayout {
                visible: userProfileRoot.reportStep === 2
                Layout.fillWidth: true
                Layout.fillHeight: true
                spacing: 10
                Text { text: "Reason: " + userProfileRoot.reportReason; font.bold: true }
                Text {
                    Layout.fillWidth: true
                    text: reportDetailsArea.text
                    wrapMode: Text.WordWrap
                    color: TelefamTheme.textMuted
                }
                Text {
                    visible: reportAlsoBlockCheck.checked
                    text: "User will also be blocked"
                    color: TelefamTheme.crimson
                }
                Text {
                    visible: userProfileRoot.reportError.length > 0
                    text: userProfileRoot.reportError
                    color: TelefamTheme.crimson
                }
                Item { Layout.fillHeight: true }
                RowLayout {
                    Layout.fillWidth: true
                    Button { text: "Back"; flat: true; enabled: !userProfileRoot.reportSubmitting; onClicked: userProfileRoot.reportStep = 1 }
                    Item { Layout.fillWidth: true }
                    Button {
                        text: userProfileRoot.reportSubmitting ? "Submitting..." : "Submit"
                        enabled: !userProfileRoot.reportSubmitting
                        onClicked: {
                            userProfileRoot.reportSubmitting = true
                            userProfileRoot.reportError = ""
                            bridge.submitReport(
                                userProfileRoot.targetUserId,
                                userProfileRoot.reportReason,
                                reportDetailsArea.text,
                                reportAlsoBlockCheck.checked
                            )
                        }
                    }
                }
            }

            // Step 3: Success
            ColumnLayout {
                visible: userProfileRoot.reportStep === 3
                Layout.fillWidth: true
                Layout.fillHeight: true
                spacing: 12
                Item { Layout.fillHeight: true }
                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: "Report Submitted"
                    font.pixelSize: 19
                    font.bold: true
                    color: "#16A34A"
                }
                Text {
                    Layout.alignment: Qt.AlignHCenter
                    visible: userProfileRoot.reportSuccessId.length > 0
                    text: "Ref: " + userProfileRoot.reportSuccessId
                    color: TelefamTheme.textMuted
                }
                Item { Layout.fillHeight: true }
                Button {
                    Layout.fillWidth: true
                    text: "Done"
                    onClicked: reportPopup.close()
                }
            }
        }
    }
}
