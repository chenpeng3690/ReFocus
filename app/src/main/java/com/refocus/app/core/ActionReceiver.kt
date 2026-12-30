package com.refocus.app.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GuardEngine.init(context)
        when (intent.action) {
            NotificationHelper.ACTION_FREEZE_NOW -> {
                val pkg = intent.getStringExtra(NotificationHelper.EXTRA_PKG) ?: return
                GuardEngine.handleActionFreezeNow(pkg)
            }
            NotificationHelper.ACTION_CANCEL_REQUEST -> GuardEngine.handleActionCancelRequest()
        }
    }
}
