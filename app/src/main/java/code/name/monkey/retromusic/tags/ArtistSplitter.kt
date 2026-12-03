package code.name.monkey.retromusic.tags

/** Finds the individual artists of a song from its artist tag and the "feat." of its title. */
object ArtistSplitter {
    const val DEFAULT_SEPARATORS = "&"

    private const val FEAT = "(?:featuring|feat\\.|feat(?=\\s)|ft\\.)"
    private val artistFeat = Regex("\\s*[(\\[]?\\s*\\b$FEAT\\s*", RegexOption.IGNORE_CASE)
    private val bracketedFeat =
        Regex("[(\\[]\\s*$FEAT\\s*([^)\\]]+)[)\\]]", RegexOption.IGNORE_CASE)

    // Without brackets the dot is required, so that "a feat of strength" is left alone.
    private val trailingFeat = Regex(
        "\\s(?:featuring|feat\\.|ft\\.)\\s+(.+?)(?=\\s*[(\\[]|\\s+-\\s|$)",
        RegexOption.IGNORE_CASE
    )

    /** [separators] is a space separated list such as "& ,"; empty means never split. */
    fun split(text: String, separators: String): List<String> {
        val patterns = separators.split(Regex("\\s+")).filter { it.isNotEmpty() }.map {
            // A word separator such as "x" or "and" must stand alone.
            if (it.all(Char::isLetter)) "\\s+${Regex.escape(it)}\\s+" else Regex.escape(it)
        }
        val parts = if (patterns.isEmpty()) listOf(text)
        else text.split(Regex(patterns.joinToString("|"), RegexOption.IGNORE_CASE))
        return parts.map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * The raw credits of a song, each of which can be given its own separators:
     * the artist tag (minus its "feat." part) and every "feat." found.
     */
    fun credits(artist: String, title: String): List<String> {
        val fromArtist = artist.split(artistFeat).map { it.trim().trimEnd(')', ']').trim() }
        val fromTitle = (bracketedFeat.findAll(title).toList().ifEmpty {
            trailingFeat.findAll(title).toList()
        }).map { it.groupValues[1].trim() }
        return (fromArtist + fromTitle).filter { it.isNotEmpty() }.distinct()
    }

    fun artists(
        artist: String,
        title: String,
        defaultSeparators: String = DEFAULT_SEPARATORS,
        overrides: Map<String, String> = emptyMap()
    ): List<String> =
        credits(artist, title)
            .flatMap { split(it, overrides[it] ?: defaultSeparators) }
            .distinctBy { TagLogic.normalize(it) }
            .ifEmpty { listOf(artist) }
}
