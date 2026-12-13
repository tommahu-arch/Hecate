package io.hecate.auth.favicon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

class FaviconFetcherTest {

    private class Answer(val code: Int, val body: ByteArray = byteArrayOf(), val location: String? = null)

    private val asked = mutableListOf<String>()

    private fun fetcher(answers: Map<String, Answer>) = FaviconFetcher(open = { url ->
        asked.add(url.toString())
        val answer = answers[url.toString()] ?: Answer(404)
        object : HttpURLConnection(url) {
            override fun connect() {}
            override fun disconnect() {}
            override fun usingProxy() = false
            override fun getResponseCode() = answer.code
            override fun getInputStream(): InputStream = ByteArrayInputStream(answer.body)
            override fun getHeaderField(name: String?) = answer.location.takeIf { name == "Location" }
        }
    })

    private fun fetch(answers: Map<String, Answer>, vararg urls: String) =
        fetcher(answers).fetch(urls.map { URL(it) }, { false }) { String(it).takeIf { text -> text != "page" } }

    private fun site(url: String) = FaviconFetcher.siteUrl(url)?.toString()

    @Test
    fun entryUrlBecomesAnHttpsSiteWithoutSecrets() {
        assertEquals("https://example.com/login", site("http://user:pw@example.com:80/login?token=1#x"))
        assertEquals("https://example.com", site(" example.com "))
        assertEquals("https://example.com:8443/", site("https://example.com:8443/"))
    }

    @Test
    fun otherUrlsAreLeftAlone() {
        listOf("", "androidapp://com.example", "ssh://host.org", "ftp://host.org", "my router",
            "localhost", "{REF:A@I:123}").forEach { assertNull(it, site(it)) }
    }

    @Test
    fun candidatesFollowKeePassXCOrder() {
        assertEquals(
            listOf("https://login.example.com/a/favicon.ico", "https://login.example.com/favicon.ico",
                "https://example.com/favicon.ico"),
            FaviconFetcher.candidates(URL("https://login.example.com/a/b"), "example.com").map { it.toString() }
        )
        assertEquals(
            listOf("https://192.168.1.1/favicon.ico"),
            FaviconFetcher.candidates(URL("https://192.168.1.1"), "1.1").map { it.toString() }
        )
    }

    @Test
    fun nextCandidateIsTriedUntilAnImage() {
        val answers = mapOf(
            "https://a.org/x" to Answer(200, "page".toByteArray()),
            "https://b.org/x" to Answer(200, "icon".toByteArray())
        )
        assertEquals("icon", fetch(answers, "https://none.org/x", "https://a.org/x", "https://b.org/x"))
    }

    @Test
    fun redirectsStayInHttps() {
        val answers = mapOf(
            "https://a.org/x" to Answer(302, location = "/y"),
            "https://a.org/y" to Answer(200, "icon".toByteArray()),
            "https://b.org/x" to Answer(301, location = "http://b.org/y")
        )
        assertEquals("icon", fetch(answers, "https://a.org/x"))
        assertNull(fetch(answers, "https://b.org/x"))
        assertEquals(false, asked.any { it.startsWith("http:") })
    }

    @Test
    fun endlessRedirectsAndLargeFilesAreDropped() {
        val answers = mapOf(
            "https://a.org/x" to Answer(302, location = "/x"),
            "https://b.org/x" to Answer(200, ByteArray(FaviconFetcher.MAX_BYTES + 1) { 'a'.code.toByte() })
        )
        assertNull(fetch(answers, "https://a.org/x"))
        assertEquals(6, asked.size)
        assertNull(fetch(answers, "https://b.org/x"))
    }
}
