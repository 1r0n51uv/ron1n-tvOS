package it.ron1n.tvos

import android.content.Context
import android.content.res.Configuration
import android.util.DisplayMetrics
import java.util.Locale

/**
 * Italiano di default anche se il sistema è in un'altra lingua (ADR 0010).
 * La scelta della lingua nelle impostazioni arriva in Fase 6.
 *
 * Qui fissiamo anche la scala (ADR 0028): le Fire TV a 1080p dichiarano 320 dpi, cioè uno
 * schermo di 960×540 dp, e tutto appare ingrandito. Noi disegniamo su una tela di
 * [CANVAS_WIDTH_DP] dp di larghezza, la stessa a ogni risoluzione.
 */
object AppLocale {
    private val DEFAULT = Locale.ITALIAN
    const val CANVAS_WIDTH_DP = 1440

    /** Zoom dell'interfaccia in percentuale (Impostazioni → Aspetto): la tela si restringe, quindi card, testi e loghi crescono. */
    @Volatile var zoom = 100

    fun wrap(base: Context): Context {
        Locale.setDefault(DEFAULT)
        val config = Configuration(base.resources.configuration)
        config.setLocale(DEFAULT)
        base.resources.displayMetrics.let { densityFor(it.widthPixels, it.heightPixels, zoom) }?.let { dpi ->
            config.densityDpi = dpi
            config.screenWidthDp = CANVAS_WIDTH_DP * 100 / zoom.coerceIn(50, 200)
            config.screenHeightDp = base.resources.displayMetrics.let { it.heightPixels.coerceAtMost(it.widthPixels) } *
                DisplayMetrics.DENSITY_DEFAULT / dpi
            config.smallestScreenWidthDp = config.screenHeightDp
        }
        return base.createConfigurationContext(config)
    }

    /** Densità che dà [CANVAS_WIDTH_DP] dp sul lato lungo; null se lo schermo non è noto. */
    fun densityFor(widthPx: Int, heightPx: Int, zoom: Int = 100): Int? {
        val long = maxOf(widthPx, heightPx)
        if (long <= 0) return null
        return long * DisplayMetrics.DENSITY_DEFAULT * zoom.coerceIn(50, 200) / (CANVAS_WIDTH_DP * 100)
    }
}
