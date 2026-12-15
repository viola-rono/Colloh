import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: connectionsRoot
    required property var bridge
    required property string targetUserId
    required property string initialKind
    required property string displayTitle
    signal backRequested()
    signal openUserProfileRequested(string userId)

    property string activeKind: initialKind.length > 0 ? initialKind : "FOLLOWERS"
    property string searchQuery: ""

    function reload() {
        if (targetUserId.length > 0) {
            bridge.loadConnections(targetUserId, activeKind, searchQuery, 0, 20)
        }
    }

    onTargetUserIdChanged: reload()
    onInitialKindChanged: {
        if (initialKind.length > 0) activeKind = initialKind
        reload()
    }
    Component.onCompleted: reload()

    Timer {
        id: searchDebounce
        interval: 280
        repeat: false
        onTriggered: connectionsRoot.reload()
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 10

        RowLayout {
            Layout.fillWidth: true
            Layout.topMargin: 14
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            spacing: 10

            Button {
                flat: true
                text: "< Back"
                onClicked: connectionsRoot.backRequested()
            }

            Text {
                text: connectionsRoot.displayTitle.length > 0 ? connectionsRoot.displayTitle : "Connections"
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 20
                font.bold: true
                color: TelefamTheme.textPrimary
            }

            Item { Layout.fillWidth: true }

            Button {
                text: "Refresh"
                onClicked: connectionsRoot.reload()
            }
        }

        // Kind Tabs
        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            spacing: 8

            Repeater {
                model: [
                    { id: "FOLLOWERS", title: "Followers" },
                    { id: "FOLLOWING", title: "Following" },
                    { id: "SUBSCRIBERS", title: "Subscribers" }
                ]
                Button {
                    Layout.fillWidth: true
                    height: 38
                    text: modelData.title
                    background: Rectangle {
                        radius: 19
                        color: connectionsRoot.activeKind === modelData.id ? TelefamTheme.crimson : TelefamTheme.surface
                        border.width: connectionsRoot.activeKind === modelData.id ? 0 : 1
                        border.color: TelefamTheme.border
                    }
                    contentItem: Text {
                        text: parent.text
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 13
                        font.bold: true
                        color: connectionsRoot.activeKind === modelData.id ? "white" : TelefamTheme.textPrimary
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                    }
                    onClicked: {
                        connectionsRoot.activeKind = modelData.id
                        connectionsRoot.reload()
                    }
                }
            }
        }

        TextField {
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            height: 44
            placeholderText: "Search users..."
            onTextChanged: {
                connectionsRoot.searchQuery = text
                searchDebounce.restart()
            }
        }

        Rectangle {
            visible: bridge.connectionsError.length > 0 && bridge.connectionsList.length > 0
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            height: 44
            radius: 10
            color: TelefamTheme.crimsonTint
            border.width: 1
            border.color: TelefamTheme.crimson

            RowLayout {
                anchors.fill: parent
                anchors.margins: 10
                Text { Layout.fillWidth: true; text: bridge.connectionsError; color: TelefamTheme.textPrimary }
                Button { text: "Retry"; flat: true; onClicked: connectionsRoot.reload() }
            }
        }

        Item {
            Layout.fillWidth: true
            Layout.fillHeight: true

            ColumnLayout {
                anchors.centerIn: parent
                spacing: 10
                visible: !bridge.connectionsLoading && bridge.connectionsList.length === 0

                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: bridge.connectionsError.length > 0
                        ? bridge.connectionsError
                        : (connectionsRoot.activeKind === "SUBSCRIBERS" ? "Subscribers — Coming Soon" : "No users yet")
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 16
                    font.bold: true
                    color: TelefamTheme.textPrimary
                }
                Button {
                    Layout.alignment: Qt.AlignHCenter
                    visible: bridge.connectionsError.length > 0
                    text: "Retry"
                    onClicked: connectionsRoot.reload()
                }
            }

            ListView {
                anchors.fill: parent
                anchors.leftMargin: 16
                anchors.rightMargin: 16
                visible: bridge.connectionsList.length > 0
                spacing: 10
                clip: true
                model: bridge.connectionsList

                delegate: Rectangle {
                    width: ListView.view.width
                    height: 64
                    color: "transparent"

                    property string shownName: ((modelData.customNickname || "").trim().length > 0)
                        ? modelData.customNickname
                        : (modelData.displayName || "Telefam User")

                    RowLayout {
                        anchors.fill: parent
                        spacing: 12

                        MouseArea {
                            Layout.fillWidth: true
                            Layout.fillHeight: true
                            cursorShape: Qt.PointingHandCursor
                            onClicked: connectionsRoot.openUserProfileRequested(modelData.id)

                            RowLayout {
                                anchors.fill: parent
                                spacing: 12

                                Rectangle {
                                    width: 48
                                    height: 48
                                    radius: 24
                                    clip: true
                                    color: TelefamTheme.crimson

                                    Image {
                                        anchors.fill: parent
                                        fillMode: Image.PreserveAspectCrop
                                        visible: (modelData.avatarUrl || "").length > 0
                                        source: modelData.avatarUrl || ""
                                    }
                                    Text {
                                        anchors.centerIn: parent
                                        visible: (modelData.avatarUrl || "").length === 0
                                        text: shownName.trim().charAt(0).toUpperCase()
                                        font.family: TelefamTheme.fontFamily
                                        font.pixelSize: 18
                                        font.bold: true
                                        color: "white"
                                    }
                                }

                                ColumnLayout {
                                    Layout.fillWidth: true
                                    spacing: 2
                                    Text {
                                        Layout.fillWidth: true
                                        text: shownName
                                        font.family: TelefamTheme.fontFamily
                                        font.pixelSize: 16
                                        font.bold: true
                                        color: TelefamTheme.textPrimary
                                        elide: Text.ElideRight
                                    }
                                    Text {
                                        Layout.fillWidth: true
                                        text: "@" + (modelData.username || "")
                                        font.family: TelefamTheme.fontFamily
                                        font.pixelSize: 13
                                        color: TelefamTheme.textMuted
                                        elide: Text.ElideRight
                                    }
                                }
                            }
                        }

                        Button {
                            visible: modelData.id !== bridge.userId
                            property bool isFriendState: modelData.isFriend || (modelData.iFollow && modelData.followsMe)
                            property bool isFollowBackState: !modelData.iFollow && modelData.followsMe
                            property bool isFollowingState: modelData.iFollow && !modelData.followsMe
                            text: isFriendState ? "Friends" : (isFollowBackState ? "Follow Back" : (isFollowingState ? "Following" : "Follow"))
                            background: Rectangle {
                                radius: 10
                                color: parent.isFriendState ? "#16A34A" : (parent.isFollowingState ? TelefamTheme.surface : TelefamTheme.crimson)
                                border.width: parent.isFollowingState ? 1 : 0
                                border.color: TelefamTheme.border
                            }
                            contentItem: Text {
                                text: parent.text
                                font.family: TelefamTheme.fontFamily
                                font.pixelSize: 13
                                font.bold: true
                                color: parent.isFollowingState ? TelefamTheme.textPrimary : "white"
                                horizontalAlignment: Text.AlignHCenter
                                verticalAlignment: Text.AlignVCenter
                                leftPadding: 12
                                rightPadding: 12
                            }
                            onClicked: {
                                bridge.toggleFollowConnection(
                                    modelData.id,
                                    !modelData.iFollow,
                                    !!modelData.followsMe,
                                    !!modelData.iFollow
                                )
                            }
                        }
                    }
                }

                footer: Item {
                    width: ListView.view ? ListView.view.width : 200
                    height: bridge.connectionsHasMore ? 52 : 12
                    Button {
                        anchors.centerIn: parent
                        visible: bridge.connectionsHasMore
                        text: "Load More"
                        onClicked: bridge.loadConnections(connectionsRoot.targetUserId, connectionsRoot.activeKind, connectionsRoot.searchQuery, bridge.connectionsNextOffset, 20)
                    }
                }
            }
        }
    }
}
