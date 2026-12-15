import SwiftUI

public enum TelefamColors {
    public static let crimson = Color(red: 0.85, green: 0.02, blue: 0.02)
    public static let crimsonDeep = Color(red: 0.65, green: 0.0, blue: 0.0)
    public static let crimsonTint = Color(red: 1.0, green: 0.93, blue: 0.93)
    public static let warningAmber = Color(red: 0.96, green: 0.62, blue: 0.04)
    public static let verifiedGreen = Color(red: 0.09, green: 0.64, blue: 0.29)
    public static let chatPurple = Color(red: 0.486, green: 0.227, blue: 0.929)
    public static let chatPurpleDeep = Color(red: 0.357, green: 0.129, blue: 0.714)
    public static let chatPurpleTint = Color(red: 0.929, green: 0.914, blue: 0.996)
    public static let onlineGreen = Color(red: 0.133, green: 0.773, blue: 0.369)

    public static func background(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(red: 0.04, green: 0.04, blue: 0.05) : .white
    }

    public static func surface(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(red: 0.09, green: 0.09, blue: 0.12) : Color(red: 0.97, green: 0.97, blue: 0.98)
    }

    public static func chatBubbleReceived(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(red: 0.125, green: 0.114, blue: 0.196) : Color(red: 0.957, green: 0.945, blue: 0.996)
    }

    public static func border(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(red: 0.15, green: 0.15, blue: 0.18) : Color(red: 0.90, green: 0.90, blue: 0.93)
    }

    public static func muted(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? Color(red: 0.61, green: 0.62, blue: 0.66) : Color(red: 0.40, green: 0.40, blue: 0.45)
    }

    public static func textPrimary(_ scheme: ColorScheme) -> Color {
        scheme == .dark ? .white : Color(red: 0.06, green: 0.06, blue: 0.08)
    }
}

public struct TelefamLogoView: View {
    public var size: CGFloat = 76
    public var cornerRadius: CGFloat = 20

    public init(size: CGFloat = 76, cornerRadius: CGFloat = 20) {
        self.size = size
        self.cornerRadius = cornerRadius
    }

    public var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .fill(
                    LinearGradient(
                        colors: [TelefamColors.crimson, TelefamColors.crimsonDeep],
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
                .shadow(color: TelefamColors.crimson.opacity(0.42), radius: 12, y: 6)

            Image(systemName: "paperplane.fill")
                .resizable()
                .scaledToFit()
                .padding(size * 0.23)
                .foregroundStyle(.white)
        }
        .frame(width: size, height: size)
    }
}

public struct TelefamWordmarkView: View {
    @Environment(\.colorScheme) private var scheme
    public var fontSize: CGFloat = 34

    public init(fontSize: CGFloat = 34) {
        self.fontSize = fontSize
    }

    public var body: some View {
        HStack(spacing: 0) {
            Text("Tele")
                .foregroundStyle(scheme == .dark ? .white : Color(red: 0.06, green: 0.06, blue: 0.08))
            Text("fam")
                .foregroundStyle(TelefamColors.crimson)
        }
        .font(.custom("Inter", size: fontSize).weight(.bold))
    }
}

public struct ComingSoonPill: View {
    public init() {}

    public var body: some View {
        HStack(spacing: 4) {
            Image(systemName: "lock.fill")
                .font(.caption2.weight(.semibold))
            Text("Coming Soon")
                .font(.custom("Inter", size: 11).weight(.semibold))
        }
        .foregroundStyle(TelefamColors.crimson)
        .padding(.horizontal, 9)
        .padding(.vertical, 4)
        .background(TelefamColors.crimson.opacity(0.14))
        .clipShape(Capsule())
    }
}

public struct TelefamLiveCoverView: View {
    @Environment(\.colorScheme) private var scheme

    public init() {}

    public var body: some View {
        TimelineView(.animation(minimumInterval: 1.0 / 30.0)) { timeline in
            let t = timeline.date.timeIntervalSinceReferenceDate
            Canvas { ctx, size in
                let baseColors: [Color] = scheme == .dark
                    ? [Color(red: 0.24, green: 0.02, blue: 0.04), Color(red: 0.45, green: 0.02, blue: 0.06), Color(red: 0.11, green: 0.04, blue: 0.08)]
                    : [Color(red: 0.72, green: 0.04, blue: 0.08), Color(red: 0.88, green: 0.12, blue: 0.16), Color(red: 0.98, green: 0.56, blue: 0.52)]

                ctx.fill(
                    Path(CGRect(origin: .zero, size: size)),
                    with: .linearGradient(
                        Gradient(colors: baseColors),
                        startPoint: .zero,
                        endPoint: CGPoint(x: size.width, y: size.height)
                    )
                )

                // Ambient glowing orbs
                let orb1Center = CGPoint(
                    x: size.width * (0.25 + 0.12 * cos(t * 0.55)),
                    y: size.height * (0.35 + 0.10 * sin(t * 0.72))
                )
                let orb2Center = CGPoint(
                    x: size.width * (0.76 + 0.10 * sin(t * 0.48)),
                    y: size.height * (0.58 + 0.12 * cos(t * 0.64))
                )

                ctx.fill(
                    Path(ellipseIn: CGRect(x: orb1Center.x - 110, y: orb1Center.y - 110, width: 220, height: 220)),
                    with: .radialGradient(
                        Gradient(colors: [Color(red: 1.0, green: 0.25, blue: 0.30).opacity(0.45), .clear]),
                        center: orb1Center,
                        startRadius: 4,
                        endRadius: 110
                    )
                )

                ctx.fill(
                    Path(ellipseIn: CGRect(x: orb2Center.x - 130, y: orb2Center.y - 130, width: 260, height: 260)),
                    with: .radialGradient(
                        Gradient(colors: [Color(red: 1.0, green: 0.78, blue: 0.42).opacity(0.30), .clear]),
                        center: orb2Center,
                        startRadius: 4,
                        endRadius: 130
                    )
                )

                // Flowing wave ribbons
                for waveIndex in 0..<2 {
                    let phase = t * (waveIndex == 0 ? 0.95 : -0.75) + Double(waveIndex) * 1.4
                    let baseY = size.height * (waveIndex == 0 ? 0.55 : 0.74)
                    var wave = Path()
                    wave.move(to: CGPoint(x: 0, y: size.height))
                    wave.addLine(to: CGPoint(x: 0, y: baseY))
                    let steps = 28
                    for step in 1...steps {
                        let fx = Double(step) / Double(steps)
                        let x = size.width * fx
                        let amp = waveIndex == 0 ? 18.0 : 14.0
                        let y = baseY + sin(fx * .pi * 2.4 + phase) * amp
                        wave.addLine(to: CGPoint(x: x, y: y))
                    }
                    wave.addLine(to: CGPoint(x: size.width, y: size.height))
                    wave.closeSubpath()

                    ctx.fill(
                        wave,
                        with: .color(
                            waveIndex == 0
                                ? Color.white.opacity(scheme == .dark ? 0.08 : 0.16)
                                : TelefamColors.crimsonDeep.opacity(scheme == .dark ? 0.38 : 0.24)
                        )
                    )
                }
            }
        }
    }
}

public struct TelefamClapperboard3DBadge: View {
    @Environment(\.colorScheme) private var scheme

    public init() {}

    public var body: some View {
        ZStack {
            Ellipse()
                .fill(TelefamColors.crimson.opacity(0.14))
                .frame(width: 112, height: 22)
                .offset(y: 44)

            HStack(spacing: 68) {
                VStack(spacing: 6) {
                    Capsule().fill(TelefamColors.crimson).frame(width: 14, height: 4).rotationEffect(.degrees(-26))
                    Capsule().fill(TelefamColors.crimson).frame(width: 18, height: 4).rotationEffect(.degrees(-8))
                }
                VStack(spacing: 6) {
                    Capsule().fill(TelefamColors.crimson).frame(width: 18, height: 4).rotationEffect(.degrees(8))
                    Capsule().fill(TelefamColors.crimson).frame(width: 14, height: 4).rotationEffect(.degrees(26))
                }
            }
            .offset(y: -8)

            VStack(spacing: 0) {
                RoundedRectangle(cornerRadius: 6, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [Color(red: 0.16, green: 0.17, blue: 0.22), Color(red: 0.09, green: 0.10, blue: 0.14)],
                            startPoint: .top,
                            endPoint: .bottom
                        )
                    )
                    .frame(width: 80, height: 15)
                    .overlay(
                        HStack(spacing: 10) {
                            ForEach(0..<4, id: \.self) { _ in
                                Rectangle()
                                    .fill(Color.white.opacity(0.92))
                                    .frame(width: 8, height: 18)
                                    .rotationEffect(.degrees(22))
                            }
                        }
                        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
                    )
                    .rotationEffect(.degrees(-10), anchor: .bottomLeading)
                    .offset(x: -1, y: -2)

                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [Color(red: 0.18, green: 0.19, blue: 0.24), Color(red: 0.08, green: 0.09, blue: 0.12)],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
                    .frame(width: 80, height: 56)
                    .overlay(
                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                            .stroke(Color.white.opacity(scheme == .dark ? 0.14 : 0.25), lineWidth: 1)
                    )
                    .overlay(
                        Image(systemName: "play.fill")
                            .font(.system(size: 22, weight: .bold))
                            .foregroundStyle(TelefamColors.crimson)
                            .shadow(color: TelefamColors.crimson.opacity(0.5), radius: 5, y: 2)
                    )
                    .shadow(color: .black.opacity(0.24), radius: 10, y: 6)
            }
        }
        .frame(height: 104)
    }
}

public enum TelefamProfileFormatter {
    public static let reportReasons: [(key: String, label: String)] = [
        ("SPAM", "Spam or misleading activity"),
        ("HARASSMENT", "Harassment or abuse"),
        ("IMPERSONATION", "Impersonation"),
        ("INAPPROPRIATE_CONTENT", "Inappropriate content"),
        ("SCAM_OR_FRAUD", "Scam or fraud"),
        ("OTHER", "Other")
    ]

    public static func formatCompactCount(_ count: Int64) -> String {
        let safe = max(0, count)
        if safe < 1_000 {
            return "\(safe)"
        } else if safe < 1_000_000 {
            return formatScaled(safe, divisor: 1_000.0, suffix: "K")
        } else if safe < 1_000_000_000 {
            return formatScaled(safe, divisor: 1_000_000.0, suffix: "M")
        } else {
            return formatScaled(safe, divisor: 1_000_000_000.0, suffix: "B")
        }
    }

    private static func formatScaled(_ value: Int64, divisor: Double, suffix: String) -> String {
        let scaled = Double(value) / divisor
        let rounded = (scaled * 10.0).rounded() / 10.0
        if rounded >= 100.0 || rounded.truncatingRemainder(dividingBy: 1.0) == 0.0 {
            return "\(Int64(rounded))\(suffix)"
        }
        return String(format: "%.1f%@", rounded, suffix)
    }

    public static func resolveVisibleDisplayName(publicName: String, customNickname: String?) -> String {
        let nick = (customNickname ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        if !nick.isEmpty { return nick }
        let trimmed = publicName.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "Telefam User" : trimmed
    }

    public static func sanitizeNickname(_ raw: String) -> String {
        let filteredScalars = raw.unicodeScalars.filter { scalar in
            !CharacterSet.controlCharacters.contains(scalar)
        }
        let cleaned = String(String.UnicodeScalarView(filteredScalars))
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return String(cleaned.prefix(40))
    }

    public static func sanitizeReportDetails(_ raw: String) -> String {
        let filteredScalars = raw.unicodeScalars.filter { scalar in
            scalar == "\n" || scalar == "\t" || !CharacterSet.controlCharacters.contains(scalar)
        }
        return String(String(String.UnicodeScalarView(filteredScalars)).prefix(500))
    }
}

