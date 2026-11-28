package dev.pixeldock.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.palette.graphics.Palette
import dev.pixeldock.ui.Mood

/**
 * Artwork → Mood, the one mapping every art-driven page uses: vibrant for the first blob, dark
 * vibrant for the second, light vibrant for the third and the accent. Swatches fall back to the
 * page's own palette so a monochrome cover still looks intentional.
 */
fun paletteMood(bitmap: Bitmap, fallback: Mood): Mood {
    val palette = Palette.from(bitmap).maximumColorCount(16).generate()
    fun color(swatch: Palette.Swatch?, or: Color) = swatch?.rgb?.let { Color(it) } ?: or
    return Mood(
        a = color(palette.vibrantSwatch ?: palette.dominantSwatch, fallback.a),
        b = color(palette.darkVibrantSwatch ?: palette.mutedSwatch, fallback.b),
        c = color(palette.lightVibrantSwatch ?: palette.lightMutedSwatch, fallback.c),
        accent = color(palette.lightVibrantSwatch ?: palette.vibrantSwatch, fallback.accent),
        glow = 0.9f,
    )
}
