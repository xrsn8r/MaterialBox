package app.materialbox.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ColorFilter
import app.materialbox.ui.LocalDarkTheme
import coil3.BitmapImage
import coil3.Image
import coil3.request.ImageRequest
import coil3.request.allowHardware
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import app.materialbox.data.TmdbArt
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import coil3.compose.AsyncImage

/** TMDB artwork for an item (null until loaded, or when TMDB isn't set up). */
@Composable
fun rememberTmdbArt(item: MediaItem): TmdbArt? {
    val tmdb = LocalAppContainer.current.tmdb
    val art by produceState<TmdbArt?>(null, item.id) { value = tmdb.art(item) }
    return art
}

/** Stylized title: addon logo, then TMDB logo, then text. Falls back to text if the image fails. */
@Composable
fun TitleLogo(
    item: MediaItem,
    logo: String?,
    maxHeight: Dp,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
    alignment: Alignment = Alignment.Center,
) {
    var failed by remember(logo) { mutableStateOf(false) }
    if (logo != null && !failed) {
        val dark = LocalDarkTheme.current
        var ink by remember(logo) { mutableStateOf(false) }
        AsyncImage(
            // Its pixels are read below, which hardware bitmaps don't allow.
            model = ImageRequest.Builder(LocalContext.current).data(logo).allowHardware(false).build(),
            contentDescription = item.title,
            onSuccess = { ink = isInk(it.result.image) },
            // A black logo can't be seen on a dark page, so it's drawn in white there.
            colorFilter = if (ink && dark) ColorFilter.tint(Color.White) else null,
            contentScale = ContentScale.Fit,
            alignment = alignment,
            onError = { failed = true },
            modifier = modifier.heightIn(max = maxHeight),
        )
    } else {
        Text(
            item.title,
            style = textStyle.withHalo(),
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
            textAlign = textAlign,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
}

/** Whether a logo is only black or dark grey, judging by a grid of its pixels. */
private fun isInk(image: Image): Boolean {
    val b = (image as? BitmapImage)?.bitmap ?: return false
    if (b.config == Bitmap.Config.HARDWARE || b.width < LOGO_GRID || b.height < LOGO_GRID) return false
    return isInk(IntArray(LOGO_GRID * LOGO_GRID) { b.getPixel(it % LOGO_GRID * b.width / LOGO_GRID, it / LOGO_GRID * b.height / LOGO_GRID) })
}

private const val LOGO_GRID = 32

internal fun isInk(pixels: IntArray): Boolean {
    val drawn = pixels.filter { (it ushr 24) > 128 }
    fun parts(p: Int) = intArrayOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF)
    return drawn.isNotEmpty() && drawn.count { val c = parts(it); c.max() < 80 && c.max() - c.min() < 40 } > drawn.size * 0.85
}

/**
 * A soft glow in the background colour behind text drawn over artwork, so it stays readable on
 * busy or same-coloured images without the hard look of an outline.
 */
@Composable
fun TextStyle.withHalo(): TextStyle =
    copy(shadow = Shadow(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), blurRadius = 12f))
