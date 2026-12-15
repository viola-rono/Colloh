pragma Singleton
import QtQuick

QtObject {
    id: theme

    property bool darkMode: SystemPalette ? (palette.window.hslLightness < 0.5) : false

    readonly property color crimson: "#DA0404"
    readonly property color crimsonDeep: "#A60000"
    readonly property color crimsonTint: darkMode ? "#2E0E0E" : "#FFEEEE"
    readonly property color chatPurple: "#7C3AED"
    readonly property color chatPurpleDeep: "#5B21B6"
    readonly property color chatPurpleTint: darkMode ? "#251442" : "#F3E8FF"
    readonly property color onlineGreen: "#22C55E"
    readonly property color chatBubbleReceived: darkMode ? "#1E1D28" : "#F4F2FA"
    readonly property color background: darkMode ? "#0B0B0D" : "#FFFFFF"
    readonly property color surface: darkMode ? "#16161B" : "#F7F7F9"
    readonly property color border: darkMode ? "#2A2A32" : "#E5E5EC"
    readonly property color textPrimary: darkMode ? "#F4F4F7" : "#111116"
    readonly property color textMuted: darkMode ? "#9B9DA8" : "#666673"
    readonly property color authBackdrop: darkMode ? "#0B0B0D" : "#FFF8F8"
    readonly property string fontFamily: "Inter"

    readonly property SystemPalette palette: SystemPalette {
        colorGroup: SystemPalette.Active
    }
}
