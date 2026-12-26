package io.github.ravindren_sm.cindercast

import android.content.ComponentCallbacks2
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.AndroidKeystoreKey
import io.github.ravindren_sm.cindercast.data.AppDiagnostics
import io.github.ravindren_sm.cindercast.data.DiagCategory
import io.github.ravindren_sm.cindercast.data.PortalSession
import io.github.ravindren_sm.cindercast.data.SettingsStore
import io.github.ravindren_sm.cindercast.ui.AppShell
import io.github.ravindren_sm.cindercast.ui.components.PosterLoader
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import java.io.File

/**
 * App entry point. Hosts the themed shell (top tabs, back stack with focus memory).
 * Portal settings are kept in a sealed file (see [SettingsStore]); the key is held by the Android Keystore.
 * The debug player and self-test live in the debug source set and are not in release builds.
 */
class MainActivity : ComponentActivity() {
    private val session = PortalSession()

    // No screenshots or recording of the app (see CaptureGuard); checked on every start so a debug test switch takes effect.
    override fun onStart() { super.onStart(); io.github.ravindren_sm.cindercast.data.AppVisibility.onScreen = true; io.github.ravindren_sm.cindercast.data.CaptureGuard.apply(this); session.onForeground() }
    override fun onStop() { io.github.ravindren_sm.cindercast.data.AppVisibility.onScreen = false; session.onBackground(); super.onStop() }
    override fun onDestroy() { if (isFinishing) session.shutdown(); super.onDestroy() }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        AppDiagnostics.log(DiagCategory.SYSTEM, "trimMemory level=$level postersKb=${PosterLoader.cacheBytes() / 1024}")
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> PosterLoader.clearCache()
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> PosterLoader.trimMemory(PosterLoader.CACHE_BYTES / 2)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppDiagnostics.installCrashHandler(filesDir)
        AppDiagnostics.log(DiagCategory.SYSTEM, "app started")
        runCatching { io.github.ravindren_sm.cindercast.data.SportsGuideJob.syncSchedule(applicationContext) }
        io.github.ravindren_sm.cindercast.data.CaptureGuard.apply(this)   // before the first frame is drawn
        val store = try {
            SettingsStore(File(filesDir, SETTINGS_FILE), AndroidKeystoreKey.box())
        } catch (_: Exception) {
            null   // the device could not provide a Keystore key
        }
        setContent {
            CindercastTheme {
                if (store != null) {
                    // Element ids (OsFocusable's testTag) appear as resource ids in the accessibility tree, so UI tests and the
                    // Fire TV crawler (.claude/skills/firetv-drive) can name elements. The ids are fixed words such as "search-input".
                    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                    Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
                        AppShell(store = store, session = session, onExit = { finish() })
                    }
                } else {
                    Box(Modifier.fillMaxSize().background(Tokens.BgCanvas).padding(Spacing.SafeHorizontal)) {
                        Text(
                            "This device could not provide secure storage for your portal settings, so Cindercast cannot run here.",
                            style = MaterialTheme.typography.headlineSmall, color = Tokens.StatusError,
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val SETTINGS_FILE = "settings.sealed"
    }
}
