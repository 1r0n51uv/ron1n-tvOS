package it.ron1n.tvos.clips

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import coil3.load
import it.ron1n.tvos.R
import it.ron1n.tvos.settings.FocusStyle
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import it.ron1n.tvos.ui.posterFocus
import it.ron1n.tvos.ui.rounded
import java.util.Locale

/** La card di un video: la stessa nella pagina Sport e nella ricerca. */
object ClipUi {
    /** L'altezza di una card larga [widthPx]: l'immagine in 16:9 e le scritte sotto. */
    fun height(c: Context, widthPx: Int) = widthPx * 9 / 16 + c.dp(70)

    fun play(c: Context, clip: Clip) = c.startActivity(Intent(c, ClipPlayerActivity::class.java)
        .putExtra(ClipPlayerActivity.EXTRA_ID, clip.id).putExtra(ClipPlayerActivity.EXTRA_TITLE, clip.title).putExtra(ClipPlayerActivity.EXTRA_CHANNEL, clip.channel))

    fun card(c: Context, clip: Clip, widthPx: Int): View {
        val card = frame(c)
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val art = FrameLayout(c)
        art.addView(ImageView(c).apply { scaleType = ImageView.ScaleType.CENTER_CROP; load(clip.thumb) }, FrameLayout.LayoutParams(MATCH, MATCH))
        clip.seconds?.let { s ->
            art.addView(c.label(duration(s), 12f, bold = true).apply {
                setPadding(c.dp(6), c.dp(1), c.dp(6), c.dp(1)); background = GradientDrawable().apply { cornerRadius = c.dp(6f).toFloat(); setColor(0xB3000000.toInt()) }
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, c.dp(8), c.dp(8)) })
        }
        col.addView(art, LinearLayout.LayoutParams(MATCH, widthPx * 9 / 16))
        col.addView(c.label(clip.title, 13f, bold = true).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(c.dp(12), c.dp(6), c.dp(12), 0) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        val age = if (clip.publishedMs > 0) DateUtils.getRelativeTimeSpanString(clip.publishedMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString() else ""
        col.addView(c.label(listOf(clip.channel, age).filter { it.isNotEmpty() }.joinToString("  ·  "), 12f, color = Palette.TEXT_DIM).apply {
            setSingleLine(); ellipsize = TextUtils.TruncateAt.END; setPadding(c.dp(12), 0, c.dp(12), c.dp(8))
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        card.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        card.tag = "clip:${clip.id}"
        card.contentDescription = clip.title
        card.setOnClickListener { play(c, clip) }
        return card
    }

    /** L'ultima card della riga: apre la ricerca. */
    fun searchCard(c: Context, source: String): View = frame(c).apply {
        val text = c.getString(R.string.clips_search_on, source)
        addView(LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            addView(ImageView(c).apply { setImageResource(R.drawable.ic_search) }, LinearLayout.LayoutParams(c.dp(36), c.dp(36)))
            addView(c.label(text, 15f, bold = true).apply { gravity = Gravity.CENTER; setPadding(c.dp(12), c.dp(10), c.dp(12), 0) }, LinearLayout.LayoutParams(MATCH, WRAP))
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        tag = "clip:cerca"
        contentDescription = text
        setOnClickListener { ClipSearchActivity.open(c) }
    }

    private fun frame(c: Context) = FrameLayout(c).apply {
        background = GradientDrawable().apply { cornerRadius = c.dp(14f).toFloat(); setColor(0xFF15171C.toInt()); setStroke(c.dp(1), 0x26FFFFFF) }
        rounded(14f)
        posterFocus({ FocusStyle.APPLE }, 0, 0)
    }

    fun duration(s: Int): String = if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
}
