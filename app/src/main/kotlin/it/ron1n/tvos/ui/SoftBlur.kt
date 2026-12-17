package it.ron1n.tvos.ui

import android.graphics.Bitmap
import coil3.size.Size
import coil3.transform.Transformation

/** Sfocatura delle anteprime degli episodi non visti, come in Nuvio (raggio 25 su immagine ridotta a un quarto). */
class SoftBlurTransformation : Transformation() {
    override val cacheKey: String = "soft_blur_r25_d4"
    override suspend fun transform(input: Bitmap, size: Size): Bitmap = Blur.soft(input, 25, 4)
}
