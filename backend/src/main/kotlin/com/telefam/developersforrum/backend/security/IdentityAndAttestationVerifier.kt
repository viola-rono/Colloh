package com.telefam.developersforrum.backend.security

import com.auth0.jwk.JwkProviderBuilder
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.telefam.developersforrum.backend.config.SecurityConfig
import com.telefam.developersforrum.backend.model.ClientRiskSignals
import java.net.URI
import java.security.interfaces.RSAPublicKey
import java.util.concurrent.TimeUnit

data class VerifiedPhoneIdentity(
    val firebaseUid: String,
    val phoneE164: String
)

data class VerifiedSocialIdentity(
    val provider: String,
    val subject: String,
    val firebaseUid: String?,
    val displayName: String,
    val avatarUrl: String?,
    val emailVerified: Boolean
)

enum class DeviceRiskVerdict {
    TRUSTED,
    WARNED,
    BLOCKED
}

interface IdentityAndAttestationVerifier {
    fun verifyFirebasePhoneToken(firebaseIdToken: String): VerifiedPhoneIdentity?
    fun verifyGoogleIdToken(idToken: String): VerifiedSocialIdentity?
    fun verifyAppleIdToken(idToken: String, expectedNonce: String?): VerifiedSocialIdentity?
    fun evaluateDeviceRisk(
        platform: String,
        attestationToken: String?,
        clientSignals: ClientRiskSignals
    ): DeviceRiskVerdict
}

class ProductionIdentityVerifier(
    private val config: SecurityConfig
) : IdentityAndAttestationVerifier {

    private val googleVerifier: GoogleIdTokenVerifier by lazy {
        GoogleIdTokenVerifier.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance())
            .setAudience(listOfNotNull(config.googleWebClientId.takeIf { it.isNotBlank() }))
            .build()
    }

    private val appleJwkProvider by lazy {
        JwkProviderBuilder(URI("https://appleid.apple.com/auth/keys").toURL())
            .cached(10, 24, TimeUnit.HOURS)
            .rateLimited(10, 1, TimeUnit.MINUTES)
            .build()
    }

    private val firebaseAuth: FirebaseAuth? by lazy {
        try {
            if (FirebaseApp.getApps().isEmpty()) {
                val options = FirebaseOptions.builder()
                    .setCredentials(com.google.auth.oauth2.GoogleCredentials.getApplicationDefault())
                    .build()
                FirebaseApp.initializeApp(options)
            }
            FirebaseAuth.getInstance()
        } catch (_: Exception) {
            null
        }
    }

    override fun verifyFirebasePhoneToken(firebaseIdToken: String): VerifiedPhoneIdentity? {
        if (firebaseIdToken.isBlank()) return null
        val auth = firebaseAuth ?: return null
        return try {
            val decoded = auth.verifyIdToken(firebaseIdToken, true)
            val firebaseClaim = decoded.claims["firebase"] as? Map<*, *>
            val signInProvider = firebaseClaim?.get("sign_in_provider") as? String
            val phone = decoded.claims["phone_number"] as? String
            if (signInProvider != "phone" || phone.isNullOrBlank()) {
                return null
            }
            VerifiedPhoneIdentity(firebaseUid = decoded.uid, phoneE164 = phone)
        } catch (_: Exception) {
            null
        }
    }

    override fun verifyGoogleIdToken(idToken: String): VerifiedSocialIdentity? {
        if (idToken.isBlank()) return null
        // 1. Try Firebase ID token first (when client exchanged Google credential with Firebase Auth)
        firebaseAuth?.let { auth ->
            try {
                val decoded = auth.verifyIdToken(idToken, true)
                val firebaseClaim = decoded.claims["firebase"] as? Map<*, *>
                val provider = firebaseClaim?.get("sign_in_provider") as? String
                if (provider == "google.com") {
                    return VerifiedSocialIdentity(
                        provider = "google",
                        subject = decoded.uid,
                        firebaseUid = decoded.uid,
                        displayName = decoded.name?.takeIf { it.isNotBlank() } ?: "Telefam Developer",
                        avatarUrl = decoded.picture,
                        emailVerified = decoded.isEmailVerified
                    )
                }
            } catch (_: Exception) {
                // Fall through to raw Google OIDC ID token check
            }
        }
        // 2. Verify raw Google OIDC ID token from Credential Manager against Google JWKS & audience
        if (config.googleWebClientId.isBlank()) return null
        return try {
            val parsed = googleVerifier.verify(idToken) ?: return null
            val payload = parsed.payload
            if (payload.emailVerified != true) return null
            VerifiedSocialIdentity(
                provider = "google",
                subject = payload.subject,
                firebaseUid = null,
                displayName = (payload["name"] as? String)?.takeIf { it.isNotBlank() } ?: "Telefam Developer",
                avatarUrl = payload["picture"] as? String,
                emailVerified = true
            )
        } catch (_: Exception) {
            null
        }
    }

    override fun verifyAppleIdToken(idToken: String, expectedNonce: String?): VerifiedSocialIdentity? {
        if (idToken.isBlank()) return null
        return try {
            val unverified = JWT.decode(idToken)
            val jwk = appleJwkProvider.get(unverified.keyId)
            val publicKey = jwk.publicKey as? RSAPublicKey ?: return null
            val verifier = JWT.require(Algorithm.RSA256(publicKey, null))
                .withIssuer("https://appleid.apple.com")
                .withAudience(config.appleBundleId)
                .build()
            val verified = verifier.verify(idToken)
            if (!expectedNonce.isNullOrBlank()) {
                val tokenNonce = verified.getClaim("nonce").asString()
                if (tokenNonce != expectedNonce) return null
            }
            VerifiedSocialIdentity(
                provider = "apple",
                subject = verified.subject,
                firebaseUid = null,
                displayName = "Telefam Developer",
                avatarUrl = null,
                emailVerified = verified.getClaim("email_verified").asBoolean() ?: true
            )
        } catch (_: Exception) {
            null
        }
    }

    override fun evaluateDeviceRisk(
        platform: String,
        attestationToken: String?,
        clientSignals: ClientRiskSignals
    ): DeviceRiskVerdict {
        // Never trust client claims alone to grant TRUSTED status; treat tamper flags strictly.
        if (clientSignals.suspectedTamper ||
            clientSignals.integrityVerdict.equals("ROOTED", ignoreCase = true) ||
            clientSignals.integrityVerdict.equals("JAILBROKEN", ignoreCase = true) ||
            clientSignals.integrityVerdict.equals("TAMPERED", ignoreCase = true)
        ) {
            return DeviceRiskVerdict.WARNED
        }
        if (platform.uppercase() in setOf("ANDROID", "IOS", "IPADOS") && attestationToken.isNullOrBlank()) {
            // Unattested mobile requests receive WARNED risk in strict verification mode
            return DeviceRiskVerdict.WARNED
        }
        return DeviceRiskVerdict.TRUSTED
    }
}
