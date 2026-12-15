import QtQuick
import QtQuick.Controls

ApplicationWindow {
    id: appWindow
    width: 1120
    height: 760
    minimumWidth: 380
    minimumHeight: 620
    visible: true
    title: "Telefam"
    color: TelefamTheme.background

    required property var securityBridge

    TelefamAuthView {
        anchors.fill: parent
        visible: !appWindow.securityBridge.isAuthenticated
        bridge: appWindow.securityBridge
    }

    TelefamHomeView {
        anchors.fill: parent
        visible: appWindow.securityBridge.isAuthenticated
        bridge: appWindow.securityBridge
    }
}
