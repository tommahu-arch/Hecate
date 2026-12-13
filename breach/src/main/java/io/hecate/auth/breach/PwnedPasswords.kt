package io.hecate.auth.breach

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.CharBuffer
import java.security.MessageDigest

/**
 * The Pwned Passwords range API (haveibeenpwned.com): only the first 5 hexadecimal characters of the SHA-1 of
 * the password are sent, the server answers with all the endings it knows for them, and the comparison is made
 * here. The answer is padded so that its size says nothing.
 */
class PwnedPasswords(private val fetch: (url: String) -> ByteArray = ::download) : BreachSource {

    override fun count(password: CharArray): Long {
        val hash = sha1(password)
        val suffix = hash.substring(PREFIX)
        var lines = 0
        var found = 0L
        String(fetch(URL_RANGE + hash.substring(0, PREFIX)), Charsets.US_ASCII).lineSequence()
            .filter { it.isNotBlank() }
            .forEach { line ->
                val match = LINE.matchEntire(line.trim()) ?: throw IOException("Unexpected answer")
                lines++
                if (match.groupValues[1].equals(suffix, ignoreCase = true)) {
                    found = match.groupValues[2].toLong()
                }
            }
        // Nothing at all would pass for a clean password
        if (lines == 0) throw IOException("Empty answer")
        return found
    }

    companion object {
        private const val URL_RANGE = "https://api.pwnedpasswords.com/range/"
        private const val PREFIX = 5
        private const val MAX_SIZE = 4 * 1024 * 1024
        private const val TIMEOUT_MS = 15_000
        private val LINE = Regex("([0-9A-Fa-f]{35}):([0-9]{1,18})")

        private fun sha1(password: CharArray): String {
            val buffer = Charsets.UTF_8.encode(CharBuffer.wrap(password))
            val bytes = ByteArray(buffer.remaining()).also { buffer.get(it) }
            return try {
                MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02X".format(it) }
            } finally {
                bytes.fill(0)
                if (buffer.hasArray()) buffer.array().fill(0)
            }
        }

        private fun download(url: String): ByteArray {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Add-Padding", "true")
                connection.setRequestProperty("User-Agent", "password-check")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                    throw IOException("HTTP ${connection.responseCode}")
                }
                val output = ByteArrayOutputStream()
                connection.inputStream.use { input ->
                    val chunk = ByteArray(8192)
                    while (true) {
                        val read = input.read(chunk)
                        if (read < 0) break
                        if (output.size() + read > MAX_SIZE) throw IOException("Answer too large")
                        output.write(chunk, 0, read)
                    }
                }
                return output.toByteArray()
            } finally {
                connection.disconnect()
            }
        }
    }
}
