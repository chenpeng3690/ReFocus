package com.refocus.app.core

import com.refocus.app.data.Plan
import com.refocus.app.data.RepeatType
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

object TimeUtils {

    fun zone(): ZoneId = ZoneId.systemDefault()

    fun startOfDay(millis: Long): Long {
        val d = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()
        return d.atStartOfDay(zone()).toInstant().toEpochMilli()
    }

    fun dayKey(millis: Long): String {
        val d = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()
        return d.toString()
    }

    fun formatHm(millis: Long): String {
        val t = Instant.ofEpochMilli(millis).atZone(zone())
        return String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
    }

    /** 剩余时间：<1 小时显示 MM:SS，否则 H:MM:SS */
    fun formatCountdown(remainingMs: Long): String {
        val total = (remainingMs.coerceAtLeast(0L) + 999) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatMinutes(totalMinutes: Long): String {
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    fun formatDurationFromMs(ms: Long): String = formatMinutes((ms.coerceAtLeast(0L) + 30_000) / 60_000)

    fun formatDateWithWeekday(millis: Long): String {
        val d = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()
        val w = when (d.dayOfWeek) {
            DayOfWeek.MONDAY -> "周一"
            DayOfWeek.TUESDAY -> "周二"
            DayOfWeek.WEDNESDAY -> "周三"
            DayOfWeek.THURSDAY -> "周四"
            DayOfWeek.FRIDAY -> "周五"
            DayOfWeek.SATURDAY -> "周六"
            DayOfWeek.SUNDAY -> "周日"
        }
        return "${d.monthValue}月${d.dayOfMonth}日 $w"
    }

    fun formatMd(millis: Long): String {
        val d = Instant.ofEpochMilli(millis).atZone(zone()).toLocalDate()
        return "${d.monthValue}月${d.dayOfMonth}日"
    }

    fun formatTimeRange(startMinute: Int, endMinute: Int): String {
        val s = String.format(Locale.US, "%02d:%02d", startMinute / 60, startMinute % 60)
        val e = String.format(Locale.US, "%02d:%02d", endMinute / 60, endMinute % 60)
        return "$s–$e"
    }

    fun weekdayShort(day: DayOfWeek): String = when (day) {
        DayOfWeek.MONDAY -> "一"
        DayOfWeek.TUESDAY -> "二"
        DayOfWeek.WEDNESDAY -> "三"
        DayOfWeek.THURSDAY -> "四"
        DayOfWeek.FRIDAY -> "五"
        DayOfWeek.SATURDAY -> "六"
        DayOfWeek.SUNDAY -> "日"
    }

    fun weekdayShort(date: LocalDate): String = weekdayShort(date.dayOfWeek)

    fun planDays(plan: Plan): List<DayOfWeek> =
        DayOfWeek.values().filter { plan.weekdaysMask and (1 shl (it.value - 1)) != 0 }

    fun planScheduleText(plan: Plan): String {
        val range = formatTimeRange(plan.startMinute, plan.endMinute)
        val cross = if (plan.endMinute <= plan.startMinute) "（次日）" else ""
        return when (plan.repeatType) {
            RepeatType.ONCE -> "单次 · ${plan.onceDate ?: "-"} $range"
            RepeatType.WEEKLY -> {
                val days = planDays(plan)
                val dayText = when {
                    days.isEmpty() -> "每周"
                    days.size == 7 -> "每天"
                    days == listOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY) -> "每周一至周五"
                    else -> "每周" + days.joinToString("、") { weekdayShort(it) }
                }
                "$dayText $range$cross"
            }
        }
    }

    fun formatMinuteOfDay(minute: Int): String =
        String.format(Locale.US, "%02d:%02d", minute / 60, minute % 60)

    private fun startMillis(date: LocalDate, minuteOfDay: Int): Long =
        date.atTime(LocalTime.of(minuteOfDay / 60, minuteOfDay % 60))
            .atZone(zone()).toInstant().toEpochMilli()

    private fun planDayMatches(plan: Plan, date: LocalDate): Boolean {
        return when (plan.repeatType) {
            RepeatType.ONCE -> plan.onceDate == date.toString()
            RepeatType.WEEKLY -> plan.weekdaysMask and (1 shl (date.dayOfWeek.value - 1)) != 0
        }
    }

    private fun endMillis(plan: Plan, start: Long): Long {
        val endMin = plan.endMinute
        if (endMin > plan.startMinute) {
            val d = Instant.ofEpochMilli(start).atZone(zone()).toLocalDate()
            return startMillis(d, endMin)
        }
        val d = Instant.ofEpochMilli(start).atZone(zone()).toLocalDate().plusDays(1)
        return startMillis(d, endMin)
    }

    /** 下一次发生（严格晚于 after）的开始时间 */
    fun nextStart(plan: Plan, after: Long): Long? {
        if (plan.startMinute == plan.endMinute) return null
        val today = Instant.ofEpochMilli(after).atZone(zone()).toLocalDate()
        return when (plan.repeatType) {
            RepeatType.ONCE -> {
                val d = plan.onceDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
                val s = startMillis(d, plan.startMinute)
                if (s > after) s else null
            }
            RepeatType.WEEKLY -> {
                if (plan.weekdaysMask == 0) return null
                for (i in 0..8) {
                    val d = today.plusDays(i.toLong())
                    if (!planDayMatches(plan, d)) continue
                    val s = startMillis(d, plan.startMinute)
                    if (s > after) return s
                }
                null
            }
        }
    }

    /** 当前时刻所处的计划时段（start <= now < end），否则 null */
    fun currentWindow(plan: Plan, now: Long): Pair<Long, Long>? {
        if (plan.startMinute == plan.endMinute) return null
        val today = Instant.ofEpochMilli(now).atZone(zone()).toLocalDate()
        for (offset in longArrayOf(-1L, 0L, 1L)) {
            val d = today.plusDays(offset)
            if (!planDayMatches(plan, d)) continue
            val s = startMillis(d, plan.startMinute)
            val e = endMillis(plan, s)
            if (now in s until e) return s to e
        }
        return null
    }

    /** 该发生对应的结束时间 */
    fun occurrenceEnd(plan: Plan, start: Long): Long = endMillis(plan, start)

    fun formatRecordTime(millis: Long): String {
        val t = Instant.ofEpochMilli(millis).atZone(zone())
        return String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
    }

    fun millisOf(date: LocalDate, hour: Int, minute: Int): Long =
        LocalDateTime.of(date, LocalTime.of(hour, minute)).atZone(zone()).toInstant().toEpochMilli()
}

/** 单调前进的“挂钟”时间源：进程存活期间即使系统时间被修改也不跳变，用于会话与租约倒计时。 */
object Clock {
    private val anchorElapsed = android.os.SystemClock.elapsedRealtime()
    private val anchorWall = System.currentTimeMillis()

    fun now(): Long = anchorWall + (android.os.SystemClock.elapsedRealtime() - anchorElapsed)
}
