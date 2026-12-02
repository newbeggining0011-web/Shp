package com.example

import com.example.core.security.CryptoManager
import com.example.data.local.entity.AuditLogEntity
import com.example.domain.AccountingEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoAndSecurityUnitTest {

    private val crypto = CryptoManager(useAndroidKeystore = false)

    @Test
    fun `salted PBKDF2 PIN hashing verifies valid PIN and rejects wrong PIN`() {
        val hash = crypto.hashSecret("4829".toCharArray(), iterations = 10_000)
        assertFalse(hash.contains("4829"))
        assertTrue(crypto.verifySecret("4829".toCharArray(), hash))
        assertFalse(crypto.verifySecret("0000".toCharArray(), hash))
    }

    @Test
    fun `AES-256-GCM backup encryption decrypts cleanly and rejects wrong passphrase or tampered bytes`() {
        val payload = "ENCRYPTED_SHOP_DB_SNAPSHOT".toByteArray(Charsets.UTF_8)
        val encrypted = crypto.encryptBackup(payload, "SecretPass99".toCharArray(), schemaVersion = 1, createdAtUtc = 123456L)

        val decrypted = crypto.decryptBackup(encrypted, "SecretPass99".toCharArray())
        assertEquals(1, decrypted.schemaVersion)
        assertEquals(123456L, decrypted.createdAtUtc)
        assertArrayEquals(payload, decrypted.payload)

        assertThrows(Exception::class.java) {
            crypto.decryptBackup(encrypted, "WrongPass".toCharArray())
        }

        // Flip a byte in ciphertext to test GCM authentication tag tamper detection
        val tampered = encrypted.copyOf()
        tampered[tampered.size - 1] = (tampered[tampered.size - 1].toInt() xor 0xFF).toByte()
        assertThrows(Exception::class.java) {
            crypto.decryptBackup(tampered, "SecretPass99".toCharArray())
        }
    }

    @Test
    fun `hash-chained audit log verification detects record tampering`() {
        val h1 = crypto.computeAuditHash("GENESIS", AccountingEngine.canonicalizeAuditRecord(1L, "u1", "SETUP", "USER", "u1", "init", 100L))
        val h2 = crypto.computeAuditHash(h1, AccountingEngine.canonicalizeAuditRecord(2L, "u1", "SALE", "SALE", "s1", "₹500", 200L))

        val logs = listOf(
            AuditLogEntity("a1", 1L, "u1", "SETUP", "USER", "u1", "init", "GENESIS", h1, 100L),
            AuditLogEntity("a2", 2L, "u1", "SALE", "SALE", "s1", "₹500", h1, h2, 200L)
        )
        assertTrue(AccountingEngine.verifyAuditChain(logs, crypto).isValid)

        // Tamper with eventData on record #1
        val tampered = logs.toMutableList()
        tampered[0] = tampered[0].copy(eventData = "tampered")
        val check = AccountingEngine.verifyAuditChain(tampered, crypto)
        assertFalse(check.isValid)
        assertEquals(1L, check.brokenSequenceNumber)
    }
}
