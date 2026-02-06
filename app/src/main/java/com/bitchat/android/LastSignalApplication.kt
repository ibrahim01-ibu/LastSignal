package com.bitchat.android

import android.app.Application

/**
 * Main application class for LastSignal Android
 * Stripped down for disaster response - no chat features
 */
class LastSignalApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Initialize mesh service preferences
        try { 
            com.bitchat.android.service.MeshServicePreferences.init(this) 
        } catch (_: Exception) { }

        // Start the foreground service to keep mesh alive for distress detection
        try { 
            com.bitchat.android.service.MeshForegroundService.start(this) 
        } catch (_: Exception) { }
    }
}
