package io.hecate.auth.favicon

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.hecate.auth.database.element.EntryId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import mozilla.components.lib.publicsuffixlist.PublicSuffixList
import java.net.URL

/**
 * Downloads run here: they stop when the screen is closed, so also when the database is locked
 */
class FaviconViewModel(application: Application) : AndroidViewModel(application) {

    sealed class State {
        data object Idle : State()
        data class Downloading(val done: Int, val total: Int) : State()
        class Finished(val images: Map<EntryId, ByteArray>, val total: Int) : State()
    }

    private val mState = MutableStateFlow<State>(State.Idle)
    val state = mState.asStateFlow()

    /** Entries the user is asked to confirm */
    var targets: Map<EntryId, URL> = emptyMap()

    private var job: Job? = null
    private val publicSuffixList = PublicSuffixList(application)

    fun start() {
        val entries = targets
        if (entries.isEmpty()) return
        job?.cancel()
        mState.value = State.Downloading(0, entries.size)
        job = viewModelScope.launch {
            val images = HashMap<EntryId, ByteArray>()
            var done = 0
            val permits = Semaphore(PARALLEL_SITES)
            coroutineScope {
                // Entries of one address share one download
                entries.entries.groupBy({ it.value.toString() }, { it.key to it.value }).values.forEach { group ->
                    launch {
                        val png = permits.withPermit { download(group.first().second) }
                        png?.let { group.forEach { images[it.first] = png } }
                        done += group.size
                        mState.update { State.Downloading(done, entries.size) }
                    }
                }
            }
            mState.value = State.Finished(images, entries.size)
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        mState.value = State.Idle
    }

    /** The result has been used */
    fun consume() {
        targets = emptyMap()
        mState.value = State.Idle
    }

    private suspend fun download(site: URL): ByteArray? {
        val baseDomain = if (FaviconFetcher.isIpAddress(site.host)) null
        else publicSuffixList.getPublicSuffixPlusOne(site.host).await()
        return withContext(Dispatchers.IO) {
            FaviconFetcher().fetch(
                FaviconFetcher.candidates(site, baseDomain),
                isCancelled = { !isActive },
                decode = FaviconIcons::toPng
            )
        }
    }

    companion object {
        private const val PARALLEL_SITES = 4
    }
}
