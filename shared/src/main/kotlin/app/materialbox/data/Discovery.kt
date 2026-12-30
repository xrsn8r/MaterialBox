package app.materialbox.data

import app.materialbox.common.attempt
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.RelatedTitle

/**
 * Turns a TMDB title into something the addons can open: an IMDb ID, or for anime a TVDB ID
 * when an installed addon understands those (TVDB keeps anime seasons together).
 * Null when it can't be found, also because no addon is there to ask.
 */
suspend fun resolveRelated(tmdb: TmdbRepository, content: ContentRepository, title: RelatedTitle): MediaItem? = attempt { inAddons(tmdb, content, title) }.getOrNull()

private suspend fun inAddons(tmdb: TmdbRepository, content: ContentRepository, title: RelatedTitle): MediaItem? {
    val ids = tmdb.externalIds(title) ?: return null
    val type = if (title.isMovie) "movie" else "series"
    val kind = when {
        title.isMovie -> MediaKind.MOVIE
        title.anime -> MediaKind.ANIME
        else -> MediaKind.SERIES
    }
    val imdb = ids.imdb?.takeIf { it.startsWith("tt") }
    val tvdb = ids.tvdb?.let { "tvdb:$it" }
    val id = when {
        kind == MediaKind.ANIME && tvdb != null && content.metaSupports(type, tvdb) -> tvdb
        imdb != null -> imdb
        tvdb != null && content.metaSupports(type, tvdb) -> tvdb
        else -> return null
    }
    return title.preview().copy(id = id, type = type, kind = kind)
}
