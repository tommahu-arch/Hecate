package io.hecate.auth.otp

import io.hecate.auth.otp.importer.ExistingEntry
import io.hecate.auth.otp.importer.ImportedCode
import io.hecate.auth.otp.importer.OtpImporter
import io.hecate.auth.otp.importer.OtpMatcher
import io.hecate.auth.otp.importer.PasswordRequiredException
import io.hecate.auth.otp.importer.Proposal
import io.hecate.auth.otp.importer.SkippedCode
import io.hecate.auth.otp.importer.UnknownExportException
import io.hecate.auth.otp.importer.WrongPasswordException
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * aegis_*.json are the test vaults of Aegis, ente_* were written with libsodium as Ente does.
 * The password of the encrypted ones is "test".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OtpImporterTest {

    // The native Argon2 of the app cannot be loaded here
    private val importer = OtpImporter { password, salt, memory, iterations ->
        val generator = Argon2BytesGenerator()
        generator.init(Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withSalt(salt)
            .withMemoryAsKB(memory).withIterations(iterations).withParallelism(1)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13).build())
        ByteArray(32).also { generator.generateBytes(password, it) }
    }

    private fun file(name: String) = javaClass.getResourceAsStream("/otpimport/$name")!!.readBytes()

    private fun describe(code: ImportedCode): String {
        val element = OtpEntryFields.parseOTPUri(code.uri)!!
        return "${element.type} ${element.tokenType} ${element.algorithm} ${element.digits} " +
                "${if (element.type == OtpType.HOTP) element.counter else element.period} ${code.issuer} ${code.account}"
    }

    @Test
    fun readsAnEnteTextExportWithoutItsTrash() {
        val codes = importer.read(file("ente_plain.txt"), null).codes
        assertEquals(listOf("TOTP RFC6238 SHA1 6 30 GitHub alice@example.com",
            "HOTP RFC4226 SHA256 8 7 Bank bob",
            "TOTP steam SHA1 5 30 Steam carol"), codes.map(::describe))
        assertArrayEquals("JBSWY3DPEHPK3PXP".toCharArray(),
            OtpEntryFields.parseOTPUri(codes[0].uri)!!.getBase32Secret())
    }

    @Test
    fun decryptsAnEnteExport() {
        val plain = importer.read(file("ente_plain.txt"), null)
        val encrypted = importer.read(file("ente_encrypted.json"), "test".toCharArray())
        assertEquals(plain.codes.map { it.uri }, encrypted.codes.map { it.uri })
        assertThrows(PasswordRequiredException::class.java) { importer.read(file("ente_encrypted.json"), null) }
        assertThrows(WrongPasswordException::class.java) {
            importer.read(file("ente_encrypted.json"), "tset".toCharArray())
        }
    }

    @Test
    fun readsAegisExportsPlainAndEncrypted() {
        val plain = importer.read(file("aegis_plain.json"), null)
        assertEquals(7, plain.codes.size)
        assertEquals("Deno", plain.codes.first().issuer)
        assertEquals(listOf(3, 3, 1), listOf("totp", "hotp", "steam").map { type ->
            plain.codes.count {
                val element = OtpEntryFields.parseOTPUri(it.uri)!!
                when (type) {
                    "steam" -> element.tokenType == OtpTokenType.STEAM
                    "hotp" -> element.type == OtpType.HOTP
                    else -> element.tokenType == OtpTokenType.RFC6238
                }
            }
        })
        val encrypted = importer.read(file("aegis_encrypted.json"), "test".toCharArray())
        assertEquals(plain.codes.map { it.uri }, encrypted.codes.map { it.uri })
        assertThrows(WrongPasswordException::class.java) {
            importer.read(file("aegis_encrypted.json"), "no".toCharArray())
        }
    }

    @Test
    fun saysWhatCannotBeImported() {
        val result = importer.read(("otpauth://motp/a:b?secret=JBSWY3DPEHPK3PXP\n" +
                "otpauth://totp/c:d?secret=\notpauth://totp/e:f?secret=JBSWY3DPEHPK3PXP&algorithm=MD5")
            .toByteArray(), null)
        assertTrue(result.codes.isEmpty())
        assertEquals(listOf(SkippedCode.Reason.TYPE_NOT_SUPPORTED, SkippedCode.Reason.INVALID,
            SkippedCode.Reason.INVALID), result.skipped.map { it.reason })
        assertThrows(UnknownExportException::class.java) { importer.read("hello".toByteArray(), null) }
    }

    @Test
    fun keepsAHashInAName() {
        val code = importer.read("otpauth://totp/Shop:user#1?secret=JBSWY3DPEHPK3PXP&issuer=Shop"
            .toByteArray(), null).codes.single()
        assertEquals("user#1", code.account)
    }

    private fun code(issuer: String, account: String, secret: String) =
        ImportedCode(issuer, account, "", secret.toByteArray())

    private fun entry(id: Int, title: String, username: String = "", host: String? = null, secret: String? = null) =
        ExistingEntry(id, title, username, host, secret?.toByteArray(), secret != null)

    private fun match(codes: List<ImportedCode>, vararg entries: ExistingEntry<Int>) =
        OtpMatcher.match(codes, entries.toList()).map {
            when (it) {
                null -> "repeated"
                is Proposal.Present -> "present ${it.id}"
                is Proposal.Add -> "add ${it.id}"
                is Proposal.Choose -> "choose ${it.candidates}"
                is Proposal.Conflict -> "conflict ${it.id}"
                is Proposal.New -> "new"
            }
        }

    @Test
    fun addsOnlyWhenServiceAndAccountMatchOneEntry() {
        assertEquals(listOf("add 1", "choose [2, 3]", "choose [4]", "new"), match(
            listOf(code("PayPal", "me@x.org", "a"), code("Google", "me@x.org", "b"),
                code("GitHub", "other", "c"), code("Pay", "me@x.org", "d")),
            entry(1, "Money", "me@x.org", "www.paypal.com"),
            entry(2, "Google", "me@x.org"), entry(3, "Google perso", "me@x.org"),
            entry(4, "GitHub", "me")))
    }

    @Test
    fun anotherAccountWithoutAnEntryIsSimplyNew() {
        assertEquals(listOf("add 1", "add 2", "new"), match(
            listOf(code("Google", "alice@x.org", "a"), code("Google", "bob@x.org", "b"),
                code("Google", "carol@x.org", "c")),
            entry(1, "Google", "alice@x.org"), entry(2, "Google", "bob@x.org")))
    }

    @Test
    fun neverProposesToReplaceACode() {
        assertEquals(listOf("present 1", "conflict 1", "repeated", "add 2", "conflict 2"), match(
            listOf(code("A-site", "me", "old"), code("A-site", "me", "new"), code("A-site", "me", "old"),
                code("B-site", "me", "one"), code("B-site", "me", "two")),
            entry(1, "A-site", "me", secret = "old"), entry(2, "B-site", "me")))
    }
}
