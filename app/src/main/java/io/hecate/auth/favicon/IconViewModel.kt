package io.hecate.auth.favicon

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.hecate.auth.database.element.Entry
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
import java.io.IOException
import java.net.URL

/** What of an entry is used to find its icon */
class IconTarget(val title: String, val issuer: String?, val site: URL?) {
    companion object {
        fun of(entry: Entry) = IconTarget(
            entry.title, entry.getOtpElement()?.issuer, FaviconFetcher.siteUrl(entry.url)
        )
    }
}

/**
 * Finds icons for entries: in the icon pack first, then on the sites of the others.
 * The work stops when the screen is closed, so also when the database is locked.
 */
class IconViewModel(application: Application) : AndroidViewModel(application) {

    sealed class State {
        data object Idle : State()
        /** No icon pack is installed yet */
        data object NeedsPack : State()
        data object Preparing : State()
        /** Nothing of the entries has been sent anywhere yet */
        class Ready(
            val matches: Map<EntryId, Pair<String, PackIcon>>,
            val sites: Map<EntryId, URL>,
            val packFailed: Boolean
        ) : State()
        data class Downloading(val done: Int, val total: Int) : State()
        /** [chosen] is false for downloaded images which have not been seen yet */
        class Finished(val images: Map<EntryId, ByteArray>, val total: Int, val chosen: Boolean = false) : State()
    }

    private val mState = MutableStateFlow<State>(State.Idle)
    val state = mState.asStateFlow()

    private var targets: Map<EntryId, IconTarget> = emptyMap()
    private var job: Job? = null
    private val publicSuffixList = PublicSuffixList(application)
    val store = IconPackStore(application)

    /** Icon pack then websites, for the entries of a group */
    fun startBulk(entries: Map<EntryId, IconTarget>) {
        cancel()
        targets = entries
        // Not idle while the pack is read, or the dialog closes at once
        mState.value = State.Preparing
        job = viewModelScope.launch {
            val pack = withContext(Dispatchers.IO) { store.pack() }
            if (pack == null) mState.value = State.NeedsPack
            else prepare(pack, false)
        }
    }

    /** Website only, for one entry */
    fun startSite(id: EntryId, site: URL) {
        cancel()
        targets = mapOf(id to IconTarget("", null, site))
        mState.value = State.Ready(emptyMap(), mapOf(id to site), false)
    }

    /** An image chosen by hand */
    fun deliver(id: EntryId, png: ByteArray) {
        cancel()
        mState.value = State.Finished(mapOf(id to png), 1, true)
    }

    /** Answer to [State.NeedsPack] */
    fun answerPack(download: Boolean) {
        job?.cancel()
        mState.value = State.Preparing
        job = viewModelScope.launch {
            var failed = false
            val pack = if (!download) null else withContext(Dispatchers.IO) {
                try {
                    store.installDefault()
                } catch (e: IOException) {
                    failed = true
                    null
                }
            }
            prepare(pack, failed)
        }
    }

    private suspend fun prepare(pack: IconPack?, packFailed: Boolean) {
        val matches = LinkedHashMap<EntryId, Pair<String, PackIcon>>()
        val sites = LinkedHashMap<EntryId, URL>()
        targets.forEach { (id, target) ->
            val site = target.site
            val icon = pack?.match(target.title, target.issuer, site?.host, site?.let { baseDomain(it.host) })
            if (icon != null) matches[id] = target.title to icon
            else if (site != null) sites[id] = site
        }
        mState.value = State.Ready(matches, sites, packFailed)
    }

    fun confirm() {
        val ready = mState.value as? State.Ready ?: return
        val total = targets.size
        mState.value = State.Downloading(0, ready.sites.size)
        job = viewModelScope.launch {
            val images = HashMap<EntryId, ByteArray>()
            withContext(Dispatchers.IO) {
                ready.matches.mapValues { (_, match) ->
                    store.read(match.second)?.let(FaviconIcons::render)
                }
            }.forEach { (id, png) -> png?.let { images[id] = it } }
            var done = 0
            val permits = Semaphore(PARALLEL_SITES)
            coroutineScope {
                // Entries of one address share one download
                ready.sites.entries.groupBy({ it.value.toString() }, { it.key to it.value }).values.forEach { group ->
                    launch {
                        val png = permits.withPermit { download(group.first().second) }
                        png?.let { group.forEach { images[it.first] = png } }
                        done += group.size
                        mState.update { State.Downloading(done, ready.sites.size) }
                    }
                }
            }
            mState.value = State.Finished(images, total)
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

    suspend fun baseDomain(host: String): String? =
        if (FaviconFetcher.isIpAddress(host)) null
        else publicSuffixList.getPublicSuffixPlusOne(host).await()

    private suspend fun download(site: URL): ByteArray? {
        val baseDomain = baseDomain(site.host)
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
