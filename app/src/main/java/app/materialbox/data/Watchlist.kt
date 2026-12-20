package app.materialbox.data

import app.materialbox.AppContainer
import app.materialbox.data.model.MediaItem

/**
 * Adds to or removes from the watchlist everywhere: on this phone and, when signed in, Simkl's
 * Plan to Watch.
 */
suspend fun AppContainer.setWatchlisted(item: MediaItem, on: Boolean) {
    library.setWatchlisted(item, on)
    if (on) simkl.addToPlanToWatch(item) else simkl.removeFromPlanToWatch(item)
}
