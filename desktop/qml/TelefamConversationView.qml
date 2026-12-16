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
    property int activePinIndex: 0
    property string highlightedMessageId: ""
    property var replyTarget: null
    property var editingMessage: null
    property var selectedMenuMessage: null
    property bool showExtendedEmojis: false
    property bool showDeleteSubmenu: false
    property string pendingReplacePinMessageId: ""
    property var forwardSourceMessage: null
    property string toastMessage: ""

    readonly property var conv: bridge.activeConversation
    readonly property var primaryEmojis: ["❤️", "👍", "👎", "🔥", "🥰", "👏", "😁"]
    readonly property var extendedEmojis: ["😂", "😮", "😢", "🙏", "🎉", "💯", "👀", "🤔", "⚡", "💜"]

    function showBannerToast(msg) {
        toastMessage = msg
        toastTimer.restart()
    }

    function findMessageById(mid) {
        if (!mid) return null
        var list = bridge.chatMessages || []
        for (var i = 0; i < list.length; ++i) {
            if (list[i].id === mid) return list[i]
        }
        return null
    }

    function jumpToMessage(mid) {
        var list = bridge.chatMessages || []
        for (var i = 0; i < list.length; ++i) {
            if (list[i].id === mid) {
                msgList.positionViewAtIndex(i, ListView.Center)
                highlightedMessageId = mid
                highlightTimer.restart()
                return
            }
        }
    }

    function groupReactions(list) {
        var map = {}
        var keys = []
        for (var i = 0; i < (list || []).length; ++i) {
            var r = list[i]
            if (!map[r.emoji]) {
                map[r.emoji] = { emoji: r.emoji, count: 0, mine: false }
                keys.push(r.emoji)
            }
            map[r.emoji].count += 1
            if (r.userId === bridge.userId) map[r.emoji].mine = true
        }
        var out = []
        for (var k = 0; k < keys.length; ++k) out.push(map[keys[k]])
        return out
    }

    Timer {
        id: highlightTimer
        interval: 1500
        onTriggered: convRoot.highlightedMessageId = ""
    }

    Timer {
        id: toastTimer
        interval: 2200
        onTriggered: convRoot.toastMessage = ""
    }

    Connections {
        target: bridge
        function onPinLimitReached(messageId) {
            convRoot.pendingReplacePinMessageId = messageId
            replacePinPopup.open()
        }
    }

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

        // Pinned Messages Banner (cycles up to 3 pins)
        Rectangle {
            visible: (bridge.pinnedMessages || []).length > 0
            Layout.fillWidth: true
            Layout.leftMargin: 12
            Layout.rightMargin: 12
            Layout.bottomMargin: 6
            height: 46
            radius: 14
            color: TelefamTheme.surface
            border.width: 1
            border.color: TelefamTheme.border

            readonly property var pins: bridge.pinnedMessages || []
            readonly property int safeIdx: pins.length > 0 ? Math.min(convRoot.activePinIndex, pins.length - 1) : 0
            readonly property var activePin: pins.length > 0 ? pins[safeIdx] : ({})

            RowLayout {
                anchors.fill: parent
                anchors.leftMargin: 10
                anchors.rightMargin: 8
                spacing: 8

                Rectangle {
                    width: 3
                    height: 26
                    radius: 2
                    color: TelefamTheme.chatPurple
                }

                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 1
                    MouseArea {
                        Layout.fillWidth: true
                        Layout.fillHeight: true
                        onClicked: {
                            var total = (bridge.pinnedMessages || []).length
                            if (total === 0) return
                            var idx = Math.min(convRoot.activePinIndex, total - 1)
                            var mid = bridge.pinnedMessages[idx].messageId
                            convRoot.activePinIndex = (idx + 1) % total
                            convRoot.jumpToMessage(mid)
                        }
                        ColumnLayout {
                            anchors.fill: parent
                            spacing: 1
                            RowLayout {
                                spacing: 6
                                Text {
                                    text: "Pinned"
                                    font.bold: true
                                    font.pixelSize: 11
                                    color: TelefamTheme.chatPurple
                                }
                                Text {
                                    visible: (bridge.pinnedMessages || []).length > 1
                                    text: (parent.parent.parent.parent.safeIdx + 1) + "/" + (bridge.pinnedMessages || []).length
                                    font.pixelSize: 11
                                    color: TelefamTheme.textMuted
                                }
                            }
                            Text {
                                Layout.fillWidth: true
                                text: parent.parent.parent.parent.activePin.previewText || ""
                                font.pixelSize: 12
                                color: TelefamTheme.textPrimary
                                elide: Text.ElideRight
                            }
                        }
                    }
                }

                Button {
                    text: "X"
                    width: 30
                    height: 30
                    onClicked: {
                        var pins = bridge.pinnedMessages || []
                        if (pins.length > 0) {
                            var idx = Math.min(convRoot.activePinIndex, pins.length - 1)
                            bridge.unpinChatMessage(conv.conversationId, pins[idx].messageId)
                            convRoot.activePinIndex = 0
                        }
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
                    id: msgDelegate
                    width: ListView.view.width
                    height: bubbleOuterCol.implicitHeight
                    readonly property bool isMine: modelData.senderId === bridge.userId
                    readonly property bool isVaporizing: (bridge.vaporizingMessageIds || []).indexOf(modelData.id) >= 0
                    readonly property var replyOrig: convRoot.findMessageById(modelData.replyToMessageId)
                    readonly property var groupedReacts: convRoot.groupReactions(modelData.reactions)

                    ColumnLayout {
                        id: bubbleOuterCol
                        width: parent.width
                        spacing: 3
                        opacity: msgDelegate.isVaporizing ? 0.0 : 1.0
                        Behavior on opacity { NumberAnimation { duration: 280 } }

                        RowLayout {
                            id: bubbleRow
                            Layout.fillWidth: true
                            Item { Layout.fillWidth: isMine }

                            Rectangle {
                                width: Math.min(360, msgCol.implicitWidth + 24)
                                height: msgCol.implicitHeight + 16
                                radius: 16
                                color: isMine ? TelefamTheme.chatPurple : TelefamTheme.chatBubbleReceived
                                border.width: convRoot.highlightedMessageId === modelData.id ? 2 : 0
                                border.color: isMine ? "white" : TelefamTheme.chatPurple

                                MouseArea {
                                    anchors.fill: parent
                                    acceptedButtons: Qt.LeftButton | Qt.RightButton
                                    onPressAndHold: {
                                        convRoot.selectedMenuMessage = modelData
                                        convRoot.showExtendedEmojis = false
                                        convRoot.showDeleteSubmenu = false
                                    }
                                    onClicked: function(mouse) {
                                        if (mouse.button === Qt.RightButton) {
                                            convRoot.selectedMenuMessage = modelData
                                            convRoot.showExtendedEmojis = false
                                            convRoot.showDeleteSubmenu = false
                                        }
                                    }
                                }

                                ColumnLayout {
                                    id: msgCol
                                    anchors.fill: parent
                                    anchors.margins: 10
                                    spacing: 4

                                    Text {
                                        visible: (modelData.forwardedFromName || "").length > 0
                                        text: "Forwarded from " + (modelData.forwardedFromName || "")
                                        font.pixelSize: 10.5
                                        font.bold: true
                                        color: isMine ? "#E9D5FF" : TelefamTheme.chatPurple
                                    }

                                    Rectangle {
                                        visible: (modelData.replyToMessageId || "").length > 0
                                        Layout.fillWidth: true
                                        implicitHeight: replyInner.implicitHeight + 8
                                        radius: 8
                                        color: isMine ? "rgba(255,255,255,0.16)" : "rgba(124,58,237,0.10)"

                                        RowLayout {
                                            id: replyInner
                                            anchors.fill: parent
                                            anchors.margins: 5
                                            spacing: 6
                                            Rectangle {
                                                width: 2.5
                                                height: 22
                                                color: isMine ? "white" : TelefamTheme.chatPurple
                                            }
                                            ColumnLayout {
                                                Layout.fillWidth: true
                                                spacing: 1
                                                Text {
                                                    text: msgDelegate.replyOrig ? (msgDelegate.replyOrig.senderId === bridge.userId ? "You" : (conv.visibleName || "")) : (conv.visibleName || "")
                                                    font.bold: true
                                                    font.pixelSize: 11
                                                    color: isMine ? "white" : TelefamTheme.chatPurple
                                                }
                                                Text {
                                                    Layout.fillWidth: true
                                                    text: msgDelegate.replyOrig ? (msgDelegate.replyOrig.plaintext || msgDelegate.replyOrig.stickerTitle || "Message") : (modelData.replyToMessageId || "")
                                                    font.pixelSize: 11
                                                    elide: Text.ElideRight
                                                    color: isMine ? "#E9D5FF" : TelefamTheme.textMuted
                                                }
                                            }
                                        }
                                        MouseArea {
                                            anchors.fill: parent
                                            onClicked: convRoot.jumpToMessage(modelData.replyToMessageId)
                                        }
                                    }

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

                                    RowLayout {
                                        Layout.alignment: Qt.AlignRight
                                        spacing: 4
                                        Text {
                                            visible: !!modelData.isPinned
                                            text: "Pin"
                                            color: isMine ? "#E9D5FF" : TelefamTheme.textMuted
                                            font.pixelSize: 10
                                        }
                                        Text {
                                            visible: (modelData.editedAtEpochMs || 0) > 0
                                            text: "edited"
                                            color: isMine ? "#E9D5FF" : TelefamTheme.textMuted
                                            font.pixelSize: 10
                                        }
                                        Text {
                                            text: modelData.queued ? "\u23F1" : (modelData.isRead ? "\u2713\u2713" : "\u2713")
                                            color: isMine ? "#E9D5FF" : TelefamTheme.textMuted
                                            font.pixelSize: 10
                                        }
                                    }
                                }
                            }

                            Item { Layout.fillWidth: !isMine }
                        }

                        // Reactions Strip
                        RowLayout {
                            visible: msgDelegate.groupedReacts.length > 0
                            Layout.fillWidth: true
                            Item { Layout.fillWidth: isMine }
                            Flow {
                                spacing: 4
                                Repeater {
                                    model: msgDelegate.groupedReacts
                                    delegate: Rectangle {
                                        height: 24
                                        width: reactChipRow.implicitWidth + 12
                                        radius: 12
                                        color: modelData.mine ? TelefamTheme.chatPurpleTint : TelefamTheme.surface
                                        border.width: 1
                                        border.color: modelData.mine ? TelefamTheme.chatPurple : TelefamTheme.border
                                        RowLayout {
                                            id: reactChipRow
                                            anchors.centerIn: parent
                                            spacing: 3
                                            Text { text: modelData.emoji; font.pixelSize: 12 }
                                            Text {
                                                visible: modelData.count > 1
                                                text: String(modelData.count)
                                                font.pixelSize: 11
                                                font.bold: true
                                                color: modelData.mine ? TelefamTheme.chatPurple : TelefamTheme.textPrimary
                                            }
                                        }
                                        MouseArea {
                                            anchors.fill: parent
                                            onClicked: bridge.reactToMessage(conv.conversationId, msgDelegate.modelData.id, modelData.emoji)
                                        }
                                    }
                                }
                            }
                            Item { Layout.fillWidth: !isMine }
                        }
                    }

                    // Particle Vaporize Canvas on Delete for Everyone
                    Canvas {
                        id: vaporCanvas
                        anchors.fill: parent
                        visible: msgDelegate.isVaporizing
                        property real animProgress: 0.0
                        onVisibleChanged: {
                            if (visible) {
                                animProgress = 0.0
                                vaporAnim.restart()
                            }
                        }
                        onAnimProgressChanged: requestPaint()
                        NumberAnimation on animProgress {
                            id: vaporAnim
                            from: 0.0
                            to: 1.0
                            duration: 650
                            running: false
                        }
                        onPaint: {
                            var ctx = getContext("2d")
                            ctx.clearRect(0, 0, width, height)
                            var p = animProgress
                            var startX = msgDelegate.isMine ? (width * 0.3) : 0
                            var spanW = width * 0.7
                            for (var i = 0; i < 120; ++i) {
                                var fx = ((i * 73) % 100) / 100.0
                                var fy = ((i * 41) % 100) / 100.0
                                var angle = ((i * 19) % 360) * Math.PI / 180.0
                                var speed = 18 + ((i * 31) % 45)
                                var ox = startX + fx * spanW
                                var oy = fy * height
                                var dx = Math.cos(angle) * speed * p
                                var dy = (Math.sin(angle) * speed - 18) * p + (p * p * 16)
                                ctx.fillStyle = (i % 2 === 0) ? "rgba(124,58,237," + (1.0 - p) + ")" : "rgba(220,220,235," + (1.0 - p) + ")"
                                ctx.beginPath()
                                ctx.arc(ox + dx, oy + dy, 2.2 * (1.0 - p * 0.45), 0, Math.PI * 2)
                                ctx.fill()
                            }
                        }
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
                                var repId = convRoot.replyTarget ? convRoot.replyTarget.id : ""
                                convRoot.replyTarget = null
                                bridge.sendChatMessage(
                                    modelData.title || "Sticker",
                                    convRoot.stickerTab === "GIFS" ? "GIF" : (convRoot.stickerTab === "CLIPS" ? "CLIP" : "STICKER"),
                                    modelData.id || "",
                                    modelData.title || "",
                                    modelData.url || "",
                                    modelData.mimeType || "image/gif",
                                    false,
                                    repId,
                                    ""
                                )
                            }
                        }
                    }
                }
            }
        }

        // Reply / Edit Context Bar
        Rectangle {
            visible: convRoot.replyTarget !== null || convRoot.editingMessage !== null
            Layout.fillWidth: true
            Layout.leftMargin: 12
            Layout.rightMargin: 12
            Layout.topMargin: 4
            height: 44
            radius: 14
            color: TelefamTheme.surface
            border.width: 1
            border.color: TelefamTheme.chatPurple

            RowLayout {
                anchors.fill: parent
                anchors.leftMargin: 10
                anchors.rightMargin: 8
                spacing: 8
                Rectangle { width: 2.5; height: 24; color: TelefamTheme.chatPurple }
                ColumnLayout {
                    Layout.fillWidth: true
                    spacing: 1
                    Text {
                        text: convRoot.editingMessage ? "Edit" : ((convRoot.replyTarget && convRoot.replyTarget.senderId === bridge.userId) ? "You" : (conv.visibleName || ""))
                        font.bold: true
                        font.pixelSize: 11
                        color: TelefamTheme.chatPurple
                    }
                    Text {
                        Layout.fillWidth: true
                        text: convRoot.editingMessage ? (convRoot.editingMessage.plaintext || "") : (convRoot.replyTarget ? (convRoot.replyTarget.plaintext || convRoot.replyTarget.stickerTitle || "Message") : "")
                        font.pixelSize: 11.5
                        color: TelefamTheme.textMuted
                        elide: Text.ElideRight
                    }
                }
                Button {
                    text: "X"
                    width: 28
                    height: 28
                    onClicked: {
                        convRoot.replyTarget = null
                        if (convRoot.editingMessage) {
                            convRoot.editingMessage = null
                            msgInput.text = ""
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
                        visible: convRoot.editingMessage === null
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
                        onAccepted: convRoot.submitComposer()
                    }

                    Button {
                        visible: msgInput.text.length === 0 && convRoot.editingMessage === null
                        text: "Gift"
                        onClicked: convRoot.comingSoonRequested("Gift")
                    }
                    Button {
                        visible: msgInput.text.length === 0 && convRoot.editingMessage === null
                        text: "Attach"
                        onClicked: convRoot.comingSoonRequested("Attachment")
                    }
                }
            }

            Button {
                width: 48
                height: 48
                text: convRoot.editingMessage !== null ? "Save" : "Send"
                enabled: msgInput.text.length > 0
                background: Rectangle { radius: 24; color: TelefamTheme.chatPurple }
                contentItem: Text {
                    text: parent.text
                    color: "white"
                    font.bold: true
                    horizontalAlignment: Text.AlignHCenter
                    verticalAlignment: Text.AlignVCenter
                }
                onClicked: convRoot.submitComposer()
            }
        }
    }

    function submitComposer() {
        var txt = msgInput.text.trim()
        if (txt.length === 0) return
        if (convRoot.editingMessage) {
            bridge.editChatMessage(conv.conversationId, convRoot.editingMessage.id, txt)
            convRoot.editingMessage = null
            msgInput.text = ""
            return
        }
        var repId = convRoot.replyTarget ? convRoot.replyTarget.id : ""
        convRoot.replyTarget = null
        bridge.sendChatMessage(txt, "TEXT", "", "", "", "", false, repId, "")
        msgInput.text = ""
    }

    // Toast Feedback Pill
    Rectangle {
        visible: convRoot.toastMessage.length > 0
        anchors.horizontalCenter: parent.horizontalCenter
        anchors.bottom: parent.bottom
        anchors.bottomMargin: 76
        height: 36
        width: toastLbl.implicitWidth + 28
        radius: 18
        color: TelefamTheme.chatPurple
        Text {
            id: toastLbl
            anchors.centerIn: parent
            text: convRoot.toastMessage
            color: "white"
            font.bold: true
            font.pixelSize: 12.5
        }
    }

    // Long-press Reaction Pill & Action Menu Overlay
    Rectangle {
        id: msgMenuOverlay
        visible: convRoot.selectedMenuMessage !== null
        anchors.fill: parent
        color: "rgba(0,0,0,0.56)"
        z: 50

        readonly property var sel: convRoot.selectedMenuMessage || ({})
        readonly property bool isMine: sel.senderId === bridge.userId
        readonly property bool isText: sel.envelopeType === "TEXT" && (sel.plaintext || "").trim().length > 0

        MouseArea {
            anchors.fill: parent
            onClicked: convRoot.selectedMenuMessage = null
        }

        ColumnLayout {
            anchors.centerIn: parent
            spacing: 10

            // Reaction Pill
            Rectangle {
                radius: 22
                color: TelefamTheme.surface
                border.width: 1
                border.color: TelefamTheme.border
                implicitWidth: reactPillCol.implicitWidth + 16
                implicitHeight: reactPillCol.implicitHeight + 12

                ColumnLayout {
                    id: reactPillCol
                    anchors.centerIn: parent
                    spacing: 6
                    RowLayout {
                        spacing: 4
                        Repeater {
                            model: convRoot.primaryEmojis
                            Button {
                                text: modelData
                                width: 34; height: 34
                                onClicked: {
                                    bridge.reactToMessage(conv.conversationId, convRoot.selectedMenuMessage.id, modelData)
                                    convRoot.selectedMenuMessage = null
                                }
                            }
                        }
                        Button {
                            text: convRoot.showExtendedEmojis ? "^" : "+"
                            width: 30; height: 30
                            onClicked: convRoot.showExtendedEmojis = !convRoot.showExtendedEmojis
                        }
                    }
                    GridLayout {
                        visible: convRoot.showExtendedEmojis
                        columns: 5
                        rowSpacing: 4
                        columnSpacing: 4
                        Repeater {
                            model: convRoot.extendedEmojis
                            Button {
                                text: modelData
                                width: 34; height: 34
                                onClicked: {
                                    bridge.reactToMessage(conv.conversationId, convRoot.selectedMenuMessage.id, modelData)
                                    convRoot.selectedMenuMessage = null
                                }
                            }
                        }
                    }
                }
            }

            // Action Menu
            Rectangle {
                width: 226
                implicitHeight: actionCol.implicitHeight + 10
                radius: 16
                color: TelefamTheme.surface
                border.width: 1
                border.color: TelefamTheme.border

                ColumnLayout {
                    id: actionCol
                    anchors.fill: parent
                    anchors.margins: 5
                    spacing: 2

                    Button {
                        Layout.fillWidth: true
                        text: "Reply"
                        onClicked: {
                            convRoot.editingMessage = null
                            convRoot.replyTarget = convRoot.selectedMenuMessage
                            convRoot.selectedMenuMessage = null
                        }
                    }
                    Button {
                        visible: msgMenuOverlay.isText
                        Layout.fillWidth: true
                        text: "Copy"
                        onClicked: {
                            bridge.copyToClipboard(convRoot.selectedMenuMessage.plaintext || "")
                            convRoot.selectedMenuMessage = null
                            convRoot.showBannerToast("Copied")
                        }
                    }
                    Button {
                        visible: !msgMenuOverlay.sel.viewOnce
                        Layout.fillWidth: true
                        text: "Forward"
                        onClicked: {
                            convRoot.forwardSourceMessage = convRoot.selectedMenuMessage
                            convRoot.selectedMenuMessage = null
                            if ((bridge.contactsList || []).length === 0) {
                                bridge.loadContacts(false, "ALL", "", "", "DEFAULT", 0, 30)
                            }
                            forwardPopup.open()
                        }
                    }
                    Button {
                        Layout.fillWidth: true
                        text: msgMenuOverlay.sel.isPinned ? "Unpin" : "Pin"
                        onClicked: {
                            var sel = convRoot.selectedMenuMessage
                            convRoot.selectedMenuMessage = null
                            if (sel.isPinned) {
                                bridge.unpinChatMessage(conv.conversationId, sel.id)
                            } else {
                                bridge.pinChatMessage(conv.conversationId, sel.id, false)
                            }
                        }
                    }
                    Button {
                        visible: msgMenuOverlay.isMine && msgMenuOverlay.isText
                        Layout.fillWidth: true
                        text: "Edit"
                        onClicked: {
                            convRoot.replyTarget = null
                            convRoot.editingMessage = convRoot.selectedMenuMessage
                            msgInput.text = convRoot.selectedMenuMessage.plaintext || ""
                            convRoot.selectedMenuMessage = null
                        }
                    }
                    Button {
                        visible: msgMenuOverlay.isText
                        Layout.fillWidth: true
                        text: "Translate"
                        onClicked: {
                            bridge.checkOnDeviceTranslationStatus(convRoot.selectedMenuMessage.plaintext || "")
                            convRoot.selectedMenuMessage = null
                            convRoot.showBannerToast("Translation unavailable offline")
                        }
                    }
                    Button {
                        Layout.fillWidth: true
                        text: "Delete"
                        onClicked: convRoot.showDeleteSubmenu = !convRoot.showDeleteSubmenu
                    }
                    Button {
                        visible: convRoot.showDeleteSubmenu
                        Layout.fillWidth: true
                        text: "Delete for me"
                        onClicked: {
                            var mid = convRoot.selectedMenuMessage.id
                            convRoot.selectedMenuMessage = null
                            bridge.deleteChatMessage(conv.conversationId, mid, "me")
                        }
                    }
                    Button {
                        visible: convRoot.showDeleteSubmenu && msgMenuOverlay.isMine
                        Layout.fillWidth: true
                        text: "Delete for everyone"
                        onClicked: {
                            var mid = convRoot.selectedMenuMessage.id
                            convRoot.selectedMenuMessage = null
                            bridge.deleteChatMessage(conv.conversationId, mid, "everyone")
                        }
                    }
                }
            }
        }
    }

    Popup {
        id: replacePinPopup
        anchors.centerIn: parent
        width: 300
        height: 150
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 12
            Text { text: "Pin limit reached (3/3)"; font.bold: true; font.pixelSize: 15; color: TelefamTheme.textPrimary }
            RowLayout {
                Layout.fillWidth: true
                Button { Layout.fillWidth: true; text: "Cancel"; onClicked: replacePinPopup.close() }
                Button {
                    Layout.fillWidth: true
                    text: "Replace oldest"
                    onClicked: {
                        bridge.pinChatMessage(conv.conversationId, convRoot.pendingReplacePinMessageId, true)
                        replacePinPopup.close()
                    }
                }
            }
        }
    }

    Popup {
        id: forwardPopup
        anchors.centerIn: parent
        width: 360
        height: 460
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 8
            Text { text: "Forward"; font.bold: true; font.pixelSize: 16; color: TelefamTheme.chatPurple }
            Text { text: "Chats"; font.bold: true; font.pixelSize: 12; color: TelefamTheme.chatPurple }
            ListView {
                Layout.fillWidth: true
                Layout.fillHeight: true
                clip: true
                model: bridge.chatsList
                delegate: Button {
                    width: ListView.view.width
                    text: (modelData.visibleName || "") + " (@" + (modelData.peerUsername || "") + ")"
                    onClicked: {
                        bridge.forwardChatMessage(modelData.conversationId, modelData.peerUserId, convRoot.forwardSourceMessage)
                        forwardPopup.close()
                    }
                }
            }
            Text { text: "Contacts"; font.bold: true; font.pixelSize: 12; color: TelefamTheme.chatPurple }
            ListView {
                Layout.fillWidth: true
                Layout.fillHeight: true
                clip: true
                model: bridge.contactsList
                delegate: Button {
                    width: ListView.view.width
                    text: ((modelData.customNickname || "").length > 0 ? modelData.customNickname : (modelData.displayName || "")) + " (@" + (modelData.username || "") + ")"
                    onClicked: {
                        bridge.forwardChatMessageToUser(modelData.id, convRoot.forwardSourceMessage)
                        forwardPopup.close()
                    }
                }
            }
            Button { Layout.fillWidth: true; text: "Cancel"; onClicked: forwardPopup.close() }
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
