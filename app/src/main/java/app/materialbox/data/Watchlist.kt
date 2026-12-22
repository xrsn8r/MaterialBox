package app.materialbox.data

import app.materialbox.AppContainer
import app.materialbox.data.model.MediaItem

/**
 * Adds to or removes from the watchlist. Additions are also sent to Simkl's Plan to Watch when
 * signed in (Simkl is tracker only, and its only removal call would also wipe watch history).
 */
suspend fun AppContainer.setWatchlisted(item: MediaItem, on: Boolean) {
    library.setWatchlisted(item, on)
    if (on) simkl.addToPlanToWatch(item)
}
