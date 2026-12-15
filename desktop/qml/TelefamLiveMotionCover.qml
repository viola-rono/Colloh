import QtQuick

Item {
    id: liveRoot
    property real phase: 0.0

    Timer {
        interval: 33
        running: liveRoot.visible
        repeat: true
        onTriggered: {
            liveRoot.phase += 0.032
            coverCanvas.requestPaint()
        }
    }

    Canvas {
        id: coverCanvas
        anchors.fill: parent

        onPaint: {
            var ctx = getContext("2d")
            var w = width
            var h = height
            if (w <= 0 || h <= 0) return

            var dark = TelefamTheme.darkMode
            var grad = ctx.createLinearGradient(0, 0, w, h)
            if (dark) {
                grad.addColorStop(0.0, "#3D050A")
                grad.addColorStop(0.55, "#73050F")
                grad.addColorStop(1.0, "#1C0A14")
            } else {
                grad.addColorStop(0.0, "#B80A14")
                grad.addColorStop(0.55, "#E01F29")
                grad.addColorStop(1.0, "#FA8F85")
            }
            ctx.fillStyle = grad
            ctx.fillRect(0, 0, w, h)

            var t = liveRoot.phase
            var o1x = w * (0.25 + 0.12 * Math.cos(t * 0.55))
            var o1y = h * (0.36 + 0.10 * Math.sin(t * 0.72))
            var rg1 = ctx.createRadialGradient(o1x, o1y, 4, o1x, o1y, 120)
            rg1.addColorStop(0.0, "rgba(255, 64, 77, 0.44)")
            rg1.addColorStop(1.0, "rgba(255, 64, 77, 0.0)")
            ctx.fillStyle = rg1
            ctx.beginPath()
            ctx.arc(o1x, o1y, 120, 0, Math.PI * 2)
            ctx.fill()

            var o2x = w * (0.76 + 0.10 * Math.sin(t * 0.48))
            var o2y = h * (0.58 + 0.12 * Math.cos(t * 0.64))
            var rg2 = ctx.createRadialGradient(o2x, o2y, 4, o2x, o2y, 140)
            rg2.addColorStop(0.0, "rgba(255, 199, 107, 0.28)")
            rg2.addColorStop(1.0, "rgba(255, 199, 107, 0.0)")
            ctx.fillStyle = rg2
            ctx.beginPath()
            ctx.arc(o2x, o2y, 140, 0, Math.PI * 2)
            ctx.fill()

            for (var waveIdx = 0; waveIdx < 2; waveIdx++) {
                var p = t * (waveIdx === 0 ? 0.95 : -0.75) + waveIdx * 1.4
                var baseY = h * (waveIdx === 0 ? 0.56 : 0.74)
                var amp = waveIdx === 0 ? 18.0 : 14.0
                ctx.beginPath()
                ctx.moveTo(0, h)
                ctx.lineTo(0, baseY)
                for (var step = 1; step <= 28; step++) {
                    var fx = step / 28.0
                    var x = w * fx
                    var y = baseY + Math.sin(fx * Math.PI * 2.4 + p) * amp
                    ctx.lineTo(x, y)
                }
                ctx.lineTo(w, h)
                ctx.closePath()
                if (waveIdx === 0) {
                    ctx.fillStyle = dark ? "rgba(255,255,255,0.08)" : "rgba(255,255,255,0.16)"
                } else {
                    ctx.fillStyle = dark ? "rgba(166,0,0,0.38)" : "rgba(166,0,0,0.22)"
                }
                ctx.fill()
            }
        }
    }
}
