import QtQuick
import QtQuick.Controls
import QtQuick.Layouts
import QtQuick.Dialogs

Item {
    id: profileRoot
    required property var bridge
    signal comingSoonRequested(string title)
    signal phoneStepUpRequested()
    signal openConnectionsRequested(string kind)

    Component.onCompleted: bridge.refreshOwnerProfile()

    property int activeBgIndex: 0
    property int selectedSubTab: 0
    property string pendingFileUrl: ""
    property bool pendingIsAvatar: true
    property int pendingBgSlot: 0

    Timer {
        id: crossfadeTimer
        interval: 5000
        repeat: true
        running: bridge.backgroundSources.length > 1
        onTriggered: {
            if (bridge.backgroundSources.length > 0) {
                profileRoot.activeBgIndex = (profileRoot.activeBgIndex + 1) % bridge.backgroundSources.length
            }
        }
    }

    FileDialog {
        id: imagePickerDialog
        nameFilters: ["Images (*.jpg *.jpeg *.png *.webp)"]
        onAccepted: {
            profileRoot.pendingFileUrl = selectedFile.toString()
            cropScaleSlider.value = 1.0
            cropDialog.open()
        }
    }

    ScrollView {
        anchors.fill: parent
        contentWidth: availableWidth

        ColumnLayout {
            width: Math.min(parent.width, 840)
            anchors.horizontalCenter: parent.horizontalCenter
            spacing: 12

            // Cover banner with 5s crossfade & overlapping avatar + Edit/Settings pills
            Item {
                Layout.fillWidth: true
                height: 256

                Item {
                    id: coverBox
                    width: parent.width
                    height: 205
                    clip: true

                    TelefamLiveMotionCover {
                        anchors.fill: parent
                        visible: bridge.backgroundSources.length === 0
                    }

                    Image {
                        anchors.fill: parent
                        fillMode: Image.PreserveAspectCrop
                        visible: bridge.backgroundSources.length > 0
                        source: bridge.backgroundSources.length > 0
                            ? bridge.backgroundSources[profileRoot.activeBgIndex % bridge.backgroundSources.length]
                            : ""
                    }

                    // Top crimson wave accent bar
                    Rectangle {
                        width: parent.width
                        height: 16
                        color: TelefamTheme.crimson
                        opacity: 0.9
                    }

                    // Slide indicators
                    Row {
                        anchors.horizontalCenter: parent.horizontalCenter
                        anchors.bottom: parent.bottom
                        anchors.bottomMargin: 12
                        spacing: 6
                        visible: bridge.backgroundSources.length > 1
                        Repeater {
                            model: bridge.backgroundSources.length
                            Rectangle {
                                width: index === profileRoot.activeBgIndex ? 9 : 6
                                height: width
                                radius: width / 2
                                color: index === profileRoot.activeBgIndex ? "white" : "#88FFFFFF"
                            }
                        }
                    }

                    Button {
                        anchors.right: parent.right
                        anchors.bottom: parent.bottom
                        anchors.margins: 14
                        text: "Change Background"
                        background: Rectangle {
                            radius: 18
                            color: "#99000000"
                        }
                        contentItem: Text {
                            text: parent.text
                            color: "white"
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 12
                            font.bold: true
                        }
                        onClicked: bgManagerPopup.open()
                    }
                }

                // Avatar + Edit/Settings row overlapping cover bottom
                RowLayout {
                    anchors.left: parent.left
                    anchors.right: parent.right
                    anchors.bottom: parent.bottom
                    anchors.leftMargin: 16
                    anchors.rightMargin: 16
                    spacing: 12

                    Rectangle {
                        width: 102
                        height: 102
                        radius: 51
                        color: TelefamTheme.surface
                        border.width: 4
                        border.color: TelefamTheme.background
                        clip: true

                        Image {
                            anchors.fill: parent
                            fillMode: Image.PreserveAspectCrop
                            visible: bridge.avatarSource.length > 0
                            source: bridge.avatarSource
                        }

                        Text {
                            anchors.centerIn: parent
                            visible: bridge.avatarSource.length === 0
                            text: bridge.displayName.length > 0 ? bridge.displayName.charAt(0).toUpperCase() : "T"
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 34
                            font.bold: true
                            color: TelefamTheme.crimson
                        }

                        MouseArea {
                            anchors.fill: parent
                            cursorShape: Qt.PointingHandCursor
                            onClicked: {
                                profileRoot.pendingIsAvatar = true
                                imagePickerDialog.open()
                            }
                        }
                    }

                    Item { Layout.fillWidth: true }

                    Button {
                        text: "Edit Profile"
                        onClicked: {
                            editNameField.text = bridge.displayName
                            editUsernameField.text = bridge.username
                            editBioField.text = bridge.bio
                            editDobField.text = bridge.dateOfBirth
                            editProfileDialog.open()
                        }
                    }

                    Button {
                        text: "Settings"
                        onClicked: profileRoot.comingSoonRequested("Settings")
                    }
                }
            }

            // Upload progress / retry bar
            Rectangle {
                visible: bridge.uploadStatusText.length > 0 || (bridge.uploadProgress > 0 && bridge.uploadProgress < 100)
                Layout.fillWidth: true
                Layout.leftMargin: 16
                Layout.rightMargin: 16
                height: 46
                radius: 12
                color: TelefamTheme.surface
                border.width: 1
                border.color: TelefamTheme.border

                RowLayout {
                    anchors.fill: parent
                    anchors.margins: 10
                    ProgressBar {
                        Layout.fillWidth: true
                        from: 0
                        to: 100
                        value: bridge.uploadProgress
                    }
                    Button {
                        visible: bridge.uploadFailed
                        text: "Retry"
                        onClicked: bridge.retryQueuedUploads()
                    }
                }
            }

            // Display name (no verification badge) + @username + quote bio + flag
            ColumnLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 16
                Layout.rightMargin: 16
                spacing: 4

                Text {
                    text: bridge.displayName
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 22
                    font.bold: true
                    color: TelefamTheme.textPrimary
                }
                Text {
                    text: "@" + bridge.username
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 14
                    color: TelefamTheme.textMuted
                }
                Text {
                    Layout.fillWidth: true
                    Layout.topMargin: 6
                    text: "\u201C " + (bridge.bio.length > 0 ? bridge.bio + "  " + bridge.countryIso : bridge.countryIso)
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 14
                    color: TelefamTheme.textPrimary
                    wrapMode: Text.WordWrap
                }
            }

            // Followers / Following (Real counts + clickable) + Share Profile
            RowLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 16
                Layout.rightMargin: 16
                spacing: 16

                Button {
                    flat: true
                    contentItem: ColumnLayout {
                        spacing: 2
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: bridge.formatCompactCount(bridge.followersCount)
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 16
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
                    onClicked: profileRoot.openConnectionsRequested("FOLLOWERS")
                }
                Button {
                    flat: true
                    contentItem: ColumnLayout {
                        spacing: 2
                        Text {
                            Layout.alignment: Qt.AlignHCenter
                            text: bridge.formatCompactCount(bridge.followingCount)
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 16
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
                    onClicked: profileRoot.openConnectionsRequested("FOLLOWING")
                }

                Item { Layout.fillWidth: true }

                Button {
                    flat: true
                    text: "Refresh"
                    onClicked: bridge.refreshOwnerProfile()
                }

                Button {
                    text: "Share Profile"
                    background: Rectangle { radius: 22; color: TelefamTheme.crimson }
                    contentItem: Text {
                        text: parent.text
                        color: "white"
                        font.family: TelefamTheme.fontFamily
                        font.bold: true
                        horizontalAlignment: Text.AlignHCenter
                        verticalAlignment: Text.AlignVCenter
                    }
                    onClicked: profileRoot.comingSoonRequested("Share Profile (@" + bridge.username + ")")
                }
            }

            // Sub-tabs row (Posts, Reposts, Locked, Saved)
            RowLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 16
                Layout.rightMargin: 16
                spacing: 8

                Repeater {
                    model: ["Posts", "Reposts", "Locked", "Saved"]
                    Button {
                        text: modelData
                        background: Rectangle {
                            radius: 20
                            color: profileRoot.selectedSubTab === index ? TelefamTheme.crimson : TelefamTheme.surface
                            border.width: profileRoot.selectedSubTab === index ? 0 : 1
                            border.color: TelefamTheme.border
                        }
                        contentItem: Text {
                            text: parent.text
                            color: profileRoot.selectedSubTab === index ? "white" : TelefamTheme.textPrimary
                            font.family: TelefamTheme.fontFamily
                            font.bold: true
                        }
                        onClicked: profileRoot.selectedSubTab = index
                    }
                }
            }

            // 3-column Coming Soon posts grid
            GridLayout {
                Layout.fillWidth: true
                Layout.leftMargin: 16
                Layout.rightMargin: 16
                columns: 3
                columnSpacing: 8
                rowSpacing: 8

                Repeater {
                    model: 6
                    Rectangle {
                        Layout.fillWidth: true
                        Layout.preferredHeight: 140
                        radius: 14
                        color: TelefamTheme.surface
                        border.width: 1
                        border.color: TelefamTheme.border

                        Text {
                            anchors.centerIn: parent
                            text: "Coming Soon"
                            color: TelefamTheme.crimson
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 12
                            font.bold: true
                        }
                    }
                }
            }
        }
    }

    // Crop dialog
    Popup {
        id: cropDialog
        anchors.centerIn: parent
        width: 420
        height: 440
        modal: true

        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 12
            spacing: 10

            Text {
                text: "Crop Photo"
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 16
                font.bold: true
            }

            Rectangle {
                Layout.fillWidth: true
                Layout.fillHeight: true
                color: "black"
                clip: true
                Image {
                    anchors.fill: parent
                    source: profileRoot.pendingFileUrl
                    fillMode: Image.PreserveAspectCrop
                    scale: cropScaleSlider.value
                }
            }

            Slider {
                id: cropScaleSlider
                Layout.fillWidth: true
                from: 1.0
                to: 4.0
                value: 1.0
            }

            RowLayout {
                Layout.fillWidth: true
                Button {
                    text: "Cancel"
                    onClicked: cropDialog.close()
                }
                Item { Layout.fillWidth: true }
                Button {
                    text: "Save"
                    onClicked: {
                        bridge.sanitizeAndQueueMedia(
                            profileRoot.pendingFileUrl,
                            profileRoot.pendingIsAvatar,
                            profileRoot.pendingBgSlot,
                            cropScaleSlider.value,
                            0.0,
                            0.0
                        )
                        cropDialog.close()
                    }
                }
            }
        }
    }

    // Background photos manager popup (up to 5 photos)
    Popup {
        id: bgManagerPopup
        anchors.centerIn: parent
        width: 440
        height: 260
        modal: true

        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 14
            spacing: 10

            RowLayout {
                Layout.fillWidth: true
                Text {
                    text: "Background Photos (" + bridge.backgroundSources.length + "/5)"
                    font.family: TelefamTheme.fontFamily
                    font.bold: true
                }
                Item { Layout.fillWidth: true }
                Button {
                    text: "Add Photo"
                    enabled: bridge.backgroundSources.length < 5
                    onClicked: {
                        profileRoot.pendingIsAvatar = false
                        profileRoot.pendingBgSlot = bridge.backgroundSources.length
                        bgManagerPopup.close()
                        imagePickerDialog.open()
                    }
                }
            }

            ListView {
                Layout.fillWidth: true
                Layout.fillHeight: true
                orientation: ListView.Horizontal
                spacing: 8
                model: bridge.backgroundSources
                delegate: Rectangle {
                    width: 140
                    height: 90
                    radius: 10
                    clip: true
                    Image {
                        anchors.fill: parent
                        source: modelData
                        fillMode: Image.PreserveAspectCrop
                    }
                    Button {
                        anchors.top: parent.top
                        anchors.right: parent.right
                        text: "X"
                        onClicked: bridge.removeBackgroundSlot(index)
                    }
                }
            }
        }
    }

    // Edit Profile popup (name, username, bio, dob >= 13, gender, verify phone, Save)
    Popup {
        id: editProfileDialog
        anchors.centerIn: parent
        width: 440
        height: 480
        modal: true

        ColumnLayout {
            anchors.fill: parent
            anchors.margins: 16
            spacing: 10

            Text {
                text: "Edit Profile"
                font.family: TelefamTheme.fontFamily
                font.pixelSize: 18
                font.bold: true
            }
            TextField { id: editNameField; Layout.fillWidth: true; placeholderText: "Name" }
            TextField { id: editUsernameField; Layout.fillWidth: true; placeholderText: "Username" }
            TextField { id: editBioField; Layout.fillWidth: true; placeholderText: "Bio" }
            TextField { id: editDobField; Layout.fillWidth: true; placeholderText: "Date of Birth (YYYY-MM-DD, 13+)" }
            ComboBox {
                id: editGenderCombo
                Layout.fillWidth: true
                model: ["Prefer not to say", "Female", "Male", "Non-binary"]
            }
            Button {
                Layout.fillWidth: true
                text: "Verify Phone Number"
                onClicked: {
                    editProfileDialog.close()
                    profileRoot.phoneStepUpRequested()
                }
            }
            RowLayout {
                Layout.fillWidth: true
                Button { text: "Cancel"; onClicked: editProfileDialog.close() }
                Item { Layout.fillWidth: true }
                Button {
                    text: "Save"
                    onClicked: {
                        if (bridge.saveProfileEdit(
                            editNameField.text,
                            editUsernameField.text,
                            editBioField.text,
                            editDobField.text,
                            editGenderCombo.currentText,
                            bridge.countryIso
                        )) {
                            editProfileDialog.close()
                        }
                    }
                }
            }
        }
    }
}
