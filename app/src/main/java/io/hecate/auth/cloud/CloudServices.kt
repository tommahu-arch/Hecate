package io.hecate.auth.cloud

import android.content.Context
import io.hecate.auth.pcloud.PCloudDocumentsProvider
import io.hecate.auth.pcloud.PCloudTokenStore
import io.hecate.auth.sync.PCloudStore
import io.hecate.auth.sync.RemoteEntry
import io.hecate.auth.sync.RemoteStore
import java.io.IOException

/** A folder of a signed-in cloud service where Hecate keeps its own files besides the vaults. */
class CloudFolder(private val store: RemoteStore, private val folderId: Long) {

    /** Overwrites the file [name]; the service keeps the old content as a revision. */
    fun write(name: String, content: ByteArray) {
        store.put(folderId, name, content)
    }

    /** The files whose name ends with [suffix], newest name last; folders are left out. */
    fun files(suffix: String): List<RemoteEntry> =
        store.list(folderId).filter { !it.isFolder && it.name.endsWith(suffix) }.sortedBy { it.name }

    /** Refuses a file bigger than [maxSize] before downloading it: remote data is not trusted. */
    fun read(entry: RemoteEntry, maxSize: Int): ByteArray {
        if (entry.size > maxSize) throw IOException("The file is too big")
        return store.get(entry.id).also { if (it.size > maxSize) throw IOException("The file is too big") }
    }
}

/** A cloud service Hecate can use. Network calls: never on the main thread. */
interface CloudService {
    val name: String

    fun signedIn(context: Context): Boolean

    /** The folder for settings files, or null when the user is not signed in to this service. */
    fun settingsFolder(context: Context): CloudFolder?
}

/** The services Hecate speaks to. Google Drive and others will be added here. */
object CloudServices {
    private val all: List<CloudService> = listOf(PCloud)

    /** Those the user is signed in to. */
    fun enabled(context: Context): List<CloudService> = all.filter { it.signedIn(context) }

    private object PCloud : CloudService {
        override val name = "pCloud"

        override fun signedIn(context: Context) = PCloudTokenStore(context).load() != null

        override fun settingsFolder(context: Context): CloudFolder? {
            val access = PCloudTokenStore(context).load() ?: return null
            val store = PCloudStore(access)
            val vaults = PCloudDocumentsProvider.vaultFolder(store)
            return CloudFolder(store, store.folder(vaults, "Settings").id)
        }
    }
}
