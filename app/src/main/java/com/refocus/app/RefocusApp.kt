package com.refocus.app

import android.app.Application
import com.refocus.app.core.GuardEngine
import rikka.shizuku.Shizuku

class RefocusApp : Application() {

    override fun onCreate() {
        super.onCreate()
        GuardEngine.init(this)
        runCatching {
            Shizuku.addBinderReceivedListener { GuardEngine.handleEvent("BACKEND", 0) }
            Shizuku.addBinderDeadListener { GuardEngine.handleEvent("BACKEND", 0) }
        }
    }
}
