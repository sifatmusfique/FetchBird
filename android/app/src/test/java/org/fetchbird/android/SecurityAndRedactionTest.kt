package org.fetchbird.android

import org.fetchbird.android.core.security.AuthVault
import org.fetchbird.android.core.security.DiagnosticsRedactor
import org.fetchbird.android.core.security.EncryptedPayload
import org.fetchbird.android.core.security.ScopedCookie
import org.fetchbird.android.core.security.ScopedCookieStore
import org.fetchbird.android.core.security.TestKeyProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class SecurityAndRedactionTest {

    @Test
    fun authVaultRoundTripAndTamperFailsClosed() {
        val vault = AuthVault(TestKeyProvider())
        val secret = "fb_live_secret_token_987654"
        val encrypted = vault.encryptString(secret)
        assertEquals(secret, vault.decryptString(encrypted))

        val parsed = EncryptedPayload.parse(encrypted)
        parsed.ciphertext[0] = (parsed.ciphertext[0].toInt() xor 0xFF).toByte()
        assertThrows(SecurityException::class.java) {
            vault.decrypt(parsed)
        }
    }

    @Test
    fun scopedCookieStoreEnforcesDomainPathAndSecure() {
        val store = ScopedCookieStore()
        store.add(ScopedCookie("sid", "abc", "cdn.example.org", "/files", isSecure = true, isHttpOnly = true))

        // HTTPS matching domain + subpath -> sent
        assertEquals("sid=abc", store.getCookieHeaderValue(URI("https://cdn.example.org/files/archive.iso")))
        // Plaintext HTTP -> blocked for Secure cookie
        assertNull(store.getCookieHeaderValue(URI("http://cdn.example.org/files/archive.iso")))
        // Different origin -> blocked
        assertNull(store.getCookieHeaderValue(URI("https://evil.com/files/archive.iso")))
        // Different path -> blocked
        assertNull(store.getCookieHeaderValue(URI("https://cdn.example.org/other/archive.iso")))
    }

    @Test
    fun diagnosticsRedactorMasksTokensSignedUrlsIpsAndPaths() {
        val raw = "GET https://192.168.1.45/file.zip?X-Amz-Signature=deadbeef Authorization: Bearer eyJ123.456.789 /storage/emulated/0/Download/FetchBird/secret.iso content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsecret.mkv [2001:db8::1]:443 at 12:34:56"
        val redacted = DiagnosticsRedactor.redact(raw, redactTokens = true, maskHostIpAndSignatures = true, anonymizePaths = true)
        assertFalse(redacted.contains("deadbeef"))
        assertFalse(redacted.contains("eyJ123"))
        assertFalse(redacted.contains("192.168.1.45"))
        assertFalse(redacted.contains("2001:db8::1"))
        assertFalse(redacted.contains("secret.iso"))
        assertFalse(redacted.contains("secret.mkv"))
        assertFalse(redacted.contains("/storage/emulated/0/Download/FetchBird/secret.iso"))
        assertTrue(redacted.contains("[REDACTED_SECRET]"))
        assertTrue(redacted.contains("[REDACTED_SIG]"))
        assertTrue(redacted.contains("[REDACTED_IP]"))
        assertTrue(redacted.contains("path://uuid-"))
        assertTrue(redacted.contains("12:34:56"))
    }
}
