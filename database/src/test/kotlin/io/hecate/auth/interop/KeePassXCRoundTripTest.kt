package io.hecate.auth.interop

import io.hecate.auth.database.crypto.EncryptionAlgorithm
import io.hecate.auth.database.crypto.kdf.KdfFactory
import io.hecate.auth.database.crypto.kdf.Limits
import io.hecate.auth.database.element.Database
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.MasterCredential
import io.hecate.auth.encrypt.NativeLib
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Databases go back and forth between KeePassXC and the code the app loads and saves with.
 * Only generated data: never point these tests at a real vault.
 */
@RunWith(RobolectricTestRunner::class)
class KeePassXCRoundTripTest {

    @get:Rule
    val temporary = TemporaryFolder()

    private lateinit var keyFile: File
    private val opened = mutableListOf<Database>()
    private var saves = 0

    @Before
    fun setUp() {
        KeePassXC.assumeAvailable()
        // By full path first: loading by name may pick the system's libargon2, which has no JNI functions
        val hostCrypto = System.getProperty("hecate.hostCrypto")
        System.load("$hostCrypto/libargon2.so")
        assertTrue("Native crypto did not load", NativeLib.init())
        keyFile = File(temporary.root, "vault.keyx")
        keyFile.outputStream().use { MasterCredential.createKeyFile(it) }
    }

    @After
    fun tearDown() {
        opened.forEach { it.clearAndClose() }
    }

    @Test
    fun savingKeepsEverything() {
        val original = fixture()
        val before = original.second.snapshot()
        // Guards against a comparison that passes because it looks at too little
        listOf(
            "attachment Rich entry/notes.txt = 14 bytes", "attachment Rich entry/data ü.bin = 4096 bytes",
            "/History/", "CustomIcons/Icon/Data", "CustomIconUUID", "[Custom protected]/Value (protected)",
            "[otp]", "Deep entry", "[fixture]/Value = kept", "DeletedObject/UUID"
        ).forEach { expected -> assertTrue(expected, before.any { expected in it }) }

        val (_, after) = save(load(original.first))

        assertSame(before, after.snapshot())
    }

    @Test
    fun argon2idSurvivesBothDirections() {
        val original = fixture()
        val before = original.second.snapshot()

        val database = load(original.first)
        database.kdfEngine = KdfFactory.argon2idKdf
        val (file, keePassXC) = save(database)
        assertTrue(keePassXC.info(), "Argon2id" in keePassXC.info())
        assertSame(before, keePassXC.snapshot())

        keePassXC.command("edit", "-u", "bob", "Plain entry")
        val (_, again) = save(load(file))
        assertTrue(again.info(), "Argon2id" in again.info())
        assertEquals("bob\n", again.command("show", "-a", "UserName", "Plain entry"))
    }

    @Test
    fun otherCiphersAndKdfs() {
        val original = fixture()
        val before = original.second.snapshot()

        listOf(
            EncryptionAlgorithm.ChaCha20 to KdfFactory.argon2dKdf,
            EncryptionAlgorithm.Twofish to KdfFactory.argon2idKdf,
            EncryptionAlgorithm.AESRijndael to KdfFactory.aesKdf
        ).forEach { (cipher, kdf) ->
            val database = load(original.first)
            database.encryptionAlgorithm = cipher
            database.kdfEngine = kdf
            val (_, keePassXC) = save(database)
            assertSame(before, keePassXC.snapshot())
        }
    }

    @Test
    fun keePassXCReadsWhatWasEditedHere() {
        val (file, _) = fixture()
        val database = load(file)

        val old = entry(database, "Plain entry")
        val edited = Entry(old).apply {
            username = "carol"
            password = "n3w pässword".toCharArray()
        }
        edited.addEntryToHistory(Entry(old, copyHistory = false))
        database.updateEntry(edited)

        val added = database.createEntry()!!.apply {
            title = "Added on the tablet"
            password = "tablet secret".toCharArray()
        }
        database.addEntryTo(added, database.rootGroup!!)

        val (_, keePassXC) = save(database)
        assertEquals("carol\n", keePassXC.command("show", "-a", "UserName", "Plain entry"))
        assertEquals("n3w pässword\n", keePassXC.command("show", "-s", "-a", "Password", "Plain entry"))
        assertEquals("tablet secret\n", keePassXC.command("show", "-s", "-a", "Password", "Added on the tablet"))
        // The previous version is kept in the history
        assertTrue(keePassXC.snapshot().any { "/History/" in it && it.endsWith("/String[UserName]/Value = alice") })
    }

    @Test
    fun databaseStartedInKeePassXC() {
        val file = File(temporary.root, "plain.kdbx")
        val keePassXC = KeePassXC(file, keyFile)
        keePassXC.create()
        keePassXC.command("mkdir", "Group")
        keePassXC.command("add", "-u", "dave", "-g", "Group/Entry")
        val before = keePassXC.snapshot()

        val (_, after) = save(load(file))

        println("Format: ${keePassXC.version()} from KeePassXC, ${after.version()} saved here")
        assertSame(before, after.snapshot())
    }

    private fun fixture(): Pair<File, KeePassXC> {
        val xml = File(javaClass.getResource("/interop/fixture.xml")!!.toURI())
        val file = File(temporary.root, "fixture.kdbx")
        val keePassXC = KeePassXC(file, keyFile)
        keePassXC.import(xml)
        return file to keePassXC
    }

    private val limits = Limits({ _, _ -> true }, 4)
    private fun credential() = MasterCredential(KeePassXC.PASSWORD.toCharArray(), keyFile.readBytes())

    private fun load(file: File): Database {
        val database = Database().also { opened.add(it) }
        file.inputStream().use {
            database.loadData(
                it, credential(), { _, _ -> error("No hardware key") },
                false, false, temporary.newFolder(), limits, false, null
            )
        }
        return database
    }

    private fun save(database: Database): Pair<File, KeePassXC> {
        val file = File(temporary.root, "saved${saves++}.kdbx")
        database.saveData(
            temporary.newFile(), { file.outputStream() }, null, { _, _ -> error("No hardware key") }, limits
        )
        return file to KeePassXC(file, keyFile)
    }

    private fun entry(database: Database, title: String): Entry =
        database.rootGroup!!.getChildEntries().first { it.title == title }

    private fun assertSame(expected: List<String>, actual: List<String>) {
        val lost = expected - actual.toSet()
        val gained = actual - expected.toSet()
        assertTrue(
            "Only before:\n${lost.joinToString("\n")}\nOnly after:\n${gained.joinToString("\n")}",
            lost.isEmpty() && gained.isEmpty()
        )
        assertEquals(expected, actual)
    }
}
