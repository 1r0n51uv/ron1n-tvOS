package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.widget.ImageView

/**
 * Lo sfondo della home come in Nuvio: l'immagine non riempie lo schermo, occupa la parte in alto a destra e
 * sfuma nel fondo a sinistra e in basso (con una maschera, quindi senza bordi visibili).
 */
class FadedImageView(context: Context) : ImageView(context) {
    private val left = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val bottom = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private var w = -1
    private var h = -1

    override fun draw(canvas: Canvas) {
        val layer = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        super.draw(canvas)
        if (w != width || h != height) {
            w = width; h = height
            left.shader = LinearGradient(0f, 0f, width * 0.55f, 0f, intArrayOf(0x00000000, 0x66000000, 0xFF000000.toInt()), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
            bottom.shader = LinearGradient(0f, height * 0.45f, 0f, height.toFloat(), intArrayOf(0xFF000000.toInt(), 0x66000000, 0x00000000), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), left)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bottom)
        canvas.restoreToCount(layer)
    }
}
