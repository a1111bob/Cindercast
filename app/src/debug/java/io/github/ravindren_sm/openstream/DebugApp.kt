package io.github.ravindren_sm.openstream

import android.app.Application
import io.github.ravindren_sm.openstream.data.PlayerHooks
import io.github.ravindren_sm.openstream.data.PortalTransport

/**
 * Debug-only Application (registered in src/debug/AndroidManifest.xml). It attaches the portal
 * traffic logger to [PortalTransport] and the playback diagnostics to [PlayerHooks]. Release builds have no such class, so the logger is never
 * installed there. Nothing in main code refers to this class.
 */
class DebugApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PortalTransport.interceptors = listOf(PortalTrafficLog())
        io.github.ravindren_sm.openstream.data.SearchHooks.onEvent = { android.util.Log.i("OpenStream.search", it) }   // counts only
        val stats = PlayerStatsFile(java.io.File(filesDir, PlayerStatsFile.FILE_NAME))   // logcat and a file that survives
        PlayerHooks.networkInterceptors = listOf(StreamTrafficLog(stats::write))
        PlayerHooks.newAnalyticsListeners = { listOf(PlayerDiagnostics(stats::write)) }   // fresh metrics per player
        PlayerHooks.onChannel = { stats.write("channel: $it") }
        HealthSampler(this).start()
    }
}
