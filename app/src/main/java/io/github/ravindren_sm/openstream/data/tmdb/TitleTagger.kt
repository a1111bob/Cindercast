package io.github.ravindren_sm.openstream.data.tmdb

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ravindren_sm.openstream.profiles.db.CatalogTitleEntity
import io.github.ravindren_sm.openstream.profiles.db.TitleTagEntity
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

/** Where the tagger reads the next titles and keeps its results (the database in the app, a fake in tests). */
interface TagStorage {
    suspend fun nextUntagged(limit: Int): List<CatalogTitleEntity>
    /** Matched titles whose IMDb id was never asked for (rows from before the id was stored). */
    suspend fun nextNeedingImdbId(limit: Int): List<TitleTagEntity>
    suspend fun save(tag: TitleTagEntity)
    suspend fun counts(): TaggerCounts
}

data class TaggerCounts(val checked: Int, val matched: Int, val graded: Int)

/** What Settings shows. [message] is set when the crawl stopped for a reason the viewer should know. */
class TaggerStatus(val hasKey: Boolean, val running: Boolean, val counts: TaggerCounts, val message: String? = null) {
    companion object { val NONE = TaggerStatus(false, false, TaggerCounts(0, 0, 0)) }
}

/** Explicit state of the background title tagger. */
sealed interface TaggerState {
    val counts: TaggerCounts

    data class NoKey(override val counts: TaggerCounts, val message: String? = null) : TaggerState
    data class Idle(override val counts: TaggerCounts, val message: String? = null) : TaggerState
    data class Paused(override val counts: TaggerCounts) : TaggerState
    data class TaggingUntagged(override val counts: TaggerCounts) : TaggerState
    data class BackfillingImdb(override val counts: TaggerCounts) : TaggerState
    data class Complete(override val counts: TaggerCounts) : TaggerState
    data class Failed(override val counts: TaggerCounts, val message: String) : TaggerState

    fun toStatus(): TaggerStatus = when (this) {
        is NoKey -> TaggerStatus(hasKey = false, running = false, counts = counts, message = message)
        is Idle -> TaggerStatus(hasKey = true, running = false, counts = counts, message = message)
        is Paused -> TaggerStatus(hasKey = true, running = true, counts = counts)
        is TaggingUntagged -> TaggerStatus(hasKey = true, running = true, counts = counts)
        is BackfillingImdb -> TaggerStatus(hasKey = true, running = true, counts = counts)
        is Complete -> TaggerStatus(hasKey = true, running = false, counts = counts, message = "Every title has been checked.")
        is Failed -> TaggerStatus(hasKey = true, running = false, counts = counts, message = message)
    }
}

/**
 * Looks the portal's titles up in the online tag service, a few at a time, and keeps the age certification, genres, keywords and IMDb id
 * it finds. Opt-in (a key and Start), gentle (a pause between groups, nothing while a video plays), resumable (a title with a row is never
 * asked about again) and cautious (only a confident match is kept; the rest are marked so they are not retried). Titles the portal gave
 * no age label are done first. When every title has a row, matched titles that lack an IMDb id are asked for it (one request each).
 * The crawl stops at once when the key is refused.
 */
class TitleTagger(
    private val storage: TagStorage,
    private val api: () -> TmdbApi?,
    private val enabled: () -> Boolean,
    private val setEnabled: (Boolean) -> Unit,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val pauseMillis: Long = 120,
) {
    var state: TaggerState by mutableStateOf(TaggerState.NoKey(TaggerCounts(0, 0, 0)))
        private set

    val status: TaggerStatus
        get() = state.toStatus()

    suspend fun refreshStatus(hasKey: Boolean, message: String? = null) {
        val counts = storage.counts()
        state = when {
            !hasKey -> TaggerState.NoKey(counts, message)
            enabled() -> when (state) {
                is TaggerState.Paused -> TaggerState.Paused(counts)
                is TaggerState.BackfillingImdb -> TaggerState.BackfillingImdb(counts)
                else -> TaggerState.TaggingUntagged(counts)
            }
            else -> TaggerState.Idle(counts, message)
        }
    }

    suspend fun run(canWork: () -> Boolean) {
        var failures = 0
        while (enabled()) {
            if (!canWork()) {
                state = TaggerState.Paused(state.counts)
                delay(2_000)
                continue
            }
            val client = api()
            if (client == null) {
                setEnabled(false)
                state = TaggerState.NoKey(storage.counts(), NO_KEY_MESSAGE)
                return
            }
            val fresh = storage.nextUntagged(BATCH)
            val fill = if (fresh.isEmpty()) storage.nextNeedingImdbId(BATCH) else emptyList()
            if (fresh.isEmpty() && fill.isEmpty()) {
                setEnabled(false)
                state = TaggerState.Complete(storage.counts())
                return
            }
            val taggingFresh = fresh.isNotEmpty()
            state = activeState(taggingFresh, state.counts)
            val jobs: List<suspend () -> Outcome> = fresh.map { t -> suspend { tagOne(client, t) } } + fill.map { row -> suspend { addImdbId(client, row) } }
            for (group in jobs.chunked(WORKERS)) {
                if (!enabled()) return
                if (!canWork()) {
                    state = TaggerState.Paused(state.counts)
                    while (!canWork()) delay(2_000)
                    state = activeState(taggingFresh, state.counts)
                }
                // A few at a time: each lookup is two slow requests, and the service allows many more per second than one worker makes.
                val outcomes = coroutineScope { group.map { job -> async { job() } }.awaitAll() }
                if (outcomes.any { it == Outcome.KeyRefused }) {
                    setEnabled(false)
                    state = TaggerState.Failed(storage.counts(), KEY_REFUSED_MESSAGE)
                    return
                }
                val wait = outcomes.filterIsInstance<Outcome.Wait>().maxOfOrNull { it.seconds }
                val failed = outcomes.count { it == Outcome.Failed }
                if (failed == 0 && wait == null) failures = 0
                if (wait != null) delay(wait * 1_000)
                if (failed > 0) {
                    if (++failures >= MAX_FAILURES) {
                        setEnabled(false)
                        state = TaggerState.Failed(storage.counts(), NETWORK_ERRORS_MESSAGE)
                        return
                    }
                    delay(5_000L * failures)
                }
                delay(pauseMillis)
            }
            refreshStatus(true)
        }
        refreshStatus(api() != null)
    }

    private fun activeState(taggingFresh: Boolean, counts: TaggerCounts): TaggerState =
        if (taggingFresh) TaggerState.TaggingUntagged(counts) else TaggerState.BackfillingImdb(counts)

    private sealed interface Outcome {
        data object Done : Outcome
        data object KeyRefused : Outcome
        data object Failed : Outcome
        class Wait(val seconds: Long) : Outcome
    }

    private suspend fun tagOne(client: TmdbApi, title: CatalogTitleEntity): Outcome {
        val series = title.kind == "SHOW"
        val (query, trailing) = TmdbMatcher.clean(title.name)
        if (query.length < 2) { storage.save(none(title)); return Outcome.Done }
        val candidates = when (val r = client.search(query, title.year ?: trailing, series)) {
            is TmdbResult.Ok -> r.value
            TmdbResult.KeyRefused -> return Outcome.KeyRefused
            is TmdbResult.Slow -> return Outcome.Wait(r.seconds)
            is TmdbResult.Failed -> return Outcome.Failed
        }
        val match = TmdbMatcher.pick(title.name, title.year, candidates)
        if (match == null) { storage.save(none(title)); return Outcome.Done }
        val details = when (val r = client.details(match.id, series)) {
            is TmdbResult.Ok -> r.value
            TmdbResult.KeyRefused -> return Outcome.KeyRefused
            is TmdbResult.Slow -> return Outcome.Wait(r.seconds)
            is TmdbResult.Failed -> return Outcome.Failed
        }
        if (details == null) { storage.save(none(title)); return Outcome.Done }
        val cert = Certification.pick(details.certifications)
        storage.save(TitleTagEntity(
            kind = title.kind, id = title.id, tmdbId = details.id, certLabel = cert?.label, certAge = cert?.level,
            genres = details.genres.joinToString(", ").ifEmpty { null }, language = details.language, rating = details.rating,
            keywords = details.keywords.take(30).joinToString(", ").ifEmpty { null }, flagged = TagFlags.flagged(details.genres, details.keywords), taggedAt = nowMillis(),
            imdbId = details.imdbId ?: "",
        ))
        return Outcome.Done
    }

    /** One request for a title that already has a tag: its IMDb id (empty text if the service has none, so it is not asked again). */
    private suspend fun addImdbId(client: TmdbApi, row: TitleTagEntity): Outcome {
        val details = when (val r = client.details(row.tmdbId, row.kind == "SHOW")) {
            is TmdbResult.Ok -> r.value
            TmdbResult.KeyRefused -> return Outcome.KeyRefused
            is TmdbResult.Slow -> return Outcome.Wait(r.seconds)
            is TmdbResult.Failed -> return Outcome.Failed
        }
        storage.save(row.copy(imdbId = details?.imdbId ?: ""))
        return Outcome.Done
    }

    private fun none(t: CatalogTitleEntity) = TitleTagEntity(t.kind, t.id, 0, null, null, null, null, null, null, false, nowMillis())

    private companion object {
        const val BATCH = 40
        const val WORKERS = 5
        const val MAX_FAILURES = 6
        const val NO_KEY_MESSAGE = "No key saved."
        const val KEY_REFUSED_MESSAGE = "The service refused the key. Check it and start again."
        const val NETWORK_ERRORS_MESSAGE = "Stopped after repeated network errors."
    }
}
