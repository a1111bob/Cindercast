package io.github.ravindren_sm.cindercast.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import io.github.ravindren_sm.cindercast.MainActivity
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * Reads the sports guide every hour without the app being open, so Sports has what is on now ready instead of loading the whole
 * guide when it is opened (the guides reach only a few hours ahead, so a pass older than that has nothing left on). Android
 * runs the job about hourly (a window, not a fixed clock time, and later if the stick is busy or resting). It opens its own
 * short portal session, reads the guides (the same pass the app runs while it is on screen), saves the result where the app
 * looks for it, and closes the session. It does nothing while the app is on screen (the app does the same itself every hour),
 * nothing if a pass finished within [SKIP_IF_NEWER_MILLIS], and nothing outside active viewing hours ([ACTIVE_FROM_HOUR] to
 * [ACTIVE_UNTIL_HOUR], 7 AM–11 PM local time); overnight it stays quiet.
 */
class SportsGuideJob : JobService() {
    @Volatile private var worker: Thread? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (!isEnabled(applicationContext)) {
            cancel(applicationContext)
            return false
        }
        val now = System.currentTimeMillis()
        val hour = java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY)
        if (!shouldRun(AppVisibility.onScreen, lastFinishedAt(this), now, hour)) {
            AppDiagnostics.log(DiagCategory.SYSTEM, "sports guide job: skipped")
            return false
        }
        worker = Thread({
            val ok = try { refresh(applicationContext) } catch (_: CancellationException) { false } catch (_: Exception) { false }
            jobFinished(params, !ok)   // a failed pass is tried again later
        }, "sports-guide-job").also { it.start() }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean { worker?.interrupt(); return true }

    companion object {
        const val JOB_ID = 4711
        /** About every hour. */
        const val PERIOD_MILLIS = 60 * 60_000L
        /** A pass this recent is enough. */
        const val SKIP_IF_NEWER_MILLIS = 45 * 60_000L
        /** Reads only from this hour (local, 24 h clock) up to, not including, [ACTIVE_UNTIL_HOUR]: 7 am to 11 pm. */
        const val ACTIVE_FROM_HOUR = 7
        const val ACTIVE_UNTIL_HOUR = 23
        const val FILE_NAME = "sports-listings.json"
        const val SEALED_FILE_NAME = "sports-listings.sealed"
        private const val PREFS_NAME = "sports_job"
        private const val KEY_ENABLED = "background_sports_guide"
        private val SPORTS_AAD = "cindercast.sports.v1".toByteArray(Charsets.UTF_8)

        /** Background polling is opt-in (default off) so single-MAC portals are not contacted while closed. */
        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_ENABLED, enabled).apply()
            syncSchedule(context)
        }

        fun syncSchedule(context: Context) {
            if (isEnabled(context)) schedule(context) else cancel(context)
        }

        fun cancel(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            scheduler.cancel(JOB_ID)
        }

        /** Whether the job should read the guides now. */
        fun shouldRun(appOnScreen: Boolean, lastFinishedAtMillis: Long, nowMillis: Long, hourOfDay: Int): Boolean =
            !appOnScreen && hourOfDay in ACTIVE_FROM_HOUR until ACTIVE_UNTIL_HOUR &&
                (lastFinishedAtMillis == 0L || nowMillis - lastFinishedAtMillis >= SKIP_IF_NEWER_MILLIS)

        /** Loads sealed sports listings, migrating and deleting legacy plaintext JSON files if present. */
        fun readListingsText(filesDir: File, box: io.github.ravindren_sm.cindercast.provider.AesGcmBox?): String? {
            val sealedFile = File(filesDir, SEALED_FILE_NAME)
            val legacyFile = File(filesDir, FILE_NAME)
            if (box != null && sealedFile.isFile) {
                val opened = runCatching { String(box.open(sealedFile.readBytes(), SPORTS_AAD), Charsets.UTF_8) }.getOrNull()
                if (opened != null) return opened
            }
            if (legacyFile.isFile) {
                val legacyText = runCatching { legacyFile.readText(Charsets.UTF_8) }.getOrNull()
                if (legacyText != null && box != null) {
                    writeListingsText(filesDir, legacyText, box)
                    runCatching { legacyFile.delete() }
                }
                return legacyText
            }
            return null
        }

        /** Saves sports listings sealed with [box] (and deletes any leftover legacy plaintext file). */
        fun writeListingsText(filesDir: File, text: String, box: io.github.ravindren_sm.cindercast.provider.AesGcmBox?) {
            val legacyFile = File(filesDir, FILE_NAME)
            if (box != null) {
                val sealedFile = File(filesDir, SEALED_FILE_NAME)
                val tmp = File(filesDir, "$SEALED_FILE_NAME.tmp")
                runCatching {
                    tmp.writeBytes(box.seal(text.toByteArray(Charsets.UTF_8), SPORTS_AAD))
                    if (!tmp.renameTo(sealedFile)) {
                        tmp.copyTo(sealedFile, overwrite = true)
                        tmp.delete()
                    }
                    if (legacyFile.exists()) legacyFile.delete()
                }
            } else {
                runCatching { legacyFile.writeText(text, Charsets.UTF_8) }
            }
        }

        /** When the saved guide was read (epoch milliseconds), or 0 when there is none. */
        fun lastFinishedAt(context: Context): Long {
            val box = runCatching { AndroidKeystoreKey.box() }.getOrNull()
            return runCatching {
                readListingsText(context.filesDir, box)?.let { GamesSearch.decode(it).second } ?: 0L
            }.getOrDefault(0L)
        }

        /** Registers the repeating job (once: an existing one keeps its place in the schedule). */
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, SportsGuideJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIOD_MILLIS, 20 * 60_000L)
                .setPersisted(true)
                .build()
            scheduler.schedule(info)
        }

        /** One pass. Returns whether it finished (false when it could not connect or was stopped). */
        internal fun refresh(context: Context): Boolean {
            val store = SettingsStore(File(context.filesDir, MainActivity.SETTINGS_FILE), AndroidKeystoreKey.box())
            val settings: PortalSettings = (store.load() as? SettingsStore.Loaded.Found)?.settings ?: return false
            val session = PortalSession()
            try {
                session.configure(settings)
                session.onForeground()
                var waited = 0
                while (session.status !is SessionStatus.Ready && session.status !is SessionStatus.Failed && waited < 60) { Thread.sleep(500); waited++ }
                if (session.status !is SessionStatus.Ready) { AppDiagnostics.log(DiagCategory.SYSTEM, "sports guide job: no connection"); return false }
                val box = runCatching { AndroidKeystoreKey.box() }.getOrNull()
                val catalog = LiveCatalog(session)
                val games = GamesSearch(catalog, GuideLoader(session), save = { text -> writeListingsText(context.filesDir, text, box) })
                runCatching { readListingsText(context.filesDir, box)?.let { GamesSearch.decode(it) }?.let { (list, at) -> games.restore(list, at) } }
                val genres = (catalog.genres() as? CatalogResult.Ok)?.value ?: return false
                AppDiagnostics.log(DiagCategory.SYSTEM, "sports guide job: reading")
                runBlocking { games.refresh(genres.filter { it.id != LiveCatalog.ALL_ID }) }
                AppDiagnostics.log(DiagCategory.SYSTEM, "sports guide job: done, ${games.listings.size} listings")
                return true
            } finally {
                session.onBackground()
                session.shutdown()
            }
        }
    }
}
