package com.telefam.developersforrum.app

import com.telefam.developersforrum.app.core.CountryOption
import com.telefam.developersforrum.app.core.ImageMagicKind
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.security.DeviceKeystoreManager
import org.junit.Assert.*
import org.junit.Test

class TelefamCoreUnitTest {

    @Test
    fun `phone validation normalizes E164 and rejects invalid lengths`() {
        val ke = CountryOption("KE", "Kenya", "+254", "\uD83C\uDDF0\uD83C\uDDEA", "712 345678")
        assertEquals("+254712345678", NativeCoreEngine.validateAndNormalizePhone(ke, "0712 345678"))
        assertEquals("+254712345678", NativeCoreEngine.validateAndNormalizePhone(ke, "712345678"))
        assertNull(NativeCoreEngine.validateAndNormalizePhone(ke, "123"))

        val us = CountryOption("US", "United States", "+1", "\uD83C\uDDFA\uD83C\uDDF8", "415 555 0199")
        assertEquals("+14155550199", NativeCoreEngine.validateAndNormalizePhone(us, "(415) 555-0199"))
    }

    @Test
    fun `country search matches name iso and dial code`() {
        assertTrue(NativeCoreEngine.searchCountries("kenya").any { it.isoCode == "KE" })
        assertTrue(NativeCoreEngine.searchCountries("+254").any { it.isoCode == "KE" })
        assertTrue(NativeCoreEngine.searchCountries("GB").any { it.dialCode == "+44" })
    }

    @Test
    fun `constant time equality returns false on mismatch`() {
        assertTrue(NativeCoreEngine.constantTimeEquals("abc123", "abc123"))
        assertFalse(NativeCoreEngine.constantTimeEquals("abc123", "abc124"))
        assertFalse(NativeCoreEngine.constantTimeEquals("abc", "abcdef"))
    }

    @Test
    fun `canonical PoP payload format matches backend and C++ engine`() {
        val payload = NativeCoreEngine.buildCanonicalPopPayload(
            method = "post",
            path = "/v1/auth/google",
            timestampSec = 1734115200L,
            nonce = "nonce-uuid-1234",
            bodySha256Hex = "ABCDEF"
        )
        assertEquals("POST\n/v1/auth/google\n1734115200\nnonce-uuid-1234\nabcdef", payload)
    }

    @Test
    fun `keystore PoP signer generates valid nonces and ECDSA signatures`() {
        val mgr = DeviceKeystoreManager()
        val first = mgr.signRequest("POST", "/v1/auth/otp/challenge", "{}".toByteArray())
        val second = mgr.signRequest("POST", "/v1/auth/otp/challenge", "{}".toByteArray())
        assertNotEquals(first.nonce, second.nonce)
        assertTrue(first.signatureB64.isNotBlank())
        assertTrue(first.publicKeyB64.isNotBlank())
    }

    @Test
    fun `image magic byte inspection detects JPEG PNG WebP and rejects SVG or HTML`() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0, 0, 0, 0, 0, 0, 0, 0)
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0)
        val webp = "RIFF1234WEBP".toByteArray()
        val svgSpoof = "<svg onload=alert(1)>".toByteArray()

        assertEquals(ImageMagicKind.JPEG, NativeCoreEngine.inspectImageMagicBytes(jpeg))
        assertEquals(ImageMagicKind.PNG, NativeCoreEngine.inspectImageMagicBytes(png))
        assertEquals(ImageMagicKind.WEBP, NativeCoreEngine.inspectImageMagicBytes(webp))
        assertEquals(ImageMagicKind.UNKNOWN, NativeCoreEngine.inspectImageMagicBytes(svgSpoof))
    }

    @Test
    fun `profile text, username, and age 13+ validators enforce bounds and sanitize tags`() {
        assertEquals("collins_rono", NativeCoreEngine.sanitizeUsername("@Collins_Rono!"))
        assertNull(NativeCoreEngine.sanitizeUsername("ab"))
        val sanitizedText = NativeCoreEngine.sanitizeProfileText("<b>Telefam</b>   Dev", 50, false)
        assertNotNull(sanitizedText)
        assertFalse(sanitizedText!!.contains("<"))
        assertFalse(sanitizedText.contains(">"))
        assertEquals("bTelefam/b Dev", sanitizedText)
        assertTrue(NativeCoreEngine.validateDobAge13Plus("2002-05-14"))
        assertFalse(NativeCoreEngine.validateDobAge13Plus("2020-01-01"))
        assertFalse(NativeCoreEngine.validateDobAge13Plus("2005-02-30"))
        assertEquals("Google Collins", NativeCoreEngine.generateDefaultDisplayName(isGoogle = true, rawGoogleName = "Collins"))
        assertEquals("Telefam User", NativeCoreEngine.generateDefaultDisplayName(isGoogle = false))
    }
}
