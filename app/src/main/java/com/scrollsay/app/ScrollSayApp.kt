package com.scrollsay.app

import android.app.Application
import com.scrollsay.app.core.ScrollSayState
import com.scrollsay.app.overlay.OverlayController

class ScrollSayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ScrollSayState.init(this)
        OverlayController.init(this)
    }
}
