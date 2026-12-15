import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: chatsRoot
    required property var bridge
    signal comingSoonRequested(string title)

    property bool showSearch: false

    Component.onCompleted: bridge.loadChats(false, "")

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        // Header matching Reference Image 1
        RowLayout {
            Layout.fillWidth: true
            Layout.margins: 16
            spacing: 10

            Rectangle {
                width: 38
                height: 38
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
                font.pixelSize: 22
                font.bold: true
                color: TelefamTheme.textPrimary
                Layout.fillWidth: true
            }

            Button {
                text: "Backup"
                onClicked: keyBackupPopup.open()
            }
            Button {
                text: "Search"
                onClicked: chatsRoot.showSearch = !chatsRoot.showSearch
            }
            Button {
                text: "Refresh"
                onClicked: bridge.loadChats(true, searchField.text)
            }
            Button {
                text: "Settings"
                onClicked: chatsRoot.comingSoonRequested("Settings")
            }
        }

        Text {
            text: "Chats"
            font.family: TelefamTheme.fontFamily
            font.pixelSize: 28
            font.bold: true
            color: TelefamTheme.textPrimary
            Layout.leftMargin: 16
            Layout.bottomMargin: 8
        }

        TextField {
            id: searchField
            visible: chatsRoot.showSearch
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            Layout.bottomMargin: 8
            placeholderText: "Search"
            onTextChanged: bridge.loadChats(false, text)
        }

        // Royal Purple filter pills
        RowLayout {
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            Layout.bottomMargin: 8
            spacing: 10

            Button {
                text: "All"
                background: Rectangle { radius: 18; color: TelefamTheme.chatPurple }
                contentItem: Text {
                    text: parent.text
                    color: "white"
                    font.family: TelefamTheme.fontFamily
                    font.bold: true
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                }
            }
            Button {
                text: "Groups"
                onClicked: chatsRoot.comingSoonRequested("Groups")
            }
            Button {
                text: "Channels"
                onClicked: chatsRoot.comingSoonRequested("Channels")
            }
        }

        Rectangle {
            visible: bridge.chatsError.length > 0
            Layout.fillWidth: true
            Layout.margins: 12
            height: 44
            radius: 12
            color: TelefamTheme.chatPurpleTint
            RowLayout {
                anchors.fill: parent
                anchors.margins: 10
                Text {
                    Layout.fillWidth: true
                    text: bridge.chatsError
                    color: TelefamTheme.textPrimary
                    font.family: TelefamTheme.fontFamily
                }
                Button { text: "Retry"; flat: true; onClicked: bridge.loadChats(true, searchField.text) }
                Button { text: "X"; flat: true; onClicked: bridge.clearChatsError() }
            }
        }

        ListView {
            Layout.fillWidth: true
            Layout.fillHeight: true
            clip: true
            model: bridge.chatsList
            delegate: Item {
                width: ListView.view.width
                height: 68

                Rectangle {
                    anchors.fill: parent
                    color: mouseArea.containsMouse ? TelefamTheme.surface : "transparent"

                    RowLayout {
                        anchors.fill: parent
                        anchors.leftMargin: 16
                        anchors.rightMargin: 16
                        spacing: 12

                        Item {
                            width: 48
                            height: 48
                            Rectangle {
                                anchors.fill: parent
                                radius: 24
                                color: TelefamTheme.chatPurpleTint
                                clip: true
                                Image {
                                    anchors.fill: parent
                                    fillMode: Image.PreserveAspectCrop
                                    visible: (modelData.peerAvatarUrl || "").length > 0
                                    source: modelData.peerAvatarUrl || ""
                                }
                                Text {
                                    anchors.centerIn: parent
                                    visible: (modelData.peerAvatarUrl || "").length === 0
                                    text: (modelData.visibleName || "T").charAt(0).toUpperCase()
                                    color: TelefamTheme.chatPurple
                                    font.bold: true
                                    font.pixelSize: 18
                                }
                            }
                            Rectangle {
                                visible: !!modelData.peerIsOnline
                                width: 12
                                height: 12
                                radius: 6
                                color: TelefamTheme.onlineGreen
                                border.width: 2
                                border.color: TelefamTheme.background
                                anchors.right: parent.right
                                anchors.bottom: parent.bottom
                            }
                        }

                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 3
                            RowLayout {
                                Layout.fillWidth: true
                                Text {
                                    Layout.fillWidth: true
                                    text: modelData.visibleName || ("@" + (modelData.peerUsername || ""))
                                    font.family: TelefamTheme.fontFamily
                                    font.pixelSize: 15
                                    font.bold: true
                                    color: TelefamTheme.textPrimary
                                    elide: Text.ElideRight
                                }
                                Text {
                                    visible: (modelData.lastMessageAtEpochMs || 0) > 0
                                    text: new Date(modelData.lastMessageAtEpochMs).toLocaleTimeString(Qt.locale(), "hh:mm")
                                    font.family: TelefamTheme.fontFamily
                                    font.pixelSize: 11
                                    color: (modelData.unreadCount || 0) > 0 ? TelefamTheme.chatPurple : TelefamTheme.textMuted
                                }
                            }
                            RowLayout {
                                Layout.fillWidth: true
                                Text {
                                    Layout.fillWidth: true
                                    text: (modelData.lastSnippet || ("@" + (modelData.peerUsername || "")))
                                    font.family: TelefamTheme.fontFamily
                                    font.pixelSize: 13
                                    color: TelefamTheme.textMuted
                                    elide: Text.ElideRight
                                }
                                Rectangle {
                                    visible: (modelData.unreadCount || 0) > 0
                                    width: Math.max(22, badgeLbl.implicitWidth + 10)
                                    height: 22
                                    radius: 11
                                    color: TelefamTheme.chatPurple
                                    Text {
                                        id: badgeLbl
                                        anchors.centerIn: parent
                                        text: String(modelData.unreadCount)
                                        color: "white"
                                        font.bold: true
                                        font.pixelSize: 11
                                    }
                                }
                            }
                        }
                    }

                    Rectangle {
                        anchors.bottom: parent.bottom
                        anchors.left: parent.left
                        anchors.leftMargin: 76
                        anchors.right: parent.right
                        height: 1
                        color: TelefamTheme.border
                    }

                    MouseArea {
                        id: mouseArea
                        anchors.fill: parent
                        hoverEnabled: true
                        onClicked: bridge.openConversation(modelData)
                    }
                }
            }
        }
    }

    Popup {
        id: keyBackupPopup
        anchors.centerIn: parent
        width: 400
        height: 320
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 10
            Text { text: "Encrypted Key Backup"; font.bold: true; font.pixelSize: 17; color: TelefamTheme.textPrimary }
            TextField { id: pinField; Layout.fillWidth: true; placeholderText: "PIN (6+ chars)"; echoMode: TextInput.Password }
            RowLayout {
                Layout.fillWidth: true
                Button { Layout.fillWidth: true; text: "Save Backup"; onClicked: bridge.savePinKeyBackup(pinField.text) }
                Button { Layout.fillWidth: true; text: "Restore"; onClicked: bridge.recoverPinKeyBackup(pinField.text) }
            }
            TextField { id: linkSecretField; Layout.fillWidth: true; placeholderText: "Transfer secret" }
            RowLayout {
                Layout.fillWidth: true
                Button { Layout.fillWidth: true; text: "Export"; onClicked: bridge.exportLinkedDeviceCode(linkSecretField.text) }
                Button { Layout.fillWidth: true; text: "Import"; onClicked: bridge.importLinkedDeviceCode(linkCodeField.text, linkSecretField.text) }
            }
            TextField { id: linkCodeField; Layout.fillWidth: true; text: bridge.exportedLinkCode; placeholderText: "TELEFAM-LINK-V1:..." }
            Text { text: bridge.backupStatusText; color: TelefamTheme.chatPurple; font.bold: true }
        }
    }
}
