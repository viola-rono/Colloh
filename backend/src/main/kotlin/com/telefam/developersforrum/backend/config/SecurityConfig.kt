package com.telefam.developersforrum.backend.config

import java.security.SecureRandom
import java.util.Base64

data class SecurityConfig(
    val jwtSecret: String,
    val tokenPepper: String,
    val jwtIssuer: String = "https://api.telefam.dev",
    val jwtAudience: String = "telefam-clients",
    val accessTokenTtlSeconds: Long = 600L,
    val refreshTokenTtlSeconds: Long = 2592000L,
    val googleWebClientId: String,
    val appleBundleId: String,
    val databaseUrl: String,
    val databaseUser: String,
    val databasePassword: String,
    val mediaStorageDir: String,
    val productionMode: Boolean
) {
    companion object {
        fun fromEnvironment(allowEphemeralTestSecrets: Boolean = false): SecurityConfig {
            val prod = (System.getenv("TELEFAM_ENV") ?: "production").equals("production", ignoreCase = true)
            val jwtSecret = System.getenv("TELEFAM_JWT_SECRET")?.takeIf { it.length >= 32 }
                ?: if (allowEphemeralTestSecrets) randomB64(48)
                else error("TELEFAM_JWT_SECRET (>=32 chars) must be configured in environment.")
            val pepper = System.getenv("TELEFAM_TOKEN_PEPPER")?.takeIf { it.length >= 32 }
                ?: if (allowEphemeralTestSecrets) randomB64(48)
                else error("TELEFAM_TOKEN_PEPPER (>=32 chars) must be configured in environment.")
            val defaultMediaDir = if (allowEphemeralTestSecrets) {
                java.io.File(System.getProperty("java.io.tmpdir"), "telefam-test-media").absolutePath
            } else {
                "/var/lib/telefam/media"
            }

            return SecurityConfig(
                jwtSecret = jwtSecret,
                tokenPepper = pepper,
                googleWebClientId = System.getenv("TELEFAM_GOOGLE_WEB_CLIENT_ID") ?: "",
                appleBundleId = System.getenv("TELEFAM_APPLE_BUNDLE_ID") ?: "com.telefam.developersforrum.app",
                databaseUrl = System.getenv("TELEFAM_DATABASE_URL") ?: "",
                databaseUser = System.getenv("TELEFAM_DATABASE_USER") ?: "",
                databasePassword = System.getenv("TELEFAM_DATABASE_PASSWORD") ?: "",
                mediaStorageDir = System.getenv("TELEFAM_MEDIA_DIR") ?: defaultMediaDir,
                productionMode = prod
            )
        }

        private fun randomB64(bytes: Int): String {
            val buf = ByteArray(bytes)
            SecureRandom().nextBytes(buf)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(buf)
        }
    }
}
