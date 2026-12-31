package it.ron1n.tvos.torrent

import android.app.ActivityManager
import android.content.Context
import com.nuvio.engine.NuvioEngine
import com.nuvio.engine.NuvioEngineConfig
import com.nuvio.engine.NuvioStorageMode
import com.nuvio.engine.NuvioStream
import com.nuvio.engine.NuvioTorrentProfile
import com.nuvio.engine.NuvioUploadMode
import it.ron1n.tvos.core.log.RotatingLog
import it.ron1n.tvos.core.torrent.TorrentEngine
import it.ron1n.tvos.core.torrent.TorrentMagnet
import it.ron1n.tvos.core.torrent.TorrentStats
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * `TorrentEngine` sul motore di Nuvio (`lib-nuvio-engine`, ADR 0022): download dei pezzi in ordine e
 * server http locale. Cache su disco fino a 2 GB, upload senza limiti finché si guarda; uscendo dal
 * player la sessione si chiude e la cache si svuota.
 */
class NuvioTorrentEngine(private val context: Context, private val log: RotatingLog) : TorrentEngine {

    private val _stats = MutableStateFlow(TorrentStats())
    override val stats: StateFlow<TorrentStats> = _stats

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private var engine: NuvioEngine? = null
    private var stream: NuvioStream? = null
    private var poller: Job? = null
    private var watcher: Job? = null
    private var baseline = 0L

    private fun engine(): NuvioEngine = engine ?: run {
        val state = File(context.noBackupFilesDir, "nuvio-engine/state").apply { mkdirs() }
        val cache = File(context.cacheDir, "nuvio-engine").apply { mkdirs() }
        val low = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice ?: true
        NuvioEngine.create(
            NuvioEngineConfig(
                dataDirectory = state, cacheDirectory = cache, diskCacheCapacityBytes = CACHE_BYTES,
                storageMode = NuvioStorageMode.Disk,
                // ~64 MB di RAM per i pezzi in corso (ADR 0022); di più non serve con la cache su disco.
                memoryStorageCapacityBytes = if (low) 64L * MIB else 96L * MIB,
                torrentProfile = NuvioTorrentProfile.Balanced, uploadMode = NuvioUploadMode.Unlimited,
                streamInactivityTimeoutMilliseconds = 0,
            ),
        ).also { engine = it; log.i(TAG, "motore ${NuvioEngine.version}") }
    }

    override suspend fun start(infoHash: String, fileIdx: Int?, filename: String?, trackers: List<String>): String = withContext(Dispatchers.IO) {
        mutex.withLock {
            stopLocked()
            val e = engine()
            baseline = e.stats.value.totalPayloadDownloadBytes
            poller = scope.launch { e.stats.collect { s ->
                _stats.value = TorrentStats(s.downloadRateBytesPerSecond, s.uploadRateBytesPerSecond, s.connectedPeers, s.connectedSeeds, (s.totalPayloadDownloadBytes - baseline).coerceAtLeast(0))
            } }
            val t0 = System.currentTimeMillis()
            // Se non parte, il log dice a che punto era: senza metadati, senza peer o senza dati.
            // I primi due minuti, anche dopo l'indirizzo: il video può restare senza dati quando il server locale risponde già.
            watcher = scope.launch { repeat(12) { delay(10_000); e.stats.value.let { s ->
                log.i(TAG, "dopo ${(System.currentTimeMillis() - t0) / 1000} s: peer ${s.connectedPeers} (trovati ${s.knownPeers}, che inviano ${s.downloadingPeers}, sul pezzo che serve ${s.targetPieceDownloadingPeers}), " +
                    "${s.downloadRateBytesPerSecond / 1024} KB/s, ${(s.totalPayloadDownloadBytes - baseline) / MIB} MB, tracker ${s.trackerReplyEvents} ok e ${s.trackerErrorEvents} errori, dht ${s.dhtReplyEvents}")
            } } }
            try {
            val id = e.addMagnet(TorrentMagnet.build(infoHash, trackers))
            val st = e.prepareStream(torrentId = id, fileIndex = fileIdx, filenameHint = filename)
            stream = st
            log.i(TAG, "pronto: file ${st.fileIndex}, ${st.fileSize / MIB} MB, dopo ${System.currentTimeMillis() - t0} ms")
            st.url
            } catch (c: CancellationException) { throw c }
            catch (x: Exception) { log.w(TAG, "non parte dopo ${System.currentTimeMillis() - t0} ms: ${x.message}"); throw x }
        }
    }

    override suspend fun stopAndClear() = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            stopLocked()
            runCatching { engine?.reclaimDiskCache(0L) }
            _stats.value = TorrentStats()
        }
    }

    private suspend fun stopLocked() {
        poller?.cancel(); poller = null
        watcher?.cancel(); watcher = null
        stream?.let { s -> runCatching { engine?.stopStream(s.id) } }
        stream = null
    }

    private companion object {
        const val TAG = "Torrent"
        const val MIB = 1024L * 1024L
        const val CACHE_BYTES = 2048L * MIB
    }
}
