package io.github.ravindren_sm.cindercast.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Registers the hourly sports guide job after the stick restarts and after the app is updated, without the app being opened. */
class SportsGuideBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            runCatching { SportsGuideJob.syncSchedule(context.applicationContext) }
        }
    }
}
