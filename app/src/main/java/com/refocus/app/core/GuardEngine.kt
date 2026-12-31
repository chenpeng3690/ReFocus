package com.refocus.app.core

import android.content.Context
import android.content.Intent
import com.refocus.app.data.EarlyUnfreezeMode
import com.refocus.app.data.EarlyUnfreezeRequest
import com.refocus.app.data.FreezeCycle
import com.refocus.app.data.FreezeRecord
import com.refocus.app.data.FrozenAppUi
import com.refocus.app.data.GuardStore
import com.refocus.app.data.Lease
import com.refocus.app.data.LeaseSource
import com.refocus.app.data.LeaseStatus
import com.refocus.app.data.LockKind
import com.refocus.app.data.OccurrenceStatus
import com.refocus.app.data.Plan
import com.refocus.app.data.PlanOccurrence
import com.refocus.app.data.PlanUi
import com.refocus.app.data.Preset
import com.refocus.app.data.PresetKind
import com.refocus.app.data.RepeatType
import com.refocus.app.data.RequestStatus
import com.refocus.app.data.SessionEndReason
import com.refocus.app.data.SettingsStore
import com.refocus.app.data.Snapshot
import com.refocus.app.data.UsageSession
import com.refocus.app.data.WarningUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object GuardEngine {

    private lateinit var app: Context
    private lateinit var store: GuardStore
    private lateinit var prefs: SettingsStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(Snapshot())
    val state: StateFlow<Snapshot> = _state
    @Volatile private var lastSnapshot = Snapshot()
    @Volatile private var initialized = false

    private var backendKind = FreezeBackend.Kind.NONE
    private var rootOk = false
    private var shizukuRunning = false
    private var shizukuAuthorized = false
    private var backendCheckedAt = 0L
    private var lastWarningKey: String? = null
    private var lastFreezeKey: String? = null
    private var lastSessionKey: String? = null
    private var lastRequestKey: String? = null

    fun snapshot(): Snapshot = lastSnapshot

    fun init(context: Context) {
        if (initialized) return
        app = context.applicationContext
        store = GuardStore(app)
        prefs = SettingsStore(app)
        initialized = true
        NotificationHelper.init(app)
        OverlayController.init(app)
        OverlayController.host = object : PickerHost {
            override fun usagePresets(): List<Preset> = store.usagePresets()

            override fun onStartSession(packageName: String, minutes: Int) {
                scope.launch { startSessionNow(packageName, minutes) }
            }

            override fun onLeaveApp() {
                OverlayController.hidePicker()
                RefocusAccessibilityService.goHome()
            }

            override fun addOrSelectPreset(minutes: Int): Int? {
                if (minutes !in 1..480) return null
                val existing = store.usagePresets().firstOrNull { it.minutes == minutes }
                if (existing == null) store.addPreset(PresetKind.USAGE, minutes)
                scope.launch { withLock { publishLocked() } }
                return minutes
            }

            override fun updatePresetMinutes(preset: Preset, minutes: Int): Boolean {
                val range = if (preset.kind == PresetKind.USAGE) 1..480 else 1..1440
                if (minutes !in range) return false
                if (store.getPresets(preset.kind).any { it.id != preset.id && it.minutes == minutes }) return false
                val old = preset.minutes
                store.updatePresetMinutes(preset.id, minutes)
                if (preset.kind == PresetKind.USAGE && prefs.read().lastUsageMinutes == old) prefs.setLastUsageMinutes(minutes)
                if (preset.kind == PresetKind.FREEZE && prefs.read().lastFreezeMinutes == old) prefs.setLastFreezeMinutes(minutes)
                scope.launch { withLock { publishLocked() } }
                return true
            }

            override fun deletePreset(preset: Preset): Boolean {
                val ok = store.deletePreset(preset.id)
                if (ok && preset.kind == PresetKind.USAGE && prefs.read().lastUsageMinutes == preset.minutes) {
                    store.usagePresets().firstOrNull()?.let { prefs.setLastUsageMinutes(it.minutes) }
                }
                if (ok && preset.kind == PresetKind.FREEZE && prefs.read().lastFreezeMinutes == preset.minutes) {
                    store.freezePresets().firstOrNull()?.let { prefs.setLastFreezeMinutes(it.minutes) }
                }
                scope.launch { withLock { publishLocked() } }
                return ok
            }

            override fun lastUsageMinutes(): Int = prefs.read().lastUsageMinutes

            override fun onUsageMinutesSelected(minutes: Int) {
                if (store.usagePresets().none { it.minutes == minutes }) return
                prefs.setLastUsageMinutes(minutes)
                scope.launch { withLock { publishLocked() } }
            }
        }
        scope.launch {
            withLock {
                refreshBackendInfoLocked(true)
                reconcileBackendLocked()
                sweepLocked()
                publishLocked()
            }
        }
    }

    private suspend fun <T> withLock(block: suspend () -> T): T = mutex.withLock { block() }

    // ======================= backend =======================
    private suspend fun refreshBackendInfoLocked(force: Boolean) {
        if (!force && System.currentTimeMillis() - backendCheckedAt < 2500) return
        val d = FreezeBackend.detect(app)
        backendKind = d.kind
        rootOk = d.rootAvailable
        shizukuRunning = d.shizukuAvailable
        shizukuAuthorized = d.shizukuAuthorized
        backendCheckedAt = System.currentTimeMillis()
    }

    private suspend fun ensureBackendLocked(): FreezeBackend.Kind {
        refreshBackendInfoLocked(false)
        if (backendKind == FreezeBackend.Kind.NONE) refreshBackendInfoLocked(true)
        return backendKind
    }

    /** 当前冻结时长：最近一次选择的冻结时长仍在预设中就用它，否则退回第一个预设 */
    private fun resolveFreezeMinutesLocked(): Int {
        val last = prefs.read().lastFreezeMinutes
        val presets = store.freezePresets()
        return presets.firstOrNull { it.minutes == last }?.minutes ?: presets.firstOrNull()?.minutes ?: 20
    }

    private suspend fun reconcileBackendLocked() {
        refreshBackendInfoLocked(true)
        val kind = backendKind
        if (kind == FreezeBackend.Kind.NONE) {
            val pending = store.getActiveLeases().filter { it.status == LeaseStatus.PENDING_FREEZE || it.status == LeaseStatus.UNFREEZE_PENDING }
            if (pending.isNotEmpty()) {
                NotificationHelper.showAlert(app, "冻结后端不可用", "请授权 Root 或启动并授权 Shizuku，恢复后会自动重试。")
            }
            return
        }
        val now = Clock.now()
        val actual = store.getAllActualFrozen()
        val active = store.getActiveLeases()
        val pkgs = (actual + active.map { it.packageName }).toSet()
        for (pkg in pkgs) {
            if (!AppProtection.isInstalled(app, pkg)) {
                // 已卸载：清理
                for (l in store.getActiveLeasesForPackage(pkg)) store.updateLeaseStatus(l.id, LeaseStatus.CANCELLED, endedAt = now, lastError = "应用已卸载")
                store.setActualFrozen(pkg, false, now, "应用已卸载")
                store.settleRecordsForPackage(pkg, now)
                continue
            }
            val isDisabled = FreezeBackend.isSuspended(kind, pkg) ?: continue
            val leases = store.getActiveLeasesForPackage(pkg)
            val wasActual = store.getActualFrozen(pkg)
            when {
                leases.isNotEmpty() && isDisabled -> {
                    if (!wasActual) {
                        store.setActualFrozen(pkg, true, now)
                        for (l in leases) if (l.status == LeaseStatus.PENDING_FREEZE) {
                            store.updateLeaseStatus(l.id, LeaseStatus.FROZEN)
                            store.insertFreezeRecord(l.id, l.cycleId, pkg, l.source, now, l.requestedEndAt)
                        }
                    }
                }
                leases.isNotEmpty() && !isDisabled -> {
                    if (leases.any { it.status == LeaseStatus.FROZEN || it.status == LeaseStatus.UNFREEZE_PENDING } || wasActual) {
                        // 用户手动启用了被冻结应用：租约仍有效，重新冻结
                        val res = FreezeBackend.freeze(app, kind, pkg)
                        if (res is FreezeBackend.Result.Ok) {
                            store.setActualFrozen(pkg, true, now)
                            for (l in leases) if (l.status == LeaseStatus.PENDING_FREEZE) {
                                store.updateLeaseStatus(l.id, LeaseStatus.FROZEN)
                                store.insertFreezeRecord(l.id, l.cycleId, pkg, l.source, now, l.requestedEndAt)
                            }
                        } else {
                            for (l in leases) if (l.status == LeaseStatus.PENDING_FREEZE || l.status == LeaseStatus.FROZEN) {
                                store.updateLeaseAttempt(l.id, l.attempts + 1, (res as FreezeBackend.Result.Fail).reason)
                            }
                        }
                    }
                }
                leases.isEmpty() && isDisabled && wasActual -> {
                    val res = FreezeBackend.unfreeze(app, kind, pkg)
                    if (res is FreezeBackend.Result.Ok) {
                        store.setActualFrozen(pkg, false, now)
                        store.settleRecordsForPackage(pkg, now)
                    }
                }
                leases.isEmpty() && wasActual -> {
                    store.setActualFrozen(pkg, false, now)
                    store.settleRecordsForPackage(pkg, now)
                }
            }
        }
        // 若已无待处理失败则消除告警
        val pendingFail = store.getActiveLeases().any {
            (it.status == LeaseStatus.PENDING_FREEZE || it.status == LeaseStatus.UNFREEZE_PENDING) && it.attempts > 0
        }
        if (!pendingFail) NotificationHelper.cancelAlert(app)
    }

    // ======================= core state helpers =======================
    private fun ensureCycleLocked(now: Long): FreezeCycle {
        store.getOpenCycle()?.let { return it }
        val s = prefs.read()
        val id = store.insertCycle(now, s.earlyUnfreezeMode, s.delayMinutes)
        return store.getCycle(id)!!
    }

    private fun createLeaseLocked(
        pkg: String, source: LeaseSource, sourceRef: String?, batchId: String?,
        startAt: Long, requestedEndAt: Long, unfreezeAt: Long, now: Long
    ): Long {
        val cycle = ensureCycleLocked(now)
        return store.insertLease(pkg, source, sourceRef, batchId, cycle.id, startAt, requestedEndAt, unfreezeAt, LeaseStatus.PENDING_FREEZE, now)
    }

    /** 尝试冻结一条待冻结租约；成功返回 true */
    private suspend fun attemptFreezeLeaseLocked(lease: Lease, now: Long): Boolean {
        val cur = store.getLease(lease.id) ?: return false
        if (cur.status != LeaseStatus.PENDING_FREEZE) return cur.status == LeaseStatus.FROZEN
        if (now >= cur.unfreezeAt) {
            store.updateLeaseStatus(cur.id, LeaseStatus.CANCELLED, endedAt = now, lastError = "到期前未冻结")
            return false
        }
        val pkg = cur.packageName
        if (!AppProtection.isInstalled(app, pkg)) {
            store.updateLeaseStatus(cur.id, LeaseStatus.CANCELLED, endedAt = now, lastError = "应用已卸载")
            return false
        }
        val kind = ensureBackendLocked()
        if (kind == FreezeBackend.Kind.NONE) {
            store.updateLeaseAttempt(cur.id, cur.attempts + 1, "后端不可用")
            return false
        }
        val wasActual = store.getActualFrozen(pkg)
        val otherLeases = store.getActiveLeasesForPackage(pkg).filter { it.id != cur.id }
        if (!wasActual && otherLeases.isEmpty()) {
            if (FreezeBackend.isSuspended(kind, pkg) == true) {
                store.updateLeaseStatus(cur.id, LeaseStatus.CANCELLED, endedAt = now, lastError = "已被其他方式暂停")
                return false
            }
        }
        val res = FreezeBackend.freeze(app, kind, pkg)
        if (res is FreezeBackend.Result.Ok) {
            store.updateLeaseStatus(cur.id, LeaseStatus.FROZEN)
            store.setActualFrozen(pkg, true, now)
            store.insertFreezeRecord(cur.id, cur.cycleId, pkg, cur.source, now, cur.requestedEndAt)
            return true
        } else {
            store.updateLeaseAttempt(cur.id, cur.attempts + 1, (res as FreezeBackend.Result.Fail).reason)
            return false
        }
    }

    /** 解冻一个应用并结束它的全部活动租约；成功后 actual_frozen=0 并结算记录 */
    private suspend fun unfreezePackageLocked(pkg: String, now: Long, notifyResult: Boolean = true): Boolean {
        // 未冻结成功的待处理租约直接取消
        for (l in store.getActiveLeasesForPackage(pkg)) {
            if (l.status == LeaseStatus.PENDING_FREEZE) {
                store.updateLeaseStatus(l.id, LeaseStatus.CANCELLED, endedAt = now, lastError = "已取消")
            }
        }
        val remaining = store.getActiveLeasesForPackage(pkg)
        if (!store.getActualFrozen(pkg)) {
            for (l in remaining) store.updateLeaseStatus(l.id, LeaseStatus.ENDED, endedAt = now)
            store.settleRecordsForPackage(pkg, now)
            return true
        }
        if (remaining.isEmpty()) {
            store.setActualFrozen(pkg, false, now)
            store.settleRecordsForPackage(pkg, now)
            return true
        }
        for (l in remaining) if (l.status == LeaseStatus.FROZEN) store.updateLeaseStatus(l.id, LeaseStatus.UNFREEZE_PENDING)
        val kind = ensureBackendLocked()
        if (kind == FreezeBackend.Kind.NONE) {
            for (l in store.getActiveLeasesForPackage(pkg)) store.updateLeaseAttempt(l.id, l.attempts + 1, "后端不可用")
            return false
        }
        val res = FreezeBackend.unfreeze(app, kind, pkg)
        if (res is FreezeBackend.Result.Ok) {
            for (l in store.getActiveLeasesForPackage(pkg)) store.updateLeaseStatus(l.id, LeaseStatus.ENDED, endedAt = now)
            store.setActualFrozen(pkg, false, now)
            store.settleRecordsForPackage(pkg, now)
            if (notifyResult && prefs.read().unfreezeNotify) {
                runCatching { NotificationHelper.showResult(app, "已解冻", "${AppProtection.appLabel(app, pkg)} 已恢复使用") }
            }
            return true
        } else {
            val reason = (res as FreezeBackend.Result.Fail).reason
            for (l in store.getActiveLeasesForPackage(pkg)) store.updateLeaseAttempt(l.id, l.attempts + 1, reason)
            return false
        }
    }

    /** 租约到期处理：有后续租约→仅结束本租约；否则解冻 */
    private suspend fun expireLeaseLocked(lease: Lease, now: Long) {
        val cur = store.getLease(lease.id) ?: return
        if (!cur.active) return
        val pkg = cur.packageName
        when (cur.status) {
            LeaseStatus.PENDING_FREEZE -> {
                store.updateLeaseStatus(cur.id, LeaseStatus.CANCELLED, endedAt = now, lastError = "到期前未冻结")
            }
            LeaseStatus.UNFREEZE_PENDING -> {
                unfreezePackageLocked(pkg, now)
            }
            LeaseStatus.FROZEN -> {
                val otherFuture = store.getActiveLeasesForPackage(pkg).any { it.id != cur.id && it.unfreezeAt > now }
                if (otherFuture) {
                    store.updateLeaseStatus(cur.id, LeaseStatus.ENDED, endedAt = now)
                } else {
                    store.updateLeaseStatus(cur.id, LeaseStatus.UNFREEZE_PENDING)
                    unfreezePackageLocked(pkg, now)
                }
            }
            else -> Unit
        }
    }

    private fun cleanupCycleIfIdleLocked(now: Long) {
        if (store.getActiveLeases().isNotEmpty()) return
        val cycle = store.getOpenCycle() ?: return
        val req = store.getOpenRequest(cycle.id)
        if (req != null) store.updateRequestStatus(req.id, RequestStatus.INVALIDATED)
        store.closeCycle(cycle.id, now)
    }

    // ======================= plan occurrence =======================
    private suspend fun startOccurrenceLocked(occ: PlanOccurrence, plan: Plan) {
        val cur = store.getOccurrence(occ.id) ?: return
        if (cur.status != OccurrenceStatus.WARNED && cur.status != OccurrenceStatus.ACTIVE) return
        if (cur.status == OccurrenceStatus.WARNED) store.updateOccurrenceStatus(cur.id, OccurrenceStatus.ACTIVE)
        val now = Clock.now()
        val apps = store.getPlanApps(plan.id)
        if (OverlayController.pickerShowing() && OverlayController.pickerPackage() in apps) {
            OverlayController.hidePicker()
        }
        val batch = UUID.randomUUID().toString()
        var created = 0
        var frozenOk = 0
        for (pkg in apps) {
            if (AppProtection.isHardProtected(app, pkg) || !AppProtection.isInstalled(app, pkg)) continue
            store.getActiveSessionForPackage(pkg)?.let { store.endSession(it.id, now, SessionEndReason.PLAN_START) }
            val already = store.getLeasesForOccurrence(cur.id).any { it.packageName == pkg && it.active }
            if (already) continue
            val leaseId = createLeaseLocked(
                pkg, LeaseSource.PLAN, cur.id.toString(), batch,
                startAt = cur.scheduledStart, requestedEndAt = cur.scheduledEnd, unfreezeAt = cur.scheduledEnd, now = now
            )
            created++
            val lease = store.getLease(leaseId) ?: continue
            if (attemptFreezeLeaseLocked(lease, now)) frozenOk++
        }
        if (created > 0 || apps.isNotEmpty()) {
            runCatching {
                NotificationHelper.showResult(app, "计划已开始", "${plan.name} · 已冻结 $frozenOk 个应用")
            }
        }
    }

    private suspend fun endOccurrenceLocked(occ: PlanOccurrence, plan: Plan?) {
        val cur = store.getOccurrence(occ.id) ?: return
        if (cur.status != OccurrenceStatus.ACTIVE && cur.status != OccurrenceStatus.WARNED) return
        store.updateOccurrenceStatus(cur.id, OccurrenceStatus.ENDED)
        val now = Clock.now()
        val leases = store.getLeasesForOccurrence(cur.id).filter { it.active }
        var unfrozen = 0
        for (l in leases) {
            expireLeaseLocked(l, now)
        }
        // 统计实际已解冻
        val pkgs = leases.map { it.packageName }.distinct()
        for (p in pkgs) if (!store.getActualFrozen(p) && store.getActiveLeasesForPackage(p).isEmpty()) unfrozen++
        runCatching {
            NotificationHelper.showResult(app, "计划已结束", "${plan?.name ?: "计划"} · 已解冻 $unfrozen 个应用")
        }
        if (plan?.repeatType == RepeatType.ONCE) {
            runCatching { store.setPlanEnabled(plan.id, false, System.currentTimeMillis()) }
        }
    }

    // ======================= sweep（按时间推进状态） =======================
    private suspend fun sweepLocked() {
        val now = Clock.now()
        val wallNow = System.currentTimeMillis()

        // 1. 计划发生：推进 WARNED/ACTIVE，补执行当前窗口，创建即将到来的预警
        val plans = store.getPlans().associateBy { it.id }
        for (occ in store.getOccurrences()) {
            val plan = plans[occ.planId]
            if (plan == null) {
                if (occ.status == OccurrenceStatus.WARNED || occ.status == OccurrenceStatus.ACTIVE) store.updateOccurrenceStatus(occ.id, OccurrenceStatus.ABORTED)
                continue
            }
            when (occ.status) {
                OccurrenceStatus.WARNED -> {
                    if (!plan.enabled && !prefs.read().prelockOnWarning) {
                        store.updateOccurrenceStatus(occ.id, OccurrenceStatus.CANCELLED)
                    } else if (wallNow >= occ.scheduledEnd) {
                        store.updateOccurrenceStatus(occ.id, OccurrenceStatus.SKIPPED)
                    } else if (wallNow >= occ.scheduledStart) {
                        startOccurrenceLocked(occ, plan)
                    }
                }
                OccurrenceStatus.ACTIVE -> {
                    if (wallNow >= occ.scheduledEnd) endOccurrenceLocked(occ, plan)
                }
                else -> Unit
            }
        }
        for (plan in plans.values) {
            if (!plan.enabled) continue
            val curWindow = TimeUtils.currentWindow(plan, wallNow)
            if (curWindow != null) {
                val (start, end) = curWindow
                val occ = store.findOccurrence(plan.id, start)
                if (occ == null) {
                    val id = store.insertOccurrence(plan.id, start, end, OccurrenceStatus.ACTIVE, wallNow)
                    store.getOccurrence(id)?.let { startOccurrenceLocked(it, plan) }
                } else if (occ.status == OccurrenceStatus.WARNED && wallNow >= occ.scheduledStart) {
                    startOccurrenceLocked(occ, plan)
                }
            } else {
                val next = TimeUtils.nextStart(plan, wallNow) ?: continue
                if (next - wallNow in 0..60_000) {
                    if (store.findOccurrence(plan.id, next) == null) {
                        store.insertOccurrence(plan.id, next, TimeUtils.occurrenceEnd(plan, next), OccurrenceStatus.WARNED, wallNow)
                    }
                }
            }
        }

        // 2. 使用会话到期 → 限时冻结租约
        for (s in store.getActiveSessions().sortedBy { it.plannedFreezeAt }) {
            if (s.plannedFreezeAt > now) continue
            val current = store.getSession(s.id) ?: continue
            if (current.endedAt != null) continue
            val planActive = store.getActiveLeasesForPackage(current.packageName).any { it.source == LeaseSource.PLAN && it.status != LeaseStatus.PENDING_FREEZE }
            if (planActive) {
                store.endSession(current.id, now, SessionEndReason.PLAN_START)
                continue
            }
            store.endSession(current.id, now, SessionEndReason.EXPIRED)
            val freezeMin = resolveFreezeMinutesLocked()
            val endAt = now + freezeMin * 60_000L
            val leaseId = createLeaseLocked(current.packageName, LeaseSource.TIMED_USAGE, current.id.toString(), null, now, endAt, endAt, now)
            val lease = store.getLease(leaseId) ?: continue
            val ok = attemptFreezeLeaseLocked(lease, now)
            if (ok) {
                val s2 = now + freezeMin * 60_000L
                runCatching { NotificationHelper.showResult(app, "使用时间到", "${AppProtection.appLabel(app, current.packageName)} 已冻结，${TimeUtils.formatHm(s2)} 自动解冻") }
            }
        }

        // 3. 租约到期
        for (l in store.getActiveLeases().sortedBy { it.unfreezeAt }) {
            val cur = store.getLease(l.id) ?: continue
            if (!cur.active) continue
            if (cur.unfreezeAt <= now) expireLeaseLocked(cur, now)
        }

        // 4. 重试待处理失败项
        retryPendingLocked(now)

        // 5. 解冻申请就绪
        val cycle = store.getOpenCycle()
        if (cycle != null) {
            val req = store.getOpenRequest(cycle.id)
            if (req != null && req.status == RequestStatus.WAITING && now >= req.readyAt) {
                store.updateRequestStatus(req.id, RequestStatus.READY)
            }
        }

        // 6. 周期空闲关闭
        cleanupCycleIfIdleLocked(now)
    }

    private suspend fun retryPendingLocked(now: Long) {
        val pending = store.getActiveLeases().filter {
            it.status == LeaseStatus.PENDING_FREEZE || it.status == LeaseStatus.UNFREEZE_PENDING
        }
        for (l in pending) {
            if (l.attempts == 0) continue // 首次失败后会累加 attempts，进入重试
            if (l.status == LeaseStatus.PENDING_FREEZE) {
                attemptFreezeLeaseLocked(l, now)
            } else {
                unfreezePackageLocked(l.packageName, now)
            }
        }
    }

    // ======================= snapshot & publish =======================
    private suspend fun publishLocked() {
        refreshBackendInfoLocked(false)
        val now = Clock.now()
        val wallNow = System.currentTimeMillis()
        val settings = prefs.read()
        val activeLeases = store.getActiveLeases()
        val activeSessions = store.getActiveSessions()
        val occurrences = store.getOccurrences()
        val plans = store.getPlans()
        val cycle = store.getOpenCycle()
        val request = cycle?.let { store.getOpenRequest(it.id) }

        val frozenApps = activeLeases.groupBy { it.packageName }.map { (pkg, leases) ->
            FrozenAppUi(pkg, leases.maxOf { it.unfreezeAt }, leases.sortedBy { it.unfreezeAt })
        }.sortedBy { it.unfreezeAt }

        val planUis = plans.map { plan ->
            val list = occurrences.filter { it.planId == plan.id }
            val running = list.firstOrNull { it.status == OccurrenceStatus.ACTIVE }
            val warned = list.firstOrNull { it.status == OccurrenceStatus.WARNED }
            val next = if (plan.enabled) TimeUtils.nextStart(plan, wallNow) else null
            PlanUi(
                plan = plan,
                apps = store.getPlanApps(plan.id),
                nextStartAt = next,
                nextEndAt = next?.let { TimeUtils.occurrenceEnd(plan, it) },
                running = running,
                warned = warned
            )
        }.sortedWith(compareBy({ it.running == null }, { it.nextStartAt ?: Long.MAX_VALUE }))

        val warnings = ArrayList<WarningUi>()
        for (s in activeSessions) {
            if (s.plannedFreezeAt > now && s.plannedFreezeAt - now <= 60_000) {
                warnings += WarningUi(
                    kind = "SESSION", refId = s.id,
                    title = AppProtection.appLabel(app, s.packageName),
                    subtitle = "本次可用至 ${TimeUtils.formatHm(s.plannedFreezeAt)}",
                    freezeAt = s.plannedFreezeAt, packageName = s.packageName
                )
            }
        }
        for (occ in occurrences.filter { it.status == OccurrenceStatus.WARNED }) {
            val plan = plans.firstOrNull { it.id == occ.planId } ?: continue
            val count = store.getPlanApps(plan.id).size
            warnings += WarningUi(
                kind = "PLAN", refId = occ.id, title = plan.name,
                subtitle = "将冻结 $count 个应用 · ${TimeUtils.formatHm(occ.scheduledStart)} 开始",
                freezeAt = occ.scheduledStart, planId = plan.id
            )
        }
        warnings.sortBy { it.freezeAt }

        // 锁定期
        val activeOccurrences = occurrences.filter { it.status == OccurrenceStatus.ACTIVE }
        val lockKind: LockKind
        val lockReason: String?
        when {
            activeLeases.isNotEmpty() || activeOccurrences.isNotEmpty() -> {
                lockKind = LockKind.ACTIVE
                lockReason = if (activeLeases.isNotEmpty()) "冻结进行中，计划已锁定" else "计划进行中，计划已锁定"
            }
            settings.prelockOnWarning && warnings.isNotEmpty() -> {
                lockKind = LockKind.WARN_PRELOCK
                lockReason = if (warnings.any { it.kind == "PLAN" }) "计划即将开始，已锁定" else "即将冻结，已锁定"
            }
            else -> { lockKind = LockKind.NONE; lockReason = null }
        }

        val perms = PermissionUtils.read(app)
        val snap = Snapshot(
            loaded = true,
            backendName = when (backendKind) {
                FreezeBackend.Kind.ROOT -> "Root"
                FreezeBackend.Kind.SHIZUKU -> "Shizuku"
                else -> null
            },
            backendReady = backendKind != FreezeBackend.Kind.NONE,
            backendPref = settings.backendPref,
            permissions = perms,
            monitored = store.getMonitored(false),
            monitoredEnabled = store.getMonitored(true),
            presetsUsage = store.usagePresets(),
            presetsFreeze = store.freezePresets(),
            freezeLists = store.getFreezeLists(),
            plans = planUis,
            sessions = store.getSessions(),
            activeSessions = activeSessions.sortedBy { it.plannedFreezeAt },
            frozenApps = frozenApps,
            activeLeases = activeLeases,
            warnings = warnings,
            cycle = cycle,
            request = request,
            records = store.getRecords(),
            occurrences = occurrences,
            allPlans = plans,
            settings = settings,
            lockKind = lockKind,
            lockReason = lockReason,
            accessibilityEnabled = perms.accessibility,
            rootAvailable = rootOk,
            shizukuAvailable = shizukuRunning,
            shizukuAuthorized = shizukuAuthorized
        )
        lastSnapshot = snap
        _state.value = snap

        // 使用时间倒计时：受管应用使用中常驻通知栏，会话结束或冻结后撤掉
        val sessionKey = activeSessions.joinToString("|") { s ->
            s.id.toString() + ":" + s.packageName + ":" + s.plannedFreezeAt + ":" + s.requestedMinutes
        }
        if (sessionKey != lastSessionKey) {
            lastSessionKey = sessionKey
            if (activeSessions.isEmpty()) NotificationHelper.cancelSession(app) else NotificationHelper.showSession(app, snap)
        }

        // 冻结倒计时通知：仅在有冻结时出现；没有冻结就完全撤掉，不做常驻
        val freezeKey = frozenApps.joinToString("|") { f ->
            f.packageName + ":" + f.unfreezeAt + ":" + f.leases.joinToString(",") { l -> l.source.name }
        } + ":" + (cycle?.mode?.name ?: "-")
        if (freezeKey != lastFreezeKey) {
            lastFreezeKey = freezeKey
            if (frozenApps.isEmpty()) NotificationHelper.cancelFreeze(app) else NotificationHelper.showFreeze(app, snap)
        }

        // 最后一分钟提醒（仅通知）
        val warnKey = warnings.joinToString("|") { "${it.kind}:${it.refId}:${it.freezeAt}" }
        if (warnKey != lastWarningKey) {
            lastWarningKey = warnKey
            if (warnings.isEmpty()) NotificationHelper.cancelWarning(app) else NotificationHelper.showWarning(app, snap)
        }

        // 延迟解冻申请通知
        val reqKey = request?.let { "${it.id}:${it.status}" } ?: "none"
        if (reqKey != lastRequestKey) {
            lastRequestKey = reqKey
            if (request == null) {
                NotificationHelper.cancelRequest(app)
            } else when (request.status) {
                RequestStatus.WAITING, RequestStatus.READY -> NotificationHelper.showRequest(app, request, frozenApps.firstOrNull()?.unfreezeAt)
                else -> NotificationHelper.cancelRequest(app)
            }
        }

        // 失败告警
        val failedPending = activeLeases.firstOrNull { it.status == LeaseStatus.UNFREEZE_PENDING && it.attempts > 0 }
        val failedFreeze = activeLeases.firstOrNull { it.status == LeaseStatus.PENDING_FREEZE && it.attempts > 0 }
        when {
            failedPending != null -> NotificationHelper.showAlert(
                app, "${AppProtection.appLabel(app, failedPending.packageName)} 仍处于冻结状态",
                "解冻未成功，请检查 Root 授权或启动 Shizuku；恢复后会自动重试。"
            )
            failedFreeze != null -> NotificationHelper.showAlert(
                app, "冻结未生效", "请检查 Root 授权或启动 Shizuku；恢复后会自动重试。"
            )
            else -> NotificationHelper.cancelAlert(app)
        }

        rebuildAlarmsLocked()
    }

    private fun rebuildAlarmsLocked() {
        AlarmScheduler.cancelAll(app)
        val now = Clock.now()
        val wallNow = System.currentTimeMillis()
        for (s in store.getActiveSessions()) {
            if (s.plannedFreezeAt <= now) continue
            val warnAt = s.plannedFreezeAt - 60_000
            if (warnAt > now) AlarmScheduler.schedule(app, AlarmScheduler.Type.SESSION_WARN, s.id, warnAt)
            AlarmScheduler.schedule(app, AlarmScheduler.Type.SESSION_FREEZE, s.id, s.plannedFreezeAt)
        }
        for (l in store.getActiveLeases()) {
            if (l.status == LeaseStatus.PENDING_FREEZE && l.unfreezeAt <= now) continue
            AlarmScheduler.schedule(app, AlarmScheduler.Type.LEASE_UNFREEZE, l.id, l.unfreezeAt + 150)
        }
        val cycle = store.getOpenCycle()
        val req = cycle?.let { store.getOpenRequest(it.id) }
        if (req != null && req.status == RequestStatus.WAITING) {
            AlarmScheduler.schedule(app, AlarmScheduler.Type.REQUEST_READY, req.id, req.readyAt)
        }
        for (occ in store.getOccurrences()) {
            when (occ.status) {
                OccurrenceStatus.WARNED -> {
                    if (occ.scheduledStart > wallNow) AlarmScheduler.schedule(app, AlarmScheduler.Type.PLAN_START, occ.id, occ.scheduledStart)
                    AlarmScheduler.schedule(app, AlarmScheduler.Type.PLAN_END, occ.id, occ.scheduledEnd)
                }
                OccurrenceStatus.ACTIVE -> {
                    AlarmScheduler.schedule(app, AlarmScheduler.Type.PLAN_END, occ.id, occ.scheduledEnd)
                }
                else -> Unit
            }
        }
        for (plan in store.getPlans()) {
            if (!plan.enabled) continue
            val next = TimeUtils.nextStart(plan, wallNow) ?: continue
            val warnAt = next - 60_000
            if (warnAt > wallNow) AlarmScheduler.schedule(app, AlarmScheduler.Type.PLAN_WARN_NEXT, plan.id, warnAt)
            if (next > wallNow) AlarmScheduler.schedule(app, AlarmScheduler.Type.PLAN_START_NEXT, plan.id, next)
        }
        val failing = store.getActiveLeases().filter {
            (it.status == LeaseStatus.PENDING_FREEZE || it.status == LeaseStatus.UNFREEZE_PENDING) && it.attempts > 0
        }
        if (failing.isNotEmpty()) {
            val maxAttempts = failing.maxOf { it.attempts }
            val delay = when (maxAttempts) { 1 -> 5000L; 2 -> 15000L; 3 -> 30000L; else -> 60000L }
            AlarmScheduler.schedule(app, AlarmScheduler.Type.RETRY, 1, now + delay)
        }
    }

    // ======================= events =======================
    fun handleEvent(typeName: String, id: Long) {
        scope.launch {
            withLock {
                sweepLocked()
                publishLocked()
            }
        }
    }

    fun onForegroundApp(pkg: String) {
        scope.launch {
            withLock {
                sweepLocked()
                handleForegroundLocked(pkg)
                publishLocked()
            }
        }
    }

    private suspend fun handleForegroundLocked(pkg: String) {
        if (pkg == app.packageName) return
        if (AppProtection.isInputMethodPackage(app, pkg)) return
        if (AppProtection.isLauncherPackage(app, pkg)) {
            if (OverlayController.pickerShowing()) OverlayController.hidePicker()
            return
        }
        val now = Clock.now()
        val leases = store.getActiveLeasesForPackage(pkg)
        if (leases.isNotEmpty()) {
            val blocking = leases.filter { it.unfreezeAt > now || it.status == LeaseStatus.UNFREEZE_PENDING }
            if (blocking.isNotEmpty()) {
                if (OverlayController.pickerShowing()) OverlayController.hidePicker()
                val unfreezeAt = blocking.maxOf { it.unfreezeAt }
                OverlayController.showBlock(pkg, unfreezeAt)
                for (l in blocking) if (l.status == LeaseStatus.PENDING_FREEZE) attemptFreezeLeaseLocked(l, now)
                return
            }
        }
        val session = store.getActiveSessionForPackage(pkg)
        if (session != null && session.plannedFreezeAt > now) {
            if (OverlayController.pickerShowing()) OverlayController.hidePicker()
            return
        }
        if (store.isMonitoredEnabled(pkg)) {
            if (PermissionUtils.overlayAllowed(app)) {
                OverlayController.showPicker(pkg)
            }
        } else {
            if (OverlayController.pickerShowing()) OverlayController.hidePicker()
        }
    }

    fun onOverlayDismissed() {
        scope.launch {
            withLock { publishLocked() }
        }
    }

    fun handleActionFreezeNow(pkg: String) {
        scope.launch {
            withLock {
                val s = store.getActiveSessionForPackage(pkg) ?: return@withLock
                val minutes = resolveFreezeMinutesLocked()
                manualFreezeLocked(listOf(pkg), minutes)
                publishLocked()
            }
        }
    }

    fun handleActionCancelRequest() {
        scope.launch { cancelUnfreezeRequest() }
    }

    // ======================= UI actions =======================
    suspend fun refreshAll(forceBackend: Boolean = true): Unit = withLock {
        refreshBackendInfoLocked(forceBackend)
        if (forceBackend) reconcileBackendLocked()
        sweepLocked()
        publishLocked()
    }

    suspend fun refreshPermissions(): Unit = withLock { publishLocked() }

    suspend fun onShizukuPermissionResult(granted: Boolean): Unit = withLock {
        refreshBackendInfoLocked(true)
        publishLocked()
    }

    suspend fun setBackendPref(pref: com.refocus.app.data.BackendPref) {
        withLock {
            prefs.setBackendPref(pref)
            refreshBackendInfoLocked(true)
            publishLocked()
        }
    }

    suspend fun startSessionNow(pkg: String, minutes: Int): String? = withLock {
        OverlayController.hidePicker()
        if (minutes !in 1..480) return@withLock "请输入 1–480 分钟"
        val now = Clock.now()
        if (store.getActiveLeasesForPackage(pkg).any { it.unfreezeAt > now || it.status == LeaseStatus.UNFREEZE_PENDING }) {
            return@withLock "该应用当前处于冻结中"
        }
        store.getActiveSessionForPackage(pkg)?.let { store.endSession(it.id, now, SessionEndReason.MANUAL_FREEZE) }
        store.insertSession(pkg, now, now + minutes * 60_000L, minutes)
        prefs.setLastUsageMinutes(minutes)
        publishLocked()
        null
    }

    suspend fun freezeNow(pkg: String, minutes: Int? = null): String? = withLock {
        val m = minutes ?: resolveFreezeMinutesLocked()
        val msg = manualFreezeLocked(listOf(pkg), m)
        publishLocked()
        msg
    }

    suspend fun manualFreeze(pkgs: List<String>, minutes: Int): String? = withLock {
        if (pkgs.isEmpty()) return@withLock "请选择要冻结的应用"
        if (minutes !in 1..1440) return@withLock "请输入 1–1440 分钟"
        val msg = manualFreezeLocked(pkgs, minutes)
        publishLocked()
        msg
    }

    private suspend fun manualFreezeLocked(pkgs: List<String>, minutes: Int): String? {
        prefs.setLastFreezeMinutes(minutes)
        val now = Clock.now()
        val endAt = now + minutes * 60_000L
        val batch = UUID.randomUUID().toString()
        val created = ArrayList<Long>()
        var skipped = 0
        var blockedHard = 0
        for (pkg in pkgs.distinct()) {
            if (!AppProtection.packageNameValid(pkg) || AppProtection.isHardProtected(app, pkg) || !AppProtection.isInstalled(app, pkg)) {
                blockedHard++
                continue
            }
            val existing = store.getActiveLeasesForPackage(pkg)
            val currentEnd = existing.maxOfOrNull { it.unfreezeAt } ?: 0L
            if (existing.isNotEmpty() && endAt <= currentEnd) {
                skipped++
                continue
            }
            store.getActiveSessionForPackage(pkg)?.let { store.endSession(it.id, now, SessionEndReason.MANUAL_FREEZE) }
            val id = createLeaseLocked(pkg, LeaseSource.MANUAL, null, batch, now, endAt, endAt, now)
            created += id
        }
        var ok = 0
        for (id in created) {
            val lease = store.getLease(id) ?: continue
            if (attemptFreezeLeaseLocked(lease, now)) ok++
        }
        val prefix = when {
            created.isEmpty() && skipped > 0 -> "应用已在冻结中"
            created.isEmpty() && blockedHard > 0 -> "所选应用不可冻结"
            else -> null
        }
        val msg = when {
            prefix != null -> prefix
            ok > 0 -> "已冻结 $ok 个应用，${TimeUtils.formatHm(endAt)} 自动解冻"
            created.isNotEmpty() -> "冻结未生效，将自动重试"
            else -> null
        }
        if (ok > 0) {
            runCatching { NotificationHelper.showResult(app, "已冻结 $ok 个应用", "${TimeUtils.formatHm(endAt)} 自动解冻") }
            NotificationHelper.cancelWarning(app)
        }
        return msg
    }

    // ---- 预设 ----
    suspend fun addPreset(kind: PresetKind, minutes: Int): String? = withLock {
        val range = if (kind == PresetKind.USAGE) 1..480 else 1..1440
        if (minutes !in range) return@withLock if (kind == PresetKind.USAGE) "请输入 1–480 分钟" else "请输入 1–1440 分钟"
        if (store.getPresets(kind).any { it.minutes == minutes }) return@withLock "该时长已存在"
        store.addPreset(kind, minutes)
        publishLocked()
        null
    }

    suspend fun updatePreset(preset: Preset, minutes: Int): String? = withLock {
        val range = if (preset.kind == PresetKind.USAGE) 1..480 else 1..1440
        if (minutes !in range) return@withLock if (preset.kind == PresetKind.USAGE) "请输入 1–480 分钟" else "请输入 1–1440 分钟"
        if (store.getPresets(preset.kind).any { it.id != preset.id && it.minutes == minutes }) return@withLock "该时长已存在"
        val old = preset.minutes
        store.updatePresetMinutes(preset.id, minutes)
        // 若改的正是最近一次选择的时长，同步更新记住的值
        if (preset.kind == PresetKind.USAGE && prefs.read().lastUsageMinutes == old) prefs.setLastUsageMinutes(minutes)
        if (preset.kind == PresetKind.FREEZE && prefs.read().lastFreezeMinutes == old) prefs.setLastFreezeMinutes(minutes)
        publishLocked()
        null
    }

    suspend fun deletePreset(preset: Preset): String? = withLock {
        if (!store.deletePreset(preset.id)) return@withLock "至少保留一个时长"
        // 删除的是最近一次选择项时，改记剩余列表里的第一个，避免记住已不存在的时长
        when (preset.kind) {
            PresetKind.USAGE -> if (prefs.read().lastUsageMinutes == preset.minutes) {
                store.usagePresets().firstOrNull()?.let { prefs.setLastUsageMinutes(it.minutes) }
            }
            PresetKind.FREEZE -> if (prefs.read().lastFreezeMinutes == preset.minutes) {
                store.freezePresets().firstOrNull()?.let { prefs.setLastFreezeMinutes(it.minutes) }
            }
        }
        publishLocked()
        null
    }

    /** 记住用户点选的使用时长（下次打开受管应用仍选中它） */
    suspend fun selectUsageMinutes(minutes: Int) {
        withLock {
            if (store.usagePresets().none { it.minutes == minutes }) return@withLock
            prefs.setLastUsageMinutes(minutes)
            publishLocked()
        }
    }

    /** 记住用户点选的冻结时长（下次手动冻结仍选中它） */
    suspend fun selectFreezeMinutes(minutes: Int) {
        withLock {
            if (store.freezePresets().none { it.minutes == minutes }) return@withLock
            prefs.setLastFreezeMinutes(minutes)
            publishLocked()
        }
    }

    // ---- 受管应用 ----
    suspend fun setMonitored(pkg: String, enabled: Boolean) {
        withLock {
            if (enabled && AppProtection.isHardProtected(app, pkg)) return@withLock
            store.setMonitored(pkg, enabled)
            publishLocked()
        }
    }

    suspend fun addMonitored(pkgs: List<String>) {
        withLock {
            for (p in pkgs) if (!AppProtection.isHardProtected(app, p) && AppProtection.isInstalled(app, p)) store.setMonitored(p, true)
            publishLocked()
        }
    }

    suspend fun removeMonitored(pkgs: List<String>) {
        withLock {
            store.removeMonitored(pkgs)
            publishLocked()
        }
    }

    // ---- 冻结名单 ----
    suspend fun saveFreezeList(id: Long?, name: String, pkgs: List<String>): String? = withLock {
        val n = name.trim()
        if (n.isEmpty()) return@withLock "名单名称不能为空"
        if (n.length > 30) return@withLock "名单名称不能超过 30 个字"
        if (pkgs.isEmpty()) return@withLock "请先选择要保存的应用"
        if (store.getFreezeLists().any { it.id != id && it.name == n }) return@withLock "名单名称已存在"
        store.saveFreezeList(id, n, pkgs, Clock.now())
        publishLocked()
        null
    }

    suspend fun deleteFreezeList(id: Long) {
        withLock {
            store.deleteFreezeList(id)
            if (prefs.read().lastFreezeListId == id) prefs.setLastFreezeListId(0L)
            publishLocked()
        }
    }

    /** 记住最近一次套用的手动冻结名单（null 表示清除） */
    suspend fun selectFreezeList(id: Long?) {
        withLock {
            if (id != null && store.getFreezeLists().none { it.id == id }) return@withLock
            prefs.setLastFreezeListId(id ?: 0L)
            publishLocked()
        }
    }

    // ---- 计划 ----
    private suspend fun guardLocked(): String? {
        val now = Clock.now()
        val wallNow = System.currentTimeMillis()
        val s = prefs.read()
        val hasActiveLease = store.getActiveLeases().isNotEmpty()
        val hasActiveOcc = store.getOccurrences().any { it.status == OccurrenceStatus.ACTIVE }
        val hasWarn = s.prelockOnWarning && (store.getActiveSessions().any { it.plannedFreezeAt > now && it.plannedFreezeAt - now <= 60_000 } ||
            store.getOccurrences().any { it.status == OccurrenceStatus.WARNED && it.scheduledEnd > System.currentTimeMillis() })
        return if (hasActiveLease || hasActiveOcc || hasWarn) "计划或门槛已锁定，全部解冻后可修改" else null
    }

    suspend fun savePlan(
        planId: Long?, name: String, enabled: Boolean, repeatType: RepeatType,
        onceDate: String?, weekdaysMask: Int, startMinute: Int, endMinute: Int,
        apps: List<String>, runCurrentWindow: Boolean
    ): String? = withLock {
        guardLocked()?.let { return@withLock it }
        val n = name.trim().ifEmpty { "计划 1" }
        if (n.length > 30) return@withLock "计划名称不能超过 30 个字"
        if (startMinute !in 0..1439 || endMinute !in 0..1439) return@withLock "时间不合法"
        if (startMinute == endMinute) return@withLock "开始时间和结束时间不能相同"
        if (apps.isEmpty()) return@withLock "至少选择 1 个应用"
        val wallNow = System.currentTimeMillis()
        if (repeatType == RepeatType.WEEKLY && weekdaysMask == 0) return@withLock "请至少选择一个星期"
        if (repeatType == RepeatType.ONCE) {
            val d = onceDate?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() } ?: return@withLock "请选择日期"
            val startMillis = TimeUtils.millisOf(d, startMinute / 60, startMinute % 60)
            if (startMillis <= wallNow) return@withLock "单次计划的开始时间需晚于当前时间"
        }
        if (planId != null && store.getPlan(planId) == null) return@withLock "计划不存在"
        val savedId: Long
        if (planId != null) {
            for (occ in store.getOccurrencesForPlan(planId)) {
                if (occ.status == OccurrenceStatus.WARNED) store.updateOccurrenceStatus(occ.id, OccurrenceStatus.CANCELLED)
            }
            store.updatePlan(planId, n, enabled, repeatType, if (repeatType == RepeatType.ONCE) onceDate else null, weekdaysMask, startMinute, endMinute, apps.distinct(), wallNow)
            savedId = planId
        } else {
            savedId = store.insertPlan(n, enabled, repeatType, if (repeatType == RepeatType.ONCE) onceDate else null, weekdaysMask, startMinute, endMinute, apps.distinct(), wallNow)
        }
        val saved = store.getPlan(savedId)
        if (saved != null && saved.enabled) {
            val cur = TimeUtils.currentWindow(saved, wallNow)
            if (cur != null) {
                val (start, end) = cur
                if (runCurrentWindow) {
                    val existing = store.findOccurrence(saved.id, start)
                    val occId = if (existing == null) {
                        store.insertOccurrence(saved.id, start, end, OccurrenceStatus.ACTIVE, wallNow)
                    } else {
                        store.updateOccurrenceStatus(existing.id, OccurrenceStatus.ACTIVE)
                        store.updateOccurrenceWindow(existing.id, start, end)
                        existing.id
                    }
                    store.getOccurrence(occId)?.let { startOccurrenceLocked(it, saved) }
                } else {
                    if (store.findOccurrence(saved.id, start) == null) {
                        store.insertOccurrence(saved.id, start, end, OccurrenceStatus.SKIPPED, wallNow)
                    }
                }
            }
        }
        sweepLocked()
        publishLocked()
        null
    }

    suspend fun setPlanEnabled(id: Long, enabled: Boolean, runCurrentIfInWindow: Boolean): String? = withLock {
        guardLocked()?.let { return@withLock it }
        val plan = store.getPlan(id) ?: return@withLock "计划不存在"
        if (plan.enabled == enabled) return@withLock null
        store.setPlanEnabled(id, enabled, System.currentTimeMillis())
        val wallNow = System.currentTimeMillis()
        if (!enabled) {
            for (occ in store.getOccurrencesForPlan(id)) {
                if (occ.status == OccurrenceStatus.WARNED) store.updateOccurrenceStatus(occ.id, OccurrenceStatus.CANCELLED)
            }
        } else {
            val cur = TimeUtils.currentWindow(plan, wallNow)
            if (cur != null) {
                val (start, end) = cur
                if (runCurrentIfInWindow) {
                    val existing = store.findOccurrence(plan.id, start)
                    val occId = if (existing == null) store.insertOccurrence(plan.id, start, end, OccurrenceStatus.ACTIVE, wallNow)
                    else { store.updateOccurrenceStatus(existing.id, OccurrenceStatus.ACTIVE); existing.id }
                    store.getOccurrence(occId)?.let { startOccurrenceLocked(it, plan) }
                } else if (store.findOccurrence(plan.id, start) == null) {
                    store.insertOccurrence(plan.id, start, end, OccurrenceStatus.SKIPPED, wallNow)
                }
            }
        }
        sweepLocked()
        publishLocked()
        null
    }

    suspend fun deletePlan(id: Long): String? = withLock {
        guardLocked()?.let { return@withLock it }
        val plan = store.getPlan(id) ?: return@withLock "计划不存在"
        for (occ in store.getOccurrencesForPlan(id)) {
            if (occ.status == OccurrenceStatus.WARNED) store.updateOccurrenceStatus(occ.id, OccurrenceStatus.CANCELLED)
        }
        store.deletePlan(id)
        sweepLocked()
        publishLocked()
        null
    }

    suspend fun duplicatePlan(id: Long): String? = withLock {
        guardLocked()?.let { return@withLock it }
        val plan = store.getPlan(id) ?: return@withLock "计划不存在"
        val apps = store.getPlanApps(id)
        var name = (plan.name + " 副本").take(30)
        if (store.getPlans().any { it.name == name }) name = (plan.name + " 副本 " + (System.currentTimeMillis() % 100)).take(30)
        store.insertPlan(name, false, plan.repeatType, plan.onceDate, plan.weekdaysMask, plan.startMinute, plan.endMinute, apps, System.currentTimeMillis())
        sweepLocked()
        publishLocked()
        null
    }

    // ---- 提前解冻门槛 / 设置 ----
    suspend fun setEarlyUnfreezeMode(mode: EarlyUnfreezeMode): String? = withLock {
        guardLocked()?.let { return@withLock "锁定期内无法修改提前解冻限制" }
        prefs.setEarlyUnfreezeMode(mode)
        publishLocked()
        null
    }

    suspend fun setDelayMinutes(minutes: Int): String? = withLock {
        guardLocked()?.let { return@withLock "锁定期内无法修改提前解冻限制" }
        prefs.setDelayMinutes(minutes.coerceIn(1, 60))
        publishLocked()
        null
    }

    suspend fun setPrelock(on: Boolean): String? = withLock {
        guardLocked()?.let { return@withLock "锁定期内无法修改提前解冻限制" }
        prefs.setPrelock(on)
        publishLocked()
        null
    }

    suspend fun setUnfreezeNotify(on: Boolean) {
        withLock { prefs.setUnfreezeNotify(on); publishLocked() }
    }

    suspend fun setThemeMode(mode: com.refocus.app.data.ThemeMode) {
        withLock { prefs.setThemeMode(mode); publishLocked() }
    }

    suspend fun setOnboardingDone() {
        withLock { prefs.setOnboardingDone(true); publishLocked() }
    }

    suspend fun setFreezeConfirmShown() {
        prefs.setFreezeConfirmShown(true)
    }

    // ---- 紧急解冻 / 延迟申请 ----
    suspend fun requestEarlyUnfreeze(): String? = withLock {
        val now = Clock.now()
        val cycle = store.getOpenCycle() ?: return@withLock "当前没有冻结中的应用"
        if (store.getActiveLeases().isEmpty()) return@withLock "当前没有冻结中的应用"
        if (cycle.mode == EarlyUnfreezeMode.NEVER) return@withLock "已设置不允许提前解冻"
        if (cycle.mode != EarlyUnfreezeMode.DELAY) return@withLock "当前为随时解冻，可直接紧急解冻"
        val existing = store.getOpenRequest(cycle.id)
        if (existing != null && (existing.status == RequestStatus.WAITING || existing.status == RequestStatus.READY)) {
            return@withLock "已存在提前解冻申请"
        }
        val readyAt = now + cycle.delayMinutes * 60_000L
        store.insertRequest(cycle.id, now, readyAt)
        publishLocked()
        "已提交申请，等待 ${cycle.delayMinutes} 分钟后再确认解冻"
    }

    suspend fun cancelUnfreezeRequest() {
        withLock {
            val cycle = store.getOpenCycle() ?: return@withLock
            val req = store.getOpenRequest(cycle.id) ?: return@withLock
            if (req.status == RequestStatus.WAITING || req.status == RequestStatus.READY) {
                store.updateRequestStatus(req.id, RequestStatus.CANCELLED)
            }
            publishLocked()
        }
    }

    suspend fun confirmEmergencyUnfreeze(): String? = withLock {
        val now = Clock.now()
        val cycle = store.getOpenCycle() ?: return@withLock "当前没有冻结中的应用"
        val active = store.getActiveLeases()
        if (active.isEmpty()) return@withLock "当前没有冻结中的应用"
        val request = store.getOpenRequest(cycle.id)
        when (cycle.mode) {
            EarlyUnfreezeMode.ANYTIME -> Unit
            EarlyUnfreezeMode.DELAY -> {
                if (request == null) return@withLock "请先提交提前解冻申请"
                if (request.status == RequestStatus.WAITING) return@withLock "等待时间尚未结束，请稍候"
                if (request.status != RequestStatus.READY) return@withLock "申请已失效，请重新申请"
            }
            EarlyUnfreezeMode.NEVER -> return@withLock "已设置不允许提前解冻"
        }
        // 中止所有预告/进行中的计划发生（本时段不再回冻）
        for (occ in store.getOccurrences()) {
            if (occ.status == OccurrenceStatus.WARNED || occ.status == OccurrenceStatus.ACTIVE) {
                store.updateOccurrenceStatus(occ.id, OccurrenceStatus.ABORTED)
            }
        }
        // 取消待冻结租约；对已冻结应用标记提前释放并解冻
        val frozenPkgs = store.getAllActualFrozen()
        val leasePkgs = store.getActiveLeases().map { it.packageName }.distinct()
        val targetPkgs = (frozenPkgs + leasePkgs).distinct()
        val reqId = request?.id
        for (pkg in targetPkgs) {
            store.markPendingEarlyReleaseForPackage(pkg, reqId)
        }
        var failed = 0
        for (pkg in targetPkgs) {
            if (!unfreezePackageLocked(pkg, now, notifyResult = false)) failed++
        }
        if (request != null && request.status == RequestStatus.READY) {
            store.updateRequestStatus(request.id, RequestStatus.COMPLETED, now)
        }
        cleanupCycleIfIdleLocked(now)
        sweepLocked()
        publishLocked()
        if (prefs.read().unfreezeNotify) {
            runCatching {
                NotificationHelper.showEmergency(
                    app,
                    if (failed == 0) "已解除全部冻结，守护已暂停至当前计划时段结束"
                    else "已解除大部分冻结，$failed 个应用解冻失败，正在重试"
                )
            }
        }
        when {
            failed == 0 -> "已紧急解冻"
            else -> "已解除部分冻结，$failed 个应用解冻失败，将自动重试"
        }
    }

    // ---- 备份 / 清除 ----
    suspend fun exportBackup(): String = withLock {
        val root = JSONObject()
        root.put("app", "ReFocus")
        root.put("version", 2)
        root.put("exportedAt", System.currentTimeMillis())
        val s = prefs.read()
        root.put("settings", JSONObject().apply {
            put("early_unfreeze_mode", s.earlyUnfreezeMode.name)
            put("early_unfreeze_delay_minutes", s.delayMinutes)
            put("prelock_on_warning", s.prelockOnWarning)
            put("unfreeze_notify", s.unfreezeNotify)
            put("theme_mode", s.themeMode.name)
            put("backend_pref", s.backendPref.name)
            put("last_usage_minutes", s.lastUsageMinutes)
            put("last_freeze_minutes", s.lastFreezeMinutes)
            put("last_freeze_list_id", s.lastFreezeListId)
        })
        val raw = store.exportAll()
        val data = JSONObject()
        fun rows(name: String, filter: (Map<String, Any?>) -> Boolean = { true }) {
            val arr = JSONArray()
            raw[name]?.filter(filter)?.forEach { row ->
                val o = JSONObject()
                for ((k, v) in row) o.put(k, v ?: JSONObject.NULL)
                arr.put(o)
            }
            data.put(name, arr)
        }
        rows("presets")
        rows("monitored_apps")
        rows("freeze_lists")
        rows("freeze_list_apps")
        rows("plans")
        rows("plan_apps")
        rows("freeze_cycles") { it["ended_at"] != null }
        rows("usage_sessions") { it["ended_at"] != null }
        rows("freeze_records") { it["actual_unfreeze_at"] != null }
        rows("plan_occurrences") { it["status"] in setOf("ENDED", "ABORTED", "SKIPPED") }
        root.put("data", data)
        root.toString(1)
    }

    suspend fun importBackup(json: String): String? = withLock {
        guardLocked()?.let { return@withLock "冻结进行中，请先结束冻结后再导入" }
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return@withLock "备份文件格式不正确"
        val version = root.optInt("version", 0)
        if (version != 2) return@withLock "备份版本不受支持"
        val dataObj = root.optJSONObject("data") ?: return@withLock "备份内容缺失"
        val map = LinkedHashMap<String, List<Map<String, Any?>>>()
        for (table in listOf("presets", "monitored_apps", "freeze_lists", "freeze_list_apps", "plans", "plan_apps",
            "freeze_cycles", "usage_sessions", "freeze_records", "plan_occurrences")) {
            val arr = dataObj.optJSONArray(table) ?: JSONArray()
            val rows = ArrayList<Map<String, Any?>>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val row = LinkedHashMap<String, Any?>()
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    val v = o.opt(k)
                    row[k] = if (v == null || v == JSONObject.NULL) null else v
                }
                rows += row
            }
            map[table] = rows
        }
        // 基本校验
        val presetRows = map["presets"].orEmpty()
        if (presetRows.isEmpty()) return@withLock "备份缺少时长预设"
        store.replaceWithBackup(map)
        if (store.usagePresets().isEmpty() || store.freezePresets().isEmpty()) return@withLock "备份缺少完整的时长预设"
        root.optJSONObject("settings")?.let { st ->
            runCatching { EarlyUnfreezeMode.valueOf(st.optString("early_unfreeze_mode", "ANYTIME")) }.getOrNull()?.let { prefs.setEarlyUnfreezeMode(it) }
            prefs.setDelayMinutes(st.optInt("early_unfreeze_delay_minutes", 1).coerceIn(1, 60))
            prefs.setPrelock(st.optBoolean("prelock_on_warning", true))
            prefs.setUnfreezeNotify(st.optBoolean("unfreeze_notify", true))
            val usagePresets = store.usagePresets()
            val freezePresets = store.freezePresets()
            prefs.setLastUsageMinutes(st.optInt("last_usage_minutes", 15).takeIf { v -> usagePresets.any { it.minutes == v } } ?: usagePresets.firstOrNull()?.minutes ?: 15)
            prefs.setLastFreezeMinutes(st.optInt("last_freeze_minutes", 20).takeIf { v -> freezePresets.any { it.minutes == v } } ?: freezePresets.firstOrNull()?.minutes ?: 20)
            val listId = st.optLong("last_freeze_list_id", 0L)
            prefs.setLastFreezeListId(if (store.getFreezeLists().any { it.id == listId }) listId else 0L)
        }
        // 避免导入后当前时段计划被误补执行
        val wallNow = System.currentTimeMillis()
        for (plan in store.getPlans()) {
            if (!plan.enabled) continue
            val cur = TimeUtils.currentWindow(plan, wallNow)
            if (cur != null && store.findOccurrence(plan.id, cur.first) == null) {
                store.insertOccurrence(plan.id, cur.first, cur.second, OccurrenceStatus.SKIPPED, wallNow)
            }
        }
        refreshBackendInfoLocked(true)
        sweepLocked()
        publishLocked()
        null
    }

    suspend fun clearAllData(): String? = withLock {
        guardLocked()?.let { return@withLock "冻结进行中，请先结束冻结后再清空" }
        store.clearAllData()
        val s = prefs.read()
        prefs.setEarlyUnfreezeMode(EarlyUnfreezeMode.ANYTIME)
        prefs.setDelayMinutes(1)
        prefs.setPrelock(true)
        prefs.setUnfreezeNotify(true)
        prefs.setOnboardingDone(false)
        prefs.setFreezeConfirmShown(false)
        prefs.setLastUsageMinutes(15)
        prefs.setLastFreezeMinutes(20)
        prefs.setLastFreezeListId(0L)
        AlarmScheduler.cancelAll(app)
        for (id in listOf(NotificationHelper.ID_SESSION, NotificationHelper.ID_FREEZE, NotificationHelper.ID_FINAL, NotificationHelper.ID_REQUEST, NotificationHelper.ID_RESULT, NotificationHelper.ID_ALERT, NotificationHelper.ID_EMERGENCY)) {
            NotificationHelper.cancel(app, id)
        }
        OverlayController.hideBlock()
        publishLocked()
        null
    }

    suspend fun exportCsv(): String = withLock {
        val sb = StringBuilder()
        sb.append("记录类型,应用包名,开始时间,结束时间,时长(分钟),来源/原因,是否顺延,是否提前解冻\n")
        fun fmt(t: Long): String = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(t))
        for (s in store.getSessions()) {
            val end = s.endedAt ?: return@withLock sb.toString()
            val minutes = ((end - s.startedAt) / 60000.0).let { String.format(java.util.Locale.US, "%.1f", it) }
            sb.append("使用,${s.packageName},${fmt(s.startedAt)},${fmt(end)},$minutes,${s.endReason ?: ""},,\n")
        }
        for (r in store.getRecords()) {
            val end = r.actualUnfreezeAt ?: continue
            val minutes = ((end - r.freezeAt) / 60000.0).let { String.format(java.util.Locale.US, "%.1f", it) }
            sb.append("冻结,${r.packageName},${fmt(r.freezeAt)},${fmt(end)},$minutes,${r.source.name},${if (r.extendedByPlan) "是" else "否"},${if (r.earlyRelease) "是" else "否"}\n")
        }
        sb.toString()
    }

    // 供 UI 查询的辅助（只读数据库，轻量）
}
