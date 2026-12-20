package app.materialbox.ui

import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.ContentScale
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** The NavHost destination's animation scope, set by each page. */
val LocalNavScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * The poster that was tapped last. Only that one takes part in the transition, so a title shown
 * in two rows doesn't animate twice.
 */
object SharedOrigin {
    var token by mutableStateOf<String?>(null)
    var itemId by mutableStateOf<String?>(null)

    fun tapped(rowKey: String?, itemId: String) {
        token = "$rowKey|$itemId"
        this.itemId = itemId
    }
}

/** Length of the poster ↔ details container transform. */
const val SHARED_MS = 380

/** Container transform between a poster and the details page for the same title. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedArtwork(itemId: String, active: Boolean): Modifier {
    if (!active) return this
    val shared = LocalSharedScope.current ?: return this
    val nav = LocalNavScope.current ?: return this
    return with(shared) {
        this@sharedArtwork.sharedBounds(
            rememberSharedContentState("art-$itemId"),
            nav,
            enter = fadeIn(tween(SHARED_MS)),
            exit = fadeOut(tween(SHARED_MS)),
            // Content keeps its own layout and is scaled, so the page shrinks into the poster
            // (and grows out of it) as one piece instead of reflowing.
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Crop, Alignment.TopCenter),
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(16.dp)),
        )
    }
}
