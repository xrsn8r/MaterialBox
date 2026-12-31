package app.materialbox.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.Modifier
import app.materialbox.data.SkipSegment

/** The buttons at the bottom right, above the seek bar: skip an opening, or go on to the next episode. */
@Composable
internal fun CornerButtons(
    skip: SkipState, /** Null when there's nothing to skip. */ segment: SkipSegment?, upNext: UpNextState, next: Boolean, shown: Boolean, frost: State<ImageBitmap?>,
    countdown: Int?, onSkip: (SkipSegment) -> Unit, onNext: () -> Unit, modifier: Modifier,
) {
    SkipButton(
        segment = segment, visible = segment != null && !next && shown, frost = frost,
        onSkip = { segment?.let(onSkip) }, onDismiss = { segment?.let(skip::dismiss) }, modifier = modifier,
    )
    AnimatedVisibility(next && shown, modifier, enter = fadeIn(), exit = fadeOut()) {
        UpNextCard(
            frost = frost, episode = upNext.episode, label = upNext.label, loading = upNext.loading, failed = upNext.failed, countdown = countdown,
            onPlay = onNext, onDismiss = { upNext.dismissed = true },
        )
    }
}
