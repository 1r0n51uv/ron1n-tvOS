package it.ron1n.tvos.clips

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.AppSidebar
import it.ron1n.tvos.ui.ColumnFocus
import it.ron1n.tvos.ui.Fonts
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.MarginScrollView
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.railInset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/** La ricerca di video nella fonte degli highlights (ADR 0045); con [EXTRA_QUERY] parte già con quella ricerca. */
class ClipSearchActivity : Activity() {
    private val clips: ClipsRepository by inject()
    private val scope = MainScope()
    private val column = ColumnFocus(keepColumn = true)
    private lateinit var sidebar: AppSidebar
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private var job: Job? = null
    private var shown = ""

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun dispatchKeyEvent(event: KeyEvent) = sidebar.handleKey(event) || (!sidebar.open && column.handle(this, event)) || super.dispatchKeyEvent(event)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dm = resources.displayMetrics
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false
            setPadding(railInset(), (dm.heightPixels * 72 / 1080f).toInt(), (dm.widthPixels * 130 / 1920f).toInt(), 0)
        }
        root.addView(body, FrameLayout.LayoutParams(MATCH, MATCH))
        val input = EditText(this).apply {
            hint = getString(R.string.clips_search_on, clips.sourceName)
            setSingleLine(); textSize = 22f; setTextColor(Palette.TEXT); setHintTextColor(Palette.TEXT_DIM)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = GradientDrawable().apply { cornerRadius = dp(28f).toFloat(); setColor(0x26FFFFFF) }
            typeface = Fonts.regular
            setPadding(dp(20), dp(12), dp(20), dp(12))
        }
        body.addView(input, LinearLayout.LayoutParams(MATCH, WRAP))
        status = label("", 15f, color = Palette.TEXT_DIM)
        body.addView(status, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false; clipToPadding = false; setPadding(0, dp(12), 0, dp(60)) }
        body.addView(MarginScrollView(this).apply { clipChildren = false; isVerticalScrollBarEnabled = false; addView(results) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        sidebar = AppSidebar(this, root, 5)
        setContentView(root)
        val first = intent.getStringExtra(EXTRA_QUERY).orEmpty()
        input.setText(first)
        input.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = search(s?.toString().orEmpty(), TYPING_MS)
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        })
        input.requestFocus()
        if (first.isNotEmpty()) search(first, 0, focusFirst = true)
    }

    /** Aspetta [waitMs] che si finisca di scrivere: ogni ricerca è una richiesta alla fonte. */
    private fun search(text: String, waitMs: Long, focusFirst: Boolean = false) {
        val q = text.trim()
        if (q == shown) return
        job?.cancel()
        shown = q
        if (q.length < 3) { results.removeAllViews(); status.text = ""; return }
        job = scope.launch {
            delay(waitMs)
            status.text = getString(R.string.clips_searching)
            try {
                val found = clips.search(q)
                show(found)
                status.text = if (found.isEmpty()) getString(R.string.search_none) else ""
                if (focusFirst) results.post { (results.getChildAt(0) as? LinearLayout)?.getChildAt(0)?.let(sidebar::focusContent) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.w("ron1n", "W/Highlights: ricerca: ${e.message}")
                results.removeAllViews(); shown = ""
                status.text = getString(R.string.clips_source_error, clips.sourceName)
            }
        }
    }

    private fun show(found: List<Clip>) {
        results.removeAllViews()
        val gap = dp(16)
        val w = (resources.displayMetrics.widthPixels - railInset() - (resources.displayMetrics.widthPixels * 130 / 1920f).toInt() - gap * (COLUMNS - 1)) / COLUMNS
        found.chunked(COLUMNS).forEach { line ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; clipChildren = false; clipToPadding = false }
            line.forEachIndexed { i, c -> row.addView(ClipUi.card(this, c, w), LinearLayout.LayoutParams(w, ClipUi.height(this, w)).apply { if (i < COLUMNS - 1) rightMargin = gap }) }
            results.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = gap })
        }
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private const val COLUMNS = 4
        private const val TYPING_MS = 900L
        private const val EXTRA_QUERY = "query"

        fun open(c: Context, query: String = "") = c.startActivity(Intent(c, ClipSearchActivity::class.java).putExtra(EXTRA_QUERY, query))
    }
}
