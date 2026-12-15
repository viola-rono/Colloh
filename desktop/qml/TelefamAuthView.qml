import QtQuick
import QtQuick.Controls
import QtQuick.Layouts

Item {
    id: root
    required property var bridge

    property bool otpStep: false
    property string selectedIso: bridge.suggestedCountryIso
    property string selectedDialCode: "+254"
    property string formattedE164: ""
    property int countdown: 0
    property string bannerMessage: ""

    Timer {
        id: otpTimer
        interval: 1000
        repeat: true
        running: root.countdown > 0
        onTriggered: {
            if (root.countdown > 0) root.countdown -= 1
        }
    }

    Connections {
        target: bridge
        function onMaskedErrorOccurred(msg) {
            root.bannerMessage = msg
        }
        function onReachabilityChecked(reachable) {
            root.bannerMessage = bridge.maskServerError(reachable)
        }
    }

    Rectangle {
        anchors.fill: parent
        color: TelefamTheme.authBackdrop
    }

    ScrollView {
        anchors.fill: parent
        contentWidth: availableWidth

        Item {
            width: parent.width
            implicitHeight: Math.max(root.height, mainCard.implicitHeight + 80)

            ColumnLayout {
                id: mainCard
                anchors.centerIn: parent
                width: Math.min(parent.width - 48, 460)
                spacing: 16

                Rectangle {
                    Layout.alignment: Qt.AlignHCenter
                    width: 78
                    height: 78
                    radius: 20
                    gradient: Gradient {
                        GradientStop { position: 0.0; color: TelefamTheme.crimson }
                        GradientStop { position: 1.0; color: TelefamTheme.crimsonDeep }
                    }
                    Image {
                        anchors.centerIn: parent
                        width: 42
                        height: 42
                        source: "qrc:/qt/qml/Telefam/Desktop/resources/telefam_icon.svg"
                        fillMode: Image.PreserveAspectFit
                    }
                }

                Row {
                    Layout.alignment: Qt.AlignHCenter
                    Text {
                        text: "Tele"
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 34
                        font.bold: true
                        color: TelefamTheme.textPrimary
                    }
                    Text {
                        text: "fam"
                        font.family: TelefamTheme.fontFamily
                        font.pixelSize: 34
                        font.bold: true
                        color: TelefamTheme.crimson
                    }
                }

                Text {
                    Layout.alignment: Qt.AlignHCenter
                    text: "Connect • Learn • Grow"
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 13
                    color: TelefamTheme.textMuted
                }

                Text {
                    Layout.fillWidth: true
                    text: "Join our developer community and be part of something bigger!"
                    font.family: TelefamTheme.fontFamily
                    font.pixelSize: 17
                    font.bold: true
                    color: TelefamTheme.textPrimary
                    horizontalAlignment: Text.AlignHCenter
                    wrapMode: Text.WordWrap
                }

                Rectangle {
                    Layout.fillWidth: true
                    radius: 24
                    color: TelefamTheme.surface
                    border.width: 1
                    border.color: TelefamTheme.border
                    implicitHeight: authInnerCol.implicitHeight + 40

                    ColumnLayout {
                        id: authInnerCol
                        anchors.fill: parent
                        anchors.margins: 20
                        spacing: 14

                        Text {
                            text: root.otpStep ? "Enter verification code" : "Enter Your Phone Number"
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 16
                            font.bold: true
                            color: TelefamTheme.textPrimary
                        }

                        RowLayout {
                            visible: !root.otpStep
                            Layout.fillWidth: true
                            spacing: 10

                            Button {
                                id: countryBtn
                                text: root.selectedIso + " " + root.selectedDialCode
                                onClicked: countryPopup.open()
                            }

                            TextField {
                                id: phoneField
                                Layout.fillWidth: true
                                placeholderText: "Phone number"
                                onTextChanged: {
                                    root.bannerMessage = ""
                                    root.formattedE164 = bridge.validateAndNormalizePhone(root.selectedIso, text)
                                }
                            }
                        }

                        TextField {
                            id: otpField
                            visible: root.otpStep
                            Layout.fillWidth: true
                            placeholderText: "6-digit OTP"
                            maximumLength: 6
                            horizontalAlignment: Text.AlignHCenter
                        }

                        Text {
                            visible: root.bannerMessage.length > 0
                            Layout.fillWidth: true
                            text: root.bannerMessage
                            color: TelefamTheme.crimson
                            font.family: TelefamTheme.fontFamily
                            font.pixelSize: 13
                        }

                        Button {
                            Layout.fillWidth: true
                            height: 48
                            text: root.otpStep ? "Verify OTP" : "Send OTP"
                            enabled: root.otpStep ? otpField.text.length === 6 : root.formattedE164.length > 0
                            background: Rectangle {
                                radius: 24
                                color: parent.enabled ? TelefamTheme.crimson : "#CC7777"
                            }
                            contentItem: Text {
                                text: parent.text
                                color: "white"
                                font.family: TelefamTheme.fontFamily
                                font.bold: true
                                horizontalAlignment: Text.AlignHCenter
                                verticalAlignment: Text.AlignVCenter
                            }
                            onClicked: {
                                if (!root.otpStep) {
                                    root.otpStep = true
                                    root.countdown = 30
                                } else {
                                    bridge.signInDemoSession("PHONE", root.formattedE164)
                                }
                            }
                        }

                        Button {
                            visible: !root.otpStep
                            Layout.fillWidth: true
                            height: 46
                            text: "Continue with Google"
                            background: Rectangle {
                                radius: 23
                                color: TelefamTheme.background
                                border.width: 1.2
                                border.color: TelefamTheme.crimson
                            }
                            contentItem: Text {
                                text: parent.text
                                color: TelefamTheme.textPrimary
                                font.family: TelefamTheme.fontFamily
                                font.bold: true
                                horizontalAlignment: Text.AlignHCenter
                                verticalAlignment: Text.AlignVCenter
                            }
                            onClicked: bridge.signInDemoSession("GOOGLE")
                        }

                        Button {
                            visible: root.otpStep
                            Layout.alignment: Qt.AlignHCenter
                            flat: true
                            text: root.countdown > 0 ? ("Resend in 00:" + (root.countdown < 10 ? "0" + root.countdown : root.countdown)) : "Change phone number"
                            onClicked: {
                                if (root.countdown === 0) {
                                    root.otpStep = false
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    Popup {
        id: countryPopup
        anchors.centerIn: parent
        width: 340
        height: 400
        modal: true

        ColumnLayout {
            anchors.fill: parent
            spacing: 8
            TextField {
                id: countrySearchField
                Layout.fillWidth: true
                placeholderText: "Search"
            }
            ListView {
                Layout.fillWidth: true
                Layout.fillHeight: true
                clip: true
                model: bridge.searchCountries(countrySearchField.text)
                delegate: ItemDelegate {
                    width: ListView.view.width
                    text: modelData.name + " (" + modelData.dialCode + ")"
                    onClicked: {
                        root.selectedIso = modelData.isoCode
                        root.selectedDialCode = modelData.dialCode
                        root.formattedE164 = bridge.validateAndNormalizePhone(root.selectedIso, phoneField.text)
                        countryPopup.close()
                    }
                }
            }
        }
    }
}
