package io.github.ravindren_sm.openstream.profiles.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update

@Dao
interface ProfileDao {
    @Insert suspend fun insert(profile: ProfileEntity): Long
    @Update suspend fun update(profile: ProfileEntity)
    @Query("DELETE FROM profiles WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM profiles") suspend fun deleteAll()
    @Query("SELECT * FROM profiles ORDER BY id") suspend fun all(): List<ProfileEntity>
    @Query("SELECT * FROM profiles WHERE id = :id") suspend fun byId(id: Long): ProfileEntity?
    @Query("SELECT COUNT(*) FROM profiles") suspend fun count(): Int
}

@Dao
interface HouseholdDao {
    @Query("SELECT * FROM household WHERE id = 1") suspend fun get(): HouseholdEntity?
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(row: HouseholdEntity)
    @Query("DELETE FROM household") suspend fun clear()
}

@Dao
interface FavoriteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(f: FavoriteEntity)
    @Query("DELETE FROM favorites WHERE profileId = :profileId AND kind = :kind AND refId = :refId")
    suspend fun remove(profileId: Long, kind: String, refId: String)
    @Query("SELECT * FROM favorites WHERE profileId = :profileId AND kind = :kind ORDER BY addedAt DESC")
    suspend fun list(profileId: Long, kind: String): List<FavoriteEntity>
    @Query("SELECT * FROM favorites WHERE profileId = :profileId ORDER BY addedAt DESC")
    suspend fun all(profileId: Long): List<FavoriteEntity>
    @Query("DELETE FROM favorites WHERE profileId = :profileId") suspend fun clear(profileId: Long)
    @Query("SELECT COUNT(*) FROM favorites WHERE profileId = :profileId AND kind = :kind AND refId = :refId")
    suspend fun count(profileId: Long, kind: String, refId: String): Int
}

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(h: HistoryEntity)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(items: List<HistoryEntity>)
    @Query("SELECT * FROM history WHERE profileId = :profileId AND resumeKey = :key") suspend fun get(profileId: Long, key: String): HistoryEntity?
    @Query("SELECT * FROM history WHERE profileId = :profileId AND titleId = :titleId ORDER BY updatedAt DESC")
    suspend fun forTitle(profileId: Long, titleId: String): List<HistoryEntity>
    @Query("SELECT * FROM history WHERE profileId = :profileId ORDER BY updatedAt DESC")
    suspend fun all(profileId: Long): List<HistoryEntity>
    @Query("SELECT * FROM history WHERE profileId = :profileId AND completed = 0 ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun unfinished(profileId: Long, limit: Int): List<HistoryEntity>
    @Query("SELECT * FROM history WHERE profileId = :profileId ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun recent(profileId: Long, limit: Int): List<HistoryEntity>
    @Query("SELECT * FROM history WHERE profileId = :profileId AND completed = 1 ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun finished(profileId: Long, limit: Int): List<HistoryEntity>
    @Query("UPDATE history SET completed = 1, updatedAt = :now WHERE profileId = :profileId AND resumeKey = :key")
    suspend fun markWatched(profileId: Long, key: String, now: Long)
    /** Back to unwatched: the title starts again from the beginning. */
    @Query("UPDATE history SET completed = 0, positionMs = 0, updatedAt = :now WHERE profileId = :profileId AND resumeKey = :key")
    suspend fun markUnwatched(profileId: Long, key: String, now: Long)
    @Query("DELETE FROM history WHERE profileId = :profileId AND resumeKey = :key") suspend fun remove(profileId: Long, key: String)
    @Query("DELETE FROM history WHERE profileId = :profileId") suspend fun clear(profileId: Long)
}

@Dao
interface PinnedCategoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(c: PinnedCategoryEntity)
    @Query("DELETE FROM pinned_categories WHERE profileId = :profileId AND kind = :kind AND categoryId = :categoryId")
    suspend fun remove(profileId: Long, kind: String, categoryId: String)
    @Query("SELECT * FROM pinned_categories WHERE profileId = :profileId AND kind = :kind ORDER BY position")
    suspend fun list(profileId: Long, kind: String): List<PinnedCategoryEntity>
    @Query("SELECT * FROM pinned_categories WHERE profileId = :profileId ORDER BY kind, position")
    suspend fun all(profileId: Long): List<PinnedCategoryEntity>
}

@Dao
interface KidsAllowedDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(c: KidsAllowedCategoryEntity)
    @Query("DELETE FROM kids_allowed_categories WHERE profileId = :profileId AND categoryId = :categoryId")
    suspend fun remove(profileId: Long, categoryId: String)
    @Query("SELECT * FROM kids_allowed_categories WHERE profileId = :profileId ORDER BY title")
    suspend fun list(profileId: Long): List<KidsAllowedCategoryEntity>
}

@Dao
interface RecentSearchDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(r: RecentSearchEntity)
    @Query("SELECT * FROM recent_searches WHERE profileId = :profileId ORDER BY lastUsedAt DESC LIMIT :limit")
    suspend fun recent(profileId: Long, limit: Int): List<RecentSearchEntity>
    @Query("SELECT * FROM recent_searches WHERE profileId = :profileId ORDER BY lastUsedAt DESC")
    suspend fun all(profileId: Long): List<RecentSearchEntity>
    @Query("DELETE FROM recent_searches WHERE profileId = :profileId") suspend fun clear(profileId: Long)
    @Query("DELETE FROM recent_searches WHERE profileId = :profileId AND text = :text") suspend fun remove(profileId: Long, text: String)
}

@Dao
interface CatalogIndexDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putTitles(items: List<CatalogTitleEntity>)
    @Query("SELECT COUNT(*) FROM catalog_titles") suspend fun titleCount(): Int
    /** Titles whose name starts with the text or has a word that does; [prefix] and [wordPrefix] are the LIKE patterns. */
    @Query("SELECT * FROM catalog_titles WHERE nameKey LIKE :prefix ESCAPE '\\' OR nameKey LIKE :wordPrefix ESCAPE '\\' LIMIT :limit")
    suspend fun match(prefix: String, wordPrefix: String, limit: Int): List<CatalogTitleEntity>
    @Query("DELETE FROM catalog_titles") suspend fun clearTitles()

    /**
     * One category's titles in a chosen order, with a minimum rating. [sort]: 1 newest added (the portal's order), 2 release year,
     * 3 best rated (IMDb, else Kinopoisk or the online tags' score counted as at most 8.0: those come from few voters, and a
     * perfect 10.0 from a handful of them must not outrank a well-voted IMDb 9.2), 4 IMDb, 5 Kinopoisk, 6 name. Unrated titles come last in the rating orders, and are
     * kept or dropped by [keepUnrated] (1 or 0) when [minRating] is set.
     */
    @Query("""SELECT c.* FROM catalog_titles c LEFT JOIN title_tags t ON t.kind = c.kind AND t.id = c.id WHERE c.categoryId = :categoryId
        AND (:minRating IS NULL OR COALESCE(c.imdbRating, t.imdbScore, c.kinopoiskRating, t.rating) >= :minRating
             OR (COALESCE(c.imdbRating, t.imdbScore, c.kinopoiskRating, t.rating) IS NULL AND :keepUnrated = 1))
        AND (:g1 IS NULL OR COALESCE(c.genres, t.genres) LIKE '%' || :g1 || '%'
             OR (:g2 IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g2 || '%') OR (:g3 IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g3 || '%'))
        AND (:yearFrom IS NULL OR CAST(c.year AS INTEGER) >= :yearFrom)
        AND (:lang IS NULL OR t.language = :lang)
        ORDER BY
          CASE :sort WHEN 1 THEN c.ord END ASC,
          CASE :sort WHEN 2 THEN CAST(c.year AS INTEGER) END DESC,
          CASE :sort WHEN 3 THEN COALESCE(c.imdbRating, t.imdbScore, MIN(COALESCE(c.kinopoiskRating, t.rating), 8.0)) END DESC,
          CASE :sort WHEN 4 THEN c.imdbRating END DESC,
          CASE :sort WHEN 5 THEN c.kinopoiskRating END DESC,
          CASE :sort WHEN 6 THEN c.nameKey END ASC,
          c.ord ASC
        LIMIT :limit OFFSET :offset""")
    suspend fun browse(categoryId: String, minRating: Double?, keepUnrated: Int, g1: String?, g2: String?, g3: String?, yearFrom: Int?, lang: String?, sort: Int, limit: Int, offset: Int): List<CatalogTitleEntity>

    @Query("""SELECT COUNT(*) FROM catalog_titles c LEFT JOIN title_tags t ON t.kind = c.kind AND t.id = c.id WHERE c.categoryId = :categoryId
        AND (:minRating IS NULL OR COALESCE(c.imdbRating, t.imdbScore, c.kinopoiskRating, t.rating) >= :minRating
             OR (COALESCE(c.imdbRating, t.imdbScore, c.kinopoiskRating, t.rating) IS NULL AND :keepUnrated = 1))
        AND (:g1 IS NULL OR COALESCE(c.genres, t.genres) LIKE '%' || :g1 || '%'
             OR (:g2 IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g2 || '%') OR (:g3 IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g3 || '%'))
        AND (:yearFrom IS NULL OR CAST(c.year AS INTEGER) >= :yearFrom)
        AND (:lang IS NULL OR t.language = :lang)""")
    suspend fun browseCount(categoryId: String, minRating: Double?, keepUnrated: Int, g1: String?, g2: String?, g3: String?, yearFrom: Int?, lang: String?): Int

    /**
     * A saved search across ALL categories (see SavedSearch). Same join and rating/order rules as [browse]. Genres: up to four, each with
     * two spellings (gN, gNb; gNb may be null or equal gN) matched as substrings of the genre text; slots fill from g1 on, so g1 NULL
     * means no genre filter. [allGenres] 1: every filled genre slot must match; otherwise any. Languages: up to four codes, from l1
     * on (untagged titles have no language and drop out). A set [minRating] excludes unrated titles. [kind] is MOVIE, SHOW or NULL.
     * Plain CASE/AND/OR only; NULL parameters inside IN (...) never match, so unused language slots are harmless. Room cannot run in
     * the unit tests, so this was checked by reading it against [browse].
     */
    @Query("""SELECT c.* FROM catalog_titles c LEFT JOIN title_tags t ON t.kind = c.kind AND t.id = c.id
        WHERE (:kind IS NULL OR c.kind = :kind)
        AND (:g1 IS NULL OR CASE :allGenres
              WHEN 1 THEN
                (COALESCE(c.genres, t.genres) LIKE '%' || :g1 || '%' OR (:g1b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g1b || '%'))
                AND (:g2 IS NULL OR COALESCE(c.genres, t.genres) LIKE '%' || :g2 || '%' OR (:g2b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g2b || '%'))
                AND (:g3 IS NULL OR COALESCE(c.genres, t.genres) LIKE '%' || :g3 || '%' OR (:g3b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g3b || '%'))
                AND (:g4 IS NULL OR COALESCE(c.genres, t.genres) LIKE '%' || :g4 || '%' OR (:g4b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g4b || '%'))
              ELSE
                COALESCE(c.genres, t.genres) LIKE '%' || :g1 || '%' OR (:g1b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g1b || '%')
                OR (:g2 IS NOT NULL AND (COALESCE(c.genres, t.genres) LIKE '%' || :g2 || '%' OR (:g2b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g2b || '%')))
                OR (:g3 IS NOT NULL AND (COALESCE(c.genres, t.genres) LIKE '%' || :g3 || '%' OR (:g3b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g3b || '%')))
                OR (:g4 IS NOT NULL AND (COALESCE(c.genres, t.genres) LIKE '%' || :g4 || '%' OR (:g4b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g4b || '%')))
              END)
        AND (:l1 IS NULL OR t.language IN (:l1, :l2, :l3, :l4))
        AND (:minRating IS NULL OR COALESCE(c.imdbRating, t.imdbScore, c.kinopoiskRating, t.rating) >= :minRating)
        AND (:yearFrom IS NULL OR CAST(c.year AS INTEGER) >= :yearFrom)
        ORDER BY
          CASE :sort WHEN 1 THEN c.ord END ASC,
          CASE :sort WHEN 2 THEN CAST(c.year AS INTEGER) END DESC,
          CASE :sort WHEN 3 THEN COALESCE(c.imdbRating, t.imdbScore, MIN(COALESCE(c.kinopoiskRating, t.rating), 8.0)) END DESC,
          CASE :sort WHEN 4 THEN c.imdbRating END DESC,
          CASE :sort WHEN 5 THEN c.kinopoiskRating END DESC,
          CASE :sort WHEN 6 THEN c.nameKey END ASC,
          c.ord ASC, c.id ASC
        LIMIT :limit""")
    suspend fun savedSearch(kind: String?, g1: String?, g2: String?, g3: String?, g4: String?, g1b: String?, g2b: String?, g3b: String?, g4b: String?, allGenres: Int, l1: String?, l2: String?, l3: String?, l4: String?, minRating: Double?, yearFrom: Int?, sort: Int, limit: Int): List<CatalogTitleEntity>

    @Query("""SELECT COUNT(*) FROM catalog_titles c LEFT JOIN title_tags t ON t.kind = c.kind AND t.id = c.id
        WHERE (:kind IS NULL OR c.kind = :kind)
        AND (:g1 IS NULL OR CASE :allGenres
              WHEN 1 THEN
                (COALESCE(c.genres, t.genres) LIKE '%' || :g1 || '%' OR (:g1b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g1b || '%'))
                AND (:g2 IS NULL OR COALESCE(c.genres, t.genres) LIKE '%' || :g2 || '%' OR (:g2b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g2b || '%'))
                AND (:g3 IS NULL OR COALESCE(c.genres, t.genres) LIKE '%' || :g3 || '%' OR (:g3b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g3b || '%'))
                AND (:g4 IS NULL OR COALESCE(c.genres, t.genres) LIKE '%' || :g4 || '%' OR (:g4b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g4b || '%'))
              ELSE
                COALESCE(c.genres, t.genres) LIKE '%' || :g1 || '%' OR (:g1b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g1b || '%')
                OR (:g2 IS NOT NULL AND (COALESCE(c.genres, t.genres) LIKE '%' || :g2 || '%' OR (:g2b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g2b || '%')))
                OR (:g3 IS NOT NULL AND (COALESCE(c.genres, t.genres) LIKE '%' || :g3 || '%' OR (:g3b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g3b || '%')))
                OR (:g4 IS NOT NULL AND (COALESCE(c.genres, t.genres) LIKE '%' || :g4 || '%' OR (:g4b IS NOT NULL AND COALESCE(c.genres, t.genres) LIKE '%' || :g4b || '%')))
              END)
        AND (:l1 IS NULL OR t.language IN (:l1, :l2, :l3, :l4))
        AND (:minRating IS NULL OR COALESCE(c.imdbRating, t.imdbScore, c.kinopoiskRating, t.rating) >= :minRating)
        AND (:yearFrom IS NULL OR CAST(c.year AS INTEGER) >= :yearFrom)""")
    suspend fun savedSearchCount(kind: String?, g1: String?, g2: String?, g3: String?, g4: String?, g1b: String?, g2b: String?, g3b: String?, g4b: String?, allGenres: Int, l1: String?, l2: String?, l3: String?, l4: String?, minRating: Double?, yearFrom: Int?): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putProgress(p: IndexProgressEntity)
    @Query("SELECT * FROM index_progress") suspend fun progress(): List<IndexProgressEntity>
    @Query("DELETE FROM index_progress") suspend fun clearProgress()
}

@Dao
interface ViewingStatDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(e: ViewingStatEntity): Long
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putAll(items: List<ViewingStatEntity>)
    @Query("UPDATE viewing_stats SET count = count + 1, lastAt = :now, label = :label WHERE profileId = :profileId AND kind = :kind AND `key` = :key")
    suspend fun bump(profileId: Long, kind: String, key: String, label: String, now: Long): Int
    @Query("SELECT * FROM viewing_stats WHERE profileId = :profileId AND kind = :kind ORDER BY count DESC, lastAt DESC LIMIT :limit")
    suspend fun top(profileId: Long, kind: String, limit: Int): List<ViewingStatEntity>
    @Query("SELECT * FROM viewing_stats WHERE profileId = :profileId")
    suspend fun all(profileId: Long): List<ViewingStatEntity>
    @Query("DELETE FROM viewing_stats WHERE profileId = :profileId") suspend fun clear(profileId: Long)
}

@Dao
interface TitleTagDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(tag: TitleTagEntity)
    /** The next titles with no tag row: those the portal gave no age label first (they gain most), newest first. */
    @Query("""SELECT c.* FROM catalog_titles c LEFT JOIN title_tags t ON t.kind = c.kind AND t.id = c.id
        WHERE t.id IS NULL ORDER BY (c.age IS NULL) DESC, c.ord ASC LIMIT :limit""")
    suspend fun untagged(limit: Int): List<CatalogTitleEntity>
    @Query("SELECT * FROM title_tags WHERE id IN (:ids) AND tmdbId > 0") suspend fun byIds(ids: List<String>): List<TitleTagEntity>
    /** Matched titles whose IMDb id has not been asked for yet (rows made before the id was stored). */
    @Query("SELECT * FROM title_tags WHERE tmdbId > 0 AND imdbId IS NULL LIMIT :limit") suspend fun needingImdbId(limit: Int): List<TitleTagEntity>
    @Query("SELECT imdbId FROM title_tags WHERE imdbId IS NOT NULL AND imdbId <> ''") suspend fun imdbIds(): List<String>
    @Query("UPDATE title_tags SET imdbScore = :score WHERE imdbId = :imdbId") suspend fun setImdbScore(imdbId: String, score: Double)
    /**
     * Every score from the IMDb file in one transaction: tens of thousands of single updates each committed on their own took
     * minutes on the stick; one commit takes seconds.
     */
    @Transaction suspend fun setImdbScores(scores: Map<String, Double>) { for ((id, score) in scores) setImdbScore(id, score) }
    @Query("SELECT COUNT(*) FROM title_tags WHERE imdbScore IS NOT NULL") suspend fun imdbScored(): Int
    @Query("SELECT COUNT(*) FROM title_tags WHERE imdbId IS NOT NULL AND imdbId <> ''") suspend fun withImdbId(): Int
    @Query("UPDATE title_tags SET imdbScore = NULL") suspend fun forgetImdbScores()
    @Query("SELECT COUNT(*) FROM title_tags") suspend fun checked(): Int
    @Query("SELECT COUNT(*) FROM title_tags WHERE tmdbId > 0") suspend fun matched(): Int
    @Query("SELECT COUNT(*) FROM title_tags WHERE certAge IS NOT NULL") suspend fun graded(): Int
    @Query("SELECT id, certAge, flagged FROM title_tags WHERE certAge IS NOT NULL OR flagged = 1") suspend fun kidsView(): List<KidsTagRow>
    @Query("DELETE FROM title_tags") suspend fun clear()
}

@Dao
interface ReminderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun upsert(r: SportsReminderEntity)
    @Query("DELETE FROM sports_reminders WHERE profileId = :profileId AND reminderId = :reminderId")
    suspend fun remove(profileId: Long, reminderId: String)
    @Query("SELECT * FROM sports_reminders WHERE profileId = :profileId AND dismissed = 0 ORDER BY startSec ASC")
    suspend fun activeForProfile(profileId: Long): List<SportsReminderEntity>
    @Query("SELECT * FROM sports_reminders WHERE profileId = :profileId ORDER BY startSec ASC")
    suspend fun allForProfile(profileId: Long): List<SportsReminderEntity>
    @Query("UPDATE sports_reminders SET triggered = 1 WHERE profileId = :profileId AND reminderId = :reminderId")
    suspend fun markTriggered(profileId: Long, reminderId: String)
    @Query("UPDATE sports_reminders SET dismissed = 1 WHERE profileId = :profileId AND reminderId = :reminderId")
    suspend fun markDismissed(profileId: Long, reminderId: String)
    @Query("DELETE FROM sports_reminders WHERE stopSec < :beforeSec")
    suspend fun pruneExpired(beforeSec: Long)
}

@Dao
interface HiddenCategoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun put(c: HiddenCategoryEntity)
    @Query("DELETE FROM hidden_categories WHERE profileId = :profileId AND kind = :kind AND categoryId = :categoryId")
    suspend fun remove(profileId: Long, kind: String, categoryId: String)
    @Query("SELECT * FROM hidden_categories WHERE profileId = :profileId ORDER BY kind, title")
    suspend fun list(profileId: Long): List<HiddenCategoryEntity>
    @Query("SELECT * FROM hidden_categories WHERE profileId = :profileId AND kind = :kind ORDER BY title")
    suspend fun listByKind(profileId: Long, kind: String): List<HiddenCategoryEntity>
}

@Dao
interface CustomGroupDao {
    @Insert suspend fun insertGroup(g: CustomChannelGroupEntity): Long
    @Query("DELETE FROM custom_channel_groups WHERE id = :groupId") suspend fun deleteGroup(groupId: Long)
    @Query("SELECT * FROM custom_channel_groups WHERE profileId = :profileId ORDER BY position, id")
    suspend fun groups(profileId: Long): List<CustomChannelGroupEntity>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMember(m: CustomChannelGroupMemberEntity)
    @Query("DELETE FROM custom_channel_group_members WHERE groupId = :groupId AND channelId = :channelId")
    suspend fun removeMember(groupId: Long, channelId: String)
    @Query("SELECT * FROM custom_channel_group_members WHERE groupId = :groupId ORDER BY position, channelName")
    suspend fun members(groupId: Long): List<CustomChannelGroupMemberEntity>
    @Query("SELECT m.* FROM custom_channel_group_members m INNER JOIN custom_channel_groups g ON g.id = m.groupId WHERE g.profileId = :profileId ORDER BY g.position, m.position")
    suspend fun allMembersForProfile(profileId: Long): List<CustomChannelGroupMemberEntity>
}

