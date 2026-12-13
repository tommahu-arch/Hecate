package io.hecate.auth.favicon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IconPackTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val json = """{"name":"Test","version":3,"icons":[
        {"name":"PayPal","filename":"SVG/paypal.svg","issuer":["PayPal"]},
        {"name":"GitHub","filename":"SVG/github.svg","issuer":["github"]},
        {"filename":"SVG/x.svg","issuer":["X"]},
        {"name":"Script","filename":"run.sh","issuer":["script"]},
        {"name":"Missing","filename":"SVG/none.svg","issuer":["missing"]}]}"""

    private fun zip(files: Map<String, String>): File = folder.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { output ->
            files.forEach { (name, content) ->
                output.putNextEntry(ZipEntry(name))
                output.write(content.toByteArray())
            }
        }
    }

    private fun pack(): Pair<IconPack, File> {
        val target = folder.newFolder()
        val pack = IconPack.extract(zip(mapOf("pack.json" to json, "SVG/paypal.svg" to "p",
            "SVG/github.svg" to "g", "SVG/x.svg" to "x", "run.sh" to "s")), target)
        return pack to target
    }

    private fun IconPack.find(title: String, host: String? = null, base: String? = null, issuer: String? = null) =
        match(title, issuer, host, base)?.name

    @Test
    fun usableImagesAreExtractedUnderOurOwnNames() {
        val (pack, target) = pack()
        assertEquals(listOf("PayPal", "GitHub", "x"), pack.icons.map { it.name })
        assertEquals(setOf("pack.json", "0.svg", "1.svg", "2.svg"), target.list()!!.toSet())
        assertEquals(pack.icons.map { it.name }, IconPack.load(target)!!.icons.map { it.name })
    }

    @Test
    fun matchesNamesDomainsAndWholeWords() {
        val pack = pack().first
        assertEquals("PayPal", pack.find("paypal"))
        assertEquals("PayPal", pack.find("Money", "www.paypal.com", "paypal.com"))
        assertEquals("GitHub", pack.find("GitHub work account"))
        assertEquals("GitHub", pack.find("Code", issuer = "GitHub"))
        assertEquals("x", pack.find("Social", "x.com", "x.com"))
        // Neither a part of a word nor a short word of a title
        assertNull(pack.find("paypalike"))
        assertNull(pack.find("Room x key"))
    }

    @Test
    fun aZipWithoutAnIndexIsRefused() {
        assertThrows(IOException::class.java) {
            IconPack.extract(zip(mapOf("a.svg" to "a")), folder.newFolder())
        }
        assertThrows(IOException::class.java) {
            IconPack.extract(zip(mapOf("pack.json" to "not json")), folder.newFolder())
        }
    }
}
