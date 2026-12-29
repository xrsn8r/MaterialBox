package app.materialbox.common

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.navigation.NavBackStackEntry
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventTransitionState
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/** Whether the page this is on is the one you're on, or on your way to. */
val LocalPageShown = staticCompositionLocalOf { true }

private typealias PageScope = AnimatedContentTransitionScope<NavBackStackEntry>

/**
 * How pages move: the page on top slides off the side at full size while the one underneath moves
 * in a little from behind and brightens. Opening a page is the same thing in reverse. A back swipe
 * drives it directly, so the page follows the finger, towards whichever side it's moving.
 */
internal class PageSlides(
    /** Position in the tab bar, or -1 for pages opened on top of a tab. */
    private val tabIndex: (NavBackStackEntry) -> Int,
    private val backGesture: () -> NavigationEventTransitionState?,
) {
    /** How much of the nav bar each composed tab page contributes: 1 when settled, 0 when gone. */
    private val tabPages = mutableStateMapOf<String, State<Float>>()

    /** 1 when the nav bar belongs on screen, 0 on pages without it, following the slide in between. */
    fun navBarFraction(settled: Boolean): Float =
        if (tabPages.isEmpty()) resting ?: (if (settled) 1f else 0f)
        else tabPages.values.sumOf { it.value.toDouble() }.toFloat().coerceIn(0f, 1f)

    fun registerTab(id: String, visible: State<Float>) { tabPages[id] = visible }
    fun unregisterTab(id: String) {
        val last = tabPages.remove(id)
        if (tabPages.isEmpty()) resting = last?.value
    }

    /** Where the bar was left when the last tab page went away, so it can't blink in before the next one. */
    private var resting: Float? = null

    private val swiping get() = backGesture() is NavigationEventTransitionState.InProgress

    /** Linear under the finger (so the page stays with it), eased otherwise. */
    fun <T> spec(): FiniteAnimationSpec<T> = tween(SLIDE_MS, easing = if (swiping) LinearEasing else SlideEasing)

    val enter: PageScope.() -> EnterTransition = {
        val side = pushSide()
        slideInHorizontally(spec()) { side * it }
    }
    val exit: PageScope.() -> ExitTransition = {
        val side = pushSide()
        slideOutHorizontally(spec()) { -side * it / PARALLAX } + fadeOut(spec(), targetAlpha = DIMMED)
    }
    val popEnter: PageScope.() -> EnterTransition = { comeForward(popSide()) }
    val popExit: PageScope.() -> ExitTransition = { leave(popSide()) }

    // While a back swipe is under way; without these the library uses its own shrinking card.
    val swipeEnter: PageScope.(Int) -> EnterTransition = { edge -> comeForward(swipeSide(edge)) }
    val swipeExit: PageScope.(Int) -> ExitTransition = { edge -> leave(swipeSide(edge)) }

    private fun comeForward(side: Int) =
        slideInHorizontally(spec()) { -side * it / PARALLAX } + fadeIn(spec(), initialAlpha = DIMMED)

    private fun leave(side: Int) = slideOutHorizontally(spec()) { side * it }

    /** Side the opened page comes from: right, or the tab's own side when switching tabs. */
    private fun PageScope.pushSide(): Int {
        val from = tabIndex(initialState)
        val to = tabIndex(targetState)
        return if (from >= 0 && to in 0 until from) -1 else 1
    }

    /** Side a closed page leaves to: back where it came from. */
    private fun PageScope.popSide(): Int {
        val from = tabIndex(initialState)
        val to = tabIndex(targetState)
        return if (from >= 0 && to > from) -1 else 1
    }

    companion object {
        const val SLIDE_MS = 380
        private const val PARALLAX = 4
        private const val DIMMED = 0.55f
        private val SlideEasing = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)

        /** A swipe from the right edge moves left and takes the page with it; from the left, right. */
        fun swipeSide(edge: Int): Int = if (edge == NavigationEvent.EDGE_RIGHT) -1 else 1
    }
}

@Composable
internal fun rememberPageSlides(tabIndex: (NavBackStackEntry) -> Int): PageSlides {
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    return remember(dispatcher) { PageSlides(tabIndex) { dispatcher?.transitionState?.value } }
}

/**
 * One NavHost destination: a page, opaque through its [background], whose corners round off while it moves. Tab pages
 * ([tab]) also carry the nav bar in and out with them.
 */
@Composable
internal fun AnimatedContentScope.SlidingPage(slides: PageSlides, background: Modifier, tab: String? = null, content: @Composable () -> Unit) {
    // Rounded within the first quarter of the slide, and square again only at the very end.
    val quarter = PageSlides.SLIDE_MS / 4
    val corner by transition.animateDp(
        transitionSpec = { tween(quarter, delayMillis = if (targetState == EnterExitState.Visible) PageSlides.SLIDE_MS - quarter else 0) },
        label = "pageCorner",
    ) { if (it == EnterExitState.Visible) 0.dp else 32.dp }
    if (tab != null) {
        val visible = transition.animateFloat(transitionSpec = { slides.spec() }, label = "navBar") { if (it == EnterExitState.Visible) 1f else 0f }
        DisposableEffect(slides, tab) {
            slides.registerTab(tab, visible)
            onDispose { slides.unregisterTab(tab) }
        }
    }
    val shape = RoundedCornerShape(corner)
    Box(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .then(background)
    ) {
        CompositionLocalProvider(LocalPageShown provides (transition.targetState == EnterExitState.Visible)) { content() }
        // A hairline so the moving page stands out on dark, plain screens.
        if (corner > 0.dp) Box(Modifier.fillMaxSize().border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape))
    }
}
