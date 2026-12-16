package it.ron1n.tvos.sources

// Preso da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16,
// src/com/techgenius/tvoslauncher/SourcePlayerActivity.java).

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label

/**
 * Mostra un ingresso HDMI a tutto schermo con TvView. Serve dove il player della TV non si può
 * aprire da altre app: su Fire OS solo le app firmate Amazon possono (permesso TUNE_INPUT).
 * Indietro chiude.
 */
class SourcePlayerActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var tv: TvView
    private lateinit var badge: TextView
    private lateinit var notice: TextView
    private var inputId: String? = null
    private var stopped = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        tv = TvView(this)
        root.addView(tv, FrameLayout.LayoutParams(MATCH, MATCH))
        notice = label(sizeSp = 20f, color = 0xCCFFFFFF.toInt()).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(notice, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        val p = dp(14)
        badge = label(sizeSp = 16f).apply {
            setPadding(p * 2, p, p * 2, p)
            background = GradientDrawable().apply { cornerRadius = p * 2f; setColor(0xB3000000.toInt()) }
        }
        root.addView(badge, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, p * 3, p * 3, 0) })
        setContentView(root)

        tv.setCallback(object : TvView.TvInputCallback() {
            override fun onVideoAvailable(inputId: String) {
                notice.visibility = View.GONE
            }

            override fun onVideoUnavailable(inputId: String, reason: Int) {
                showNotice(if (reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING) R.string.source_switching else R.string.source_no_signal)
            }

            override fun onConnectionFailed(inputId: String) = showNotice(R.string.source_unavailable)
            override fun onDisconnected(inputId: String) = showNotice(R.string.source_unavailable)
        })
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun showNotice(text: Int) {
        notice.setText(text)
        notice.visibility = View.VISIBLE
    }

    private fun handle(i: Intent) {
        inputId = i.getStringExtra(EXTRA_INPUT)
        val name = i.getStringExtra(EXTRA_LABEL).orEmpty()
        badge.text = name
        badge.alpha = 1f
        badge.visibility = if (name.isEmpty()) View.GONE else View.VISIBLE
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ badge.animate().alpha(0f).setDuration(400).start() }, 2500)
        tune()
    }

    private fun tune() {
        val id = inputId ?: return finish()
        runCatching { tv.tune(id, TvContract.buildChannelUriForPassthroughInput(id)) }
            .onFailure { showNotice(R.string.source_unavailable) }
    }

    override fun onStart() {
        super.onStart()
        if (stopped && inputId != null && !isFinishing) tune()
        stopped = false
    }

    override fun onStop() {
        // Libera l'ingresso per il player della TV o un'altra app.
        tv.reset()
        stopped = true
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_INPUT = "input_id"
        private const val EXTRA_LABEL = "label"

        fun start(c: Context, inputId: String, label: String): Boolean = runCatching {
            c.startActivity(
                Intent(c, SourcePlayerActivity::class.java)
                    .putExtra(EXTRA_INPUT, inputId)
                    .putExtra(EXTRA_LABEL, label)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }.isSuccess
    }
}
