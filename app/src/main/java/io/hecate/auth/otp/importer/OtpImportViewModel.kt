package io.hecate.auth.otp.importer

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.hecate.auth.database.element.EntryId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Holds the codes of an export between the screens. They are gone with the screen, so also when
 * the database is locked.
 */
class OtpImportViewModel(application: Application) : AndroidViewModel(application) {

    class Row(val code: ImportedCode, val proposal: Proposal<EntryId>?) {
        /** The entry to add the code to, null for a new one */
        var target: EntryId? = (proposal as? Proposal.Add)?.id
        /** The entry is for the user to tell */
        var toChoose = proposal is Proposal.Choose
        val importable = proposal != null && proposal !is Proposal.Present
        var ticked = importable && !toChoose
    }

    sealed class State {
        data object Idle : State()
        data object Reading : State()
        class NeedsPassword(val wrong: Boolean) : State()
        class Review(val rows: List<Row>, val skipped: List<SkippedCode>,
                     val entries: List<ExistingEntry<EntryId>>) : State()
        class Failed(val unknown: Boolean) : State()
        /** Given to the database */
        data object Importing : State()
    }

    private val mState = MutableStateFlow<State>(State.Idle)
    val state = mState.asStateFlow()

    /** The file read, to offer to delete it */
    var source: Uri? = null
        private set
    private var content: ByteArray? = null
    private var entries: List<ExistingEntry<EntryId>> = emptyList()
    private var job: Job? = null

    fun open(uri: Uri, existing: List<ExistingEntry<EntryId>>) {
        cancel()
        source = uri
        entries = existing
        mState.value = State.Reading
        job = viewModelScope.launch {
            content = withContext(Dispatchers.IO) { readFile(uri) }
            if (content == null) mState.value = State.Failed(false) else parse(null)
        }
    }

    fun unlock(password: CharArray) {
        mState.value = State.Reading
        job = viewModelScope.launch { parse(password) }
    }

    private suspend fun parse(password: CharArray?) {
        val bytes = content ?: return
        mState.value = try {
            val result = withContext(Dispatchers.Default) { OtpImporter().read(bytes, password) }
            val proposals = OtpMatcher.match(result.codes, entries)
            State.Review(result.codes.mapIndexed { index, code -> Row(code, proposals[index]) },
                result.skipped, entries)
        } catch (e: PasswordRequiredException) {
            State.NeedsPassword(false)
        } catch (e: WrongPasswordException) {
            State.NeedsPassword(true)
        } catch (e: UnknownExportException) {
            State.Failed(true)
        } catch (e: Exception) {
            State.Failed(false)
        } catch (e: OutOfMemoryError) {
            State.Failed(false)
        } finally {
            password?.fill('\u0000')
        }
    }

    private fun readFile(uri: Uri): ByteArray? = try {
        getApplication<Application>().contentResolver.openInputStream(uri)?.use { input ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(8192)
            while (true) {
                val count = input.read(chunk)
                if (count < 0 || buffer.size() > MAX_BYTES) break
                buffer.write(chunk, 0, count)
            }
            chunk.fill(0)
            buffer.toByteArray().takeIf { it.size <= MAX_BYTES }
        }
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    }

    /** The codes have been given to the database */
    fun handedOver() {
        forget()
        mState.value = State.Importing
    }

    fun cancel() {
        job?.cancel()
        forget()
        source = null
        mState.value = State.Idle
    }

    private fun forget() {
        content?.fill(0)
        content = null
    }

    override fun onCleared() = forget()

    companion object {
        private const val MAX_BYTES = 5 * 1024 * 1024
    }
}
