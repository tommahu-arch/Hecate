package io.hecate.auth.utils

import android.net.Uri
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class KeyFileLocationTest {

    private fun forbidden(uri: String) = Uri.parse(uri).isForbiddenKeyFileLocation()

    @Test
    fun acceptsTheStorageOfTheDevice() {
        assertFalse(forbidden("content://com.android.externalstorage.documents/document/primary%3Akey.keyx"))
        assertFalse(forbidden("content://com.android.providers.downloads.documents/document/12"))
        assertFalse(forbidden("file:///storage/emulated/0/key.keyx"))
    }

    @Test
    fun refusesCloudsAndUnknownProviders() {
        assertTrue(forbidden("content://io.hecate.auth.pcloud/document/f1"))
        assertTrue(forbidden("content://com.pcloud.pcloud.documents/document/1"))
        assertTrue(forbidden("content://com.google.android.apps.docs.storage/document/1"))
        assertTrue(forbidden("content://com.example.filemanager/key.keyx"))
        assertTrue(forbidden("https://example.org/key.keyx"))
    }
}
