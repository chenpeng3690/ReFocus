package com.refocus.app.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.refocus.app.data.SettingsStore

object AlarmScheduler {

    const val ACTION_EVENT = "com.refocus.app.action.EVENT"
    const val EXTRA_TYPE = "type"
    const val EXTRA_ID = "id"
    const val EXTRA_START = "start"
    const val EXTRA_END = "end"

    enum class Type(val elapsed: Boolean) {
        SESSION_WARN(true),
        SESSION_FREEZE(true),
        LEASE_UNFREEZE(true),
        PLAN_WARN(false),
        PLAN_START(false),
        PLAN_END(false),
        PLAN_WARN_NEXT(false),
        PLAN_START_NEXT(false),
        REQUEST_READY(true),
        RETRY(true)
    }

    private fun requestCode(type: Type, id: Long): Int =
        type.ordinal * 10_000_000 + (id % 10_000_000L).toInt()

    fun cancelAll(context: Context) {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = SettingsStore(app)
        for (code in prefs.scheduledAlarmCodes()) {
            val intent = Intent(app, EventReceiver::class.java).apply { action = ACTION_EVENT }
            val pi = PendingIntent.getBroadcast(app, code, intent, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)
            if (pi != null) {
                am.cancel(pi)
                pi.cancel()
            }
        }
        prefs.setScheduledAlarmCodes(emptySet())
    }

    /** 调度一个事件；triggerAtWall 使用事件对应的当前时间基准（会话/租约用 Clock.now()，计划用真实墙钟） */
    fun schedule(context: Context, type: Type, id: Long, triggerAtWall: Long, startAt: Long = 0, endAt: Long = 0) {
        val app = context.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(app, EventReceiver::class.java).apply {
            action = ACTION_EVENT
            putExtra(EXTRA_TYPE, type.name)
            putExtra(EXTRA_ID, id)
            if (startAt != 0L) putExtra(EXTRA_START, startAt)
            if (endAt != 0L) putExtra(EXTRA_END, endAt)
        }
        val code = requestCode(type, id)
        val pi = PendingIntent.getBroadcast(app, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val triggerAt = if (type.elapsed) {
            val delay = (triggerAtWall - Clock.now()).coerceAtLeast(0L)
            SystemClock.elapsedRealtime() + delay
        } else {
            triggerAtWall.coerceAtLeast(System.currentTimeMillis())
        }
        val clock = if (type.elapsed) AlarmManager.ELAPSED_REALTIME_WAKEUP else AlarmManager.RTC_WAKEUP
        val exact = PermissionUtils.exactAlarmAllowed(app)
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(clock, triggerAt, pi)
            else am.setAndAllowWhileIdle(clock, triggerAt, pi)
        }.onFailure {
            runCatching { am.set(clock, triggerAt, pi) }
        }
        val prefs = SettingsStore(app)
        prefs.setScheduledAlarmCodes(prefs.scheduledAlarmCodes() + code)
    }
}
