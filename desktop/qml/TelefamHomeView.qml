import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: homeRoot
    required property var bridge

    property int activeTab: 0
    property string comingSoonTitle: ""
    property var profileNavStack: []

    Component.onCompleted: {
        bridge.refreshOwnerProfile()
        bridge.startRealtimeStream()
        bridge.loadChats(false, "")
    }

    function pushProfile(uid) {
        if (uid === bridge.userId && bridge.userId.length > 0) {
            profileNavStack = []
            activeTab = 4
            return
        }
        var next = profileNavStack.slice()
        next.push({ kind: "PROFILE", userId: uid })
        profileNavStack = next
    }

    function pushConnections(uid, connKind, title) {
        var next = profileNavStack.slice()
        next.push({ kind: "CONNECTIONS", userId: uid, connKind: connKind, title: title })
        profileNavStack = next
    }

    function popProfileNav() {
        if (profileNavStack.length === 0) return
        var next = profileNavStack.slice(0, profileNavStack.length - 1)
        profileNavStack = next
    }

    readonly property var topNavEntry: profileNavStack.length > 0 ? profileNavStack[profileNavStack.length - 1] : null

    RowLayout {
        anchors.fill: parent
        spacing: 0

        // Desktop / Tablet Navigation Sidebar
        Rectangle {
            Layout.fillHeight: true
            width: 220
            color: TelefamTheme.surface
            border.width: 1
            border.color: TelefamTheme.border

            ColumnLayout {
                anchors.fill: parent
                anchors.margins: 16
                spacing: 8

                RowLayout {
                    spacing: 10
                    Rectangle {
                        width: 36
                        height: 36
                        radius: 10
                        color: TelefamTheme.crimson
                        Image {
                            anchors.centerIn: parent
                            width: 20
                            height: 20
                            source: "qrc:/qt/qml/Telefam/Desktop/resources/telefam_icon.svg"
                            fillMode: Image.PreserveAspectFit
                        }
                    }
                    Text {
                        text: "Telefam"
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 20
                        font.bold: true
                        color: TelefamTheme.textPrimary
                    }
                }

                Item { height: 12 }

                Repeater {
                    model: ["Home", "Reels", "Post", "Chats"]
                    Button {
                        Layout.fillWidth: true
                        flat: true
                        contentItem: RowLayout {
                            spacing: 8
                            Text {
                                Layout.fillWidth: true
                                text: modelData
                                font.family: TelefamTheme.fontFamily
                                font.bold: homeRoot.activeTab === index
                                color: (homeRoot.activeTab === index)
                                    ? (index === 3 ? TelefamTheme.chatPurple : TelefamTheme.crimson)
                                    : TelefamTheme.textPrimary
                            }
                            Rectangle {
                                visible: index === 3 && bridge.totalUnreadCount > 0
                                width: Math.max(20, chatBadgeText.implicitWidth + 8)
                                height: 20
                                radius: 10
                                color: TelefamTheme.chatPurple
                                Text {
                                    id: chatBadgeText
                                    anchors.centerIn: parent
                                    text: bridge.totalUnreadCount > 99 ? "99+" : String(bridge.totalUnreadCount)
                                    color: "white"
                                    font.pixelSize: 10
                                    font.bold: true
                                }
                            }
                        }
                        onClicked: {
                            homeRoot.profileNavStack = []
                            bridge.closeConversation()
                            homeRoot.activeTab = index
                        }
                    }
                }

                Button {
                    Layout.fillWidth: true
                    flat: true
                    contentItem: RowLayout {
                        spacing: 8
                        Rectangle {
                            width: 24
                            height: 24
                            radius: 12
                            clip: true
                            color: TelefamTheme.crimsonTint
                            Image {
                                anchors.fill: parent
                                fillMode: Image.PreserveAspectCrop
                                visible: bridge.avatarSource.length > 0
                                source: bridge.avatarSource
                            }
                        }
                        Text {
                            text: "Profile"
                            color: homeRoot.activeTab === 4 ? TelefamTheme.crimson : TelefamTheme.textPrimary
                            font.family: TelefamTheme.fontFamily
                            font.bold: homeRoot.activeTab === 4
                        }
                    }
                    onClicked: {
                        homeRoot.profileNavStack = []
                        homeRoot.activeTab = 4
                    }
                }

                Item { Layout.fillHeight: true }

                Button {
                    Layout.fillWidth: true
                    text: "Sign out"
                    onClicked: bridge.signOut()
                }
            }
        }

        // Main Adaptive Workspace
        Item {
            Layout.fillWidth: true
            Layout.fillHeight: true

            Rectangle {
                anchors.fill: parent
                color: TelefamTheme.background
            }

            ColumnLayout {
                anchors.fill: parent
                visible: homeRoot.topNavEntry === null && homeRoot.activeTab === 0
                spacing: 14

                RowLayout {
                    Layout.fillWidth: true
                    Layout.margins: 16
                    Text {
                        text: "Feed"
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 22
                        font.bold: true
                        color: TelefamTheme.textPrimary
                    }
                    Item { Layout.fillWidth: true }
                    Button { text: "Search"; onClicked: { homeRoot.comingSoonTitle = "Search"; comingSoonPopup.open() } }
                    Button { text: "Notifications"; onClicked: { homeRoot.comingSoonTitle = "Notifications"; comingSoonPopup.open() } }
                    Button {
                        text: "Contacts"
                        onClicked: {
                            homeRoot.profileNavStack = []
                            homeRoot.activeTab = 5
                        }
                    }
                }

                ScrollView {
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    ColumnLayout {
                        width: Math.min(parent.width - 32, 720)
                        anchors.horizontalCenter: parent.horizontalCenter
                        spacing: 12

                        Repeater {
                            model: 3
                            Rectangle {
                                Layout.fillWidth: true
                                height: 180
                                radius: 18
                                color: TelefamTheme.surface
                                border.width: 1
                                border.color: TelefamTheme.border
                                Text {
                                    anchors.centerIn: parent
                                    text: "Posts — Coming Soon"
                                    color: TelefamTheme.crimson
                                    font.family: TelefamTheme.fontFamily
                                    font.bold: true
                                }
                            }
                        }
                    }
                }
            }

            Item {
                anchors.fill: parent
                visible: homeRoot.topNavEntry === null && !(bridge.activeConversation && bridge.activeConversation.conversationId) && (homeRoot.activeTab === 1 || homeRoot.activeTab === 2)
                ColumnLayout {
                    anchors.centerIn: parent
                    spacing: 10
                    Text {
                        Layout.alignment: Qt.AlignHCenter
                        text: homeRoot.activeTab === 1 ? "Reels" : "Post"
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 22
                        font.bold: true
                        color: TelefamTheme.textPrimary
                    }
                    Text {
                        Layout.alignment: Qt.AlignHCenter
                        text: "Coming Soon"
                        color: TelefamTheme.crimson
                        font.family: TelefamTheme.fontFamily
                        font.bold: true
                    }
                }
            }

            TelefamChatsView {
                anchors.fill: parent
                visible: homeRoot.topNavEntry === null && !(bridge.activeConversation && bridge.activeConversation.conversationId) && homeRoot.activeTab === 3
                bridge: homeRoot.bridge
                onComingSoonRequested: function(title) {
                    homeRoot.comingSoonTitle = title
                    comingSoonPopup.open()
                }
            }

            TelefamConversationView {
                anchors.fill: parent
                visible: !!(bridge.activeConversation && bridge.activeConversation.conversationId)
                bridge: homeRoot.bridge
                onComingSoonRequested: function(title) {
                    homeRoot.comingSoonTitle = title
                    comingSoonPopup.open()
                }
                onOpenReportRequested: function(peerUserId) {
                    bridge.closeConversation()
                    homeRoot.pushProfile(peerUserId)
                }
            }

            TelefamOwnerProfileView {
                anchors.fill: parent
                visible: homeRoot.topNavEntry === null && homeRoot.activeTab === 4
                bridge: homeRoot.bridge
                onComingSoonRequested: function(title) {
                    homeRoot.comingSoonTitle = title
                    comingSoonPopup.open()
                }
                onPhoneStepUpRequested: stepUpPopup.open()
                onOpenConnectionsRequested: function(kind) {
                    homeRoot.pushConnections(bridge.userId, kind, bridge.displayName)
                }
            }

            TelefamContactsView {
                anchors.fill: parent
                visible: homeRoot.topNavEntry === null && homeRoot.activeTab === 5
                bridge: homeRoot.bridge
                onBackRequested: homeRoot.activeTab = 0
                onComingSoonRequested: function(title) {
                    homeRoot.comingSoonTitle = title
                    comingSoonPopup.open()
                }
                onOpenUserProfileRequested: function(userId) {
                    homeRoot.pushProfile(userId)
                }
            }

            TelefamUserProfileView {
                anchors.fill: parent
                visible: !(bridge.activeConversation && bridge.activeConversation.conversationId) && homeRoot.topNavEntry !== null && homeRoot.topNavEntry.kind === "PROFILE"
                bridge: homeRoot.bridge
                targetUserId: (homeRoot.topNavEntry && homeRoot.topNavEntry.kind === "PROFILE") ? homeRoot.topNavEntry.userId : ""
                onBackRequested: homeRoot.popProfileNav()
                onOpenConnectionsRequested: function(uid, kind, title) {
                    homeRoot.pushConnections(uid, kind, title)
                }
                onComingSoonRequested: function(title) {
                    homeRoot.comingSoonTitle = title
                    comingSoonPopup.open()
                }
            }

            TelefamConnectionsView {
                anchors.fill: parent
                visible: homeRoot.topNavEntry !== null && homeRoot.topNavEntry.kind === "CONNECTIONS"
                bridge: homeRoot.bridge
                targetUserId: (homeRoot.topNavEntry && homeRoot.topNavEntry.kind === "CONNECTIONS") ? homeRoot.topNavEntry.userId : ""
                initialKind: (homeRoot.topNavEntry && homeRoot.topNavEntry.kind === "CONNECTIONS") ? homeRoot.topNavEntry.connKind : "FOLLOWERS"
                displayTitle: (homeRoot.topNavEntry && homeRoot.topNavEntry.kind === "CONNECTIONS") ? homeRoot.topNavEntry.title : ""
                onBackRequested: homeRoot.popProfileNav()
                onOpenUserProfileRequested: function(userId) {
                    homeRoot.pushProfile(userId)
                }
            }
        }
    }

    Popup {
        id: comingSoonPopup
        anchors.centerIn: parent
        width: 300
        height: 150
        modal: true
        ColumnLayout {
            anchors.centerIn: parent
            spacing: 8
            Text { Layout.alignment: Qt.AlignHCenter; text: homeRoot.comingSoonTitle; font.bold: true }
            Text { Layout.alignment: Qt.AlignHCenter; text: "Coming Soon"; color: TelefamTheme.crimson }
        }
    }

    Popup {
        id: stepUpPopup
        anchors.centerIn: parent
        width: 360
        height: 240
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 10
            Text { text: "Verify Phone Number"; font.bold: true; font.pixelSize: 16 }
            TextField { id: stepPhoneField; Layout.fillWidth: true; placeholderText: "Phone number" }
            Button {
                Layout.fillWidth: true
                text: "Verify"
                onClicked: {
                    bridge.completePhoneStepUp(stepPhoneField.text)
                    stepUpPopup.close()
                }
            }
        }
    }
}
