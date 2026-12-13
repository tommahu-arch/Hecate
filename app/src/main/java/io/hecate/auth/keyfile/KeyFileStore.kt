package io.hecate.auth.keyfile

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import io.hecate.auth.security.Envelope
import io.hecate.auth.security.HardwareKeys
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * Copies of key files kept in the private storage of the app, encrypted with a key held in secure hardware and
 * usable only while the device is unlocked. They are lost with the app: the user keeps the original elsewhere.
 */
object KeyFileStore {

    /** Far more than a key file needs. */
    const val MAX_SIZE = 1024 * 1024

    private const val TAG = "KeyFileStore"
    private const val UNNAMED = "keyfile-unnamed"
    private const val KEY_ALIAS = "io.hecate.auth.keyfile.key"

    fun authority(context: Context) = "${context.packageName}.keyfiles"

    fun isStored(context: Context, uri: Uri) = uri.authority == authority(context)

    @RequiresApi(Build.VERSION_CODES.M)
    fun import(context: Context, name: String, data: ByteArray): Uri {
        if (data.isEmpty() || data.size > MAX_SIZE) throw IOException("Not a key file")
        val id = UUID.randomUUID().toString()
        val file = file(context, id)
        file.parentFile?.mkdirs()
        keep(context, file, data)
        nameFile(context, id).writeText(name)
        return uri(context, id, name)
    }

    /** A kept copy. [name] is null for one made before names were kept and not used since. */
    class Kept(val id: String, val name: String?, val added: Long)

    fun list(context: Context): List<Kept> = directory(context).listFiles().orEmpty()
        .filter { file -> file.isFile && isId(file.name) }
        .map { Kept(it.name, readName(context, it.name), it.lastModified()) }
        .sortedByDescending { it.added }

    fun uri(context: Context, kept: Kept): Uri = uri(context, kept.id, kept.name ?: UNNAMED)

    /** False for a copy which has been deleted since its [uri] was remembered. */
    fun exists(context: Context, uri: Uri): Boolean =
        uri.pathSegments.firstOrNull()?.let { isId(it) && file(context, it).isFile } == true

    /** Keep the name of a copy which [uri] tells, so that it can be listed. */
    fun rememberName(context: Context, uri: Uri) {
        val name = uri.lastPathSegment ?: return
        if (name == UNNAMED || !exists(context, uri)) return
        val file = nameFile(context, uri.pathSegments.first())
        if (!file.exists()) runCatching { file.writeText(name) }
    }

    fun delete(context: Context, kept: Kept) {
        if (!isId(kept.id)) return
        file(context, kept.id).delete()
        nameFile(context, kept.id).delete()
    }

    @RequiresApi(Build.VERSION_CODES.M)
    fun read(context: Context, uri: Uri): ByteArray {
        val id = UUID.fromString(uri.pathSegments.first()).toString()
        val file = file(context, id)
        val sealed = file.readBytes()
        if (Envelope.isEnvelope(sealed)) return open(context, sealed)
        // Kept before envelopes: all of it was decrypted by the hardware key, which takes seconds
        val data = HardwareKeys.open(key(context), sealed)
        try {
            keep(context, file, data)
        } catch (e: Exception) {
            Log.w(TAG, "The key file stays in its old form", e)
        }
        return data
    }

    /** Writes [data] to [file], which is left as it was if the new content cannot be read back. */
    @RequiresApi(Build.VERSION_CODES.M)
    private fun keep(context: Context, file: File, data: ByteArray) {
        val pending = File(file.path + ".pending")
        try {
            pending.writeBytes(Envelope.seal(data) { HardwareKeys.seal(key(context), it) })
            // Never rely on a copy which cannot be read back
            if (!open(context, pending.readBytes()).contentEquals(data) || !pending.renameTo(file)) {
                throw IOException("The key file could not be kept")
            }
        } finally {
            pending.delete()
        }
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private fun open(context: Context, sealed: ByteArray) =
        Envelope.open(sealed) { HardwareKeys.open(key(context), it) }

    private fun uri(context: Context, id: String, name: String) =
        Uri.Builder().scheme("content").authority(authority(context))
            .appendPath(id).appendPath(name).build()

    private fun isId(name: String) = runCatching { UUID.fromString(name).toString() == name }.getOrDefault(false)

    private fun directory(context: Context) = File(context.filesDir, "keyfiles")

    private fun file(context: Context, id: String) = File(directory(context), id)

    private fun nameFile(context: Context, id: String) = File(directory(context), "$id.name")

    private fun readName(context: Context, id: String): String? =
        runCatching { nameFile(context, id).readText().takeIf { it.isNotEmpty() } }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.M)
    private fun key(context: Context) = HardwareKeys.get(context, KEY_ALIAS)
}
