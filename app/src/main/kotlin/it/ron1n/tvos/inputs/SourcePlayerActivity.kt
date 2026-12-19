package it.ron1n.tvos.inputs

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
import it.ron1n.tvos.R
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label

/**
 * Un ingresso HDMI a tutto schermo con il TvView di Android (preso da tvOS-Launcher). Sulla Fire TV solo le app di Amazon possono
 * aprire il suo lettore HDMI (permesso TUNE_INPUT): qui lo si mostra da sé. Indietro chiude e libera l'ingresso.
 */
class SourcePlayerActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var tv: TvView
    private lateinit var badge: TextView
    private lateinit var notice: TextView
    private var inputId: String? = null
    private var stopped = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        tv = TvView(this)
        root.addView(tv, FrameLayout.LayoutParams(MATCH, MATCH))
        notice = label("", 20f, color = 0xCCFFFFFF.toInt()).apply { gravity = Gravity.CENTER; visibility = View.GONE }
        root.addView(notice, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        badge = label("", 16f, bold = true).apply {
            setPadding(dp(24), dp(12), dp(24), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(24f).toFloat(); setColor(0xB3000000.toInt()) }
        }
        root.addView(badge, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).apply { setMargins(0, dp(40), dp(40), 0) })
        setContentView(root)
        tv.setCallback(object : TvView.TvInputCallback() {
            override fun onVideoAvailable(id: String) { notice.visibility = View.GONE }
            override fun onVideoUnavailable(id: String, reason: Int) {
                notice.text = getString(if (reason == TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING) R.string.input_switching else R.string.input_no_signal)
                notice.visibility = View.VISIBLE
            }
            override fun onConnectionFailed(id: String) { notice.text = getString(R.string.input_cannot_show); notice.visibility = View.VISIBLE }
            override fun onDisconnected(id: String) = onConnectionFailed(id)
        })
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); handle(intent) }

    private fun handle(i: Intent) {
        inputId = i.getStringExtra(EXTRA_INPUT)
        val label = i.getStringExtra(EXTRA_LABEL).orEmpty()
        badge.text = label; badge.alpha = 1f; badge.visibility = if (label.isEmpty()) View.GONE else View.VISIBLE
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ badge.animate().alpha(0f).setDuration(400).start() }, 2500)
        tune()
    }

    private fun tune() {
        val id = inputId ?: return finish()
        runCatching { tv.tune(id, TvContract.buildChannelUriForPassthroughInput(id)) }
            .onFailure { notice.text = getString(R.string.input_cannot_show); notice.visibility = View.VISIBLE }
    }

    override fun onStart() { super.onStart(); if (stopped && !isFinishing) tune(); stopped = false }
    // Si libera l'ingresso: lo può usare il lettore della TV o un'altra app.
    override fun onStop() { runCatching { tv.reset() }; stopped = true; super.onStop() }
    override fun onDestroy() { main.removeCallbacksAndMessages(null); super.onDestroy() }

    companion object {
        const val EXTRA_INPUT = "input_id"; const val EXTRA_LABEL = "label"

        /** Apre l'ingresso: sulla Fire TV qui; altrove col lettore della TV (e se non c'è, qui). */
        fun open(c: Context, d: HdmiInputs.Device) {
            val fire = c.packageManager.hasSystemFeature("amazon.hardware.fire_tv")
            if (!fire) {
                val uri = TvContract.buildChannelUriForPassthroughInput(d.inputId)
                val ok = runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                if (ok) return
            }
            c.startActivity(Intent(c, SourcePlayerActivity::class.java).putExtra(EXTRA_INPUT, d.inputId).putExtra(EXTRA_LABEL, d.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }
    }
}
