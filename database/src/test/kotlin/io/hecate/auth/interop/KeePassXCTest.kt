package io.hecate.auth.interop

import io.hecate.auth.database.crypto.kdf.Limits
import io.hecate.auth.database.element.Database
import io.hecate.auth.database.element.Entry
import io.hecate.auth.database.element.Group
import io.hecate.auth.database.element.MasterCredential
import io.hecate.auth.encrypt.NativeLib
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Base of the tests exchanging databases between KeePassXC and the code the app loads and saves with.
 * Only generated data: never point these tests at a real vault.
 */
@RunWith(RobolectricTestRunner::class)
abstract class KeePassXCTest {

    @get:Rule
    val temporary = TemporaryFolder()

    protected lateinit var keyFile: File
    private val opened = mutableListOf<Database>()
    private var saves = 0

    protected val limits = Limits({ _, _ -> true }, 4)

    @Before
    fun setUp() {
        KeePassXC.assumeAvailable()
        // By full path first: loading by name may pick the system's libargon2, which has no JNI functions
        System.load("${System.getProperty("hecate.hostCrypto")}/libargon2.so")
        assertTrue("Native crypto did not load", NativeLib.init())
        keyFile = File(temporary.root, "vault.keyx")
        keyFile.outputStream().use { MasterCredential.createKeyFile(it) }
    }

    @After
    fun tearDown() {
        opened.forEach { it.clearAndClose() }
    }

    protected fun fixture(name: String = "fixture.kdbx"): Pair<File, KeePassXC> {
        val xml = File(javaClass.getResource("/interop/fixture.xml")!!.toURI())
        val file = File(temporary.root, name)
        val keePassXC = KeePassXC(file, keyFile)
        keePassXC.import(xml)
        return file to keePassXC
    }

    private fun credential() = MasterCredential(KeePassXC.PASSWORD.toCharArray(), keyFile.readBytes())

    protected fun load(file: File): Database {
        val database = Database().also { opened.add(it) }
        file.inputStream().use {
            database.loadData(
                it, credential(), { _, _ -> error("No hardware key") },
                false, false, temporary.newFolder(), limits, false, null
            )
        }
        return database
    }

    protected fun save(database: Database): Pair<File, KeePassXC> {
        val file = File(temporary.root, "saved${saves++}.kdbx")
        database.saveData(
            temporary.newFile(), { file.outputStream() }, null, { _, _ -> error("No hardware key") }, limits
        )
        return file to KeePassXC(file, keyFile)
    }

    protected fun groups(database: Database): List<Group> {
        fun walk(group: Group): List<Group> = listOf(group) + group.getChildGroups().flatMap { walk(it) }
        return walk(database.rootGroup!!)
    }

    protected fun entry(database: Database, title: String): Entry =
        groups(database).flatMap { it.getChildEntries() }.first { it.title == title }

    protected fun group(database: Database, title: String): Group =
        groups(database).first { it.title == title }
}
