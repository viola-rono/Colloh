package com.telefam.developersforrum.app

import com.telefam.developersforrum.app.data.local.PendingUploadEntity
import com.telefam.developersforrum.app.data.local.UploadOperationType
import com.telefam.developersforrum.app.data.local.UploadSyncStatus
import com.telefam.developersforrum.app.security.DeviceIntegrityReport
import com.telefam.developersforrum.app.security.DeviceKeystoreManager
import com.telefam.developersforrum.app.security.VaultSessionState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

@OptIn(ExperimentalEncodingApi::class)
class TelefamSecurityAndCujTest {

    @Test
    fun `tampered device state blocks sensitive actions`() {
        val compromised = TelefamUiState(
            integrityReport = DeviceIntegrityReport("ROOTED", true, null)
        )
        assertTrue(compromised.isSensitiveActionBlocked)

        val trusted = TelefamUiState(
            integrityReport = DeviceIntegrityReport("TRUSTED", false, "token")
        )
        assertFalse(trusted.isSensitiveActionBlocked)
    }

    @Test
    fun `ecdsa PoP signature verifies cryptographically against exported public key`() {
        val mgr = DeviceKeystoreManager()
        val body = """{"phoneNumber":"+254712345678"}""".toByteArray()
        val headers = mgr.signRequest("POST", "/v1/auth/otp/challenge", body)

        val pubBytes = Base64.decode(headers.publicKeyB64)
        val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
        val bodySha = java.security.MessageDigest.getInstance("SHA-256")
            .digest(body).joinToString("") { "%02x".format(it) }
        val canonical = "POST\n/v1/auth/otp/challenge\n${headers.timestampSec}\n${headers.nonce}\n$bodySha"

        val sig = Signature.getInstance("SHA256withECDSA").apply {
            initVerify(pubKey)
            update(canonical.toByteArray())
        }
        assertTrue(sig.verify(Base64.decode(headers.signatureB64)))
    }

    @Test
    fun `pending upload queue and Google step-up state transitions hold invariants`() {
        val pending = PendingUploadEntity(
            id = "up-1",
            operationType = UploadOperationType.AVATAR_UPLOAD,
            slotIndex = 0,
            status = UploadSyncStatus.QUEUED,
            progressPercent = 15
        )
        val session = VaultSessionState(
            userId = "u-1",
            displayName = "Google Telefam User",
            username = "google283838",
            authProvider = "GOOGLE",
            phoneVerified = false,
            requiresPhoneStepUp = true,
            countryIso = "KE"
        )
        val ui = TelefamUiState(
            isAuthenticated = true,
            session = session,
            pendingUploads = listOf(pending),
            showPhoneStepUpModal = session.requiresPhoneStepUp
        )
        assertTrue(ui.showPhoneStepUpModal)
        assertEquals(1, ui.pendingUploads.size)
        assertEquals(15, ui.pendingUploads.first().progressPercent)
        assertEquals("KE", ui.session?.countryIso)
    }
}
