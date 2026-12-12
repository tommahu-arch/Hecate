package io.hecate.auth.sync

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PCloudTest {
    private val auth = PCloudAuth("id", "https://localhost/cb")
    private val access = PCloudAccess("eapi.pcloud.com", "secretToken")
    private val sent = mutableListOf<Pair<String, Map<String, String>>>()

    private fun store(vararg answers: String): PCloudStore {
        val queue = answers.toMutableList()
        return PCloudStore(access) { _, url, headers, _ ->
            sent.add(url to headers)
            HttpAnswer(200, queue.removeAt(0).toByteArray())
        }
    }

    private fun answer(fragment: String) = auth.answer("https://localhost/cb#$fragment", "s1")

    @Test
    fun grantsOnMatchingStateAndKnownHost() {
        val granted = answer("access_token=abc&state=s1&hostname=eapi.pcloud.com") as PCloudAuth.Answer.Granted
        assertEquals("abc", granted.access.token)
    }

    @Test
    fun refusesWrongStateAndForeignHost() {
        assertTrue(answer("access_token=abc&state=other&hostname=eapi.pcloud.com") is PCloudAuth.Answer.Refused)
        assertTrue(answer("access_token=abc&state=s1&hostname=evil.example") is PCloudAuth.Answer.Refused)
        assertNull(PCloudAccess.parse("evil.example\nabc"))
    }

    @Test
    fun redirectMustMatchExactly() {
        assertTrue(auth.isRedirect("https://localhost/cb#x=1"))
        assertTrue(!auth.isRedirect("https://localhost/cb.evil.example/"))
    }

    @Test
    fun tokenIsNotPrinted() {
        assertTrue("secretToken" !in access.toString())
    }

    @Test
    fun statReadsTheSha1() {
        val entry = store(
            """{"result":0,"sha1":"aa11","metadata":{"isfolder":false,"fileid":7,"name":"v.kdbx","size":3}}"""
        ).stat(7)
        assertEquals("aa11", entry.revision)
        assertEquals("Bearer secretToken", sent[0].second["Authorization"])
    }

    @Test
    fun folderIsCreatedIfMissing() {
        val folder = store(
            """{"result":0,"created":true,"metadata":{"isfolder":true,"folderid":9,"name":"Hecate"}}"""
        ).folder(0, "Hecate")
        assertEquals(9, folder.id)
        assertTrue("createfolderifnotexists?folderid=0&name=Hecate" in sent[0].first)
    }

    @Test
    fun downloadDoesNotSendTheToken() {
        val bytes = store("""{"result":0,"hosts":["c1.pcloud.com"],"path":"/x"}""", "data").get(7)
        assertArrayEquals("data".toByteArray(), bytes)
        assertTrue(sent[1].second.isEmpty())
    }

    @Test
    fun downloadRefusesForeignHost() {
        assertThrows(IOException::class.java) {
            store("""{"result":0,"hosts":["pcloud.com.evil.example"],"path":"/x"}""").get(7)
        }
        assertEquals(1, sent.size)
    }

    @Test
    fun errorsAndGarbageBecomeIOException() {
        assertThrows(IOException::class.java) { store("""{"result":2000}""").list(0) }
        assertThrows(IOException::class.java) { store("<html>").list(0) }
    }
}
