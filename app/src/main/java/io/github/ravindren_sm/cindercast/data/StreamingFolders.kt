package io.github.ravindren_sm.cindercast.data

/**
 * Streaming-service folders on the Movies and Shows category rails.
 *
 * The portal names many categories after the streaming service the titles come from, for example
 * "NETFLIX | HINDI MOVIES" or "DISNEY+ | ENGLISH MOVIES", and lists them scattered among the others. This groups each
 * service's categories under one folder row on the rail. The portal's own categories are kept as they are (each still
 * opens on its own, newest added first, the portal's order); only their place on the rail changes. Nothing is fetched:
 * it works on the category titles alone.
 */
enum class StreamingService(val label: String, private val pattern: Regex) {
    NETFLIX("Netflix", Regex("(?i)\\bNETFLIX\\b")),
    // Before DISNEY_PLUS so "DISNEY+ HOTSTAR" groups under Hotstar instead of leaving "HOTSTAR |" in Disney+.
    HOTSTAR("Hotstar", Regex("(?i)(?:\\bDISNEY\\s*(?:\\+|PLUS\\b)\\s*)?\\bHOTSTAR\\b")),
    // "DISNEY+", "DISNEY +", "DISNEY PLUS", "DISNEYPLUS". Plain "DISNEY" (classic films, Disney Channel) is not Disney+.
    DISNEY_PLUS("Disney+", Regex("(?i)\\bDISNEY\\s*(\\+|PLUS\\b)")),
    // "APPLE TV", "APPLE TV+", "APPLETV+", "APPLE+".
    APPLE_TV("Apple TV+", Regex("(?i)\\bAPPLE\\s*(TV\\b\\s*\\+?|\\+)")),
    // "PRIME | ...", "PRIME VIDEO", "AMAZON PRIME". Bare "PRIME" only matches at the start or between separators so
    // titles like "PRIME TIME", "PRIME SUSPECT", or "OPTIMUS PRIME" stay ungrouped.
    PRIME("Prime", Regex("(?i)(?:\\bAMAZON\\s+PRIME(?:\\s+VIDEO)?\\b|\\bPRIME\\s+VIDEO\\b|(?:^|[|:/\\-])\\s*PRIME\\s*(?=[|:/\\-]|$))")),
    ZEE5("Zee5", Regex("(?i)\\bZEE\\s*5\\b")),
    SONY_LIV("SonyLIV", Regex("(?i)\\bSONY\\s*LIV\\b")),
    CRUNCHYROLL("Crunchyroll", Regex("(?i)\\bCRUNCHYROLL\\b")),
    // Not a service: children's categories ("KIDS | ENGLISH MOVIES", "CARTOON MOVIES"). Last, so a service's own kids
    // category ("DISNEY+ | KIDS MOVIES") stays in that service's folder. "ANIME" is not counted as children's.
    KIDS("Kids", Regex("(?i)\\b(KIDS?|CHILDREN'?S?|CARTOONS?)\\b"));

    fun matches(title: String): Boolean = pattern.containsMatchIn(title)

    /**
     * The category's name inside its folder, without the service's name: "NETFLIX | HINDI MOVIES" becomes "HINDI MOVIES".
     * The full title is kept when nothing sensible is left (a category named only "NETFLIX").
     */
    fun shortTitle(title: String): String {
        // Kids titles keep their wording: "KIDS MOVIES 4K" reads better than a bare "MOVIES 4K" (seen on the TV).
        if (this == KIDS) return title
        val stripped = pattern.replace(title, " ")
            .replace(SEPARATORS, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return stripped.ifEmpty { title }
    }

    companion object {
        /** Separators the portal puts between the service and the rest: "|", "-", ":", "/". */
        private val SEPARATORS = Regex("^[\\s|:/\\-]+|[\\s|:/\\-]+$")

        /** The service a category belongs to, if any (the first that matches). */
        fun of(title: String): StreamingService? = entries.firstOrNull { it.matches(title) }
    }
}

/** One row of the category rail: a service folder, or a category (inside a folder when [service] is set). */
sealed interface RailRow {
    /** A folder row: [count] categories inside; [expanded] when they are listed under it. */
    data class Folder(val service: StreamingService, val count: Int, val expanded: Boolean) : RailRow

    /** A category row. [label] is what the rail shows: the short name inside a folder, else the full title. */
    data class Category(val category: VodCategory, val label: String, val service: StreamingService?) : RailRow
}

object StreamingFolders {

    /**
     * The rail's rows for [categories] (already filtered for the profile and hidden categories), in the portal's order,
     * except that each service's categories are gathered into one folder, placed where the service's first category was.
     * A folder's categories are listed under it only when its service is in [expanded]. A service with a single
     * category still gets its folder, so each streaming service and Kids are always found the same way.
     */
    fun rows(categories: List<VodCategory>, expanded: Set<StreamingService>): List<RailRow> {
        val byService = categories.groupBy { StreamingService.of(it.title) }
        val foldered = byService.keys.filterNotNull().toSet()
        val out = ArrayList<RailRow>(categories.size + foldered.size)
        val placed = HashSet<StreamingService>()
        for (c in categories) {
            val service = StreamingService.of(c.title)
            if (service == null || service !in foldered) {
                out += RailRow.Category(c, c.title, null)
                continue
            }
            if (!placed.add(service)) continue   // the folder (and its categories) is already in the list
            val members = byService.getValue(service)
            val open = service in expanded
            out += RailRow.Folder(service, members.size, open)
            if (open) members.forEach { out += RailRow.Category(it, service.shortTitle(it.title), service) }
        }
        return out
    }

    /**
     * Where the selected category sits on the rail: its own row, or its folder's row when the folder is closed.
     * -1 when it is not on the rail.
     */
    fun rowOf(rows: List<RailRow>, categoryId: String?, categories: List<VodCategory>): Int {
        if (categoryId == null) return -1
        val direct = rows.indexOfFirst { it is RailRow.Category && it.category.id == categoryId }
        if (direct >= 0) return direct
        val service = categories.firstOrNull { it.id == categoryId }?.let { StreamingService.of(it.title) } ?: return -1
        return rows.indexOfFirst { it is RailRow.Folder && it.service == service }
    }
}
