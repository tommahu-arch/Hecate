package io.hecate.auth.keyfile

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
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

    private const val KEY_ALIAS = "io.hecate.auth.keyfile.key"

    fun authority(context: Context) = "${context.packageName}.keyfiles"

    fun isStored(context: Context, uri: Uri) = uri.authority == authority(context)

    @RequiresApi(Build.VERSION_CODES.M)
    fun import(context: Context, name: String, data: ByteArray): Uri {
        if (data.isEmpty() || data.size > MAX_SIZE) throw IOException("Not a key file")
        val id = UUID.randomUUID().toString()
        val file = file(context, id)
        file.parentFile?.mkdirs()
        val sealed = HardwareKeys.seal(key(context), data)
        file.writeBytes(sealed)
        // Never rely on a copy which cannot be read back
        if (!HardwareKeys.open(key(context), file.readBytes()).contentEquals(data)) {
            file.delete()
            throw IOException("The key file could not be kept")
        }
        return Uri.Builder().scheme("content").authority(authority(context))
            .appendPath(id).appendPath(name).build()
    }

    @RequiresApi(Build.VERSION_CODES.M)
    fun read(context: Context, uri: Uri): ByteArray {
        val id = UUID.fromString(uri.pathSegments.first()).toString()
        return HardwareKeys.open(key(context), file(context, id).readBytes())
    }

    private fun file(context: Context, id: String) = File(File(context.filesDir, "keyfiles"), id)

    @RequiresApi(Build.VERSION_CODES.M)
    private fun key(context: Context) = HardwareKeys.get(context, KEY_ALIAS)
}
