package com.landrop.app

import android.app.Application
import com.landrop.app.core.LanDropCore

class LanDropApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        LanDropCore.init(this)
    }
}