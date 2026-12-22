package app.materialbox.data

import app.materialbox.AppContainer
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.EpisodeItem

/**
 * Adds to or removes from the watchlist. Additions are also sent to Simkl's Plan to Watch when
 * signed in (Simkl is tracker only, and its only removal call would also wipe watch history).
 */
suspend fun AppContainer.setWatchlisted(item: MediaItem, on: Boolean) {
    library.setWatchlisted(item, on)
    if (on) simkl.addToPlanToWatch(item)
}

/** Marks episodes of [item] watched or unwatched on this phone and, when signed in, on Simkl. */
suspend fun AppContainer.setEpisodesWatched(item: MediaItem, episodes: List<EpisodeItem>, watched: Boolean) {
    if (episodes.isEmpty()) return
    library.setWatched(item.id, episodes.map { it.videoId }, watched)
    simkl.setEpisodesWatched(item, episodes.map { it.season to it.number }, watched)
}
