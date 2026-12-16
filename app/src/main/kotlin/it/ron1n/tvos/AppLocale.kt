package it.ron1n.tvos

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * Italiano di default anche se il sistema è in un'altra lingua (ADR 0010).
 * La scelta della lingua nelle impostazioni arriva in Fase 6.
 */
object AppLocale {
    private val DEFAULT = Locale.ITALIAN

    fun wrap(base: Context): Context {
        Locale.setDefault(DEFAULT)
        val config = Configuration(base.resources.configuration)
        config.setLocale(DEFAULT)
        return base.createConfigurationContext(config)
    }
}
