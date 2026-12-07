package com.skipnet.mobile

import android.app.Application

class SkipNetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ProxyController.init(this)
    }
}
