package io.github.ravindren_sm.cindercast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamingFoldersTest {

    private fun cat(id: String, title: String) = VodCategory(id, title)

    private val portal = listOf(
        cat("1", "ENGLISH MOVIES"),
        cat("2", "NETFLIX | HINDI MOVIES"),
        cat("3", "DISNEY+ | ENGLISH MOVIES"),
        cat("4", "TAMIL MOVIES"),
        cat("5", "NETFLIX | ENGLISH MOVIES"),
        cat("6", "DISNEY PLUS - KIDS MOVIES"),
        cat("7", "DISNEY CLASSICS"),
    )

    @Test fun recognisesServices() {
        assertEquals(StreamingService.NETFLIX, StreamingService.of("NETFLIX | HINDI SERIES"))
        assertEquals(StreamingService.NETFLIX, StreamingService.of("netflix movies"))
        assertEquals(StreamingService.DISNEY_PLUS, StreamingService.of("DISNEY+ | ENGLISH MOVIES"))
        assertEquals(StreamingService.DISNEY_PLUS, StreamingService.of("DISNEY + | MOVIES"))
        assertEquals(StreamingService.DISNEY_PLUS, StreamingService.of("DISNEY PLUS SERIES"))
        assertNull(StreamingService.of("DISNEY CLASSICS"))
        assertNull(StreamingService.of("DISNEYLAND SPECIALS"))
        assertNull(StreamingService.of("ENGLISH MOVIES"))
    }

    @Test fun recognisesAppleTvAndKids() {
        assertEquals(StreamingService.APPLE_TV, StreamingService.of("APPLE TV+ | ENGLISH MOVIES"))
        assertEquals(StreamingService.APPLE_TV, StreamingService.of("APPLE TV | SERIES"))
        assertEquals(StreamingService.APPLE_TV, StreamingService.of("APPLETV+ MOVIES"))
        assertEquals(StreamingService.APPLE_TV, StreamingService.of("APPLE+ | MOVIES"))
        assertNull(StreamingService.of("PINEAPPLE TV"))
        assertEquals(StreamingService.KIDS, StreamingService.of("KIDS | ENGLISH MOVIES"))
        assertEquals(StreamingService.KIDS, StreamingService.of("HINDI DUB | KIDS MOVIES"))
        assertEquals(StreamingService.KIDS, StreamingService.of("CARTOON MOVIES"))
        assertEquals(StreamingService.KIDS, StreamingService.of("CHILDREN'S FILMS"))
        assertNull(StreamingService.of("HINDI DUB | ANIME MOVIES"))
        // A service's own kids category stays with the service.
        assertEquals(StreamingService.DISNEY_PLUS, StreamingService.of("DISNEY+ | KIDS MOVIES"))
        assertEquals("ENGLISH MOVIES", StreamingService.APPLE_TV.shortTitle("APPLE TV+ | ENGLISH MOVIES"))
        assertEquals("HINDI DUB | KIDS MOVIES", StreamingService.KIDS.shortTitle("HINDI DUB | KIDS MOVIES"))
    }

    @Test fun shortTitleDropsTheServiceAndSeparator() {
        assertEquals("HINDI MOVIES", StreamingService.NETFLIX.shortTitle("NETFLIX | HINDI MOVIES"))
        assertEquals("KIDS MOVIES", StreamingService.DISNEY_PLUS.shortTitle("DISNEY PLUS - KIDS MOVIES"))
        assertEquals("ENGLISH MOVIES", StreamingService.DISNEY_PLUS.shortTitle("DISNEY+ | ENGLISH MOVIES"))
        assertEquals("NETFLIX", StreamingService.NETFLIX.shortTitle("NETFLIX"))
    }

    @Test fun closedFoldersReplaceTheirCategoriesAtTheFirstPlace() {
        val rows = StreamingFolders.rows(portal, expanded = emptySet())
        assertEquals(
            listOf(
                RailRow.Category(portal[0], "ENGLISH MOVIES", null),
                RailRow.Folder(StreamingService.NETFLIX, 2, false),
                RailRow.Folder(StreamingService.DISNEY_PLUS, 2, false),
                RailRow.Category(portal[3], "TAMIL MOVIES", null),
                RailRow.Category(portal[6], "DISNEY CLASSICS", null),
            ),
            rows,
        )
    }

    @Test fun anOpenFolderListsItsCategoriesInPortalOrder() {
        val rows = StreamingFolders.rows(portal, expanded = setOf(StreamingService.NETFLIX))
        assertEquals(RailRow.Folder(StreamingService.NETFLIX, 2, true), rows[1])
        assertEquals(RailRow.Category(portal[1], "HINDI MOVIES", StreamingService.NETFLIX), rows[2])
        assertEquals(RailRow.Category(portal[4], "ENGLISH MOVIES", StreamingService.NETFLIX), rows[3])
        assertEquals(RailRow.Folder(StreamingService.DISNEY_PLUS, 2, false), rows[4])
        assertEquals(7, rows.size)
    }

    @Test fun aSingleCategoryStillGetsAFolder() {
        val one = listOf(cat("1", "ENGLISH MOVIES"), cat("2", "APPLE TV+ | ENGLISH MOVIES"))
        val rows = StreamingFolders.rows(one, emptySet())
        assertEquals(listOf(RailRow.Category(one[0], "ENGLISH MOVIES", null), RailRow.Folder(StreamingService.APPLE_TV, 1, false)), rows)
    }

    @Test fun kidsCategoriesGatherInOneFolder() {
        val list = listOf(cat("1", "ANIME | MOVIES"), cat("2", "KIDS MOVIES | CAM"), cat("3", "URDU MOVIES"), cat("4", "KIDS MOVIES 4K"), cat("5", "KIDS HINDI COLLECTION"))
        val rows = StreamingFolders.rows(list, setOf(StreamingService.KIDS))
        assertEquals(
            listOf(
                RailRow.Category(list[0], "ANIME | MOVIES", null),
                RailRow.Folder(StreamingService.KIDS, 3, true),
                RailRow.Category(list[1], "KIDS MOVIES | CAM", StreamingService.KIDS),
                RailRow.Category(list[3], "KIDS MOVIES 4K", StreamingService.KIDS),
                RailRow.Category(list[4], "KIDS HINDI COLLECTION", StreamingService.KIDS),
                RailRow.Category(list[2], "URDU MOVIES", null),
            ),
            rows,
        )
    }

    @Test fun selectedCategoryInAClosedFolderPointsAtTheFolder() {
        val closed = StreamingFolders.rows(portal, emptySet())
        assertEquals(1, StreamingFolders.rowOf(closed, "5", portal))
        assertEquals(3, StreamingFolders.rowOf(closed, "4", portal))
        val open = StreamingFolders.rows(portal, setOf(StreamingService.NETFLIX))
        assertEquals(3, StreamingFolders.rowOf(open, "5", portal))
        assertEquals(-1, StreamingFolders.rowOf(open, "missing", portal))
        assertEquals(-1, StreamingFolders.rowOf(open, null, portal))
    }
}
