package app.materialbox.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import app.materialbox.data.attempt
import app.materialbox.data.model.MediaItem

/** Keeps [light] on the colour of the title it's on. */
@Composable
internal fun FollowTitle(light: PageLight, phone: Boolean = true) {
    val context = LocalContext.current
    val black = LocalPureBlack.current
    val dark = !phone || LocalDarkTheme.current
    val item = light.item
    val source = item?.colourSource
    // By title: its details can come with another poster, which shouldn't change the colour under you.
    LaunchedEffect(item?.id, source != null, black, dark) {
        // Without a picture yet, the last colours stay.
        if (source == null && item != null) return@LaunchedEffect
        val seed = source?.let { attempt { ArtworkColors.seed(context, it) }.getOrNull() }
        light.shine(seed, Tones.of(seed, black, dark, phone))
    }
}

/** Whether the page this is on is the one you're on, or on your way to. */
val LocalPageShown = staticCompositionLocalOf { true }

/** Puts the app in [item]'s colour while this page shows. */
@Composable
fun LitBy(item: MediaItem?) {
    val light = LocalPageLight.current ?: return
    val shown = LocalPageShown.current
    LaunchedEffect(shown, item?.id) { if (shown && item != null) light.item = item }
}

/** For pages without a title of their own: they keep the colour they were opened in. */
@Composable
fun KeepLight() {
    val light = LocalPageLight.current ?: return
    LitBy(remember { light.item })
}

/** Artwork that melts into the page: it fades out from [from] of its height. */
fun Modifier.melt(from: Float = 0.45f) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(from to Color.Black, (from + 1f) / 2 to Color.Black.copy(alpha = 0.45f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}
