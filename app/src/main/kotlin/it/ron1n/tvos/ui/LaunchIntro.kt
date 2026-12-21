package it.ron1n.tvos.ui

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import it.ron1n.tvos.R

/**
 * L'animazione d'avvio col logo di ron1n: il marchio entra con un piccolo rimbalzo, un taglio di luce lo attraversa in diagonale
 * (il colpo di katana del samurai) mentre un anello si allarga, poi il velo nero si dissolve sulla home. Dura circa 1,3 s e sta
 * sopra la home già in costruzione: non ne ritarda l'apertura. Solo animazioni di proprietà con livelli hardware, niente bitmap
 * in più: va bene anche sulle TV da 2 GB. Una volta per processo (non a ogni ritorno alla home).
 */
object LaunchIntro {
    private var shown = false

    fun show(activity: Activity) {
        if (shown) return
        shown = true
        val decor = activity.window.decorView as? ViewGroup ?: return
        val c = activity
        val size = c.dp(150)
        val overlay = FrameLayout(c).apply { setBackgroundColor(0xFF000000.toInt()); isClickable = true }
        // Anello che si allarga dietro al marchio.
        val ring = View(c).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(c.dp(3), 0xCCFFFFFF.toInt()); setColor(0) }
            alpha = 0f; scaleX = 0.8f; scaleY = 0.8f
        }
        overlay.addView(ring, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        // Il marchio, ritagliato ad angoli tondi: dentro passa il taglio di luce.
        val mark = FrameLayout(c).apply {
            rounded(30f)
            alpha = 0f; scaleX = 0.45f; scaleY = 0.45f; rotation = -14f
        }
        mark.addView(ImageView(c).apply { setImageResource(R.drawable.ron1n_mark); scaleType = ImageView.ScaleType.FIT_CENTER }, FrameLayout.LayoutParams(size, size))
        val slash = View(c).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0x00FFFFFF, 0xB3FFFFFF.toInt(), 0x00FFFFFF))
            rotation = 35f; translationX = -size * 1.2f
        }
        mark.addView(slash, FrameLayout.LayoutParams(c.dp(46), size * 2, Gravity.CENTER))
        overlay.addView(mark, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
        decor.addView(overlay, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        mark.animate().alpha(1f).scaleX(1f).scaleY(1f).rotation(0f).setDuration(480).setInterpolator(OvershootInterpolator(1.6f)).withLayer().start()
        ring.animate().setStartDelay(260).alpha(0.7f).setDuration(120).withEndAction {
            ring.animate().setStartDelay(0).alpha(0f).scaleX(2.4f).scaleY(2.4f).setDuration(620).setInterpolator(DecelerateInterpolator()).withLayer().start()
        }.start()
        slash.animate().setStartDelay(420).translationX(size * 1.2f).setDuration(380).setInterpolator(AccelerateInterpolator(1.2f)).start()
        // Uscita: il marchio si stringe un attimo e il velo sparisce sulla home.
        overlay.postDelayed({
            mark.animate().scaleX(0.9f).scaleY(0.9f).alpha(0f).setDuration(260).withLayer().start()
            overlay.animate().alpha(0f).setStartDelay(80).setDuration(320).withEndAction { decor.removeView(overlay) }.start()
        }, 1_000)
    }
}
