package com.scrollsay.app

import android.app.Application
import com.scrollsay.app.core.ScrollSayState
import com.scrollsay.app.overlay.OverlayController
import com.scrollsay.app.voice.OfflineSpeechEngine

class ScrollSayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ScrollSayState.init(this)
        OverlayController.init(this)
        // Copy the speech model out of the APK once, while the user reads the home screen.
        OfflineSpeechEngine.prepareAsync(this)
    }
}
