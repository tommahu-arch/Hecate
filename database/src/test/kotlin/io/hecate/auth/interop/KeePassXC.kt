package io.hecate.auth.interop

import org.junit.Assume.assumeTrue
import org.w3c.dom.Element
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/** A test vault opened with keepassxc-cli, protected by a password and a key file. */
class KeePassXC(private val database: File, private val keyFile: File) {

    fun import(xml: File) {
        run("import", "-p", "--set-key-file", keyFile.path, "-t", "100", xml.path, database.path,
            input = "$PASSWORD\n$PASSWORD\n")
    }

    fun create() {
        run("db-create", "-p", "--set-key-file", keyFile.path, "-t", "100", database.path,
            input = "$PASSWORD\n$PASSWORD\n")
    }

    fun command(name: String, vararg arguments: String): String =
        run(name, "-k", keyFile.path, database.path, *arguments, input = "$PASSWORD\n")

    fun info(): String = command("db-info")

    /**
     * Everything KeePassXC reads from the database, as comparable lines. Its XML export has no attachment
     * data, so attachments of current entries are extracted one by one.
     */
    fun snapshot(): List<String> {
        val xml = command("export")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(xml.byteInputStream())
        val lines = mutableListOf<String>()
        describe(document.documentElement, "", lines)
        val root = document.documentElement.children("Root").single().children("Group").single()
        attachments(root, "", lines)
        return lines
    }

    private fun describe(element: Element, path: String, lines: MutableList<String>) {
        val name = element.tagName
        if (name in VOLATILE) return
        // KeePassXC sets this one itself when it reads custom data
        if (name == "Item" && element.childText("Key") == "_LAST_MODIFIED") return
        if (name == "Binaries" && element.children().isEmpty()) return
        // Reference numbers are internal to a file
        if (name == "Value" && element.hasAttribute("Ref")) return

        val here = when (name) {
            "Group", "Entry" -> "$path/$name[${element.childText("UUID")}]"
            "String", "Binary", "Item" -> "$path/$name[${element.childText("Key")}]"
            else -> "$path/$name"
        }
        val children = element.children()
        if (children.isEmpty()) {
            val attributes = if (element.getAttribute("ProtectInMemory") == "True") " (protected)" else ""
            lines.add("$here$attributes = ${readable(name, element.textContent)}")
        } else {
            // The order of fields carries no meaning, the order of history does
            children.sortedBy { if (it.tagName in UNORDERED) it.tagName + it.childText("Key") else "" }
                .forEach { describe(it, here, lines) }
        }
    }

    /** Dates are exported as text from KDBX 3 files and as base64 seconds since year 1 from KDBX 4. */
    private fun readable(name: String, value: String): String {
        val date = name.endsWith("Changed") || name.endsWith("Time") || name == "LocationChanged"
        if (!date || value.length != 12 || !value.endsWith("=")) return value
        val bytes = java.util.Base64.getDecoder().decode(value)
        val seconds = bytes.foldRight(0L) { byte, total -> (total shl 8) or (byte.toLong() and 0xff) }
        return java.time.Instant.ofEpochSecond(seconds - SECONDS_FROM_YEAR_1_TO_1970).toString()
    }

    /** The file format, such as 4.0. */
    fun version(): String = database.inputStream().use {
        val header = ByteArray(12)
        java.io.DataInputStream(it).readFully(header)
        "${header[10]}.${header[8]}"
    }

    private fun attachments(group: Element, path: String, lines: MutableList<String>) {
        group.children("Entry").forEach { entry ->
            val title = entry.children("String").first { it.childText("Key") == "Title" }.childText("Value")
            entry.children("Binary").forEach { binary ->
                val attachment = binary.childText("Key")
                val output = File(database.parentFile, "attachment.tmp").apply { delete() }
                command("attachment-export", path + title, attachment, output.path)
                val hash = MessageDigest.getInstance("SHA-256").digest(output.readBytes())
                    .joinToString("") { "%02x".format(it) }
                lines.add("attachment $path$title/$attachment = ${output.length()} bytes $hash")
            }
        }
        group.children("Group").forEach {
            attachments(it, path + it.childText("Name") + "/", lines)
        }
    }

    private fun Element.children(tag: String? = null): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
            .filter { tag == null || it.tagName == tag }

    private fun Element.childText(tag: String): String = children(tag).firstOrNull()?.textContent.orEmpty()

    private fun run(vararg arguments: String, input: String): String {
        val error = File(database.parentFile, "keepassxc.err")
        val output = File(database.parentFile, "keepassxc.out")
        val process = ProcessBuilder("keepassxc-cli", *arguments)
            .redirectError(error)
            .redirectOutput(output)
            .start()
        process.outputStream.use { it.write(input.toByteArray()) }
        check(process.waitFor(60, TimeUnit.SECONDS)) { "keepassxc-cli ${arguments[0]} did not finish" }
        check(process.exitValue() == 0) { "keepassxc-cli ${arguments[0]}: ${error.readText()}" }
        return output.readText()
    }

    companion object {
        const val PASSWORD = "test pässword"
        private const val SECONDS_FROM_YEAR_1_TO_1970 = 62135596800L

        /** Bookkeeping that legitimately changes from one program or save to another. */
        private val UNORDERED = setOf("String", "Binary", "Item")

        private val VOLATILE = setOf(
            "Generator", "HeaderHash", "SettingsChanged", "LastAccessTime", "UsageCount",
            "LastSelectedGroup", "LastTopVisibleGroup", "LastTopVisibleEntry"
        )

        fun assumeAvailable() {
            val available = try {
                ProcessBuilder("keepassxc-cli", "--version").start().waitFor() == 0
            } catch (e: java.io.IOException) {
                false
            }
            assumeTrue("keepassxc-cli is not installed", available)
        }
    }
}
