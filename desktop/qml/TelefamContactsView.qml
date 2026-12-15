import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: contactsRoot
    required property var bridge
    signal backRequested()
    signal comingSoonRequested(string title)
    signal openUserProfileRequested(string userId)

    property string activeTab: "ALL"
    property string sortMode: "DEFAULT"
    property string searchQuery: ""
    property string countryFilter: ""
    property bool mutualOnly: false

    Component.onCompleted: {
        bridge.loadContacts(false, activeTab, searchQuery, countryFilter, sortMode, 0, 20)
    }

    Timer {
        id: searchDebounce
        interval: 280
        repeat: false
        onTriggered: {
            bridge.loadContacts(contactsRoot.searchQuery.length > 0, contactsRoot.activeTab, contactsRoot.searchQuery, contactsRoot.countryFilter, contactsRoot.sortMode, 0, 20)
        }
    }

    function filteredContacts() {
        var raw = bridge.contactsList
        var q = contactsRoot.searchQuery.trim().toLowerCase()
        var out = []
        for (var i = 0; i < raw.length; i++) {
            var c = raw[i]
            if (contactsRoot.activeTab === "FOLLOWERS" && !c.followsMe) continue
            if (contactsRoot.activeTab === "FOLLOWING" && !c.iFollow) continue
            if (contactsRoot.mutualOnly && !c.isFriend && !c.followsMe && c.mutualCount === 0) continue
            if (contactsRoot.countryFilter.length > 0 && (c.countryIso || "").toUpperCase() !== contactsRoot.countryFilter.toUpperCase()) continue
            if (q.length > 0) {
                var hay = ((c.customNickname || "") + " " + (c.displayName || "") + " " + (c.username || "") + " " + (c.countryIso || "")).toLowerCase()
                if (hay.indexOf(q) === -1) continue
            }
            out.push(c)
        }
        return out
    }

    readonly property var visibleContacts: filteredContacts()

    ColumnLayout {
        anchors.fill: parent
        spacing: 10

        // Top Bar
        RowLayout {
            Layout.fillWidth: true
            Layout.topMargin: 14
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            spacing: 10

            Button {
                flat: true
                text: "< Back"
                onClicked: {
                    if (contactsRoot.searchQuery.length > 0 || contactsRoot.countryFilter.length > 0 || contactsRoot.mutualOnly || contactsRoot.activeTab !== "ALL") {
                        contactsRoot.activeTab = "ALL"
                        contactsRoot.searchQuery = ""
                        searchField.text = ""
                        contactsRoot.countryFilter = ""
                        contactsRoot.mutualOnly = false
                        bridge.loadContacts(false, "ALL", "", "", contactsRoot.sortMode, 0, 20)
                    } else {
                        contactsRoot.backRequested()
                    }
                }
            }

            Text {
                text: "Contacts"
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 21
                font.bold: true
                color: TelefamTheme.textPrimary
            }

            Item { Layout.fillWidth: true }

            Button {
                text: "Refresh"
                enabled: !bridge.contactsRefreshing
                onClicked: bridge.loadContacts(true, contactsRoot.activeTab, contactsRoot.searchQuery, contactsRoot.countryFilter, contactsRoot.sortMode, 0, 20)
            }
        }

        // Category Cards Strip
        ScrollView {
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            Layout.preferredHeight: 74
            ScrollBar.vertical.policy: ScrollBar.AlwaysOff

            Row {
                spacing: 10
                Repeater {
                    model: [
                        { id: "ALL", title: "All", soon: false },
                        { id: "FOLLOWERS", title: "Followers", soon: false },
                        { id: "FOLLOWING", title: "Following", soon: false },
                        { id: "GROUPS", title: "Groups", soon: true },
                        { id: "CHANNELS", title: "Channels", soon: true }
                    ]
                    delegate: Rectangle {
                        width: 102
                        height: 64
                        radius: 14
                        property bool selected: !modelData.soon && contactsRoot.activeTab === modelData.id
                        color: selected ? TelefamTheme.crimson : TelefamTheme.surface
                        border.width: selected ? 0 : 1
                        border.color: TelefamTheme.border

                        ColumnLayout {
                            anchors.centerIn: parent
                            spacing: 4
                            Text {
                                Layout.alignment: Qt.AlignHCenter
                                text: modelData.soon ? "Coming Soon" : ""
                                visible: modelData.soon
                                font.family: TelefamTheme.fontFamily
                                font.pixelSize: 9
                                font.bold: true
                                color: TelefamTheme.crimson
                            }
                            Text {
                                Layout.alignment: Qt.AlignHCenter
                                text: modelData.title
                                font.family: TelefamTheme.fontFamily
                                font.pixelSize: 13
                                font.bold: selected
                                color: selected ? "white" : TelefamTheme.textPrimary
                            }
                        }

                        MouseArea {
                            anchors.fill: parent
                            cursorShape: Qt.PointingHandCursor
                            onClicked: {
                                if (modelData.soon) {
                                    contactsRoot.comingSoonRequested(modelData.title)
                                } else {
                                    contactsRoot.activeTab = modelData.id
                                    bridge.loadContacts(modelData.id !== "ALL", contactsRoot.activeTab, contactsRoot.searchQuery, contactsRoot.countryFilter, contactsRoot.sortMode, 0, 20)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Search + Filter
        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 16
            spacing: 10

            TextField {
                id: searchField
                Layout.fillWidth: true
                height: 44
                placeholderText: "Search users, groups or channels..."
                onTextChanged: {
                    contactsRoot.searchQuery = text
                    searchDebounce.restart()
                }
            }

            Button {
                text: (contactsRoot.countryFilter.length > 0 || contactsRoot.mutualOnly) ? "Filter *" : "Filter"
                onClicked: filterDialog.open()
            }
        }

        // Discover People + Sort By
        RowLayout {
            Layout.fillWidth: true
            Layout.leftMargin: 16
            Layout.rightMargin: 16

            Text {
                text: contactsRoot.activeTab === "FOLLOWERS" ? "Followers" : (contactsRoot.activeTab === "FOLLOWING" ? "Following" : "Discover People")
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 19
                font.bold: true
                color: TelefamTheme.textPrimary
            }

            Item { Layout.fillWidth: true }

            ComboBox {
                model: ["Default", "Name", "Country", "Mutual"]
                onActivated: function(idx) {
                    var modes = ["DEFAULT", "NAME", "COUNTRY", "MUTUAL"]
                    contactsRoot.sortMode = modes[idx]
                    bridge.loadContacts(contactsRoot.sortMode !== "DEFAULT", contactsRoot.activeTab, contactsRoot.searchQuery, contactsRoot.countryFilter, contactsRoot.sortMode, 0, 20)
                }
            }
        }

        // Error / Offline Banner
        Rectangle {
            visible: bridge.contactsErrorText.length > 0 && contactsRoot.visibleContacts.length > 0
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
                Text {
                    Layout.fillWidth: true
                    text: bridge.contactsErrorText
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 13
                    color: TelefamTheme.textPrimary
                }
                Button {
                    text: bridge.contactsOffline ? "Retry" : "Dismiss"
                    flat: true
                    onClicked: {
                        if (bridge.contactsOffline) {
                            bridge.loadContacts(true, contactsRoot.activeTab, contactsRoot.searchQuery, contactsRoot.countryFilter, contactsRoot.sortMode, 0, 20)
                        } else {
                            bridge.clearContactsError()
                        }
                    }
                }
            }
        }

        // Main Content (Skeleton / Empty / Real Users List — zero profile navigation on row tap)
        Item {
            Layout.fillWidth: true
            Layout.fillHeight: true

            // Skeleton Loading
            ColumnLayout {
                anchors.fill: parent
                anchors.margins: 16
                spacing: 12
                visible: bridge.contactsLoading && contactsRoot.visibleContacts.length === 0

                Repeater {
                    model: 6
                    RowLayout {
                        Layout.fillWidth: true
                        spacing: 12
                        Rectangle { width: 48; height: 48; radius: 24; color: TelefamTheme.surface }
                        ColumnLayout {
                            Layout.fillWidth: true
                            spacing: 6
                            Rectangle { width: 160; height: 14; radius: 6; color: TelefamTheme.surface }
                            Rectangle { width: 100; height: 11; radius: 5; color: TelefamTheme.surface }
                        }
                        Rectangle { width: 96; height: 36; radius: 10; color: TelefamTheme.surface }
                    }
                }
                Item { Layout.fillHeight: true }
            }

            // Offline / Empty
            ColumnLayout {
                anchors.centerIn: parent
                spacing: 10
                visible: !bridge.contactsLoading && contactsRoot.visibleContacts.length === 0

                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: bridge.contactsErrorText.length > 0 ? bridge.contactsErrorText : "No users found"
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 16
                    font.bold: true
                    color: TelefamTheme.textPrimary
                }
                Button {
                    Layout.alignment: Qt.AlignHCenter
                    text: "Retry"
                    onClicked: bridge.loadContacts(true, contactsRoot.activeTab, contactsRoot.searchQuery, contactsRoot.countryFilter, contactsRoot.sortMode, 0, 20)
                }
            }

            // Registered Users List
            ListView {
                anchors.fill: parent
                anchors.leftMargin: 16
                anchors.rightMargin: 16
                visible: contactsRoot.visibleContacts.length > 0
                spacing: 10
                clip: true
                model: contactsRoot.visibleContacts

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
                            onClicked: contactsRoot.openUserProfileRequested(modelData.id)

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
                                bridge.toggleFollowContact(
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
                    height: bridge.contactsHasMore ? 52 : 12
                    Button {
                        anchors.centerIn: parent
                        visible: bridge.contactsHasMore
                        text: "Load More"
                        onClicked: bridge.loadContacts(true, contactsRoot.activeTab, contactsRoot.searchQuery, contactsRoot.countryFilter, contactsRoot.sortMode, bridge.contactsNextOffset, 20)
                    }
                }
            }
        }
    }

    Popup {
        id: filterDialog
        anchors.centerIn: parent
        width: 340
        height: 240
        modal: true
        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 12
            Text { text: "Filter"; font.family: TelefamTheme.fontFamily; font.pixelSize: 17; font.bold: true }
            CheckBox {
                id: mutualCheck
                checked: contactsRoot.mutualOnly
                text: "Friends & Followers"
            }
            TextField {
                id: countryField
                Layout.fillWidth: true
                text: contactsRoot.countryFilter
                placeholderText: "Country ISO (e.g. KE, US)"
            }
            RowLayout {
                Layout.fillWidth: true
                Button {
                    text: "Reset"
                    flat: true
                    onClicked: {
                        contactsRoot.countryFilter = ""
                        contactsRoot.mutualOnly = false
                        countryField.text = ""
                        mutualCheck.checked = false
                        filterDialog.close()
                        bridge.loadContacts(false, contactsRoot.activeTab, contactsRoot.searchQuery, "", contactsRoot.sortMode, 0, 20)
                    }
                }
                Item { Layout.fillWidth: true }
                Button {
                    text: "Apply"
                    onClicked: {
                        contactsRoot.countryFilter = countryField.text.trim().toUpperCase().slice(0, 2)
                        contactsRoot.mutualOnly = mutualCheck.checked
                        filterDialog.close()
                        bridge.loadContacts(true, contactsRoot.activeTab, contactsRoot.searchQuery, contactsRoot.countryFilter, contactsRoot.sortMode, 0, 20)
                    }
                }
            }
        }
    }
}
