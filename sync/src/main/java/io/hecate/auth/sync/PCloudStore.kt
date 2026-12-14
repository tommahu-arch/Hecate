package io.hecate.auth.sync

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/** pCloud's HTTP JSON API. The revision of a file is its SHA-1, returned in both regions. */
class PCloudStore(private val access: PCloudAccess, private val http: Http = UrlHttp()) : RemoteStore {

    init {
        require(access.valid())
    }

    override fun list(folderId: Long): List<RemoteEntry> = parsing {
        val contents = call("listfolder", "folderid=$folderId").getJSONObject("metadata").getJSONArray("contents")
        (0 until contents.length()).map { entry(contents.getJSONObject(it)) }
    }

    override fun stat(fileId: Long): RemoteEntry = parsing {
        val answer = call("checksumfile", "fileid=$fileId")
        entry(answer.getJSONObject("metadata")).copy(revision = answer.getString("sha1"))
    }

    override fun folder(parentId: Long, name: String): RemoteEntry = parsing {
        val answer = call("createfolderifnotexists", "folderid=$parentId&name=${encode(name)}")
        entry(answer.getJSONObject("metadata"))
    }

    override fun get(fileId: Long): ByteArray = parsing {
        val link = call("getfilelink", "fileid=$fileId")
        val host = link.getJSONArray("hosts").getString(0)
        val path = link.getString("path")
        // The link is signed: the token is not sent to the content server
        if (!isContentHost(host) || !path.startsWith("/")) throw unexpected()
        val answer = http.send("GET", "https://$host$path", emptyMap(), null)
        if (answer.code !in 200..299) throw IOException("pCloud answered with error ${answer.code}")
        answer.body
    }

    override fun put(folderId: Long, name: String, content: ByteArray): RemoteEntry = parsing {
        // An existing file of that name is overwritten, pCloud keeps the old one as a revision
        val answer = call(
            "uploadfile", "folderid=$folderId&filename=${encode(name)}&nopartial=1", "PUT", content
        )
        val id = entry(answer.getJSONArray("metadata").getJSONObject(0)).id
        stat(id)
    }

    private fun entry(json: JSONObject): RemoteEntry {
        val folder = json.getBoolean("isfolder")
        return RemoteEntry(
            id = json.getLong(if (folder) "folderid" else "fileid"),
            name = json.getString("name"),
            isFolder = folder,
            size = json.optLong("size", 0),
            parentId = json.optLong("parentfolderid", 0),
        )
    }

    private fun call(method: String, params: String, verb: String = "GET", body: ByteArray? = null): JSONObject {
        val answer = http.send(
            verb, "https://${access.host}/$method?$params",
            mapOf("Authorization" to "Bearer ${access.token}"), body
        )
        if (answer.code !in 200..299) throw IOException("pCloud answered with error ${answer.code}")
        val json = JSONObject(String(answer.body, Charsets.UTF_8))
        when (val result = json.getInt("result")) {
            0 -> return json
            1000, 2000 -> throw IOException("pCloud refused access ($result), sign in again")
            2008 -> throw IOException("The pCloud storage is full")
            // The method name only: the parameters may name the user's files
            else -> throw IOException("pCloud answered with error $result ($method)")
        }
    }

    private inline fun <T> parsing(block: () -> T): T = try {
        block()
    } catch (e: JSONException) {
        throw unexpected()
    }

    private fun unexpected() = IOException("Unexpected answer from pCloud")

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Content servers are pCloud's own, such as c63.pcloud.com. */
    private fun isContentHost(host: String): Boolean {
        val label = host.removeSuffix(".pcloud.com")
        return label != host && label.isNotEmpty() && label.all { it.isLetterOrDigit() || it == '-' || it == '.' }
    }
}
