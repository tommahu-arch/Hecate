package io.hecate.auth.otp.importer

import android.net.Uri
import io.hecate.auth.encrypt.argon2.Argon2Transformer
import io.hecate.auth.encrypt.argon2.Argon2Type
import io.hecate.auth.otp.OtpElement
import io.hecate.auth.otp.OtpEntryFields
import io.hecate.auth.otp.OtpTokenType
import io.hecate.auth.otp.OtpType
import io.hecate.auth.otp.TokenCalculator
import org.bouncycastle.crypto.generators.SCrypt
import org.json.JSONException
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A code read from an export. [uri] is the otpauth address to store, it holds the secret. */
class ImportedCode(
    val issuer: String,
    val account: String,
    val uri: String,
    val secret: ByteArray,
    val note: String = ""
)

/** A code of an export which cannot be imported, and why */
class SkippedCode(val label: String, val reason: Reason) {
    enum class Reason { TYPE_NOT_SUPPORTED, INVALID }
}

class ImportResult(val codes: List<ImportedCode>, val skipped: List<SkippedCode>)

class PasswordRequiredException : Exception()
class WrongPasswordException : Exception()
class UnknownExportException : Exception()

/**
 * Reads the exports of Ente Auth (text or encrypted) and Aegis (plain or encrypted), and lists of
 * otpauth addresses. The file is untrusted: the cost of its key derivation is bounded.
 */
class OtpImporter(
    /** Argon2id version 1.3 with one lane, as libsodium does */
    private val argon2: (password: ByteArray, salt: ByteArray, memoryKiB: Int, iterations: Int) -> ByteArray =
        { password, salt, memoryKiB, iterations ->
            Argon2Transformer.transformKey(
                Argon2Type.ARGON2_ID, password, salt, 1u, memoryKiB.toUInt(), iterations.toUInt(), 0x13)
        }
) {

    fun read(content: ByteArray, password: CharArray?): ImportResult {
        val text = String(content).removePrefix("﻿").trim()
        if (text.startsWith("otpauth://")) return uriList(text)
        return try {
            val json = JSONObject(text)
            when {
                json.has("kdfParams") && json.has("encryptedData") ->
                    uriList(String(decryptEnte(json, password ?: throw PasswordRequiredException())))
                json.has("header") && json.has("db") -> {
                    val db = json.optJSONObject("db")
                        ?: JSONObject(String(decryptAegis(json, password ?: throw PasswordRequiredException())))
                    aegis(db)
                }
                else -> throw UnknownExportException()
            }
        } catch (e: JSONException) {
            throw UnknownExportException()
        } catch (e: IllegalArgumentException) {
            throw UnknownExportException()
        }
    }

    private fun uriList(text: String): ImportResult {
        val codes = mutableListOf<ImportedCode>()
        val skipped = mutableListOf<SkippedCode>()
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            // As Ente reads its own lines: a # is part of a name, not the start of a fragment
            val uri = Uri.parse(line.replace("#", "%23"))
            val path = uri.path.orEmpty().removePrefix("/")
            val account = if (path.contains(':')) path.substringAfter(':') else path
            val issuer = uri.getQueryParameter("issuer")
                ?: if (path.contains(':')) path.substringBefore(':') else ""
            val label = label(issuer, account)
            // Ente keeps deleted codes in its trash, marked in this parameter
            val trashed = runCatching {
                JSONObject(uri.getQueryParameter("codeDisplay")!!).optBoolean("trashed")
            }.getOrDefault(false)
            if (trashed) return@forEach
            val type = uri.authority.orEmpty().lowercase(Locale.ENGLISH)
            add(codes, skipped, label, type, issuer, account,
                secret = uri.getQueryParameter("secret").orEmpty(),
                algorithm = uri.getQueryParameter("algorithm"),
                digits = uri.getQueryParameter("digits")?.toIntOrNull(),
                period = uri.getQueryParameter("period")?.toIntOrNull(),
                counter = uri.getQueryParameter("counter")?.toLongOrNull(),
                steam = uri.getQueryParameter("encoder") == "steam")
        }
        return ImportResult(codes, skipped)
    }

    private fun aegis(db: JSONObject): ImportResult {
        val codes = mutableListOf<ImportedCode>()
        val skipped = mutableListOf<SkippedCode>()
        val entries = db.getJSONArray("entries")
        for (position in 0 until entries.length()) {
            val entry = entries.getJSONObject(position)
            val issuer = entry.optString("issuer")
            val account = entry.optString("name")
            val info = entry.getJSONObject("info")
            add(codes, skipped, label(issuer, account), entry.optString("type"), issuer, account,
                secret = info.optString("secret"),
                algorithm = info.optString("algo"),
                digits = info.optInt("digits").takeIf { it > 0 },
                period = info.optInt("period").takeIf { it > 0 },
                counter = if (info.has("counter")) info.optLong("counter") else null,
                note = entry.optString("note"))
        }
        return ImportResult(codes, skipped)
    }

    private fun label(issuer: String, account: String) =
        listOf(issuer, account).filter { it.isNotBlank() }.joinToString(" · ")

    private fun add(
        codes: MutableList<ImportedCode>, skipped: MutableList<SkippedCode>, label: String,
        type: String, issuer: String, account: String, secret: String, algorithm: String?,
        digits: Int?, period: Int?, counter: Long?, note: String = "", steam: Boolean = false
    ) {
        if (type !in setOf("totp", "hotp", "steam")) {
            skipped.add(SkippedCode(label, SkippedCode.Reason.TYPE_NOT_SUPPORTED))
            return
        }
        try {
            val base32 = secret.filterNot { it.isWhitespace() || it == '-' }.uppercase(Locale.ENGLISH)
            require(base32.isNotEmpty())
            val element = OtpElement()
            // The types first, they reset the other values
            element.type = if (type == "hotp") OtpType.HOTP else OtpType.TOTP
            if (type == "steam" || steam) element.tokenType = OtpTokenType.STEAM
            if (!algorithm.isNullOrEmpty()) {
                val name = algorithm.uppercase(Locale.ENGLISH).removePrefix("ALGORITHM.").replace("-", "")
                require(name in setOf("SHA1", "SHA256", "SHA512"))
                element.algorithm = TokenCalculator.HashAlgorithm.fromString(name)
            }
            digits?.let { element.digits = it }
            period?.let { element.period = it }
            counter?.let { element.counter = it }
            element.setBase32Secret(base32.toCharArray())
            // A colon separates the two in the address
            element.issuer = issuer.replace(':', ' ').trim()
            element.name = account.replace(':', ' ').trim()
            val uri = OtpEntryFields.buildOtpField(element).protectedValue.charArrayValue.concatToString()
            val bytes = OtpEntryFields.parseOTPUri(uri)?.secret
            require(bytes != null && bytes.isNotEmpty())
            codes.add(ImportedCode(issuer.trim(), account.trim(), uri, bytes, note))
        } catch (e: Exception) {
            skipped.add(SkippedCode(label, SkippedCode.Reason.INVALID))
        }
    }

    // Aegis: the password opens a slot which holds the key of the content, AES-GCM with scrypt
    private fun decryptAegis(json: JSONObject, password: CharArray): ByteArray {
        val header = json.getJSONObject("header")
        val slots = header.getJSONArray("slots")
        val encoded = Charsets.UTF_8.encode(java.nio.CharBuffer.wrap(password))
        val bytes = ByteArray(encoded.remaining()).also { encoded.get(it) }
        try {
            for (position in 0 until slots.length()) {
                val slot = slots.getJSONObject(position)
                if (slot.getInt("type") != 1) continue
                val n = slot.getInt("n")
                val r = slot.getInt("r")
                val p = slot.getInt("p")
                require(r in 1..32 && p in 1..16 && n > 1 && 128L * n * r <= MAX_SCRYPT_BYTES)
                val key = SCrypt.generate(bytes, hex(slot.getString("salt")), n, r, p, 32)
                val master = try {
                    gcm(key, slot.getJSONObject("key_params"), hex(slot.getString("key")))
                } catch (e: GeneralSecurityException) {
                    continue
                } finally {
                    key.fill(0)
                }
                return try {
                    gcm(master, header.getJSONObject("params"), Base64.getDecoder().decode(json.getString("db")))
                } catch (e: GeneralSecurityException) {
                    throw UnknownExportException()
                } finally {
                    master.fill(0)
                }
            }
            throw WrongPasswordException()
        } finally {
            bytes.fill(0)
            encoded.array().fill(0)
        }
    }

    private fun gcm(key: ByteArray, params: JSONObject, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, hex(params.getString("nonce"))))
            doFinal(data + hex(params.getString("tag")))
        }

    private fun hex(text: String): ByteArray {
        require(text.length % 2 == 0)
        return ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    // Ente: Argon2id then one libsodium secretstream message
    private fun decryptEnte(json: JSONObject, password: CharArray): ByteArray {
        val params = json.getJSONObject("kdfParams")
        val memory = params.getLong("memLimit")
        val iterations = params.getInt("opsLimit")
        require(memory in 8 * 1024L..MAX_ARGON2_BYTES && iterations in 1..MAX_ARGON2_ITERATIONS)
        val decoder = Base64.getDecoder()
        val encoded: ByteBuffer = Charsets.UTF_8.encode(java.nio.CharBuffer.wrap(password))
        val bytes = ByteArray(encoded.remaining()).also { encoded.get(it) }
        val key = try {
            argon2(bytes, decoder.decode(params.getString("salt")), (memory / 1024).toInt(), iterations)
        } finally {
            bytes.fill(0)
            encoded.array().fill(0)
        }
        return try {
            SecretStream.decrypt(key, decoder.decode(json.getString("encryptionNonce")),
                decoder.decode(json.getString("encryptedData"))) ?: throw WrongPasswordException()
        } finally {
            key.fill(0)
        }
    }

    companion object {
        private const val MAX_SCRYPT_BYTES = 256L * 1024 * 1024
        private const val MAX_ARGON2_BYTES = 1024L * 1024 * 1024
        private const val MAX_ARGON2_ITERATIONS = 32
    }
}
