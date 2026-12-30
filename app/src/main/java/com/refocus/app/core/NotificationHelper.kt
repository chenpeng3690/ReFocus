package com.refocus.app.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.refocus.app.MainActivity
import com.refocus.app.R
import com.refocus.app.data.EarlyUnfreezeMode
import com.refocus.app.data.EarlyUnfreezeRequest
import com.refocus.app.data.FrozenAppUi
import com.refocus.app.data.LeaseSource
import com.refocus.app.data.RequestStatus
import com.refocus.app.data.Snapshot
import com.refocus.app.data.WarningUi

object NotificationHelper {

    const val CH_FREEZE = "freeze_countdown"
    const val CH_SESSION = "usage_session"
    const val CH_FINAL = "final_minute"
    const val CH_RESULT = "freeze_result"
    const val CH_ALERT = "alert"
    const val CH_REQUEST = "unfreeze_request"
    const val CH_EMERGENCY = "emergency"

    const val ID_FREEZE = 1001
    const val ID_SESSION = 1501
    const val ID_FINAL = 2001
    const val ID_REQUEST = 2501
    const val ID_RESULT = 3001
    const val ID_EMERGENCY = 3002
    const val ID_ALERT = 4001

    const val EXTRA_TAB = "open_tab"
    const val EXTRA_EMERGENCY = "open_emergency"
    const val EXTRA_PKG = "pkg"

    const val ACTION_FREEZE_NOW = "com.refocus.app.action.FREEZE_NOW"
    const val ACTION_CANCEL_REQUEST = "com.refocus.app.action.CANCEL_REQUEST"

    private const val NOTIF_COLOR = 0xFF3482FF.toInt()

    fun init(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        // 旧版本的守护常驻渠道不再使用
        runCatching { nm.deleteNotificationChannel("guard_service") }
        fun channel(id: String, name: String, desc: String, importance: Int, silent: Boolean = false) {
            if (nm.getNotificationChannel(id) == null) {
                val ch = NotificationChannel(id, name, importance).apply {
                    description = desc
                    enableVibration(importance >= NotificationManager.IMPORTANCE_HIGH)
                    enableLights(importance >= NotificationManager.IMPORTANCE_HIGH)
                    setShowBadge(true)
                    if (silent) setSound(null, null)
                }
                nm.createNotificationChannel(ch)
            }
        }
        channel(CH_FREEZE, "冻结倒计时", "应用冻结期间的解冻倒计时通知", NotificationManager.IMPORTANCE_DEFAULT, silent = true)
        channel(CH_SESSION, "使用时间倒计时", "受管应用使用期间的剩余时间通知", NotificationManager.IMPORTANCE_DEFAULT, silent = true)
        channel(CH_FINAL, "最后一分钟提醒", "即将冻结或计划开始前的提醒", NotificationManager.IMPORTANCE_HIGH)
        channel(CH_RESULT, "冻结与解冻结果", "已冻结、已解冻、计划开始与结束", NotificationManager.IMPORTANCE_DEFAULT, silent = true)
        channel(CH_ALERT, "异常告警", "冻结 / 解冻失败、后端不可用等异常", NotificationManager.IMPORTANCE_HIGH)
        channel(CH_REQUEST, "提前解冻申请", "延迟解冻的等待与就绪通知", NotificationManager.IMPORTANCE_HIGH)
        channel(CH_EMERGENCY, "紧急解冻", "紧急解冻结果", NotificationManager.IMPORTANCE_HIGH)
    }

    private fun notify(context: Context, id: Int, n: Notification) {
        if (!PermissionUtils.notificationsEnabled(context)) return
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(id, n)
        }
    }

    fun cancel(context: Context, id: Int) {
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(id)
        }
    }

    // ---------------- PendingIntents ----------------
    private fun openApp(context: Context, tab: String? = null, emergency: Boolean = false, requestCode: Int = 10): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (tab != null) putExtra(EXTRA_TAB, tab)
            if (emergency) putExtra(EXTRA_EMERGENCY, true)
        }
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun freezeNowAction(context: Context, pkg: String): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java).apply {
            action = ACTION_FREEZE_NOW
            putExtra(EXTRA_PKG, pkg)
        }
        return PendingIntent.getBroadcast(context, 2100 + (pkg.hashCode() and 0x3FF), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun cancelRequestAction(context: Context): PendingIntent {
        val intent = Intent(context, ActionReceiver::class.java).apply { action = ACTION_CANCEL_REQUEST }
        return PendingIntent.getBroadcast(context, 2502, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    // ---------------- helpers ----------------
    private fun dp(context: Context, v: Int): Int =
        (v * context.resources.displayMetrics.density + 0.5f).toInt()

    private fun baseElapsed(wallDeadline: Long): Long =
        SystemClock.elapsedRealtime() + (wallDeadline - Clock.now()).coerceAtLeast(0L)

    private fun logoBitmap(context: Context, px: Int): Bitmap {
        val d: Drawable? = ContextCompat.getDrawable(context, R.drawable.ic_launcher)
        return runCatching { d?.toBitmap(px, px) }.getOrNull() ?: Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    }

    private fun appIconBitmap(context: Context, pkg: String, px: Int): Bitmap {
        val d = AppProtection.appIcon(context, pkg)
        return runCatching { d?.toBitmap(px, px) }.getOrNull() ?: logoBitmap(context, px)
    }

    private fun RemoteViews.setCountdown(id: Int, deadline: Long) {
        setChronometer(id, baseElapsed(deadline), "%s", true)
        setChronometerCountDown(id, true)
    }

    private fun sourceLabel(sources: List<LeaseSource>): String = when {
        sources.any { it == LeaseSource.PLAN } -> "计划冻结"
        sources.any { it == LeaseSource.MANUAL } -> "手动冻结"
        else -> "限时使用"
    }

    private fun baseBuilder(context: Context, channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_refocus)
            .setLargeIcon(logoBitmap(context, dp(context, 48)))
            .setColor(NOTIF_COLOR)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    // ---------------- 使用时间倒计时（使用中常驻通知栏） ----------------
    fun showSession(context: Context, snap: Snapshot) {
        val sessions = snap.activeSessions.sortedBy { it.plannedFreezeAt }
        if (sessions.isEmpty()) { cancelSession(context); return }
        val nearest = sessions.first()
        val label = AppProtection.appLabel(context, nearest.packageName)
        val title = if (sessions.size > 1) "$label 等 ${sessions.size} 个应用 · 使用中" else "$label · 使用中"
        val deadlineText = "${TimeUtils.formatHm(nearest.plannedFreezeAt)} 自动冻结"
        val sub = "剩余使用时间 · $deadlineText"
        val iconCompact = appIconBitmap(context, nearest.packageName, dp(context, 26))
        val iconBig = appIconBitmap(context, nearest.packageName, dp(context, 22))

        val compact = RemoteViews(context.packageName, R.layout.notification_session_compact)
        compact.setImageViewBitmap(R.id.s_iv, iconCompact)
        compact.setTextViewText(R.id.s_title, title)
        compact.setTextViewText(R.id.s_sub, sub)
        compact.setCountdown(R.id.s_cd, nearest.plannedFreezeAt)
        compact.setOnClickPendingIntent(R.id.s_title, openApp(context, requestCode = 50))
        compact.setOnClickPendingIntent(R.id.s_cd, openApp(context, requestCode = 50))

        val big = RemoteViews(context.packageName, R.layout.notification_session_big)
        big.setImageViewBitmap(R.id.s_iv_big, iconBig)
        big.setTextViewText(R.id.s_title_big, title)
        big.setTextViewText(R.id.s_hero_label, "剩余使用时间")
        big.setCountdown(R.id.s_chrono, nearest.plannedFreezeAt)
        big.setTextViewText(R.id.s_side1, deadlineText)
        big.setTextViewText(R.id.s_side2, "共 ${nearest.requestedMinutes} 分钟")
        val total = (nearest.plannedFreezeAt - nearest.startedAt).coerceAtLeast(1L)
        val left = (nearest.plannedFreezeAt - Clock.now()).coerceAtLeast(0L)
        val progress = ((left * 100) / total).toInt().coerceIn(0, 100)
        big.setProgressBar(R.id.s_prog, 100, progress, false)
        big.setOnClickPendingIntent(R.id.s_iv_big, openApp(context, requestCode = 50))
        big.setOnClickPendingIntent(R.id.s_title_big, openApp(context, requestCode = 50))
        big.setOnClickPendingIntent(R.id.s_chrono, openApp(context, requestCode = 50))
        big.setOnClickPendingIntent(R.id.s_btn1, freezeNowAction(context, nearest.packageName))
        big.setOnClickPendingIntent(R.id.s_btn2, openApp(context, requestCode = 51))
        big.setOnClickPendingIntent(R.id.s_actions, openApp(context, requestCode = 50))

        val n = baseBuilder(context, CH_SESSION)
            .setCustomContentView(compact)
            .setCustomBigContentView(big)
            .setContentTitle(title)
            .setContentText(sub)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openApp(context, requestCode = 50))
            .setWhen(nearest.plannedFreezeAt)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .build()
        notify(context, ID_SESSION, n)
    }

    fun cancelSession(context: Context) = cancel(context, ID_SESSION)

    // ---------------- 冻结倒计时（替代原守护常驻通知） ----------------
    fun showFreeze(context: Context, snap: Snapshot) {
        val frozen = snap.frozenApps.sortedBy { it.unfreezeAt }
        if (frozen.isEmpty()) { cancelFreeze(context); return }
        val nearest = frozen.first()
        val nearestLabel = AppProtection.appLabel(context, nearest.packageName)
        val count = frozen.size
        val title = "ReFocus · $count 个应用冻结中"

        // 紧凑视图
        val compact = RemoteViews(context.packageName, R.layout.notification_freeze_compact)
        compact.setImageViewBitmap(R.id.iv_app, logoBitmap(context, dp(context, 26)))
        compact.setTextViewText(R.id.tv_title, title)
        compact.setTextViewText(R.id.tv_sub, "最近解冻 $nearestLabel · ${TimeUtils.formatHm(nearest.unfreezeAt)} 自动解冻")
        compact.setCountdown(R.id.cd_main, nearest.unfreezeAt)
        compact.setOnClickPendingIntent(R.id.iv_app, openApp(context))
        compact.setOnClickPendingIntent(R.id.tv_title, openApp(context))
        compact.setOnClickPendingIntent(R.id.cd_main, openApp(context))

        // 展开视图
        val big = RemoteViews(context.packageName, R.layout.notification_freeze_big)
        big.setImageViewBitmap(R.id.iv_app_big, logoBitmap(context, dp(context, 22)))
        big.setTextViewText(R.id.tv_title_big, title)
        big.setTextViewText(R.id.hero_label, "最近解冻 · $nearestLabel")
        big.setCountdown(R.id.chrono_hero, nearest.unfreezeAt)
        big.setTextViewText(R.id.hero_side1, "${TimeUtils.formatHm(nearest.unfreezeAt)} 自动解冻")
        big.setTextViewText(R.id.hero_side2, sourceLabel(nearest.leases.map { it.source }))
        big.setOnClickPendingIntent(R.id.iv_app_big, openApp(context))
        big.setOnClickPendingIntent(R.id.chrono_hero, openApp(context))

        val rowIds = arrayOf(
            intArrayOf(R.id.row1, R.id.ic1, R.id.name1, R.id.bar1, R.id.cd1),
            intArrayOf(R.id.row2, R.id.ic2, R.id.name2, R.id.bar2, R.id.cd2),
            intArrayOf(R.id.row3, R.id.ic3, R.id.name3, R.id.bar3, R.id.cd3)
        )
        for (i in rowIds.indices) {
            val ids = rowIds[i]
            if (i < frozen.size && i < 3) {
                val f = frozen[i]
                big.setViewVisibility(ids[0], View.VISIBLE)
                big.setImageViewBitmap(ids[1], appIconBitmap(context, f.packageName, dp(context, 18)))
                big.setTextViewText(ids[2], AppProtection.appLabel(context, f.packageName))
                val minStart = f.leases.minOfOrNull { it.startAt } ?: Clock.now()
                val total = (f.unfreezeAt - minStart).coerceAtLeast(1L)
                val left = (f.unfreezeAt - Clock.now()).coerceAtLeast(0L)
                val progress = ((left * 100) / total).toInt().coerceIn(0, 100)
                big.setProgressBar(ids[3], 100, progress, false)
                big.setCountdown(ids[4], f.unfreezeAt)
                big.setOnClickPendingIntent(ids[0], openApp(context))
            } else {
                big.setViewVisibility(ids[0], View.GONE)
            }
        }
        big.setOnClickPendingIntent(R.id.rows_container, openApp(context))

        // 操作按钮：仅随时解冻时提供“紧急解冻”，其余门槛只保留打开应用
        if (snap.cycle?.mode == EarlyUnfreezeMode.ANYTIME) {
            big.setViewVisibility(R.id.btn1, View.VISIBLE)
            big.setOnClickPendingIntent(R.id.btn1, openApp(context, emergency = true, requestCode = 12))
            big.setOnClickPendingIntent(R.id.btn2, openApp(context, requestCode = 11))
        } else {
            big.setViewVisibility(R.id.btn1, View.GONE)
            big.setOnClickPendingIntent(R.id.btn2, openApp(context, requestCode = 11))
        }
        big.setOnClickPendingIntent(R.id.actions, openApp(context))

        val n = baseBuilder(context, CH_FREEZE)
            .setCustomContentView(compact)
            .setCustomBigContentView(big)
            .setContentTitle(title)
            .setContentText("最近解冻 $nearestLabel")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openApp(context))
            .setWhen(nearest.unfreezeAt)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .build()
        notify(context, ID_FREEZE, n)
    }

    fun cancelFreeze(context: Context) = cancel(context, ID_FREEZE)

    // ---------------- 最后一分钟提醒（仅通知，无悬浮窗） ----------------
    fun showWarning(context: Context, snap: Snapshot) {
        val warnings = snap.warnings.sortedBy { it.freezeAt }
        if (warnings.isEmpty()) { cancelWarning(context); return }
        val nearest = warnings.first()
        val extraCount = warnings.size - 1
        val isSession = nearest.kind == "SESSION"
        val title = if (isSession) "${nearest.title} · 即将冻结" else "${nearest.title} · 即将开始"
        val planAppCount = nearest.planId?.let { id -> snap.plans.firstOrNull { it.plan.id == id }?.apps?.size } ?: 0
        val line1 = if (isSession) "后自动冻结，届时将无法打开" else "将冻结 $planAppCount 个应用，到时自动冻结"
        val line2Base = if (isSession) "点击选择本次使用时长，或立即冻结" else "计划开始前 1 分钟提醒，不会提前开始"
        val line2 = if (extraCount > 0) "$line2Base · 另有 $extraCount 个提醒" else line2Base
        val iconBmp = if (isSession && nearest.packageName != null)
            appIconBitmap(context, nearest.packageName, dp(context, 26))
        else logoBitmap(context, dp(context, 26))

        val compact = RemoteViews(context.packageName, R.layout.notification_warning_compact)
        compact.setImageViewBitmap(R.id.w_iv, iconBmp)
        compact.setTextViewText(R.id.w_title, title)
        compact.setTextViewText(
            R.id.w_sub,
            when {
                extraCount > 0 -> (if (isSession) "即将自动冻结" else "计划即将开始") + " · 另有 $extraCount 个提醒"
                isSession -> "即将自动冻结，点击查看"
                else -> "计划开始前 1 分钟提醒"
            }
        )
        compact.setCountdown(R.id.w_cd, nearest.freezeAt)
        compact.setOnClickPendingIntent(R.id.w_title, openApp(context))
        compact.setOnClickPendingIntent(R.id.w_sub, openApp(context))
        compact.setOnClickPendingIntent(R.id.w_cd, openApp(context))

        val big = RemoteViews(context.packageName, R.layout.notification_warning_big)
        big.setImageViewBitmap(R.id.w_iv_big, iconBmp)
        big.setTextViewText(R.id.w_title_big, title)
        big.setCountdown(R.id.w_chrono, nearest.freezeAt)
        big.setTextViewText(R.id.w_line1, line1)
        big.setTextViewText(R.id.w_line2, line2)
        if (isSession && nearest.packageName != null) {
            big.setTextViewText(R.id.w_btn1, "立即冻结")
            big.setOnClickPendingIntent(R.id.w_btn1, freezeNowAction(context, nearest.packageName))
        } else {
            big.setTextViewText(R.id.w_btn1, "查看计划")
            big.setOnClickPendingIntent(R.id.w_btn1, openApp(context, tab = "plans", requestCode = 22))
        }
        big.setOnClickPendingIntent(R.id.w_btn2, openApp(context, requestCode = 21))
        val n = baseBuilder(context, CH_FINAL)
            .setCustomContentView(compact)
            .setCustomBigContentView(big)
            .setContentTitle(title)
            .setContentText(line1)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(openApp(context, requestCode = 20))
            .setWhen(nearest.freezeAt)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .build()
        notify(context, ID_FINAL, n)
    }

    fun cancelWarning(context: Context) = cancel(context, ID_FINAL)

    // ---------------- 延迟解冻申请 ----------------
    fun showRequest(context: Context, request: EarlyUnfreezeRequest, nearestUnfreezeAt: Long?) {
        val waiting = request.status == RequestStatus.WAITING
        val title = if (waiting) "提前解冻申请等待中" else "现在可以确认解冻"
        val sub = if (waiting) "就绪后需再次确认才会解冻" else "打开 ReFocus 确认后才解除全部冻结"
        val line1 = if (waiting) "后可确认解冻" else "等待已完成，现在可以确认解冻"
        val line2 = if (waiting) "延迟解冻 · 倒计时结束后需再次确认" else "需在 ReFocus 内确认，不会自动解冻"
        val logo = logoBitmap(context, dp(context, 26))

        val compact = RemoteViews(context.packageName, R.layout.notification_request_compact)
        compact.setImageViewBitmap(R.id.r_iv, logo)
        compact.setTextViewText(R.id.r_title, title)
        compact.setTextViewText(R.id.r_sub, sub)
        if (waiting) compact.setCountdown(R.id.r_cd, request.readyAt) else compact.setViewVisibility(R.id.r_cd, View.GONE)
        compact.setOnClickPendingIntent(R.id.r_title, openApp(context, requestCode = 30))

        val big = RemoteViews(context.packageName, R.layout.notification_request_big)
        big.setImageViewBitmap(R.id.r_iv_big, logo)
        big.setTextViewText(R.id.r_title_big, title)
        big.setTextViewText(R.id.r_line1, line1)
        big.setTextViewText(R.id.r_line2, line2)
        if (waiting) {
            big.setCountdown(R.id.r_chrono, request.readyAt)
            big.setViewVisibility(R.id.r_btn1, View.GONE)
            big.setTextViewText(R.id.r_btn2, "取消申请")
            big.setOnClickPendingIntent(R.id.r_btn2, cancelRequestAction(context))
        } else {
            big.setViewVisibility(R.id.r_chrono, View.GONE)
            big.setViewVisibility(R.id.r_btn1, View.VISIBLE)
            big.setTextViewText(R.id.r_btn1, "立即解冻")
            big.setOnClickPendingIntent(R.id.r_btn1, openApp(context, emergency = true, requestCode = 32))
            big.setTextViewText(R.id.r_btn2, "取消申请")
            big.setOnClickPendingIntent(R.id.r_btn2, cancelRequestAction(context))
        }

        val b = baseBuilder(context, CH_REQUEST)
            .setCustomContentView(compact)
            .setCustomBigContentView(big)
            .setContentTitle(title)
            .setContentText(sub)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openApp(context, requestCode = 30))
        if (waiting) {
            b.setOngoing(true).setSilent(true).setOnlyAlertOnce(true)
                .setWhen(request.readyAt)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        } else {
            b.setOngoing(false).setAutoCancel(true).setDefaults(NotificationCompat.DEFAULT_ALL)
        }
        notify(context, ID_REQUEST, b.build())
    }

    fun cancelRequest(context: Context) = cancel(context, ID_REQUEST)

    // ---------------- 结果 / 告警 / 紧急解冻（统一卡片样式） ----------------
    private fun buildSimple(
        context: Context, title: String, text: String, withButton: Boolean,
        autoCancel: Boolean, ongoing: Boolean, channel: String
    ): Notification {
        val logo = logoBitmap(context, dp(context, 26))
        val compact = RemoteViews(context.packageName, R.layout.notification_simple_compact)
        compact.setImageViewBitmap(R.id.s_iv, logo)
        compact.setTextViewText(R.id.s_title, title)
        compact.setTextViewText(R.id.s_msg, text.replace("\n", " "))
        compact.setOnClickPendingIntent(R.id.s_title, openApp(context, requestCode = 40))

        val big = RemoteViews(context.packageName, R.layout.notification_simple_big)
        big.setImageViewBitmap(R.id.sb_iv, logo)
        big.setTextViewText(R.id.sb_title, title)
        big.setTextViewText(R.id.sb_msg, text)
        if (withButton) {
            big.setViewVisibility(R.id.sb_btn, View.VISIBLE)
            big.setOnClickPendingIntent(R.id.sb_btn, openApp(context, requestCode = 41))
        } else {
            big.setViewVisibility(R.id.sb_btn, View.GONE)
        }
        big.setOnClickPendingIntent(R.id.sb_msg, openApp(context, requestCode = 42))

        return baseBuilder(context, channel)
            .setCustomContentView(compact)
            .setCustomBigContentView(big)
            .setContentTitle(title)
            .setContentText(text.replace("\n", " "))
            .setAutoCancel(autoCancel)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(ongoing)
            .setPriority(if (channel == CH_ALERT || channel == CH_EMERGENCY) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openApp(context, requestCode = 40))
            .build()
    }

    fun showResult(context: Context, title: String, text: String) {
        notify(context, ID_RESULT, buildSimple(context, title, text, false, autoCancel = true, ongoing = false, channel = CH_RESULT))
    }

    fun showEmergency(context: Context, text: String) {
        notify(context, ID_EMERGENCY, buildSimple(context, "已紧急解冻", text, false, autoCancel = true, ongoing = false, channel = CH_EMERGENCY))
    }

    fun showAlert(context: Context, title: String, text: String) {
        notify(context, ID_ALERT, buildSimple(context, title, text, true, autoCancel = false, ongoing = true, channel = CH_ALERT))
    }

    fun cancelAlert(context: Context) = cancel(context, ID_ALERT)
}
