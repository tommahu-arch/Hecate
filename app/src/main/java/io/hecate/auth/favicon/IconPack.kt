package io.hecate.auth.favicon

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

class PackIcon(val name: String, val issuers: List<String>, val file: String)

/**
 * An icon pack in the format of Aegis: a ZIP with images and a pack.json which says
 * for which services each one is. The ZIP is untrusted: its size and count are bounded
 * and its file names are never used to write.
 */
class IconPack(val name: String, val version: Int, val icons: List<PackIcon>) {

    private val byName: Map<String, PackIcon> by lazy {
        val map = HashMap<String, PackIcon>()
        // Declared services first, then display names
        icons.forEach { icon -> icon.issuers.forEach { map.getOrPut(normalize(it)) { icon } } }
        icons.forEach { icon -> map.getOrPut(normalize(icon.name)) { icon } }
        map.remove("")
        map
    }

    /**
     * The icon of an entry: its one-time code issuer, title or domain must be a name of the
     * icon, or else some whole words of its title. Parts of words never match.
     */
    fun match(title: String, issuer: String?, host: String?, baseDomain: String?): PackIcon? {
        val site = host?.removePrefix("www.")
        val exact = listOfNotNull(issuer, title, site, baseDomain, baseDomain?.substringBefore('.'))
        exact.forEach { name -> byName[normalize(name)]?.let { return it } }
        val words = normalize(title).split(SEPARATORS).filter { it.isNotEmpty() }
        for (length in words.size - 1 downTo 1) {
            for (start in 0..words.size - length) {
                val name = words.subList(start, start + length).joinToString(" ")
                if (name.length >= MIN_WORD_LENGTH) byName[name]?.let { return it }
            }
        }
        return null
    }

    fun search(query: String): List<PackIcon> {
        val text = normalize(query)
        return icons.filter { icon ->
            normalize(icon.name).contains(text) || icon.issuers.any { normalize(it).contains(text) }
        }
    }

    companion object {
        const val MAX_ZIP_BYTES = 20 * 1024 * 1024
        private const val MAX_ICONS = 10_000
        private const val MAX_FILE_BYTES = 512 * 1024
        private const val MAX_TOTAL_BYTES = 50 * 1024 * 1024
        private const val MAX_JSON_BYTES = 4 * 1024 * 1024
        private const val MAX_NAME_LENGTH = 100
        private const val MIN_WORD_LENGTH = 4
        private const val INDEX = "pack.json"
        private val EXTENSIONS = setOf("svg", "png", "jpg", "jpeg")
        private val SEPARATORS = Regex("[^\\p{L}\\p{N}.&+]+")

        private fun normalize(name: String) = name.trim().lowercase()

        /**
         * Write the pack of [zip] into the empty directory [target]
         */
        @Throws(IOException::class)
        fun extract(zip: File, target: File): IconPack {
            ZipFile(zip).use { archive ->
                fun read(path: String, limit: Int): ByteArray? {
                    val entry = archive.getEntry(path) ?: return null
                    return archive.getInputStream(entry).use { it.readAtMost(limit) }
                }
                val index = read(INDEX, MAX_JSON_BYTES) ?: throw IOException("Not an icon pack")
                val source = parse(String(index))
                if (source.icons.size > MAX_ICONS) throw IOException("Too many icons")
                var total = 0L
                val written = HashMap<String, String>()
                val icons = source.icons.mapNotNull { icon ->
                    val extension = icon.file.substringAfterLast('.').lowercase()
                    if (extension !in EXTENSIONS) return@mapNotNull null
                    val file = written[icon.file] ?: run {
                        val bytes = read(icon.file, MAX_FILE_BYTES) ?: return@mapNotNull null
                        total += bytes.size
                        if (total > MAX_TOTAL_BYTES) throw IOException("Icon pack too large")
                        "${written.size}.$extension".also {
                            File(target, it).writeBytes(bytes)
                            written[icon.file] = it
                        }
                    }
                    PackIcon(icon.name, icon.issuers, file)
                }
                if (icons.isEmpty()) throw IOException("No usable icon")
                val pack = IconPack(source.name, source.version, icons)
                File(target, INDEX).writeText(pack.toJson())
                return pack
            }
        }

        fun load(directory: File): IconPack? = try {
            parse(File(directory, INDEX).readText())
        } catch (e: IOException) {
            null
        }

        private fun java.io.InputStream.readAtMost(limit: Int): ByteArray? {
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = read(buffer)
                if (count < 0) return output.toByteArray()
                if (output.size() + count > limit) return null
                output.write(buffer, 0, count)
            }
        }

        @Throws(IOException::class)
        private fun parse(json: String): IconPack = try {
            val root = JSONObject(json)
            val array = root.getJSONArray("icons")
            val icons = (0 until array.length()).map { position ->
                val icon = array.getJSONObject(position)
                val file = icon.getString("filename")
                val issuers = icon.optJSONArray("issuer")
                    ?.let { list -> (0 until list.length()).map { list.getString(it).take(MAX_NAME_LENGTH) } }
                    .orEmpty()
                val name = if (icon.isNull("name")) file.substringAfterLast('/').substringBeforeLast('.')
                else icon.getString("name")
                PackIcon(name.take(MAX_NAME_LENGTH), issuers, file)
            }
            IconPack(root.getString("name").take(MAX_NAME_LENGTH), root.optInt("version"), icons)
        } catch (e: org.json.JSONException) {
            throw IOException("Invalid pack.json", e)
        }
    }

    private fun toJson(): String = JSONObject()
        .put("name", name)
        .put("version", version)
        .put("icons", JSONArray(icons.map {
            JSONObject().put("name", it.name).put("issuer", JSONArray(it.issuers)).put("filename", it.file)
        }))
        .toString()
}
