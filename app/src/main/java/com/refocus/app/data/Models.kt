package com.refocus.app.data

enum class PresetKind { USAGE, FREEZE }

data class Preset(
    val id: Long,
    val kind: PresetKind,
    val minutes: Int,
    val sortOrder: Int
)

data class MonitoredApp(val packageName: String, val enabled: Boolean, val addedAt: Long)

data class FreezeList(
    val id: Long,
    val name: String,
    val packages: List<String>,
    val updatedAt: Long
)

enum class RepeatType { ONCE, WEEKLY }

data class Plan(
    val id: Long,
    val name: String,
    val enabled: Boolean,
    val repeatType: RepeatType,
    val onceDate: String?,       // yyyy-MM-dd, ONCE only
    val weekdaysMask: Int,       // bit0=Mon ... bit6=Sun, WEEKLY only
    val startMinute: Int,        // 0..1439
    val endMinute: Int,          // 0..1439; end <= start means next day
    val createdAt: Long,
    val updatedAt: Long
)

enum class OccurrenceStatus { WARNED, ACTIVE, ENDED, ABORTED, SKIPPED, CANCELLED }

data class PlanOccurrence(
    val id: Long,
    val planId: Long,
    val scheduledStart: Long,
    val scheduledEnd: Long,
    val status: OccurrenceStatus,
    val createdAt: Long
)

enum class SessionEndReason { EXPIRED, MANUAL_FREEZE, PLAN_START, BOOT_CLEANUP }

data class UsageSession(
    val id: Long,
    val packageName: String,
    val startedAt: Long,
    val plannedFreezeAt: Long,
    val endedAt: Long?,
    val requestedMinutes: Int,
    val endReason: String?
)

enum class EarlyUnfreezeMode { ANYTIME, DELAY, NEVER }

data class FreezeCycle(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long?,
    val mode: EarlyUnfreezeMode,
    val delayMinutes: Int
)

enum class LeaseSource { MANUAL, TIMED_USAGE, PLAN }

enum class LeaseStatus { PENDING_FREEZE, FROZEN, UNFREEZE_PENDING, ENDED, CANCELLED }

data class Lease(
    val id: Long,
    val packageName: String,
    val source: LeaseSource,
    val sourceRef: String?,
    val batchId: String?,
    val cycleId: Long,
    val startAt: Long,
    val requestedEndAt: Long,
    val unfreezeAt: Long,
    val status: LeaseStatus,
    val attempts: Int,
    val lastError: String?,
    val createdAt: Long,
    val endedAt: Long?
) {
    val active: Boolean
        get() = status == LeaseStatus.PENDING_FREEZE || status == LeaseStatus.FROZEN || status == LeaseStatus.UNFREEZE_PENDING
}

enum class RequestStatus { WAITING, READY, COMPLETED, CANCELLED, INVALIDATED }

data class EarlyUnfreezeRequest(
    val id: Long,
    val cycleId: Long,
    val requestedAt: Long,
    val readyAt: Long,
    val status: RequestStatus,
    val completedAt: Long?
)

data class FreezeRecord(
    val id: Long,
    val leaseId: Long,
    val cycleId: Long,
    val packageName: String,
    val source: LeaseSource,
    val freezeAt: Long,
    val requestedUnfreezeAt: Long,
    val actualUnfreezeAt: Long?,
    val extendedByPlan: Boolean,
    val earlyRelease: Boolean,
    val releaseRequestId: Long?
)

enum class BackendPref { AUTO, ROOT, SHIZUKU }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val earlyUnfreezeMode: EarlyUnfreezeMode = EarlyUnfreezeMode.ANYTIME,
    val delayMinutes: Int = 1,
    val prelockOnWarning: Boolean = true,
    val unfreezeNotify: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val backendPref: BackendPref = BackendPref.AUTO,
    val onboardingDone: Boolean = false,
    val freezeConfirmShown: Boolean = false,
    /** 最近一次选择的使用时长（分钟），下次打开受管应用默认选中它；不再有“默认项”概念 */
    val lastUsageMinutes: Int = 15,
    /** 最近一次选择的冻结时长（分钟），手动冻结与限时到期冻结都沿用它 */
    val lastFreezeMinutes: Int = 20,
    /** 最近一次套用的手动冻结名单 ID（0 表示没有） */
    val lastFreezeListId: Long = 0L
)

enum class LockKind { NONE, WARN_PRELOCK, ACTIVE }

data class FrozenAppUi(
    val packageName: String,
    val unfreezeAt: Long,
    val leases: List<Lease>
)

data class PlanUi(
    val plan: Plan,
    val apps: List<String>,
    val nextStartAt: Long?,
    val nextEndAt: Long?,
    val running: PlanOccurrence?,
    val warned: PlanOccurrence?
)

data class WarningUi(
    val kind: String,            // SESSION | PLAN
    val refId: Long,
    val title: String,           // app label or plan name
    val subtitle: String,
    val freezeAt: Long,
    val packageName: String? = null,
    val planId: Long? = null
)

data class PermissionsState(
    val notification: Boolean,
    val overlay: Boolean,
    val accessibility: Boolean,
    val exactAlarm: Boolean,
    val batteryOk: Boolean
) {
    val coreCount: Int
        get() = listOf(notification, overlay, accessibility, exactAlarm).count { it }
}

data class Snapshot(
    val loaded: Boolean = false,
    val backendName: String? = null,
    val backendReady: Boolean = false,
    val backendPref: BackendPref = BackendPref.AUTO,
    val permissions: PermissionsState = PermissionsState(false, false, false, false, false),
    val monitored: List<String> = emptyList(),
    val monitoredEnabled: List<String> = emptyList(),
    val presetsUsage: List<Preset> = emptyList(),
    val presetsFreeze: List<Preset> = emptyList(),
    val freezeLists: List<FreezeList> = emptyList(),
    val plans: List<PlanUi> = emptyList(),
    val sessions: List<UsageSession> = emptyList(),
    val activeSessions: List<UsageSession> = emptyList(),
    val frozenApps: List<FrozenAppUi> = emptyList(),
    val activeLeases: List<Lease> = emptyList(),
    val warnings: List<WarningUi> = emptyList(),
    val cycle: FreezeCycle? = null,
    val request: EarlyUnfreezeRequest? = null,
    val records: List<FreezeRecord> = emptyList(),
    val occurrences: List<PlanOccurrence> = emptyList(),
    val allPlans: List<Plan> = emptyList(),
    val settings: AppSettings = AppSettings(),
    val lockKind: LockKind = LockKind.NONE,
    val lockReason: String? = null,
    val accessibilityEnabled: Boolean = false,
    val rootAvailable: Boolean = false,
    val shizukuAvailable: Boolean = false,
    val shizukuAuthorized: Boolean = false
) {
    val locked: Boolean get() = lockKind != LockKind.NONE
    val hasFreeze: Boolean get() = frozenApps.isNotEmpty() || activeLeases.isNotEmpty()

    /** 当前应选中的使用时长：最近一次选择仍在预设里就用它，否则退回第一个预设 */
    fun resolvedUsageMinutes(): Int =
        presetsUsage.firstOrNull { it.minutes == settings.lastUsageMinutes }?.minutes
            ?: presetsUsage.firstOrNull()?.minutes ?: 15

    /** 当前应选中的冻结时长：最近一次选择仍在预设里就用它，否则退回第一个预设 */
    fun resolvedFreezeMinutes(): Int =
        presetsFreeze.firstOrNull { it.minutes == settings.lastFreezeMinutes }?.minutes
            ?: presetsFreeze.firstOrNull()?.minutes ?: 20
}
