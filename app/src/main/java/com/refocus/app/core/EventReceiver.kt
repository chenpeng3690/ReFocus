package com.refocus.app.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class EventReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GuardEngine.init(context)
        val type = intent.getStringExtra(AlarmScheduler.EXTRA_TYPE) ?: return
        val id = intent.getLongExtra(AlarmScheduler.EXTRA_ID, 0)
        GuardEngine.handleEvent(type, id)
    }
}
