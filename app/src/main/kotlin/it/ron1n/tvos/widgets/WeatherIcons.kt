package it.ron1n.tvos.widgets

// Preso da tvOS-Launcher (1r0n51uv/tvOS-Launcher@3190b16, src/com/techgenius/tvoslauncher/WeatherIcons.java).

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Icone meteo colorate disegnate in codice (sole giallo, nuvole bianche, pioggia blu), per codice WMO. */
object WeatherIcons {
    private val cache = LruCache<String, Bitmap>(24)
    private const val SUN_A = 0xFFFFE15A.toInt()
    private const val SUN_B = 0xFFFFB300.toInt()
    private const val RAIN = 0xFF4AB4FF.toInt()
    private const val BOLT = 0xFFFFD60A.toInt()

    fun get(code: Int, day: Boolean, size: Int): Bitmap {
        val key = "$code${if (day) "d" else "n"}$size"
        cache.get(key)?.let { return it }
        val b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        draw(Canvas(b), code, day, size.toFloat())
        cache.put(key, b)
        return b
    }

    fun kind(code: Int): String = when {
        code == 0 -> "clear"
        code == 1 || code == 2 -> "partly"
        code == 3 -> "cloudy"
        code == 45 || code == 48 -> "fog"
        code in 51..57 -> "drizzle"
        code in 61..67 || code in 80..82 -> "rain"
        code in 71..77 || code == 85 || code == 86 -> "snow"
        code >= 95 -> "thunder"
        else -> "cloudy"
    }

    private fun draw(c: Canvas, code: Int, day: Boolean, s: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        when (kind(code)) {
            "clear" -> if (day) sun(c, p, s * 0.5f, s * 0.5f, s * 0.22f) else moon(c, p, s * 0.5f, s * 0.5f, s * 0.3f)
            "partly" -> {
                if (day) sun(c, p, s * 0.64f, s * 0.36f, s * 0.16f) else moon(c, p, s * 0.64f, s * 0.36f, s * 0.2f)
                cloud(c, p, s * 0.06f, s * 0.4f, s * 0.7f, false)
            }
            "cloudy" -> {
                cloud(c, p, s * 0.3f, s * 0.2f, s * 0.62f, true)
                cloud(c, p, s * 0.06f, s * 0.36f, s * 0.74f, false)
            }
            "fog" -> {
                cloud(c, p, s * 0.14f, s * 0.14f, s * 0.72f, false)
                p.shader = null
                p.color = 0xCCE5E5EA.toInt()
                p.style = Paint.Style.STROKE
                p.strokeCap = Paint.Cap.ROUND
                p.strokeWidth = s * 0.06f
                c.drawLine(s * 0.16f, s * 0.7f, s * 0.84f, s * 0.7f, p)
                c.drawLine(s * 0.26f, s * 0.84f, s * 0.74f, s * 0.84f, p)
            }
            "drizzle" -> {
                cloud(c, p, s * 0.12f, s * 0.12f, s * 0.76f, false)
                drops(c, p, s, 0.1f)
            }
            "rain" -> {
                cloud(c, p, s * 0.12f, s * 0.12f, s * 0.76f, false)
                drops(c, p, s, 0.17f)
            }
            "snow" -> {
                cloud(c, p, s * 0.12f, s * 0.12f, s * 0.76f, false)
                p.shader = null
                p.style = Paint.Style.FILL
                p.color = 0xFFFFFFFF.toInt()
                listOf(0.32f to 0.74f, 0.52f to 0.82f, 0.72f to 0.74f, 0.42f to 0.92f, 0.62f to 0.94f)
                    .forEach { (x, y) -> c.drawCircle(s * x, s * y, s * 0.045f, p) }
            }
            "thunder" -> {
                cloud(c, p, s * 0.12f, s * 0.1f, s * 0.76f, false)
                p.shader = null
                p.style = Paint.Style.FILL
                p.color = BOLT
                val bolt = Path().apply {
                    moveTo(s * 0.54f, s * 0.56f)
                    lineTo(s * 0.38f, s * 0.78f)
                    lineTo(s * 0.5f, s * 0.78f)
                    lineTo(s * 0.43f, s * 0.97f)
                    lineTo(s * 0.64f, s * 0.7f)
                    lineTo(s * 0.52f, s * 0.7f)
                    lineTo(s * 0.6f, s * 0.56f)
                    close()
                }
                c.drawPath(bolt, p)
            }
            else -> cloud(c, p, s * 0.12f, s * 0.24f, s * 0.76f, false)
        }
    }

    private fun sun(c: Canvas, p: Paint, cx: Float, cy: Float, r: Float) {
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(cx, cy - r, cx, cy + r, SUN_A, SUN_B, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = r * 0.28f
        p.shader = null
        p.color = SUN_B
        for (i in 0 until 8) {
            val a = PI / 4 * i
            val x0 = cos(a).toFloat()
            val y0 = sin(a).toFloat()
            c.drawLine(cx + x0 * r * 1.45f, cy + y0 * r * 1.45f, cx + x0 * r * 1.85f, cy + y0 * r * 1.85f, p)
        }
        p.style = Paint.Style.FILL
    }

    private fun moon(c: Canvas, p: Paint, cx: Float, cy: Float, r: Float) {
        val full = Path().apply { addCircle(cx, cy, r, Path.Direction.CW) }
        val bite = Path().apply { addCircle(cx + r * 0.55f, cy - r * 0.4f, r * 0.82f, Path.Direction.CW) }
        full.op(bite, Path.Op.DIFFERENCE)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(cx, cy - r, cx, cy + r, 0xFFFFFFFF.toInt(), 0xFFD9DCE8.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(full, p)
        p.shader = null
    }

    /** Una nuvola larga w (alta 0,6 w) con l'angolo in alto a sinistra in (l, t). */
    private fun cloud(c: Canvas, p: Paint, l: Float, t: Float, w: Float, back: Boolean) {
        val h = w * 0.6f
        val path = Path().apply { addCircle(l + w * 0.56f, t + h * 0.44f, w * 0.27f, Path.Direction.CW) }
        fun union(part: Path) = path.op(part, Path.Op.UNION)
        union(Path().apply { addCircle(l + w * 0.3f, t + h * 0.62f, w * 0.19f, Path.Direction.CW) })
        union(Path().apply { addCircle(l + w * 0.8f, t + h * 0.68f, w * 0.16f, Path.Direction.CW) })
        union(Path().apply {
            addRoundRect(RectF(l + w * 0.12f, t + h * 0.55f, l + w * 0.96f, t + h * 0.95f), h * 0.2f, h * 0.2f, Path.Direction.CW)
        })
        p.style = Paint.Style.FILL
        p.shader = if (back) LinearGradient(0f, t, 0f, t + h, 0xFFB8BECB.toInt(), 0xFF8E95A3.toInt(), Shader.TileMode.CLAMP)
        else LinearGradient(0f, t, 0f, t + h, 0xFFFFFFFF.toInt(), 0xFFDDE1EA.toInt(), Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        p.shader = null
    }

    private fun drops(c: Canvas, p: Paint, s: Float, len: Float) {
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = s * 0.065f
        p.color = RAIN
        for (i in 0 until 3) {
            val x = s * (0.34f + i * 0.17f)
            val y = s * 0.68f
            c.drawLine(x, y, x - s * len * 0.4f, y + s * len, p)
        }
        p.style = Paint.Style.FILL
    }
}
