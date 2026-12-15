import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: convRoot
    required property var bridge
    signal comingSoonRequested(string title)
    signal openReportRequested(string peerUserId)

    property bool showStickerDrawer: false
    property string stickerTab: "GIFS"
    property bool draftViewOnce: false

    readonly property var conv: bridge.activeConversation

    // Adaptive Light/Dark Vector Doodle Background
    Rectangle {
        anchors.fill: parent
        color: TelefamTheme.darkMode ? "#0C0914" : "#F5F2FB"

        Canvas {
            anchors.fill: parent
            onPaint: {
                var ctx = getContext("2d")
                ctx.clearRect(0, 0, width, height)
                ctx.strokeStyle = TelefamTheme.darkMode ? "rgba(167,139,250,0.09)" : "rgba(109,40,217,0.09)"
                ctx.lineWidth = 1.5
                var step = 92
                for (var y = 16; y < height + step; y += step) {
                    for (var x = 16; x < width + step; x += step) {
                        ctx.beginPath()
                        ctx.roundedRect(x, y, 28, 18, 5, 5)
                        ctx.stroke()

                        ctx.beginPath()
                        ctx.arc(x + 56, y + 18, 10, 0, Math.PI * 2)
                        ctx.stroke()

                        ctx.beginPath()
                        ctx.moveTo(x + 22, y + 48)
                        ctx.lineTo(x + 36, y + 66)
                        ctx.moveTo(x + 36, y + 48)
                        ctx.lineTo(x + 22, y + 66)
                        ctx.stroke()
                    }
                }
            }
        }
    }

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        // Floating Header Pill Bar
        RowLayout {
            Layout.fillWidth: true
            Layout.margins: 12
            spacing: 10

            Button {
                width: 42
                height: 42
                text: "<"
                onClicked: bridge.closeConversation()
            }

            Rectangle {
                Layout.fillWidth: true
                height: 48
                radius: 24
                color: TelefamTheme.surface
                border.width: 1
                border.color: TelefamTheme.border

                RowLayout {
                    anchors.fill: parent
                    anchors.margins: 6
                    spacing: 10

                    Rectangle {
                        width: 36
                        height: 36
                        radius: 18
                        color: TelefamTheme.chatPurpleTint
                        clip: true
                        Image {
                            anchors.fill: parent
                            fillMode: Image.PreserveAspectCrop
                            visible: (conv.peerAvatarUrl || "").length > 0
                            source: conv.peerAvatarUrl || ""
                        }
                        Text {
                            anchors.centerIn: parent
                            visible: (conv.peerAvatarUrl || "").length === 0
                            text: (conv.visibleName || "T").charAt(0).toUpperCase()
                            color: TelefamTheme.chatPurple
                            font.bold: true
                        }
                    }

                    ColumnLayout {
                        Layout.fillWidth: true
                        spacing: 1
                        Text {
                            Layout.fillWidth: true
                            text: (conv.visibleName || "").toUpperCase()
                            font.family: TelefamTheme.fontFamily
                            font.bold: true
                            font.pixelSize: 13
                            color: TelefamTheme.textPrimary
                            elide: Text.ElideRight
                        }
                        Text {
                            text: conv.peerIsOnline ? "online" : "last seen a long time ago"
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 11
                            color: conv.peerIsOnline ? TelefamTheme.onlineGreen : TelefamTheme.textMuted
                        }
                    }
                }
            }

            Button {
                text: "Call"
                onClicked: convRoot.comingSoonRequested("Call")
            }

            Button {
                text: "\u22EE"
                onClicked: convMenu.open()
                Menu {
                    id: convMenu
                    MenuItem { text: conv.isMuted ? "Unmute" : "Mute"; onTriggered: bridge.toggleMuteActiveChat() }
                    MenuItem { text: "Disappearing messages"; onTriggered: disappearingPopup.open() }
                    MenuItem {
                        text: "Verify End-to-End Encryption"
                        onTriggered: {
                            bridge.refreshSafetyNumber()
                            verifyPopup.open()
                        }
                    }
                    MenuItem {
                        text: conv.isBlockedByViewer ? "Unblock" : "Block"
                        onTriggered: bridge.setTargetBlocked(conv.peerUserId, !conv.isBlockedByViewer)
                    }
                    MenuItem {
                        text: "Report"
                        onTriggered: convRoot.openReportRequested(conv.peerUserId)
                    }
                }
            }
        }

        // Messages Area / Empty State Card
        Item {
            Layout.fillWidth: true
            Layout.fillHeight: true

            Rectangle {
                visible: bridge.chatMessages.length === 0
                anchors.centerIn: parent
                width: 260
                height: 230
                radius: 22
                color: TelefamTheme.surface
                border.width: 1
                border.color: TelefamTheme.border

                ColumnLayout {
                    anchors.fill: parent
                    anchors.margins: 18
                    spacing: 10
                    Text {
                        Layout.alignment: Qt.AlignHCenter
                        text: "No messages here yet..."
                        font.bold: true
                        font.pixelSize: 15
                        color: TelefamTheme.textPrimary
                    }
                    Text {
                        Layout.fillWidth: true
                        horizontalAlignment: Text.AlignHCenter
                        wrapMode: Text.WordWrap
                        text: "Send a message or tap the greeting below."
                        font.pixelSize: 12
                        color: TelefamTheme.textMuted
                    }
                    Item {
                        Layout.alignment: Qt.AlignHCenter
                        width: 110
                        height: 110
                        AnimatedImage {
                            anchors.fill: parent
                            fillMode: Image.PreserveAspectFit
                            source: (bridge.greetingSticker && bridge.greetingSticker.url) ? bridge.greetingSticker.url : ""
                            playing: true
                        }
                        MouseArea {
                            anchors.fill: parent
                            onClicked: {
                                if (bridge.greetingSticker && bridge.greetingSticker.url) {
                                    bridge.sendChatMessage(
                                        bridge.greetingSticker.title || "Hi",
                                        "STICKER",
                                        bridge.greetingSticker.id || "",
                                        bridge.greetingSticker.title || "Hi",
                                        bridge.greetingSticker.url,
                                        bridge.greetingSticker.mimeType || "image/gif",
                                        false
                                    )
                                } else {
                                    convRoot.showStickerDrawer = !convRoot.showStickerDrawer
                                    bridge.loadStickerCatalog(convRoot.stickerTab, "")
                                }
                            }
                        }
                    }
                }
            }

            ListView {
                id: msgList
                visible: bridge.chatMessages.length > 0
                anchors.fill: parent
                anchors.margins: 12
                spacing: 8
                clip: true
                model: bridge.chatMessages
                onCountChanged: positionViewAtEnd()
                delegate: Item {
                    width: ListView.view.width
                    height: bubbleRow.implicitHeight
                    readonly property bool isMine: modelData.senderId === bridge.userId

                    RowLayout {
                        id: bubbleRow
                        width: parent.width
                        Item { Layout.fillWidth: isMine }

                        Rectangle {
                            width: Math.min(360, msgCol.implicitWidth + 24)
                            height: msgCol.implicitHeight + 16
                            radius: 16
                            color: isMine ? TelefamTheme.chatPurple : TelefamTheme.chatBubbleReceived

                            ColumnLayout {
                                id: msgCol
                                anchors.fill: parent
                                anchors.margins: 10
                                spacing: 4

                                AnimatedImage {
                                    visible: modelData.envelopeType === "STICKER" || modelData.envelopeType === "GIF" || modelData.envelopeType === "CLIP"
                                    Layout.preferredWidth: 130
                                    Layout.preferredHeight: 130
                                    fillMode: Image.PreserveAspectFit
                                    source: (modelData.mediaUrl || "")
                                    playing: true
                                }

                                Text {
                                    visible: modelData.envelopeType === "TEXT" || modelData.envelopeType === "VOICE"
                                    Layout.fillWidth: true
                                    wrapMode: Text.WordWrap
                                    text: modelData.viewOnceConsumed
                                        ? "Opened"
                                        : (modelData.envelopeType === "VOICE" ? "Voice message" : (modelData.plaintext || ""))
                                    color: isMine ? "white" : TelefamTheme.textPrimary
                                    font.family: TelefamTheme.fontFamily
                                    font.pixelSize: 14
                                }

                                Button {
                                    visible: !!modelData.viewOnce && !modelData.viewOnceConsumed && !isMine
                                    text: "Open View Once (1)"
                                    onClicked: bridge.consumeViewOnceMessage(conv.conversationId, modelData.id)
                                }

                                Text {
                                    Layout.alignment: Qt.AlignRight
                                    text: modelData.queued ? "\u23F1" : (modelData.isRead ? "\u2713\u2713" : "\u2713")
                                    color: isMine ? "#E9D5FF" : TelefamTheme.textMuted
                                    font.pixelSize: 10
                                }
                            }
                        }

                        Item { Layout.fillWidth: !isMine }
                    }
                }
            }
        }

        // Sticker / GIF / Clips Drawer
        Rectangle {
            visible: convRoot.showStickerDrawer
            Layout.fillWidth: true
            height: 240
            color: TelefamTheme.surface
            border.width: 1
            border.color: TelefamTheme.border

            ColumnLayout {
                anchors.fill: parent
                anchors.margins: 10
                spacing: 8

                RowLayout {
                    Layout.fillWidth: true
                    spacing: 8
                    Repeater {
                        model: ["GIFS", "STICKERS", "CLIPS"]
                        Button {
                            text: modelData === "GIFS" ? "GIFs" : (modelData === "STICKERS" ? "Stickers" : "Clips")
                            onClicked: {
                                convRoot.stickerTab = modelData
                                bridge.loadStickerCatalog(modelData, stickerSearch.text)
                            }
                        }
                    }
                    TextField {
                        id: stickerSearch
                        Layout.fillWidth: true
                        placeholderText: "Search"
                        onTextChanged: bridge.loadStickerCatalog(convRoot.stickerTab, text)
                    }
                }

                GridView {
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    cellWidth: 96
                    cellHeight: 96
                    clip: true
                    model: bridge.stickersList
                    delegate: Item {
                        width: 90
                        height: 90
                        AnimatedImage {
                            anchors.fill: parent
                            fillMode: Image.PreserveAspectFit
                            source: modelData.previewUrl || modelData.url || ""
                            playing: true
                        }
                        MouseArea {
                            anchors.fill: parent
                            onClicked: {
                                convRoot.showStickerDrawer = false
                                bridge.sendChatMessage(
                                    modelData.title || "Sticker",
                                    convRoot.stickerTab === "GIFS" ? "GIF" : (convRoot.stickerTab === "CLIPS" ? "CLIP" : "STICKER"),
                                    modelData.id || "",
                                    modelData.title || "",
                                    modelData.url || "",
                                    modelData.mimeType || "image/gif",
                                    false
                                )
                            }
                        }
                    }
                }
            }
        }

        // Blocked Read-Only Banner OR Floating Capsule Composer
        Rectangle {
            visible: !!conv.isBlockedByViewer || !!conv.hasBlockedViewer
            Layout.fillWidth: true
            Layout.margins: 12
            height: 48
            radius: 24
            color: TelefamTheme.surface
            RowLayout {
                anchors.fill: parent
                anchors.margins: 12
                Text { Layout.fillWidth: true; text: "Blocked"; color: TelefamTheme.textPrimary }
                Button {
                    visible: !!conv.isBlockedByViewer
                    text: "Unblock"
                    onClicked: bridge.setTargetBlocked(conv.peerUserId, false)
                }
            }
        }

        RowLayout {
            visible: !conv.isBlockedByViewer && !conv.hasBlockedViewer
            Layout.fillWidth: true
            Layout.margins: 12
            spacing: 8

            Rectangle {
                Layout.fillWidth: true
                height: 48
                radius: 24
                color: TelefamTheme.surface
                border.width: 1
                border.color: TelefamTheme.border

                RowLayout {
                    anchors.fill: parent
                    anchors.leftMargin: 10
                    anchors.rightMargin: 10
                    spacing: 6

                    Button {
                        text: "GIF"
                        onClicked: {
                            convRoot.showStickerDrawer = !convRoot.showStickerDrawer
                            if (convRoot.showStickerDrawer) bridge.loadStickerCatalog(convRoot.stickerTab, stickerSearch.text)
                        }
                    }

                    TextField {
                        id: msgInput
                        Layout.fillWidth: true
                        placeholderText: "Message"
                        background: Item {}
                        onAccepted: {
                            bridge.sendChatMessage(text, "TEXT", "", "", "", "", false)
                            text = ""
                        }
                    }

                    Button {
                        visible: msgInput.text.length === 0
                        text: "Gift"
                        onClicked: convRoot.comingSoonRequested("Gift")
                    }
                    Button {
                        visible: msgInput.text.length === 0
                        text: "Attach"
                        onClicked: convRoot.comingSoonRequested("Attachment")
                    }
                }
            }

            Button {
                width: 48
                height: 48
                text: "Send"
                enabled: msgInput.text.length > 0
                background: Rectangle { radius: 24; color: TelefamTheme.chatPurple }
                contentItem: Text {
                    text: parent.text
                    color: "white"
                    font.bold: true
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                }
                onClicked: {
                    bridge.sendChatMessage(msgInput.text, "TEXT", "", "", "", "", false)
                    msgInput.text = ""
                }
            }
        }
    }

    Popup {
        id: verifyPopup
        anchors.centerIn: parent
        width: 380
        height: 300
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 12
            Text { text: "Verify End-to-End Encryption"; font.bold: true; font.pixelSize: 16; color: TelefamTheme.chatPurple }
            GridLayout {
                Layout.fillWidth: true
                columns: 4
                rowSpacing: 8
                columnSpacing: 8
                Repeater {
                    model: bridge.safetyNumberBlocks
                    Text {
                        text: modelData
                        font.family: "monospace"
                        font.pixelSize: 15
                        font.bold: true
                        color: TelefamTheme.textPrimary
                    }
                }
            }
            Item { Layout.fillHeight: true }
            Button { Layout.fillWidth: true; text: "Done"; onClicked: verifyPopup.close() }
        }
    }

    Popup {
        id: disappearingPopup
        anchors.centerIn: parent
        width: 300
        height: 260
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 8
            Text { text: "Disappearing messages"; font.bold: true; font.pixelSize: 16 }
            Repeater {
                model: [
                    { l: "Off", s: 0 },
                    { l: "24 hours", s: 86400 },
                    { l: "7 days", s: 604800 },
                    { l: "30 days", s: 2592000 }
                ]
                Button {
                    Layout.fillWidth: true
                    text: modelData.l
                    onClicked: {
                        bridge.setDisappearingTtl(modelData.s)
                        disappearingPopup.close()
                    }
                }
            }
        }
    }
}
