package it.ron1n.tvos.player

import android.graphics.Bitmap

/**
 * Dall'anteprima di «Continua a guardare» nell'hero al player a tutto schermo: l'ultimo fotogramma resta a schermo finché il
 * player non mostra il suo (niente schermata di caricamento col logo in mezzo). Vive solo nel processo: lo prende il player.
 * Allo stesso modo passa al dettaglio l'immagine che si vede nell'hero (o il fotogramma dell'anteprima), finché non c'è il suo sfondo.
 */
object PreviewHandoff {
    @Volatile private var frame: Bitmap? = null
    fun put(b: Bitmap?) { frame = b }
    fun take(): Bitmap? = frame.also { frame = null }
}
