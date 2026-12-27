package app.materialbox.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import app.materialbox.ui.ProfilePickerTrigger
import kotlinx.coroutines.delay

/**
 * The card the remote is on, so the app can start on one and come back to it after a title. Without this,
 * Android gives focus to the first thing it finds, which is the side bar.
 */
@Stable
class TvPlace {
    /** The last card that had focus. */
    private var last: String? = null
    /** The card to go to next. */
    private var target by mutableStateOf<String?>(null)
    /** Focus still has to be placed: the app just started, or a title was closed. Ends at the first key press. */
    var settling by mutableStateOf(true)
        private set
    private val requester = FocusRequester()

    fun comeBack() { settling = true; target = last }
    /** Where to start, unless there's a card to come back to. */
    fun startAt(card: String) { if (settling && target == null) target = card }
    fun settled() { settling = false; target = null }

    fun card(id: String): Modifier = Modifier
        .onFocusChanged { if (it.hasFocus) last = id }
        .then(if (id == target) Modifier.focusRequester(requester) else Modifier)

    /** Puts focus on the card once it's there. "Who's watching?" goes first. */
    @Composable
    fun Settle() {
        val card = target
        val waiting = ProfilePickerTrigger.showing
        LaunchedEffect(card, waiting) {
            if (card == null || waiting) return@LaunchedEffect
            repeat(40) {
                if (runCatching { requester.requestFocus() }.getOrDefault(false)) { settled(); return@LaunchedEffect }
                delay(50)
            }
            settled()
        }
    }

    companion object { fun id(row: String, key: Any) = "$row|$key" }
}

val LocalTvPlace = staticCompositionLocalOf<TvPlace?> { null }
