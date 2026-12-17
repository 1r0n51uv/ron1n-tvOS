package it.ron1n.tvos.screensaver

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import it.ron1n.tvos.AppLocale
import it.ron1n.tvos.ui.MATCH
import it.ron1n.tvos.ui.Palette
import it.ron1n.tvos.ui.WRAP
import it.ron1n.tvos.ui.dp
import it.ron1n.tvos.ui.label
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Una diapositiva del salvaschermo: sfondo, logo (o titolo) e generi. */
data class Slide(val title: String, val backdrop: String, val logo: String = "", val genres: List<String> = emptyList(),
    val parts: List<String> = emptyList(), val overview: String = "", val imdb: String = "", val tmdb: Double = 0.0, val cert: String = "")

/** Le diapositive le prepara la home prima di aprire il salvaschermo. */
object ScreensaverSession { var slides: List<Slide> = emptyList() }

/**
 * Il salvaschermo come in Nuvio (AmbientSlideshow): sfondi dei titoli a tutto schermo che
 * entrano in dissolvenza con un lento movimento (zoom o scorrimento), poi il logo sale
 * dal basso e i generi compaiono; dopo una decina di secondi tutto sfuma nel nero e
 * passa alla successiva. Qualsiasi tasto lo chiude (senza passare alla home).
 */
class ScreensaverActivity : Activity() {
    private val scope = MainScope()
    private lateinit var image: ImageView
    private lateinit var shade: View
    private lateinit var logo: ImageView
    private lateinit var name: TextView
    private lateinit var genres: TextView
    private lateinit var meta: it.ron1n.tvos.ui.MetaRow
    private lateinit var overview: TextView
    private lateinit var info: LinearLayout
    private var swallowed = -1

    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(AppLocale.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }
        root.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
        shade = View(this).apply {
            alpha = 0f
            background = android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x00000000, 0x00000000, 0xB3000000.toInt()))
        }
        root.addView(shade, FrameLayout.LayoutParams(MATCH, MATCH))
        logo = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; adjustViewBounds = true; visibility = View.GONE }
        name = label(sizeSp = 44f, bold = true).apply { gravity = Gravity.CENTER; maxLines = 2 }
        genres = label(sizeSp = 17f, color = 0xD9F2F4F8.toInt()).apply { gravity = Gravity.START; setSingleLine() }
        meta = it.ron1n.tvos.ui.MetaRow(this)
        overview = label(sizeSp = 16f).apply { maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END; setLineSpacing(0f, 1.15f) }
        info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.START
            alpha = 0f
            addView(logo, LinearLayout.LayoutParams(dp(460), dp(150)))
            addView(name, LinearLayout.LayoutParams(dp(700), WRAP))
            addView(meta, LinearLayout.LayoutParams(dp(900), WRAP).apply { topMargin = dp(12) })
            addView(genres, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
            addView(overview, LinearLayout.LayoutParams(dp(720), WRAP).apply { topMargin = dp(10) })
        }
        root.addView(info, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(72), 0, dp(72), dp(64)) })
        setContentView(root)
        scope.launch { run() }
    }

    private suspend fun run() {
        val slides = ScreensaverSession.slides.shuffled()
        if (slides.isEmpty()) { finish(); return }
        val dm = resources.displayMetrics
        var i = 0
        var fails = 0
        var motion = -1
        while (scope.isActive) {
            val s = slides[i % slides.size]; i++
            val bmp = load(s.backdrop, dm.widthPixels, dm.heightPixels)
            if (bmp == null) { if (++fails >= slides.size) { delay(15_000); fails = 0 }; continue }
            fails = 0
            image.setImageBitmap(bmp)
            // Il titolo: il logo se c'è, altrimenti il nome.
            val logoBmp = if (s.logo.isNotEmpty()) load(s.logo, 0, 0) else null
            if (logoBmp != null) { logo.setImageBitmap(logoBmp); logo.visibility = View.VISIBLE; name.visibility = View.GONE }
            else { logo.visibility = View.GONE; name.visibility = View.VISIBLE; name.text = s.title }
            genres.visibility = View.GONE
            meta.set(s.parts, s.imdb, s.tmdb, s.cert)
            overview.text = s.overview; overview.visibility = if (s.overview.isEmpty()) View.GONE else View.VISIBLE
            // Uno dei sette movimenti di Nuvio: zoom avanti/indietro o scorrimenti lenti.
            motion = nextMotion(motion)
            val (s0, s1, x0, x1, y0, y1) = MOTIONS[motion]
            image.animate().cancel()
            image.alpha = 0f
            image.scaleX = s0; image.scaleY = s0; image.translationX = x0 * dm.widthPixels; image.translationY = y0 * dm.heightPixels
            // Il moto lento dura quanto la diapositiva; la dissolvenza in entrata è più rapida e va a parte.
            image.animate().scaleX(s1).scaleY(s1).translationX(x1 * dm.widthPixels).translationY(y1 * dm.heightPixels)
                .setDuration(13_000).setInterpolator(android.view.animation.LinearInterpolator()).start()
            android.animation.ObjectAnimator.ofFloat(image, View.ALPHA, 0f, 1f).setDuration(900).start()
            shade.animate().alpha(1f).setDuration(900).start()
            delay(1150)
            info.translationY = dp(18).toFloat()
            info.animate().alpha(1f).translationY(0f).setDuration(500).start()
            delay(10_000)
            info.animate().alpha(0f).setDuration(350).start()
            delay(350)
            shade.animate().alpha(0f).setDuration(700).start()
            android.animation.ObjectAnimator.ofFloat(image, View.ALPHA, image.alpha, 0f).setDuration(700).start()
            delay(1000)
            image.animate().cancel()
        }
    }

    private suspend fun load(url: String, w: Int, h: Int): android.graphics.Bitmap? {
        val req = ImageRequest.Builder(this).data(url).allowHardware(false).apply { if (w > 0) size(w, h) }.build()
        return (imageLoader.execute(req) as? SuccessResult)?.image?.let { runCatching { it.toBitmap() }.getOrNull() }
    }

    private fun nextMotion(prev: Int): Int = (MOTIONS.indices - prev).random()

    /** Qualsiasi tasto chiude il salvaschermo; il rilascio dello stesso tasto non fa altro. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && swallowed < 0) { swallowed = event.keyCode; finish() }
        return true
    }

    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    private data class Motion(val s0: Float, val s1: Float, val x0: Float = 0f, val x1: Float = 0f, val y0: Float = 0f, val y1: Float = 0f)
    private companion object {
        val MOTIONS = listOf(
            Motion(1.0f, 1.06f), Motion(1.07f, 1.01f), Motion(1.06f, 1.06f, -0.025f, 0.025f), Motion(1.06f, 1.06f, 0.025f, -0.025f),
            Motion(1.06f, 1.06f, 0f, 0f, 0.02f, -0.02f), Motion(1.02f, 1.08f, 0f, -0.025f, 0f, -0.02f), Motion(1.02f, 1.08f, 0f, 0.025f, 0f, 0.02f),
        )
    }
}
