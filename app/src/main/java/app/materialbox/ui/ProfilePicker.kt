package app.materialbox.ui

import app.materialbox.common.ProfilePicture
import app.materialbox.common.LocalLiquidGlass
import app.materialbox.common.profileLight
import app.materialbox.common.ProfileHaze
import app.materialbox.common.pureBlack
import kotlin.math.roundToInt
import kotlin.math.absoluteValue
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.animation.SizeTransform
import app.materialbox.ui.components.MainButton
import app.materialbox.data.sync.SyncManager.PinResult
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.SideEffect
import app.materialbox.common.attempt
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.animateFloatAsState
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.sync.SyncProfile
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import app.materialbox.data.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.random.Random
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.Dp

/**
 * "Who's watching?" shown once when the app starts, if the account has more than one profile.
 * Picking the current profile just closes it; another one saves this profile and switches.
 * Profiles with a PIN (set on the web page) ask for it first.
 */
/** Lets other screens open the profile picker on demand. */
object ProfilePickerTrigger {
    var requests by mutableIntStateOf(0)
        private set
    /** Whether "Who's watching?" or its PIN page is on screen. */
    var showing by mutableStateOf(false)
        internal set
    fun request() { requests++ }
}

@Composable
fun ProfilePickerAtLaunch() {
    val sync = LocalAppContainer.current.sync
    val state by sync.state.collectAsStateWithLifecycle()
    val profiles by sync.cachedProfiles.collectAsStateWithLifecycle(initialValue = emptyList())
    val ask by sync.askAtLaunch.collectAsStateWithLifecycle(initialValue = false)
    // Survives rotation, not a fresh start of the app.
    var done by rememberSaveable { mutableStateOf(false) }
    var switching by rememberSaveable { mutableStateOf<String?>(null) }
    var pinFor by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // Refresh the list in the background (profiles may have been added on the web page).
    LaunchedEffect(state.signedIn) { if (state.signedIn) attempt { sync.profiles() } }

    // Asked for from Settings (TV's "Switch profile"): show it again, even with the launch prompt off.
    var forced by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(ProfilePickerTrigger.requests) {
        if (ProfilePickerTrigger.requests > 0) { forced = true; done = false; pinFor = null }
    }
    val current = profiles.firstOrNull { it.id == state.profileId }
    // A locked current profile can't be skipped with back.
    val show = !done && state.signedIn && profiles.isNotEmpty() &&
        (forced || (ask && (profiles.size > 1 || current?.locked == true)))

    // The PIN page (if there was one) stays up while the other profile loads, then the haze lifts.
    fun open(p: SyncProfile) {
        if (switching != null) return
        switching = p.id
        scope.launch {
            if (p.id != state.profileId) attempt { sync.switchTo(p) }
            done = true
            switching = null
        }
    }

    SideEffect { ProfilePickerTrigger.showing = show }
    if (show) DarkSystemBars()
    AnimatedVisibility(show, enter = fadeIn(), exit = fadeOut(tween(350)) + scaleOut(tween(350), targetScale = 1.06f)) {
        BackHandler {
            when {
                switching != null -> Unit
                pinFor != null -> pinFor = null
                current?.locked != true -> done = true
            }
        }
        // Keeps remote (D-pad) focus inside the picker on TVs, so it can't wander to the page behind.
        Box(Modifier.fillMaxSize().clickable(enabled = false) {}.focusProperties { onExit = { cancelFocusChange() } }.focusGroup()) {
          // Always dark, whatever the app's theme.
          MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            val pinProfile = profiles.firstOrNull { it.id == pinFor }
            // Everyone's colours together, until one of them is picked.
            val chosen = pinProfile ?: profiles.firstOrNull { it.id == switching }
            val glass = LocalLiquidGlass.current && !LocalAppContainer.current.isTv
            if (glass) Box(Modifier.fillMaxSize().background(Color.Black)) else ProfileBackground(chosen?.let(::listOf) ?: profiles)
            val biometricOn by LocalAppContainer.current.settings.biometricUnlock.collectAsStateWithLifecycle(initialValue = false)
            val screen = LocalConfiguration.current
            if (!glass && !LocalAppContainer.current.isTv && screen.screenHeightDp > screen.screenWidthDp) ProfilePager(
                profiles, state.profileId, switching, biometricOn, check = { p, pin -> sync.checkPin(p.id, pin) }, onOpen = ::open,
            ) else AnimatedContent(
                pinProfile,
                transitionSpec = { (fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.96f)) togetherWith fadeOut(tween(150)) },
                label = "picker",
                modifier = Modifier.fillMaxSize(),
            ) { target ->
                if (target == null) {
                    val pick = { p: SyncProfile -> if (p.locked) pinFor = p.id else open(p) }
                    if (glass) GlassProfiles(profiles, switching, pick) else ProfileGrid(profiles, state.profileId, switching, pick)
                } else {
                    PinEntry(
                        profile = target,
                        isCurrent = target.id == state.profileId,
                        check = { pin -> sync.checkPin(target.id, pin) },
                        onUnlocked = { open(target) },
                        onCancel = { pinFor = null },
                        biometric = biometricOn,
                    )
                }
            }
          } }
        }
    }
}

/** One person at a time: swipe between them, and a PIN is asked for right here. The page takes their colour. */
@Composable
internal fun ProfilePager(
    profiles: List<SyncProfile>,
    currentId: String?,
    switching: String?,
    biometric: Boolean,
    check: suspend (SyncProfile, String) -> PinResult,
    onOpen: (SyncProfile) -> Unit,
) {
    val pager = rememberPagerState(profiles.indexOfFirst { it.id == currentId }.coerceAtLeast(0)) { profiles.size }
    // Like Home's deck: the row is laid out a moment later than the pager hears how many there are.
    val newest by rememberUpdatedState(profiles)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val here = profiles[pager.currentPage.coerceAtMost(profiles.lastIndex)]
    val roomy = LocalConfiguration.current.screenHeightDp >= 760
    val face = if (roomy) 206.dp else 148.dp
    ProfileBackground(listOf(here))
    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        BoxWithConstraints {
            HorizontalPager(
                pager, pageSize = PageSize.Fixed(face), pageSpacing = 30.dp, contentPadding = PaddingValues(horizontal = (maxWidth - face) / 2), beyondViewportPageCount = 1,
                key = { newest.getOrNull(it)?.id ?: it },
            ) { page ->
                val p = newest.getOrNull(page) ?: return@HorizontalPager
                Box(
                    Modifier
                        .graphicsLayer {
                            val away = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                            scaleX = 1f - 0.27f * away; scaleY = scaleX; alpha = 1f - 0.6f * away
                        }
                        .clip(CircleShape)
                        .clickable(enabled = switching == null, role = Role.Button) {
                            if (page != pager.currentPage) scope.launch { pager.animateScrollToPage(page) } else if (!p.locked) onOpen(p)
                        }
                        .semantics { contentDescription = p.name + if (p.locked) ", locked" else "" },
                ) { ProfileAvatar(p, face, busy = switching == p.id) }
            }
        }
        // The name and what's under it change together. A keypad takes more room, and the rest moves up for it.
        AnimatedContent(
            here, contentKey = { it.id }, contentAlignment = Alignment.TopCenter, label = "person",
            transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(120)) using SizeTransform(clip = false) },
        ) { p ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(p.name, style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 20.dp))
                if (!p.locked) MainButton("Start watching", { onOpen(p) }, Modifier.padding(top = 28.dp), enabled = switching == null) else {
                    val pad = rememberPinPad(p, p.id == currentId, { check(p, it) }) { onOpen(p) }
                    val context = LocalContext.current
                    val finger = biometric && remember { Biometrics.available(context) }
                    // Only for whoever the app opened on: not for everyone you swipe past.
                    LaunchedEffect(finger) { if (finger && p.id == currentId) pad.askBiometric(context) }
                    PinDots(pad.pin.length, pad.wrong, Modifier.padding(top = 26.dp).offset { IntOffset(pad.shake.value.roundToInt(), 0) })
                    Text(pad.message.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = if (roomy) 14.dp else 8.dp))
                    Keypad(
                        if (roomy) DpSize(88.dp, 72.dp) else DpSize(80.dp, 58.dp), RoundedCornerShape(28.dp), pad.canDelete,
                        onDigit = { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); pad.press(it) },
                        onDelete = { if (pad.canDelete) { haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap); pad.delete() } },
                        onFingerprint = if (finger) ({ pad.askBiometric(context) }) else null,
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProfileGrid(
    profiles: List<SyncProfile>,
    currentId: String?,
    switching: String?,
    onPick: (SyncProfile) -> Unit,
) {
    // Fewer profiles get bigger pictures.
    val avatar = when {
        profiles.size <= 2 -> 116.dp
        profiles.size <= 6 -> 96.dp
        else -> 78.dp
    }
    var arrived by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).safeDrawingPadding().padding(vertical = 24.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Who's watching?", style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(32.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                val start = remember { FocusRequester() }
                val startId = profiles.firstOrNull { it.id == currentId }?.id ?: profiles.firstOrNull()?.id
                profiles.forEachIndexed { i, p ->
                    // They pop in one after another.
                    val shown by animateFloatAsState(if (arrived) 1f else 0f, tween(420, delayMillis = i * 80, easing = EaseOutBack), label = "arrive")
                    ProfileChoice(
                        p, avatar, current = p.id == currentId, busy = switching == p.id, enabled = switching == null,
                        modifier = Modifier.graphicsLayer { alpha = shown.coerceIn(0f, 1f); scaleX = 0.5f + 0.5f * shown; scaleY = scaleX }
                            .then(if (p.id == startId) Modifier.focusRequester(start) else Modifier),
                    ) { onPick(p) }
                }
                // With a remote, start on the current profile.
                LaunchedEffect(Unit) { arrived = true; runCatching { start.requestFocus() } }
            }
        }
    }
}

@Composable
private fun ProfileChoice(
    p: SyncProfile,
    avatar: Dp,
    current: Boolean,
    busy: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (down) 0.95f else if (focused) 1.1f else 1f, label = "focus")
    // Everyone has a faint outline. It's clearer around the profile in use, and white on the one you touch or focus.
    val outline by animateFloatAsState(if (down || focused || busy) 1f else if (current) 0.6f else 0.22f, label = "outline")
    Column(
        modifier.width(avatar * 1.45f)
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer { scaleX = grow; scaleY = grow }
            // No ripple: the picture itself answers.
            .clickable(press, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = p.name + if (p.locked) ", locked" else "" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(avatar * 1.45f), contentAlignment = Alignment.Center) {
            Box {
                ProfileAvatar(p, avatar, outline = { outline }, busy = busy)
                if (p.locked) Box(
                    Modifier.align(Alignment.BottomEnd).size(34.dp)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface) }
            }
        }
        Text(
            p.name,
            style = if (avatar < 90.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
            fontWeight = if (current || focused) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun ProfileAvatar(p: SyncProfile, size: Dp, outline: () -> Float = { 0f }, busy: Boolean = false) =
    ProfilePicture(p.name, p.color, p.avatar, size, outline = outline, busy = busy)

/** The haze in the colours of [profiles], with enough grain to stop it from showing bands. */
@Composable
internal fun ProfileBackground(profiles: List<SyncProfile>) {
    val grain = remember { grainBrush() }
    ProfileHaze(profiles.map { Color(profileLight(it.color, it.avatar)) }, Modifier.drawWithContent {
        drawContent()
        drawRect(grain, alpha = 0.06f, blendMode = BlendMode.Overlay)
    })
}

/** Light clock and icons while the page is up, also when the app is in light mode. */
@Composable
private fun DarkSystemBars() {
    if (LocalDarkTheme.current) return
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.isAppearanceLightStatusBars to bars.isAppearanceLightNavigationBars
        bars.isAppearanceLightStatusBars = false; bars.isAppearanceLightNavigationBars = false
        onDispose { bars.isAppearanceLightStatusBars = before.first; bars.isAppearanceLightNavigationBars = before.second }
    }
}

/** A small tile of random noise, repeated across the screen. */
private fun grainBrush(): ShaderBrush {
    val n = 160
    val rnd = Random(7)
    val pixels = IntArray(n * n) {
        val v = rnd.nextInt(256)
        (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    }
    val bitmap = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888).asImageBitmap()
    return ShaderBrush(ImageShader(bitmap, TileMode.Repeated, TileMode.Repeated))
}

/** "Kids' PIN", "Alex's PIN". */
internal fun possessive(name: String) = if (name.endsWith('s', ignoreCase = true)) "$name'" else "$name's"
