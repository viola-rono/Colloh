import SwiftUI
import AuthenticationServices
import TelefamShared

public struct CountryDialOption: Identifiable, Hashable {
    public let id: String
    public let name: String
    public let dialCode: String
    public let flag: String
    public let minDigits: Int
    public let maxDigits: Int

    public static let catalog: [CountryDialOption] = [
        CountryDialOption(id: "KE", name: "Kenya", dialCode: "+254", flag: "🇰🇪", minDigits: 9, maxDigits: 9),
        CountryDialOption(id: "US", name: "United States", dialCode: "+1", flag: "🇺🇸", minDigits: 10, maxDigits: 10),
        CountryDialOption(id: "GB", name: "United Kingdom", dialCode: "+44", flag: "🇬🇧", minDigits: 10, maxDigits: 10),
        CountryDialOption(id: "NG", name: "Nigeria", dialCode: "+234", flag: "🇳🇬", minDigits: 10, maxDigits: 10),
        CountryDialOption(id: "ZA", name: "South Africa", dialCode: "+27", flag: "🇿🇦", minDigits: 9, maxDigits: 9),
        CountryDialOption(id: "IN", name: "India", dialCode: "+91", flag: "🇮🇳", minDigits: 10, maxDigits: 10),
        CountryDialOption(id: "DE", name: "Germany", dialCode: "+49", flag: "🇩🇪", minDigits: 10, maxDigits: 11),
        CountryDialOption(id: "FR", name: "France", dialCode: "+33", flag: "🇫🇷", minDigits: 9, maxDigits: 9),
        CountryDialOption(id: "JP", name: "Japan", dialCode: "+81", flag: "🇯🇵", minDigits: 10, maxDigits: 10),
        CountryDialOption(id: "AU", name: "Australia", dialCode: "+61", flag: "🇦🇺", minDigits: 9, maxDigits: 9)
    ]

    public static func suggestedFromLocale() -> CountryDialOption {
        let iso = Locale.current.region?.identifier.uppercased() ?? "KE"
        return catalog.first(where: { $0.id == iso }) ?? catalog[0]
    }
}

public struct TelefamAuthView: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.horizontalSizeClass) private var sizeClass

    @State private var selectedCountry = CountryDialOption.suggestedFromLocale()
    @State private var showCountrySheet = false
    @State private var countrySearch = ""
    @State private var phoneInput = ""
    @State private var otpStep = false
    @State private var otpDigits = Array(repeating: "", count: 6)
    @State private var countdown = 30
    @State private var isLoading = false
    @State private var errorText: String? = nil
    @State private var integrityWarning = false

    public var onAuthenticated: (AppleSessionModel) -> Void

    public init(onAuthenticated: @escaping (AppleSessionModel) -> Void) {
        self.onAuthenticated = onAuthenticated
    }

    private var filteredCountries: [CountryDialOption] {
        let q = countrySearch.trimmingCharacters(in: .whitespaces).lowercased()
        guard !q.isEmpty else { return CountryDialOption.catalog }
        return CountryDialOption.catalog.filter {
            $0.name.lowercased().contains(q) || $0.id.lowercased().contains(q) || $0.dialCode.contains(q)
        }
    }

    private var isPhoneValid: Bool {
        var digits = phoneInput.filter(\.isNumber)
        if digits.hasPrefix("0") { digits.removeFirst() }
        return digits.count >= selectedCountry.minDigits && digits.count <= selectedCountry.maxDigits
    }

    public var body: some View {
        ZStack {
            TelefamColors.background(scheme).ignoresSafeArea()

            ScrollView {
                VStack(spacing: 18) {
                    if integrityWarning {
                        HStack(spacing: 8) {
                            Image(systemName: "exclamationmark.shield.fill")
                                .foregroundStyle(TelefamColors.warningAmber)
                            Text("Device integrity alert: sensitive actions restricted")
                                .font(.custom("Inter", size: 13).weight(.semibold))
                        }
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(TelefamColors.warningAmber.opacity(0.15))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                    }

                    TelefamLogoView(size: 80, cornerRadius: 22)
                    TelefamWordmarkView(fontSize: 34)
                    Text("— Connect • Learn • Grow —")
                        .font(.custom("Inter", size: 13).weight(.medium))
                        .foregroundStyle(TelefamColors.muted(scheme))
                    Text("Join our developer community and be part of something bigger!")
                        .font(.custom("Inter", size: 17).weight(.bold))
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 16)

                    if !otpStep {
                        phoneEntryCard
                    } else {
                        otpVerificationCard
                    }
                }
                .padding(20)
                .frame(maxWidth: sizeClass == .regular ? 520 : .infinity)
            }
        }
        .task {
            let report = await TelefamAppleSecurity.shared.evaluateDeviceAttestation()
            integrityWarning = report.suspectedTamper
        }
        .sheet(isPresented: $showCountrySheet) {
            NavigationStack {
                List(filteredCountries) { item in
                    Button {
                        selectedCountry = item
                        showCountrySheet = false
                    } label: {
                        HStack {
                            Text(item.flag)
                            Text(item.name)
                            Spacer()
                            Text(item.dialCode).foregroundStyle(TelefamColors.crimson)
                        }
                    }
                }
                .searchable(text: $countrySearch, prompt: "Search")
            }
        }
    }

    private var phoneEntryCard: some View {
        VStack(spacing: 14) {
            HStack(spacing: 12) {
                Circle()
                    .fill(TelefamColors.crimson)
                    .frame(width: 42, height: 42)
                    .overlay(Image(systemName: "phone.fill").foregroundStyle(.white))
                VStack(alignment: .leading, spacing: 2) {
                    Text("Enter Your Phone Number")
                        .font(.custom("Inter", size: 16).weight(.bold))
                    Text("We'll send a verification code to your number")
                        .font(.custom("Inter", size: 12))
                        .foregroundStyle(TelefamColors.muted(scheme))
                }
                Spacer()
            }

            HStack(spacing: 10) {
                Button {
                    showCountrySheet = true
                } label: {
                    HStack(spacing: 6) {
                        Text(selectedCountry.flag)
                        Text(selectedCountry.dialCode)
                            .font(.custom("Inter", size: 15).weight(.semibold))
                        Image(systemName: "chevron.down").font(.caption)
                    }
                    .padding(.horizontal, 12)
                    .frame(height: 50)
                    .background(TelefamColors.surface(scheme))
                    .clipShape(Capsule())
                    .overlay(Capsule().stroke(TelefamColors.border(scheme), lineWidth: 1))
                }
                .buttonStyle(.plain)

                HStack(spacing: 8) {
                    Image(systemName: "person.fill").foregroundStyle(TelefamColors.muted(scheme))
                    TextField("Phone number", text: $phoneInput)
                        .keyboardType(.phonePad)
                }
                .padding(.horizontal, 14)
                .frame(height: 50)
                .background(TelefamColors.surface(scheme))
                .clipShape(Capsule())
                .overlay(Capsule().stroke(TelefamColors.border(scheme), lineWidth: 1))
            }

            if let errorText {
                Text(errorText)
                    .font(.custom("Inter", size: 13).weight(.medium))
                    .foregroundStyle(TelefamColors.crimson)
            }

            Button {
                guard isPhoneValid && !integrityWarning && !isLoading else { return }
                otpStep = true
                countdown = 30
            } label: {
                HStack {
                    Text("Send OTP").font(.custom("Inter", size: 16).weight(.semibold))
                    Image(systemName: "paperplane.fill")
                }
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity)
                .frame(height: 52)
                .background(LinearGradient(colors: [TelefamColors.crimson, TelefamColors.crimsonDeep], startPoint: .leading, endPoint: .trailing))
                .clipShape(Capsule())
            }
            .disabled(!isPhoneValid || integrityWarning || isLoading)

            Text("OR")
                .font(.custom("Inter", size: 11).weight(.semibold))
                .foregroundStyle(TelefamColors.muted(scheme))

            Button {
                Task {
                    let reachable = await TelefamAppleSecurity.shared.verifyServerReachability()
                    errorText = reachable ? "Error has occurred, try again" : "No internet, try again"
                }
            } label: {
                HStack(spacing: 10) {
                    Text("G").font(.headline.bold()).foregroundStyle(.red)
                    Text("Continue with Google").font(.custom("Inter", size: 15).weight(.semibold))
                }
                .frame(maxWidth: .infinity)
                .frame(height: 50)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(TelefamColors.crimson, lineWidth: 1.2))
            }
            .disabled(integrityWarning || isLoading)

            // Real Apple Sign-In Button with official Apple logo
            SignInWithAppleButton(.continue) { request in
                request.requestedScopes = [.fullName, .email]
            } onCompletion: { result in
                switch result {
                case .success(let auth):
                    if let appleCred = auth.credential as? ASAuthorizationAppleIDCredential,
                       let tokenData = appleCred.identityToken,
                       let _ = String(data: tokenData, encoding: .utf8) {
                        // Submit identityToken to Ktor /v1/auth/apple with PoP + App Attest
                        errorText = nil
                    } else {
                        errorText = "Error has occurred, try again"
                    }
                case .failure:
                    errorText = TelefamAppleSecurity.shared.isOnline ? "Error has occurred, try again" : "No internet, try again"
                }
            }
            .signInWithAppleButtonStyle(scheme == .dark ? .white : .black)
            .frame(height: 50)
            .clipShape(Capsule())
            .disabled(integrityWarning || isLoading)
        }
        .padding(20)
        .background(TelefamColors.surface(scheme))
        .clipShape(RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 24).stroke(TelefamColors.border(scheme), lineWidth: 1))
    }

    private var otpVerificationCard: some View {
        VStack(spacing: 16) {
            Text("We've sent a verification code to")
                .font(.custom("Inter", size: 15))
            Text("\(selectedCountry.dialCode) \(phoneInput)")
                .font(.custom("Inter", size: 20).weight(.bold))
                .foregroundStyle(TelefamColors.crimson)

            HStack(spacing: 8) {
                ForEach(0..<6, id: \.self) { idx in
                    TextField("", text: $otpDigits[idx])
                        .keyboardType(.numberPad)
                        .multilineTextAlignment(.center)
                        .frame(width: 46, height: 54)
                        .background(TelefamColors.surface(scheme))
                        .clipShape(RoundedRectangle(cornerRadius: 12))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(TelefamColors.border(scheme), lineWidth: 1.2))
                }
            }

            Button {
                // Verify Firebase Phone ID token with Ktor /v1/auth/otp/verify
            } label: {
                HStack {
                    Text("Verify OTP").font(.custom("Inter", size: 16).weight(.semibold))
                    Image(systemName: "checkmark")
                }
                .foregroundStyle(.white)
                .frame(maxWidth: .infinity)
                .frame(height: 52)
                .background(TelefamColors.crimson)
                .clipShape(Capsule())
            }

            Text("Resend code in 00:\(String(format: "%02d", countdown))")
                .font(.custom("Inter", size: 14).weight(.semibold))
                .foregroundStyle(TelefamColors.crimson)

            Button {
                otpStep = false
            } label: {
                Label("Change phone number", systemImage: "arrow.triangle.2.circlepath")
                    .foregroundStyle(TelefamColors.crimson)
            }

            HStack(spacing: 8) {
                Image(systemName: "checkmark.shield.fill").foregroundStyle(TelefamColors.crimson)
                Text("Your information is secure and never shared.")
                    .font(.custom("Inter", size: 12))
                    .foregroundStyle(TelefamColors.muted(scheme))
            }
        }
    }
}
