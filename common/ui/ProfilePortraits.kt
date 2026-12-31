package app.materialbox.common

/**
 * Faces from anime and shows for profile pictures. Only where each picture is and which part of it to show is kept here:
 * the picture itself comes from AniList, TVmaze or Metahub when it's first shown. The web pages have the same list
 * (server/src/main/resources/web/characters.js), and a test keeps the two in step.
 */
object ProfilePortraits {
    /**
     * [aspect] is the picture's width by its height. The face is a circle around [x], [y], in parts of the width and the
     * height, with a radius of [r] in parts of the width. [color] is the light around it.
     */
    class Portrait(val id: String, val name: String, val from: String, val url: String, val aspect: Float, val x: Float, val y: Float, val r: Float, val color: Long, val anime: Boolean)

    private const val ANILIST = "https://s4.anilist.co/file/anilistcdn/character/large/"
    private const val TVMAZE = "https://static.tvmaze.com/uploads/images/original_untouched/"

    /** Null for none, or for one this version doesn't know yet. */
    fun byId(id: String?): Portrait? = all.firstOrNull { it.id == id }

    val all: List<Portrait> = listOf(
        Portrait("roxy", "Roxy", "Mushoku Tensei", ANILIST + "b88350-QU1iwgZ887U8.png", 0.6667f, 0.5f, 0.4f, 0.5f, 0xFF4468E8, anime = true),
        Portrait("rem", "Rem", "Re:Zero", ANILIST + "b88575-Ayu8UPDA8NS6.png", 0.6667f, 0.5f, 0.355f, 0.5f, 0xFF3FA4EA, anime = true),
        Portrait("eren", "Eren", "Attack on Titan", ANILIST + "b40882-dsj7IP943WFF.jpg", 0.6667f, 0.5f, 0.44f, 0.5f, 0xFF2E9A63, anime = true),
        Portrait("frieren", "Frieren", "Frieren", ANILIST + "b176754-PCnpqIOkjhFk.png", 0.6667f, 0.5f, 0.36f, 0.5f, 0xFFE0A63C, anime = true),
        Portrait("maomao", "Maomao", "The Apothecary Diaries", ANILIST + "b126824-MqsCncTO1qpv.png", 0.6667f, 0.5f, 0.36f, 0.5f, 0xFF17A79A, anime = true),
        Portrait("ai", "Ai", "Oshi no Ko", ANILIST + "b172759-cccVhJ2fQA92.png", 0.6667f, 0.5f, 0.42f, 0.5f, 0xFFD93BA6, anime = true),
        Portrait("walter", "Walter White", "Breaking Bad", TVMAZE + "0/2404.jpg", 0.6667f, 0.5f, 0.415f, 0.4f, 0xFF6C9E2F, anime = false),
        Portrait("steve", "Steve", "Stranger Things", TVMAZE + "602/1506068.jpg", 0.7141f, 0.47f, 0.36f, 0.42f, 0xFFDB3A2C, anime = false),
        Portrait("joel", "Joel", "The Last of Us", "https://images.metahub.space/background/medium/tt3581920/img", 1.7778f, 0.19f, 0.28f, 0.125f, 0xFFB0752F, anime = false),
        Portrait("mark", "Mark", "Severance", TVMAZE + "407/1018894.jpg", 0.8529f, 0.5f, 0.43f, 0.42f, 0xFF2F8FA8, anime = false),
        Portrait("daenerys", "Daenerys", "Game of Thrones", TVMAZE + "567/1418483.jpg", 0.7143f, 0.54f, 0.34f, 0.4f, 0xFF8C78D0, anime = false),
        Portrait("wednesday", "Wednesday", "Wednesday", TVMAZE + "432/1082139.jpg", 0.6665f, 0.5f, 0.225f, 0.235f, 0xFF6A3CC8, anime = false),
    )
}

/** The colour that stands for a profile: that of its portrait, or the one that was chosen for it. */
fun profileLight(color: Long, avatar: String?): Long = ProfilePortraits.byId(avatar)?.color ?: color
