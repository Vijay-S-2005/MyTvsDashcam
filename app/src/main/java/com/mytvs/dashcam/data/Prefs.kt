package com.mytvs.dashcam.data

import android.content.Context
import com.mytvs.dashcam.model.ThemeMode

/** The handful of choices worth remembering between launches. */
class Prefs(context: Context) {

    private val sp = context.applicationContext
        .getSharedPreferences("dashcam_prefs", Context.MODE_PRIVATE)

    var autoConnect: Boolean
        get() = sp.getBoolean(AUTO_CONNECT, true)
        set(v) = sp.edit().putBoolean(AUTO_CONNECT, v).apply()

    /** The camera clock drifts badly when it loses power, so correcting it on connect is the default. */
    var autoSyncTime: Boolean
        get() = sp.getBoolean(AUTO_SYNC_TIME, true)
        set(v) = sp.edit().putBoolean(AUTO_SYNC_TIME, v).apply()

    var keepScreenOn: Boolean
        get() = sp.getBoolean(KEEP_SCREEN_ON, true)
        set(v) = sp.edit().putBoolean(KEEP_SCREEN_ON, v).apply()

    /**
     * Saving a recording produces one joined file by default. The camera can only write 60-second
     * segments, and nobody wants fifteen files for one drive.
     */
    var joinDownloads: Boolean
        get() = sp.getBoolean(JOIN_DOWNLOADS, true)
        set(v) = sp.edit().putBoolean(JOIN_DOWNLOADS, v).apply()

    var theme: ThemeMode
        get() = runCatching { ThemeMode.valueOf(sp.getString(THEME, null) ?: "") }
            .getOrDefault(ThemeMode.Dark)
        set(v) = sp.edit().putString(THEME, v.name).apply()

    private companion object {
        const val AUTO_CONNECT = "auto_connect"
        const val AUTO_SYNC_TIME = "auto_sync_time"
        const val KEEP_SCREEN_ON = "keep_screen_on"
        const val JOIN_DOWNLOADS = "join_downloads"
        const val THEME = "theme"
    }
}
