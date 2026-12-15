package com.example.util

import java.net.URL
import java.security.MessageDigest

/**
 * Security utilities for constant-time admin PIN verification and strict HTTPS URL validation.
 */
object AdminSecurityHelper {

    // Precomputed SHA-256 digest (hex) for the admin deletion security PIN.
    private const val ADMIN_DELETE_PIN_SHA256_HEX =
        "06843e3f58776ec2eb5e0cc7a44a3c3fc1b4b9af2e75504da3d299dc566cc395"

    fun verifyAdminDeletionPin(rawPin: String): Boolean {
        val clean = rawPin.trim()
        if (clean.length != 4 || !clean.all { it.isDigit() }) return false
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(clean.toByteArray(Charsets.UTF_8))
            val expected = hexToBytes(ADMIN_DELETE_PIN_SHA256_HEX)
            MessageDigest.isEqual(digest, expected)
        } catch (_: Throwable) {
            false
        }
    }

    fun isSafeHttpsUrl(rawUrl: String?): Boolean {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isBlank()) return false
        val lower = trimmed.lowercase()
        if (!lower.startsWith("https://") || lower.contains("javascript:")) return false
        return try {
            val parsed = URL(trimmed)
            parsed.protocol.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank()
        } catch (_: Throwable) {
            false
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val len = hex.length
        val data = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            data[i / 2] = ((Character.digit(hex[i], 16) shl 4) +
                Character.digit(hex[i + 1], 16)).toByte()
            i += 2
        }
        return data
    }
}
