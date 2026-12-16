package it.ron1n.tvos.content

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import android.app.AlertDialog
import kotlinx.coroutines.delay
import it.ron1n.tvos.core.content.AddonStream
import it.ron1n.tvos.core.content.MediaType
import it.ron1n.tvos.core.content.StreamRank
import it.ron1n.tvos.player.PlayerActivity
import it.ron1n.tvos.ui.GlassFrame
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.focusScale
import it.ron1n.tvos.ui.label
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Le fonti di un film o di un episodio (ADR 0018): chiede a tutti gli addon insieme, la lista si
 * riempie man mano e resta ordinata (italiano, poi qualità). OK avvia la fonte.
 */
class SourcesActivity : Activity() {

    private val addons: AddonRepository by inject()
    private val sources: SourcesRepository by inject()
    private val scope = MainScope()
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private var job: Job? = null
    private var title = ""
    private var type = MediaType.MOVIE

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        type = runCatching { MediaType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }.getOrDefault(MediaType.MOVIE)
        title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty()
        val dm = resources.displayMetrics
        val root = FrameLayout(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0E1222.toInt(), 0xFF151020.toInt())) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            setPadding((dm.widthPixels * 90 / 1920f).toInt(), (dm.heightPixels * 60 / 1080f).toInt(), (dm.widthPixels * 90 / 1920f).toInt(), dp(60))
        }
        body.addView(label(title, 30f, bold = true).apply { maxLines = 2 })
        status = label(getString(R.string.sources_searching), 16f, color = Palette.TEXT_DIM)
        body.addView(status, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6); bottomMargin = dp(12) })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(dp(10), dp(8), dp(10), dp(8)) }
        body.addView(list)
        root.addView(ScrollView(this).apply {
            clipChildren = false
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            isSmoothScrollingEnabled = true
            addView(body)
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
        job = scope.launch {
            addons.refresh()
            var last = emptyList<AddonStream>()
            val tmdb = intent.getIntExtra(EXTRA_TMDB_ID, 0)
            val season = intent.getIntExtra(EXTRA_SEASON, -1).takeIf { it >= 0 }
            val episode = intent.getIntExtra(EXTRA_EPISODE, -1).takeIf { it >= 0 }
            sources.streams(type, videoId, tmdb, season, episode, intent.getStringExtra(EXTRA_SHOW) ?: title.substringBefore(" · S"), intent.getStringExtra(EXTRA_YEAR).orEmpty()).collect { last = it; show(StreamRank.sorted(it)) }
            status.text = if (last.isEmpty()) getString(R.string.sources_none) else getString(R.string.sources_count, last.size)
        }
    }

    override fun onDestroy() {
        torrentJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun show(streams: List<AddonStream>) {
        val focusedIndex = (0 until list.childCount).firstOrNull { list.getChildAt(it).hasFocus() } ?: -1
        list.removeAllViews()
        status.text = getString(R.string.sources_found, streams.size)
        streams.forEach { s -> list.addView(row(s), LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(8) }) }
        // Con la lista che cresce il focus resta sulla stessa riga; la prima volta va sulla migliore.
        list.getChildAt(if (focusedIndex >= 0) focusedIndex.coerceAtMost(list.childCount - 1) else 0)?.requestFocus()
    }

    private fun row(s: AddonStream): View {
        val q = StreamRank.quality(s)
        val badges = listOfNotNull(q.label.ifEmpty { null }, if (StreamRank.italian(s)) "ITA" else null, if (!StreamRank.playable(s)) getString(R.string.sources_torrent) else null)
        val card = GlassFrame(this, 14f)
        card.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(12))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(label(s.name.ifEmpty { s.addon }, 17f, bold = true).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, WRAP, 1f))
                if (badges.isNotEmpty()) addView(label(badges.joinToString("  ·  "), 14f, bold = true, color = Palette.ACCENT).apply { maxLines = 1 })
            })
            if (s.title.isNotEmpty()) addView(label(s.title, 14f, color = Palette.TEXT_DIM).apply { maxLines = 3 }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        })
        card.alpha = if (StreamRank.playable(s)) 1f else 0.55f
        card.contentDescription = "${s.name} ${s.title}"
        card.focusScale(1.02f)
        card.setOnClickListener { play(s) }
        return card
    }

    private val torrent: it.ron1n.tvos.core.torrent.TorrentEngine by inject()
    private var torrentJob: Job? = null

    /** Avvia un torrent: overlay con peer e velocità; dopo 30 s senza partire chiede se aspettare o cambiare fonte (ADR 0022). */
    private fun playTorrent(s: AddonStream) {
        torrentJob?.cancel()
        val shownTitle = status.text
        torrentJob = scope.launch {
            val watcher = launch {
                torrent.stats.collect { st -> status.text = getString(R.string.torrent_loading, st.peers, st.downloadBps / 1024) }
            }
            val asker = launch {
                delay(30_000)
                if (!isFinishing) AlertDialog.Builder(this@SourcesActivity).setTitle(R.string.torrent_slow)
                    .setPositiveButton(R.string.torrent_wait, null)
                    .setNegativeButton(R.string.torrent_change) { _, _ -> torrentJob?.cancel(); scope.launch { torrent.stopAndClear() }; status.text = shownTitle }
                    .show()
            }
            val url = runCatching { torrent.start(s.infoHash, s.fileIdx, null) }.onFailure { status.text = getString(R.string.torrent_failed) }.getOrNull()
            watcher.cancel(); asker.cancel()
            if (url != null) {
                status.text = shownTitle
                startPlayer(s, url, torrent = true)
            }
        }
    }

    private fun play(s: AddonStream) {
        if (!StreamRank.playable(s)) return
        if (StreamRank.isTorrent(s)) return playTorrent(s)
        startPlayer(s, s.url, torrent = false)
    }

    private fun startPlayer(s: AddonStream, url: String, torrent: Boolean) {        startActivity(Intent(this, PlayerActivity::class.java).putExtra(PlayerActivity.EXTRA_URL, url).putExtra(PlayerActivity.EXTRA_TORRENT, torrent).putExtra(PlayerActivity.EXTRA_TITLE, title)
            .putExtra(PlayerActivity.EXTRA_HEADERS, HashMap(s.headers))
            .putExtra(PlayerActivity.EXTRA_KEY, intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty())
            .putExtra(PlayerActivity.EXTRA_VIDEO_ID, intent.getStringExtra(EXTRA_VIDEO_ID).orEmpty())
            .putExtra(PlayerActivity.EXTRA_TYPE, type.name)
            .putExtra(PlayerActivity.EXTRA_TMDB_ID, intent.getIntExtra(EXTRA_TMDB_ID, 0))
            .putExtra(PlayerActivity.EXTRA_SEASON, intent.getIntExtra(EXTRA_SEASON, -1))
            .putExtra(PlayerActivity.EXTRA_EPISODE, intent.getIntExtra(EXTRA_EPISODE, -1))
            .putExtra(PlayerActivity.EXTRA_SHOW, intent.getStringExtra(EXTRA_SHOW) ?: title)
            .putExtra(PlayerActivity.EXTRA_BACKDROP, intent.getStringExtra(EXTRA_BACKDROP).orEmpty())
            .putExtra(PlayerActivity.EXTRA_ADDON, s.addon)
            .putExtra(PlayerActivity.EXTRA_QUALITY, StreamRank.quality(s).name)
            .putStringArrayListExtra(PlayerActivity.EXTRA_SUBTITLES, ArrayList(s.subtitleUrls)))
    }

    companion object {
        const val EXTRA_TYPE = "type"
        const val EXTRA_TITLE = "title"
        const val EXTRA_VIDEO_ID = "videoId"
        const val EXTRA_TMDB_ID = "tmdbId"
        const val EXTRA_SEASON = "season"
        const val EXTRA_EPISODE = "episode"
        const val EXTRA_SHOW = "show"
        const val EXTRA_YEAR = "year"
        const val EXTRA_BACKDROP = "backdrop"
    }
}
