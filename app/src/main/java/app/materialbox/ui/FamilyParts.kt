package app.materialbox.ui

import app.materialbox.data.sync.joinWithCode
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.common.ContinueAs
import app.materialbox.common.FamilySheet
import app.materialbox.common.Joining
import app.materialbox.common.OfferFamilyAccount
import app.materialbox.common.rememberFamilyAccount
import kotlinx.coroutines.flow.first

// What this app shares with MB Music on the same phone.

@OptIn(ExperimentalMaterial3Api::class)
internal val familySheet: FamilySheet = { close, content -> GlassSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { content() } }

@Composable
private fun rememberJoining(): Joining {
    val container = LocalAppContainer.current
    val key by container.suggestions.key.collectAsStateWithLifecycle(initialValue = null)
    return remember(container, key) {
        Joining(
            signIn = { account, server, code, pin -> container.sync.joinWithCode(server, code, account.profile, pin) },
            keyFor = "For suggestions made for you".takeIf { key?.isBlank() == true },
            // The account may have brought one along by now.
            useKey = { if (container.suggestions.key.first().isBlank()) container.suggestions.saveKey(it) },
        )
    }
}

/** The sheets that open by themselves take turns. */
internal object Turns {
    var account by mutableStateOf(false)
    var battery by mutableStateOf(false)
}

/** Offers to continue with MB Music's account, once. */
@Composable
internal fun OfferAccount() {
    val container = LocalAppContainer.current
    val sync by container.sync.state.collectAsStateWithLifecycle()
    val news by container.updates.whatsNew.collectAsStateWithLifecycle()
    OfferFamilyAccount(container.family, !sync.signedIn && news == null && !Turns.battery, rememberJoining(), familySheet) { Turns.account = it }
}

/** The same in Settings, for as long as nobody is signed in. */
@Composable
internal fun ContinueWithAccount() {
    val family = LocalAppContainer.current.family
    val account = rememberFamilyAccount(family, signedOut = true) ?: return
    ContinueAs(family, account, rememberJoining(), modifier = Modifier.padding(bottom = 24.dp))
}
