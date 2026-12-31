package com.example.engine

import java.io.File
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

sealed interface ManifestValidationResult {
    val isValid: Boolean

    data class Valid(
        val sha256Hex: String,
        val sizeBytes: Long,
        val ed25519Verified: Boolean = false
    ) : ManifestValidationResult {
        override val isValid: Boolean = true
    }

    data class UnpinnedValid(
        val sha256Hex: String,
        val sizeBytes: Long
    ) : ManifestValidationResult {
        override val isValid: Boolean = true
    }

    data class Missing(val path: String) : ManifestValidationResult {
        override val isValid: Boolean = false
    }

    data class SizeMismatch(val expectedBytes: Long, val actualBytes: Long) : ManifestValidationResult {
        override val isValid: Boolean = false
    }

    data class HashMismatch(val expectedPrefix: String, val actualHex: String) : ManifestValidationResult {
        override val isValid: Boolean = false
    }

    data class SignatureMismatch(val reason: String) : ManifestValidationResult {
        override val isValid: Boolean = false
    }
}

sealed interface SignatureCheckResult {
    data object Verified : SignatureCheckResult
    data class Failed(val reason: String) : SignatureCheckResult
    data class Unsupported(val reason: String) : SignatureCheckResult
}

/**
 * Pure-Kotlin validator run before marking any downloaded ASR or Gemma model pack Ready.
 * Checks existence, non-empty/expected file size, SHA-256 digest when pinned, and optional
 * Ed25519 detached signature against an X.509 DER Base64 public key.
 */
object ModelManifestValidator {
    fun computeSha256Hex(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    /**
     * Verifies a detached Ed25519 signature over [file] bytes using JCA `Ed25519`
     * (supported on Android API 33+ and JDK 15+). Fails closed if invalid or malformed.
     */
    fun verifyEd25519Signature(
        file: File,
        signatureBase64: String,
        publicKeyBase64: String
    ): SignatureCheckResult {
        if (!file.exists() || !file.isFile) {
            return SignatureCheckResult.Failed("Model file missing for signature check")
        }
        val sigBytes = decodeBase64Strict(signatureBase64)
            ?: return SignatureCheckResult.Failed("Malformed Base64 Ed25519 signature")

        val keyBytes = decodeBase64Strict(publicKeyBase64)
            ?: return SignatureCheckResult.Failed("Malformed Base64 Ed25519 public key")

        val verifier = try {
            val keyFactory = KeyFactory.getInstance("Ed25519")
            val pubKey = keyFactory.generatePublic(X509EncodedKeySpec(keyBytes))
            Signature.getInstance("Ed25519").apply { initVerify(pubKey) }
        } catch (_: java.security.NoSuchAlgorithmException) {
            return SignatureCheckResult.Unsupported("Ed25519 unavailable on this Android API level")
        } catch (e: Exception) {
            return SignatureCheckResult.Failed("Invalid Ed25519 public key: ${e.message}")
        }

        return try {
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    verifier.update(buf, 0, read)
                }
            }
            if (verifier.verify(sigBytes)) {
                SignatureCheckResult.Verified
            } else {
                SignatureCheckResult.Failed("Ed25519 signature verification failed")
            }
        } catch (e: Exception) {
            SignatureCheckResult.Failed("Ed25519 verification error: ${e.message}")
        }
    }

    fun validate(
        file: File,
        expectedSizeBytes: Long,
        expectedSha256Hex: String,
        requirePinnedHash: Boolean = false,
        ed25519SignatureBase64: String = "",
        ed25519PublicKeyBase64: String = "",
        requireEd25519OnUnsupported: Boolean = false
    ): ManifestValidationResult {
        if (!file.exists() || !file.isFile) {
            return ManifestValidationResult.Missing(file.absolutePath)
        }
        val actualSize = file.length()
        if (actualSize <= 0L) {
            return ManifestValidationResult.SizeMismatch(expectedSizeBytes.coerceAtLeast(1L), actualSize)
        }
        if (expectedSizeBytes > 0L && actualSize != expectedSizeBytes) {
            return ManifestValidationResult.SizeMismatch(expectedSizeBytes, actualSize)
        }
        val actualHash = computeSha256Hex(file)
            ?: return ManifestValidationResult.Missing(file.absolutePath)

        val normalizedExpected = expectedSha256Hex.trim().lowercase()
        val hasPinned = normalizedExpected.length == 64 && normalizedExpected.all { it in '0'..'9' || it in 'a'..'f' }
        if (requirePinnedHash && !hasPinned) {
            return ManifestValidationResult.HashMismatch("missing-pin", actualHash)
        }
        if (hasPinned && !actualHash.equals(normalizedExpected, ignoreCase = true)) {
            return ManifestValidationResult.HashMismatch(
                expectedPrefix = normalizedExpected.take(8),
                actualHex = actualHash
            )
        }

        val hasEd25519Pin = ed25519SignatureBase64.isNotBlank() && ed25519PublicKeyBase64.isNotBlank()
        var ed25519Verified = false
        if (hasEd25519Pin) {
            when (val sigResult = verifyEd25519Signature(file, ed25519SignatureBase64, ed25519PublicKeyBase64)) {
                SignatureCheckResult.Verified -> ed25519Verified = true
                is SignatureCheckResult.Failed -> return ManifestValidationResult.SignatureMismatch(sigResult.reason)
                is SignatureCheckResult.Unsupported -> {
                    if (requireEd25519OnUnsupported) {
                        return ManifestValidationResult.SignatureMismatch(sigResult.reason)
                    }
                }
            }
        }

        return if (hasPinned || ed25519Verified) {
            ManifestValidationResult.Valid(
                sha256Hex = actualHash,
                sizeBytes = actualSize,
                ed25519Verified = ed25519Verified
            )
        } else {
            ManifestValidationResult.UnpinnedValid(sha256Hex = actualHash, sizeBytes = actualSize)
        }
    }

    /**
     * Pure-Kotlin RFC 4648 Base64 decoder safe on Android API 24+ and pure JVM unit tests
     * without requiring `java.util.Base64` (API 26+) or core library desugaring.
     * Ignores ASCII whitespace and fails closed (returns null) on invalid characters or length.
     */
    internal fun decodeBase64Strict(input: String): ByteArray? {
        val cleaned = buildString(input.length) {
            for (ch in input) {
                if (ch != ' ' && ch != '\t' && ch != '\n' && ch != '\r') {
                    append(ch)
                }
            }
        }
        if (cleaned.isEmpty() || cleaned.length % 4 != 0) return null

        val padding = when {
            cleaned.endsWith("==") -> 2
            cleaned.endsWith("=") -> 1
            else -> 0
        }
        val outputLen = (cleaned.length / 4) * 3 - padding
        if (outputLen < 0) return null

        val out = ByteArray(outputLen)
        var outIdx = 0
        var i = 0
        while (i < cleaned.length) {
            val c0 = base64Index(cleaned[i])
            val c1 = base64Index(cleaned[i + 1])
            val c2Char = cleaned[i + 2]
            val c3Char = cleaned[i + 3]
            if (c0 < 0 || c1 < 0) return null

            val isLastBlock = i + 4 == cleaned.length
            val c2 = if (c2Char == '=' && isLastBlock && padding == 2) 0 else base64Index(c2Char)
            val c3 = if (c3Char == '=' && isLastBlock && padding >= 1) 0 else base64Index(c3Char)
            if (c2 < 0 || c3 < 0) return null
            if (c2Char == '=' && c3Char != '=') return null

            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < outputLen) out[outIdx++] = ((triple shr 16) and 0xFF).toByte()
            if (outIdx < outputLen) out[outIdx++] = ((triple shr 8) and 0xFF).toByte()
            if (outIdx < outputLen) out[outIdx++] = (triple and 0xFF).toByte()
            i += 4
        }
        return out
    }

    private fun base64Index(ch: Char): Int = when (ch) {
        in 'A'..'Z' -> ch - 'A'
        in 'a'..'z' -> ch - 'a' + 26
        in '0'..'9' -> ch - '0' + 52
        '+' -> 62
        '/' -> 63
        else -> -1
    }
}

/**
 * Parses numeric HTTP `Retry-After` headers (seconds) safely for Ethiopian flaky/throttled links.
 * Returns null if the value is missing, blank, negative, or non-numeric.
 */
fun parseRetryAfterSeconds(headerValue: String?): Long? {
    val raw = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val seconds = raw.toLongOrNull() ?: return null
    return seconds.takeIf { it > 0L }?.coerceAtMost(86_400L)
}
