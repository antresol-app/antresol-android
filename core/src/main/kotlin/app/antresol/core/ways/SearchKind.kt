package app.antresol.core.ways

/** The `kind` of an addon's search (`x/app/search?kind=`): what it looks for. */
object SearchKind {
    const val VIDEO = "video"
    const val MUSIC = "music"

    /** Books and audiobooks: one catalogue, one card a work. */
    const val BOOKS = "book,audiobook"

    /**
     * True when a search for [a] answers otherwise than one for [b], so a page that changes from one to the other asks
     * again. No kind answers as `video` does (movies and series, and the cards every addon adds).
     */
    fun differ(a: String?, b: String?): Boolean = (a ?: VIDEO) != (b ?: VIDEO)
}
