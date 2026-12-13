package io.hecate.auth.favicon

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest

/**
 * The one icon pack kept in private storage. All functions block: call them off the main thread.
 */
class IconPackStore(context: Context) {

    private val appContext = context.applicationContext
    private val directory = File(appContext.filesDir, "icon_pack")
    private val preferences = appContext.getSharedPreferences("icon_pack", Context.MODE_PRIVATE)

    fun pack(): IconPack? = IconPack.load(directory)

    fun read(icon: PackIcon): ByteArray? = try {
        File(directory, icon.file).readBytes()
    } catch (e: IOException) {
        null
    }

    fun remove() {
        directory.deleteRecursively()
        preferences.edit { clear() }
    }

    /**
     * The last release of aegis-simple-icons, only downloaded if it is not the installed one
     */
    @Throws(IOException::class)
    fun installDefault(): IconPack {
        val release = try {
            JSONObject(String(download(URL(DEFAULT_RELEASE))))
        } catch (e: JSONException) {
            throw IOException("Unexpected answer", e)
        }
        val tag = release.optString("tag_name")
        pack()?.let { if (tag.isNotEmpty() && preferences.getString(TAG_KEY, null) == tag) return it }
        val assets = release.optJSONArray("assets") ?: throw IOException("No release")
        val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".zip") } ?: throw IOException("No ZIP file")
        val url = URL(asset.optString("browser_download_url"))
        if (url.protocol != "https") throw IOException("Not HTTPS")
        val bytes = download(url)
        val digest = asset.optString("digest")
        if (digest.startsWith("sha256:") && digest.removePrefix("sha256:") != sha256(bytes))
            throw IOException("Checksum mismatch")
        return install(bytes.inputStream(), tag)
    }

    @Throws(IOException::class)
    fun installFromUrl(address: String): IconPack {
        val url = URL(address.trim())
        if (url.protocol != "https") throw IOException("Not HTTPS")
        return install(download(url).inputStream(), null)
    }

    @Throws(IOException::class)
    fun installFromFile(uri: Uri): IconPack =
        appContext.contentResolver.openInputStream(uri)?.use { install(it, null) }
            ?: throw IOException("Unreadable file")

    private fun download(url: URL): ByteArray =
        FaviconFetcher(maxBytes = IconPack.MAX_ZIP_BYTES, totalTimeoutMillis = DOWNLOAD_TIMEOUT_MILLIS)
            .fetch(listOf(url), { false }) { it }
            ?: throw IOException("Download failed")

    /** The installed pack is only replaced once the new one is complete */
    private fun install(input: InputStream, tag: String?): IconPack {
        val zip = File.createTempFile("pack", ".zip", appContext.cacheDir)
        val staging = File(appContext.filesDir, "icon_pack_new")
        try {
            zip.outputStream().use { output ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > IconPack.MAX_ZIP_BYTES) throw IOException("File too large")
                    output.write(buffer, 0, count)
                }
            }
            staging.deleteRecursively()
            if (!staging.mkdirs()) throw IOException("Cannot create directory")
            val pack = IconPack.extract(zip, staging)
            directory.deleteRecursively()
            if (!staging.renameTo(directory)) throw IOException("Cannot install the pack")
            preferences.edit { putString(TAG_KEY, tag) }
            return pack
        } finally {
            zip.delete()
            staging.deleteRecursively()
        }
    }

    private fun sha256(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    companion object {
        private const val DEFAULT_RELEASE =
            "https://api.github.com/repos/alexbakker/aegis-simple-icons/releases/latest"
        private const val TAG_KEY = "tag"
        private const val DOWNLOAD_TIMEOUT_MILLIS = 120_000
    }
}
