package io.hecate.auth.favicon

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads the icon of a website, in the order KeePassXC tries, from the site itself only
 * and over HTTPS only. No third party learns which sites are in the database.
 * Everything received is untrusted: size, redirects and duration are bounded.
 */
class FaviconFetcher(
    private val open: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    private val now: () -> Long = System::currentTimeMillis,
    private val maxBytes: Int = MAX_BYTES,
    private val totalTimeoutMillis: Int = TOTAL_TIMEOUT_MILLIS
) {

    /**
     * First address of [candidates] whose content [decode] accepts, null if none
     */
    fun <T> fetch(candidates: List<URL>, isCancelled: () -> Boolean, decode: (ByteArray) -> T?): T? {
        val deadline = now() + totalTimeoutMillis
        for (candidate in candidates) {
            if (isCancelled() || now() > deadline) return null
            val bytes = try {
                download(candidate, deadline)
            } catch (e: IOException) {
                null
            } catch (e: RuntimeException) {
                null
            }
            bytes?.let(decode)?.let { return it }
        }
        return null
    }

    private fun download(url: URL, deadline: Long): ByteArray? {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val connection = open(current)
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = TIMEOUT_MILLIS
                connection.readTimeout = TIMEOUT_MILLIS
                // Not the default one, which names the device
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")
                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_OK)
                    return read(connection, deadline)
                if (code !in REDIRECTS) return null
                val location = connection.getHeaderField("Location") ?: return null
                current = URL(current, location)
                if (current.protocol != "https" || current.userInfo != null) return null
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun read(connection: HttpURLConnection, deadline: Long): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        connection.inputStream.use { input ->
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > maxBytes || now() > deadline) return null
                output.write(buffer, 0, count)
            }
        }
        return output.toByteArray().takeIf { it.isNotEmpty() }
    }

    companion object {
        const val MAX_BYTES = 1024 * 1024
        private const val MAX_REDIRECTS = 5
        private const val TIMEOUT_MILLIS = 5_000
        private const val TOTAL_TIMEOUT_MILLIS = 15_000
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)
        private val SCHEME = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://")
        private val IPV4 = Regex("^[0-9]{1,3}(\\.[0-9]{1,3}){3}$")

        /**
         * The HTTPS address of the site of an entry URL, without credentials, query nor fragment.
         * Null if the URL does not name a website.
         */
        fun siteUrl(entryUrl: String): URL? {
            val text = entryUrl.trim()
            if (text.isEmpty() || text.any { it.isWhitespace() || it == '{' }) return null
            val scheme = SCHEME.find(text)?.groupValues?.get(1)?.lowercase()
            if (scheme != null && scheme != "https" && scheme != "http") return null
            return try {
                val url = URL(if (scheme == null) "https://$text" else text)
                val port = if (scheme == "http" && url.port == 80) -1 else url.port
                // A bare word is a note rather than an address
                if (url.host.none { it == '.' || it == ':' }) null
                else URL("https", url.host, port, url.path)
            } catch (e: IOException) {
                null
            }
        }

        fun isIpAddress(host: String): Boolean = host.contains(':') || IPV4.matches(host)

        /**
         * Addresses to try for [site]: next to the page, at the root, then on [baseDomain]
         */
        fun candidates(site: URL, baseDomain: String?): List<URL> {
            val candidates = mutableListOf<URL>()
            if (site.path.isNotEmpty())
                candidates.add(URL(site, "./favicon.ico"))
            candidates.add(URL(site, "/favicon.ico"))
            if (!baseDomain.isNullOrEmpty() && baseDomain != site.host && !isIpAddress(site.host))
                candidates.add(URL("https", baseDomain, "/favicon.ico"))
            return candidates.distinctBy { it.toString() }
        }
    }
}
