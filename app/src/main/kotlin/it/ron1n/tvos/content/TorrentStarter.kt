package it.ron1n.tvos.content

import android.app.Activity
import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewGroup
import it.ron1n.tvos.R
import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.torrent.TorrentEngine
import it.ron1n.tvos.player.LoadingView
import it.ron1n.tvos.ui.GlassDialog
import it.ron1n.tvos.ui.MATCH
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Prepara un torrent (ADR 0022) dalla selezione fonti o dal player: schermata col logo che si colora, peer e velocità; dopo 30 s senza
 * partire chiede se aspettare o cambiare fonte; Indietro annulla.
 */
class TorrentStarter(private val activity: Activity, private val scope: CoroutineScope, private val engine: TorrentEngine) {
    private var job: Job? = null
    private var view: LoadingView? = null
    private var ended: ((failed: Boolean) -> Unit)? = null

    /** La schermata di preparazione è aperta. */
    val active get() = view != null

    /** [onReady] con l'indirizzo locale (la schermata resta finché non la toglie [hide]); [onEnd] se annullato (false) o fallito (true). */
    fun start(s: AddonStream, backdrop: String, logo: String, name: String, onReady: (String) -> Unit, onEnd: (failed: Boolean) -> Unit) {
        job?.cancel()
        hide()
        ended = onEnd
        val lv = LoadingView(activity).apply {
            setFillMode(true)
            setArt(backdrop, logo, name)
            setStatus(activity.getString(R.string.torrent_connecting))
            isClickable = true; isFocusable = true
        }
        (activity.window.decorView as ViewGroup).addView(lv, ViewGroup.LayoutParams(MATCH, MATCH))
        lv.requestFocus()
        view = lv
        val started = SystemClock.uptimeMillis()
        job = scope.launch {
            val watcher = launch {
                // Avanzamento stimato: fino a metà col tempo (metadati, peer), poi con i primi MB scaricati; il resto lo fa il player col buffer.
                launch { while (true) { lv.setProgress(TorrentFill.byTime(SystemClock.uptimeMillis() - started)); delay(500) } }
                engine.stats.collect { st ->
                    lv.setStatus(activity.getString(R.string.torrent_loading, st.peers, st.downloadBps / 1024))
                    lv.setProgress(TorrentFill.byBytes(st.downloadedBytes))
                }
            }
            var dialog: android.app.Dialog? = null
            val asker = launch {
                delay(30_000)
                if (!activity.isFinishing) dialog = GlassDialog.Builder(activity).setTitle(R.string.torrent_slow)
                    .setPositiveButton(R.string.torrent_wait, null)
                    .setNegativeButton(R.string.torrent_change) { _, _ -> cancel() }
                    .show()
            }
            val url = try { engine.start(s.infoHash, s.fileIdx, s.filename.ifEmpty { null }, s.trackers) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            finally { watcher.cancel(); asker.cancel(); runCatching { dialog?.dismiss() } }
            ended = null
            if (url != null) { lv.setProgress(TorrentFill.READY); onReady(url) } else { hide(); onEnd(true) }
        }
    }

    /** Annulla: ferma il motore, poi avvisa (così chi vuole può avviarne subito un altro). */
    fun cancel() {
        if (!active) return
        job?.cancel()
        hide()
        val done = ended ?: return
        ended = null
        scope.launch { runCatching { engine.stopAndClear() }; done(false) }
    }

    fun hide() { view?.let { (it.parent as? ViewGroup)?.removeView(it) }; view = null }

    /** Con la schermata aperta: Indietro annulla. Torna true se il tasto è stato usato. */
    fun handleBack(e: KeyEvent): Boolean {
        if (!active || e.keyCode != KeyEvent.KEYCODE_BACK) return false
        if (e.action == KeyEvent.ACTION_UP) cancel()
        return true
    }
}
