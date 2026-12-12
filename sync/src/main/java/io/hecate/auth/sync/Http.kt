package io.hecate.auth.sync

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class HttpAnswer(val code: Int, val body: ByteArray)

fun interface Http {
    fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer
}

/** HTTPS only, no redirects followed, bounded answer size: remote data is not trusted. */
class UrlHttp(private val maxBytes: Int = 64 * 1024 * 1024) : Http {
    override fun send(method: String, url: String, headers: Map<String, String>, body: ByteArray?): HttpAnswer {
        require(url.startsWith("https://"))
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 20_000
            connection.readTimeout = 60_000
            connection.useCaches = false
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            val answer = ByteArrayOutputStream()
            stream?.use {
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = it.read(buffer)
                    if (read < 0) break
                    if (answer.size() + read > maxBytes) throw IOException("The server answer is too large")
                    answer.write(buffer, 0, read)
                }
            }
            return HttpAnswer(code, answer.toByteArray())
        } finally {
            connection.disconnect()
        }
    }
}
