package com.refocus.app.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GuardEngine.init(context)
        GuardEngine.handleEvent("BOOT", 0)
    }
}
