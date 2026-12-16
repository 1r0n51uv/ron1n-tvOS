package it.ron1n.tvos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.widget.FrameLayout

/**
 * FrameLayout che, se [fadeBottom] è acceso, rende trasparente la sua parte bassa: il contenuto
 * sfuma nello sfondo invece di finire con un bordo netto (il banner come la Top Shelf di tvOS).
 */
class FadeFrame(c: Context) : FrameLayout(c) {
    var fadeBottom = false
        set(v) {
            if (field == v) return
            field = v
            setLayerType(if (v) LAYER_TYPE_HARDWARE else LAYER_TYPE_NONE, null)
            invalidate()
        }

    /** Quota dell'altezza su cui avviene la sfumatura. */
    var fadeFraction = 0.4f

    private val mask = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private var shaderH = -1

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!fadeBottom || height == 0) return
        if (shaderH != height) {
            shaderH = height
            val start = height * (1f - fadeFraction)
            mask.shader = LinearGradient(0f, start, 0f, height.toFloat(), 0xFF000000.toInt(), 0x00000000, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, height * (1f - fadeFraction), width.toFloat(), height.toFloat(), mask)
    }
}
