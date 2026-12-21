package app.materialbox.data

/**
 * Addons usually link mid-size artwork (metahub "medium" backgrounds are 1280×720), which looks
 * soft or pixelated stretched across a big screen. This points the same picture at the larger copy
 * the image host already has: metahub's "large" (3840×2160) and TMDB's original size.
 */
object HiResArt {
    private val tmdbSize = Regex("""(image\.tmdb\.org/t/p/)w\d+/""")

    fun backdrop(url: String?): String? = url
        ?.replace("images.metahub.space/background/medium/", "images.metahub.space/background/large/")
        ?.replace(tmdbSize, "$1original/")
}
