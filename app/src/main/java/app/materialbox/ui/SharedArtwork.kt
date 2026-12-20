package app.materialbox.ui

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

/** Container transform between a poster and the details artwork for the same title. */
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
            enter = fadeIn(),
            exit = fadeOut(),
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            clipInOverlayDuringTransition = OverlayClip(RoundedCornerShape(16.dp)),
        )
    }
}
