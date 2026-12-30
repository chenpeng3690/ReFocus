package com.refocus.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class GuardStore(context: Context) : SQLiteOpenHelper(context.applicationContext, DB_NAME, null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE presets(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, minutes INTEGER NOT NULL, is_default INTEGER NOT NULL DEFAULT 0, sort_order INTEGER NOT NULL DEFAULT 0, UNIQUE(kind, minutes))")
        db.execSQL("CREATE TABLE monitored_apps(package_name TEXT PRIMARY KEY, enabled INTEGER NOT NULL DEFAULT 1, added_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE freeze_lists(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE freeze_list_apps(list_id INTEGER NOT NULL, package_name TEXT NOT NULL, PRIMARY KEY(list_id, package_name))")
        db.execSQL("CREATE TABLE plans(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, enabled INTEGER NOT NULL DEFAULT 1, repeat_type TEXT NOT NULL, once_date TEXT, weekdays_mask INTEGER NOT NULL DEFAULT 0, start_minute INTEGER NOT NULL, end_minute INTEGER NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE plan_apps(plan_id INTEGER NOT NULL, package_name TEXT NOT NULL, PRIMARY KEY(plan_id, package_name))")
        db.execSQL("CREATE TABLE plan_occurrences(id INTEGER PRIMARY KEY AUTOINCREMENT, plan_id INTEGER NOT NULL, scheduled_start INTEGER NOT NULL, scheduled_end INTEGER NOT NULL, status TEXT NOT NULL, created_at INTEGER NOT NULL, UNIQUE(plan_id, scheduled_start))")
        db.execSQL("CREATE TABLE usage_sessions(id INTEGER PRIMARY KEY AUTOINCREMENT, package_name TEXT NOT NULL, started_at INTEGER NOT NULL, planned_freeze_at INTEGER NOT NULL, ended_at INTEGER, requested_minutes INTEGER NOT NULL, end_reason TEXT)")
        db.execSQL("CREATE TABLE freeze_cycles(id INTEGER PRIMARY KEY AUTOINCREMENT, started_at INTEGER NOT NULL, ended_at INTEGER, mode TEXT NOT NULL, delay_minutes INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE leases(id INTEGER PRIMARY KEY AUTOINCREMENT, package_name TEXT NOT NULL, source TEXT NOT NULL, source_ref TEXT, batch_id TEXT, cycle_id INTEGER NOT NULL, start_at INTEGER NOT NULL, requested_end_at INTEGER NOT NULL, unfreeze_at INTEGER NOT NULL, status TEXT NOT NULL, attempts INTEGER NOT NULL DEFAULT 0, last_error TEXT, created_at INTEGER NOT NULL, ended_at INTEGER)")
        db.execSQL("CREATE TABLE early_unfreeze_requests(id INTEGER PRIMARY KEY AUTOINCREMENT, cycle_id INTEGER NOT NULL, requested_at INTEGER NOT NULL, ready_at INTEGER NOT NULL, status TEXT NOT NULL, completed_at INTEGER)")
        db.execSQL("CREATE TABLE freeze_records(id INTEGER PRIMARY KEY AUTOINCREMENT, lease_id INTEGER NOT NULL, cycle_id INTEGER NOT NULL, package_name TEXT NOT NULL, source TEXT NOT NULL, freeze_at INTEGER NOT NULL, requested_unfreeze_at INTEGER NOT NULL, actual_unfreeze_at INTEGER, extended_by_plan INTEGER NOT NULL DEFAULT 0, early_release INTEGER NOT NULL DEFAULT 0, release_request_id INTEGER)")
        db.execSQL("CREATE TABLE managed_freeze_state(package_name TEXT PRIMARY KEY, actual_frozen INTEGER NOT NULL DEFAULT 0, last_verified_at INTEGER NOT NULL, last_error TEXT)")
        db.execSQL("CREATE INDEX idx_leases_pkg ON leases(package_name)")
        db.execSQL("CREATE INDEX idx_leases_status ON leases(status)")
        db.execSQL("CREATE INDEX idx_records_pkg ON freeze_records(package_name)")
        db.execSQL("CREATE INDEX idx_occ_plan ON plan_occurrences(plan_id)")
        seedPresets(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun seedPresets(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        val usage = listOf(10 to false, 15 to true, 20 to false, 30 to false, 45 to false)
        val freeze = listOf(10 to false, 20 to true, 30 to false, 60 to false)
        usage.forEachIndexed { i, (m, def) ->
            db.insert("presets", null, ContentValues().apply {
                put("kind", PresetKind.USAGE.name); put("minutes", m); put("is_default", if (def) 1 else 0); put("sort_order", i)
            })
        }
        freeze.forEachIndexed { i, (m, def) ->
            db.insert("presets", null, ContentValues().apply {
                put("kind", PresetKind.FREEZE.name); put("minutes", m); put("is_default", if (def) 1 else 0); put("sort_order", i)
            })
        }
    }

    fun <T> inTransaction(block: () -> T): T {
        val d = writableDatabase
        d.beginTransaction()
        try {
            val r = block()
            d.setTransactionSuccessful()
            return r
        } finally {
            d.endTransaction()
        }
    }

    private fun List<Pair<String, Any?>>.values(): ContentValues {
        val cv = ContentValues()
        for ((k, v) in this) when (v) {
            null -> cv.putNull(k)
            is String -> cv.put(k, v)
            is Int -> cv.put(k, v)
            is Long -> cv.put(k, v)
            is Boolean -> cv.put(k, if (v) 1 else 0)
            else -> cv.put(k, v.toString())
        }
        return cv
    }

    private inline fun <T> Cursor.mapAll(block: (Cursor) -> T): List<T> {
        val out = ArrayList<T>()
        use { while (moveToNext()) out += block(this) }
        return out
    }

    // ---------------- presets ----------------
    fun getPresets(kind: PresetKind): List<Preset> {
        val c = readableDatabase.query("presets", null, "kind=?", arrayOf(kind.name), null, null, "sort_order ASC, minutes ASC")
        return c.mapAll {
            Preset(it.getLong(0), PresetKind.valueOf(it.getString(1)), it.getInt(2), it.getInt(3) == 1, it.getInt(4))
        }
    }

    fun usagePresets(): List<Preset> = getPresets(PresetKind.USAGE)
    fun freezePresets(): List<Preset> = getPresets(PresetKind.FREEZE)

    fun addPreset(kind: PresetKind, minutes: Int): Long {
        val d = writableDatabase
        val c = d.rawQuery("SELECT MIN(sort_order), (SELECT COUNT(*) FROM presets WHERE kind=?) FROM presets WHERE kind=?", arrayOf(kind.name, kind.name))
        var order = 0
        var count = 0
        c.use { if (it.moveToFirst()) { order = if (it.isNull(0)) 0 else it.getInt(0) + 1; count = it.getInt(1) } }
        val makeDefault = count == 0
        return d.insert("presets", null, listOf(
            "kind" to kind.name, "minutes" to minutes, "is_default" to makeDefault, "sort_order" to order
        ).values())
    }

    fun updatePresetMinutes(id: Long, minutes: Int) {
        writableDatabase.update("presets", listOf("minutes" to minutes).values(), "id=?", arrayOf(id.toString()))
    }

    /** 删除预设；若删除的是默认项，则列表顺序中的第一个剩余项成为默认。返回 false 表示仅剩一项禁止删除 */
    fun deletePreset(id: Long): Boolean {
        val d = writableDatabase
        val c = d.rawQuery("SELECT kind, is_default, sort_order FROM presets WHERE id=?", arrayOf(id.toString()))
        var kind: String? = null
        var wasDefault = false
        c.use { if (it.moveToFirst()) { kind = it.getString(0); wasDefault = it.getInt(1) == 1 } }
        if (kind == null) return true
        val countC = d.rawQuery("SELECT COUNT(*) FROM presets WHERE kind=?", arrayOf(kind))
        var count = 0
        countC.use { if (it.moveToFirst()) count = it.getInt(0) }
        if (count <= 1) return false
        d.delete("presets", "id=?", arrayOf(id.toString()))
        if (wasDefault) {
            val next = d.rawQuery("SELECT id FROM presets WHERE kind=? ORDER BY sort_order ASC, minutes ASC LIMIT 1", arrayOf(kind))
            next.use { if (it.moveToFirst()) d.update("presets", listOf("is_default" to true).values(), "id=?", arrayOf(it.getLong(0).toString())) }
        }
        return true
    }

    fun setDefaultPreset(kind: PresetKind, id: Long) {
        val d = writableDatabase
        d.update("presets", listOf("is_default" to false).values(), "kind=?", arrayOf(kind.name))
        d.update("presets", listOf("is_default" to true).values(), "id=?", arrayOf(id.toString()))
    }

    fun defaultPreset(kind: PresetKind): Preset? = getPresets(kind).firstOrNull { it.isDefault }

    // ---------------- monitored apps ----------------
    fun getMonitored(enabledOnly: Boolean = false): List<String> {
        val sel = if (enabledOnly) "enabled=1" else null
        val c = readableDatabase.query("monitored_apps", arrayOf("package_name"), sel, null, null, null, "added_at ASC")
        return c.mapAll { it.getString(0) }
    }

    fun setMonitored(pkg: String, enabled: Boolean) {
        val d = writableDatabase
        val cv = listOf("package_name" to pkg, "enabled" to enabled, "added_at" to System.currentTimeMillis()).values()
        val updated = d.update("monitored_apps", cv, "package_name=?", arrayOf(pkg))
        if (updated == 0) d.insert("monitored_apps", null, cv)
    }

    fun removeMonitored(pkgs: Collection<String>) {
        val d = writableDatabase
        for (p in pkgs) d.delete("monitored_apps", "package_name=?", arrayOf(p))
    }

    fun isMonitoredEnabled(pkg: String): Boolean {
        val c = readableDatabase.rawQuery("SELECT enabled FROM monitored_apps WHERE package_name=?", arrayOf(pkg))
        c.use { if (it.moveToFirst()) return it.getInt(0) == 1 }
        return false
    }

    // ---------------- freeze lists ----------------
    fun getFreezeLists(): List<FreezeList> {
        val d = readableDatabase
        val lists = d.query("freeze_lists", null, null, null, null, null, "updated_at DESC").mapAll {
            Triple(it.getLong(0), it.getString(1), it.getLong(3))
        }
        return lists.map { (id, name, updated) ->
            val c = d.query("freeze_list_apps", arrayOf("package_name"), "list_id=?", arrayOf(id.toString()), null, null, null)
            FreezeList(id, name, c.mapAll { it.getString(0) }, updated)
        }
    }

    fun saveFreezeList(id: Long?, name: String, packages: List<String>, now: Long): Long {
        val d = writableDatabase
        return inTransaction {
            val listId = if (id == null) {
                d.insert("freeze_lists", null, listOf("name" to name, "created_at" to now, "updated_at" to now).values())
            } else {
                d.update("freeze_lists", listOf("name" to name, "updated_at" to now).values(), "id=?", arrayOf(id.toString()))
                id
            }
            d.delete("freeze_list_apps", "list_id=?", arrayOf(listId.toString()))
            for (p in packages.distinct()) d.insert("freeze_list_apps", null, listOf("list_id" to listId, "package_name" to p).values())
            listId
        }
    }

    fun deleteFreezeList(id: Long) {
        val d = writableDatabase
        d.delete("freeze_lists", "id=?", arrayOf(id.toString()))
        d.delete("freeze_list_apps", "list_id=?", arrayOf(id.toString()))
    }

    // ---------------- plans ----------------
    fun getPlans(): List<Plan> {
        val c = readableDatabase.query("plans", null, null, null, null, null, "id ASC")
        return c.mapAll { p ->
            Plan(
                id = p.getLong(0), name = p.getString(1), enabled = p.getInt(2) == 1,
                repeatType = RepeatType.valueOf(p.getString(3)), onceDate = p.getString(4),
                weekdaysMask = p.getInt(5), startMinute = p.getInt(6), endMinute = p.getInt(7),
                createdAt = p.getLong(8), updatedAt = p.getLong(9)
            )
        }
    }

    fun getPlan(id: Long): Plan? {
        val c = readableDatabase.query("plans", null, "id=?", arrayOf(id.toString()), null, null, null)
        c.use {
            if (it.moveToFirst()) return Plan(
                id = it.getLong(0), name = it.getString(1), enabled = it.getInt(2) == 1,
                repeatType = RepeatType.valueOf(it.getString(3)), onceDate = it.getString(4),
                weekdaysMask = it.getInt(5), startMinute = it.getInt(6), endMinute = it.getInt(7),
                createdAt = it.getLong(8), updatedAt = it.getLong(9)
            )
        }
        return null
    }

    fun insertPlan(name: String, enabled: Boolean, repeatType: RepeatType, onceDate: String?, weekdaysMask: Int, startMinute: Int, endMinute: Int, apps: List<String>, now: Long): Long {
        val d = writableDatabase
        return inTransaction {
            val id = d.insert("plans", null, listOf(
                "name" to name, "enabled" to enabled, "repeat_type" to repeatType.name, "once_date" to onceDate,
                "weekdays_mask" to weekdaysMask, "start_minute" to startMinute, "end_minute" to endMinute,
                "created_at" to now, "updated_at" to now
            ).values())
            for (p in apps.distinct()) d.insert("plan_apps", null, listOf("plan_id" to id, "package_name" to p).values())
            id
        }
    }

    fun updatePlan(id: Long, name: String, enabled: Boolean, repeatType: RepeatType, onceDate: String?, weekdaysMask: Int, startMinute: Int, endMinute: Int, apps: List<String>, now: Long) {
        val d = writableDatabase
        inTransaction {
            d.update("plans", listOf(
                "name" to name, "enabled" to enabled, "repeat_type" to repeatType.name, "once_date" to onceDate,
                "weekdays_mask" to weekdaysMask, "start_minute" to startMinute, "end_minute" to endMinute, "updated_at" to now
            ).values(), "id=?", arrayOf(id.toString()))
            d.delete("plan_apps", "plan_id=?", arrayOf(id.toString()))
            for (p in apps.distinct()) d.insert("plan_apps", null, listOf("plan_id" to id, "package_name" to p).values())
        }
    }

    fun setPlanEnabled(id: Long, enabled: Boolean, now: Long) {
        writableDatabase.update("plans", listOf("enabled" to enabled, "updated_at" to now).values(), "id=?", arrayOf(id.toString()))
    }

    fun deletePlan(id: Long) {
        val d = writableDatabase
        inTransaction {
            d.delete("plans", "id=?", arrayOf(id.toString()))
            d.delete("plan_apps", "plan_id=?", arrayOf(id.toString()))
        }
    }

    fun getPlanApps(planId: Long): List<String> {
        val c = readableDatabase.query("plan_apps", arrayOf("package_name"), "plan_id=?", arrayOf(planId.toString()), null, null, "package_name ASC")
        return c.mapAll { it.getString(0) }
    }

    // ---------------- occurrences ----------------
    fun getOccurrences(): List<PlanOccurrence> {
        val c = readableDatabase.query("plan_occurrences", null, null, null, null, null, "scheduled_start DESC")
        return c.mapAll { it.toOccurrence() }
    }

    private fun Cursor.toOccurrence() = PlanOccurrence(
        id = getLong(0), planId = getLong(1), scheduledStart = getLong(2), scheduledEnd = getLong(3),
        status = OccurrenceStatus.valueOf(getString(4)), createdAt = getLong(5)
    )

    fun getOccurrence(id: Long): PlanOccurrence? {
        val c = readableDatabase.query("plan_occurrences", null, "id=?", arrayOf(id.toString()), null, null, null)
        c.use { if (it.moveToFirst()) return it.toOccurrence() }
        return null
    }

    fun findOccurrence(planId: Long, start: Long): PlanOccurrence? {
        val c = readableDatabase.query("plan_occurrences", null, "plan_id=? AND scheduled_start=?", arrayOf(planId.toString(), start.toString()), null, null, null)
        c.use { if (it.moveToFirst()) return it.toOccurrence() }
        return null
    }

    fun getOccurrencesForPlan(planId: Long): List<PlanOccurrence> {
        val c = readableDatabase.query("plan_occurrences", null, "plan_id=?", arrayOf(planId.toString()), null, null, "scheduled_start DESC")
        return c.mapAll { it.toOccurrence() }
    }

    fun insertOccurrence(planId: Long, start: Long, end: Long, status: OccurrenceStatus, now: Long): Long {
        val d = writableDatabase
        val existing = findOccurrence(planId, start)
        if (existing != null) return existing.id
        return d.insert("plan_occurrences", null, listOf(
            "plan_id" to planId, "scheduled_start" to start, "scheduled_end" to end, "status" to status.name, "created_at" to now
        ).values())
    }

    fun updateOccurrenceStatus(id: Long, status: OccurrenceStatus) {
        writableDatabase.update("plan_occurrences", listOf("status" to status.name).values(), "id=?", arrayOf(id.toString()))
    }

    fun updateOccurrenceWindow(id: Long, start: Long, end: Long) {
        writableDatabase.update("plan_occurrences", listOf("scheduled_start" to start, "scheduled_end" to end).values(), "id=?", arrayOf(id.toString()))
    }

    // ---------------- sessions ----------------
    private fun Cursor.toSession() = UsageSession(
        id = getLong(0), packageName = getString(1), startedAt = getLong(2), plannedFreezeAt = getLong(3),
        endedAt = if (isNull(4)) null else getLong(4), requestedMinutes = getInt(5),
        endReason = if (isNull(6)) null else getString(6)
    )

    fun insertSession(pkg: String, startedAt: Long, plannedFreezeAt: Long, minutes: Int): Long =
        writableDatabase.insert("usage_sessions", null, listOf(
            "package_name" to pkg, "started_at" to startedAt, "planned_freeze_at" to plannedFreezeAt,
            "requested_minutes" to minutes
        ).values())

    fun getSession(id: Long): UsageSession? {
        val c = readableDatabase.query("usage_sessions", null, "id=?", arrayOf(id.toString()), null, null, null)
        c.use { if (it.moveToFirst()) return it.toSession() }
        return null
    }

    fun getActiveSessions(): List<UsageSession> {
        val c = readableDatabase.query("usage_sessions", null, "ended_at IS NULL", null, null, null, "planned_freeze_at ASC")
        return c.mapAll { it.toSession() }
    }

    fun getActiveSessionForPackage(pkg: String): UsageSession? {
        val c = readableDatabase.query("usage_sessions", null, "package_name=? AND ended_at IS NULL", arrayOf(pkg), null, null, "id DESC LIMIT 1")
        c.use { if (it.moveToFirst()) return it.toSession() }
        return null
    }

    fun endSession(id: Long, endedAt: Long, reason: SessionEndReason) {
        writableDatabase.update("usage_sessions", listOf("ended_at" to endedAt, "end_reason" to reason.name).values(),
            "id=? AND ended_at IS NULL", arrayOf(id.toString()))
    }

    fun getSessions(): List<UsageSession> {
        val c = readableDatabase.query("usage_sessions", null, null, null, null, null, "started_at DESC")
        return c.mapAll { it.toSession() }
    }

    // ---------------- cycles ----------------
    private fun Cursor.toCycle() = FreezeCycle(
        getLong(0), getLong(1), if (isNull(2)) null else getLong(2),
        EarlyUnfreezeMode.valueOf(getString(3)), getInt(4)
    )

    fun getOpenCycle(): FreezeCycle? {
        val c = readableDatabase.query("freeze_cycles", null, "ended_at IS NULL", null, null, null, "id DESC LIMIT 1")
        c.use { if (it.moveToFirst()) return it.toCycle() }
        return null
    }

    fun getCycle(id: Long): FreezeCycle? {
        val c = readableDatabase.query("freeze_cycles", null, "id=?", arrayOf(id.toString()), null, null, null)
        c.use { if (it.moveToFirst()) return it.toCycle() }
        return null
    }

    fun insertCycle(startedAt: Long, mode: EarlyUnfreezeMode, delayMinutes: Int): Long =
        writableDatabase.insert("freeze_cycles", null, listOf(
            "started_at" to startedAt, "mode" to mode.name, "delay_minutes" to delayMinutes
        ).values())

    fun closeCycle(id: Long, endedAt: Long) {
        writableDatabase.update("freeze_cycles", listOf("ended_at" to endedAt).values(), "id=? AND ended_at IS NULL", arrayOf(id.toString()))
    }

    // ---------------- leases ----------------
    private fun Cursor.toLease() = Lease(
        id = getLong(0), packageName = getString(1), source = LeaseSource.valueOf(getString(2)),
        sourceRef = if (isNull(3)) null else getString(3), batchId = if (isNull(4)) null else getString(4),
        cycleId = getLong(5), startAt = getLong(6), requestedEndAt = getLong(7), unfreezeAt = getLong(8),
        status = LeaseStatus.valueOf(getString(9)), attempts = getInt(10),
        lastError = if (isNull(11)) null else getString(11), createdAt = getLong(12),
        endedAt = if (isNull(13)) null else getLong(13)
    )

    fun insertLease(pkg: String, source: LeaseSource, sourceRef: String?, batchId: String?, cycleId: Long,
                    startAt: Long, requestedEndAt: Long, unfreezeAt: Long, status: LeaseStatus, now: Long): Long =
        writableDatabase.insert("leases", null, listOf(
            "package_name" to pkg, "source" to source.name, "source_ref" to sourceRef, "batch_id" to batchId,
            "cycle_id" to cycleId, "start_at" to startAt, "requested_end_at" to requestedEndAt,
            "unfreeze_at" to unfreezeAt, "status" to status.name, "created_at" to now
        ).values())

    fun getLease(id: Long): Lease? {
        val c = readableDatabase.query("leases", null, "id=?", arrayOf(id.toString()), null, null, null)
        c.use { if (it.moveToFirst()) return it.toLease() }
        return null
    }

    fun getActiveLeases(): List<Lease> {
        val c = readableDatabase.query("leases", null, "status IN ('PENDING_FREEZE','FROZEN','UNFREEZE_PENDING')", null, null, null, "unfreeze_at ASC, id ASC")
        return c.mapAll { it.toLease() }
    }

    fun getActiveLeasesForPackage(pkg: String): List<Lease> =
        getActiveLeases().filter { it.packageName == pkg }

    fun getLeasesForOccurrence(occId: Long): List<Lease> {
        val c = readableDatabase.query("leases", null, "source='PLAN' AND source_ref=?", arrayOf(occId.toString()), null, null, "id ASC")
        return c.mapAll { it.toLease() }
    }

    fun updateLeaseStatus(id: Long, status: LeaseStatus, endedAt: Long? = null, lastError: String? = null, attempts: Int? = null) {
        val cv = ContentValues()
        cv.put("status", status.name)
        if (endedAt != null) cv.put("ended_at", endedAt)
        if (lastError != null) cv.put("last_error", lastError)
        if (attempts != null) cv.put("attempts", attempts)
        writableDatabase.update("leases", cv, "id=?", arrayOf(id.toString()))
    }

    fun updateLeaseAttempt(id: Long, attempts: Int, lastError: String?) {
        writableDatabase.update("leases", listOf("attempts" to attempts, "last_error" to lastError).values(), "id=?", arrayOf(id.toString()))
    }

    // ---------------- early unfreeze requests ----------------
    private fun Cursor.toRequest() = EarlyUnfreezeRequest(
        id = getLong(0), cycleId = getLong(1), requestedAt = getLong(2), readyAt = getLong(3),
        status = RequestStatus.valueOf(getString(4)), completedAt = if (isNull(5)) null else getLong(5)
    )

    fun insertRequest(cycleId: Long, requestedAt: Long, readyAt: Long): Long =
        writableDatabase.insert("early_unfreeze_requests", null, listOf(
            "cycle_id" to cycleId, "requested_at" to requestedAt, "ready_at" to readyAt, "status" to RequestStatus.WAITING.name
        ).values())

    fun getOpenRequest(cycleId: Long): EarlyUnfreezeRequest? {
        val c = readableDatabase.query("early_unfreeze_requests", null,
            "cycle_id=? AND status IN ('WAITING','READY')", arrayOf(cycleId.toString()), null, null, "id DESC LIMIT 1")
        c.use { if (it.moveToFirst()) return it.toRequest() }
        return null
    }

    fun updateRequestStatus(id: Long, status: RequestStatus, completedAt: Long? = null) {
        val cv = ContentValues()
        cv.put("status", status.name)
        if (completedAt != null) cv.put("completed_at", completedAt)
        writableDatabase.update("early_unfreeze_requests", cv, "id=?", arrayOf(id.toString()))
    }

    // ---------------- freeze records ----------------
    private fun Cursor.toRecord() = FreezeRecord(
        id = getLong(0), leaseId = getLong(1), cycleId = getLong(2), packageName = getString(3),
        source = LeaseSource.valueOf(getString(4)), freezeAt = getLong(5), requestedUnfreezeAt = getLong(6),
        actualUnfreezeAt = if (isNull(7)) null else getLong(7), extendedByPlan = getInt(8) == 1,
        earlyRelease = getInt(9) == 1, releaseRequestId = if (isNull(10)) null else getLong(10)
    )

    fun insertFreezeRecord(leaseId: Long, cycleId: Long, pkg: String, source: LeaseSource, freezeAt: Long, requestedUnfreezeAt: Long) {
        val exists = readableDatabase.rawQuery("SELECT COUNT(*) FROM freeze_records WHERE lease_id=?", arrayOf(leaseId.toString()))
        var n = 0
        exists.use { if (it.moveToFirst()) n = it.getInt(0) }
        if (n > 0) return
        writableDatabase.insert("freeze_records", null, listOf(
            "lease_id" to leaseId, "cycle_id" to cycleId, "package_name" to pkg, "source" to source.name,
            "freeze_at" to freezeAt, "requested_unfreeze_at" to requestedUnfreezeAt
        ).values())
    }

    fun markRecordsEarlyRelease(leaseIds: Collection<Long>, requestId: Long?) {
        if (leaseIds.isEmpty()) return
        val cv = ContentValues()
        cv.put("early_release", 1)
        if (requestId == null) cv.putNull("release_request_id") else cv.put("release_request_id", requestId)
        for (id in leaseIds) {
            writableDatabase.update("freeze_records", cv, "lease_id=? AND actual_unfreeze_at IS NULL", arrayOf(id.toString()))
        }
    }

    fun markPendingEarlyReleaseForPackage(pkg: String, requestId: Long?) {
        val leaseIds = getActiveLeasesForPackage(pkg).map { it.id }
        markRecordsEarlyRelease(leaseIds, requestId)
    }

    /** 应用实际解冻后，结算该包所有未结算记录；extendedByPlan：实际解冻晚于请求解冻，且存在覆盖该区间的计划租约 */
    fun settleRecordsForPackage(pkg: String, actualUnfreezeAt: Long) {
        val d = readableDatabase
        val pending = d.rawQuery(
            "SELECT id, requested_unfreeze_at FROM freeze_records WHERE package_name=? AND actual_unfreeze_at IS NULL",
            arrayOf(pkg)
        ).mapAll { it.getLong(0) to it.getLong(1) }
        if (pending.isEmpty()) return
        val planLeases = d.rawQuery(
            "SELECT unfreeze_at FROM leases WHERE package_name=? AND source='PLAN'", arrayOf(pkg)
        ).mapAll { it.getLong(0) }
        for ((id, requested) in pending) {
            val extended = actualUnfreezeAt > requested + 1000L && planLeases.any { it > requested && it <= actualUnfreezeAt }
            d.update("freeze_records", listOf(
                "actual_unfreeze_at" to actualUnfreezeAt, "extended_by_plan" to if (extended) 1 else 0
            ).values(), "id=?", arrayOf(id.toString()))
        }
    }

    fun getRecords(): List<FreezeRecord> {
        val c = readableDatabase.query("freeze_records", null, null, null, null, null, "freeze_at DESC")
        return c.mapAll { it.toRecord() }
    }

    // ---------------- managed freeze state ----------------
    fun getActualFrozen(pkg: String): Boolean {
        val c = readableDatabase.rawQuery("SELECT actual_frozen FROM managed_freeze_state WHERE package_name=?", arrayOf(pkg))
        c.use { if (it.moveToFirst()) return it.getInt(0) == 1 }
        return false
    }

    fun getAllActualFrozen(): Set<String> {
        val c = readableDatabase.rawQuery("SELECT package_name FROM managed_freeze_state WHERE actual_frozen=1", null)
        return c.mapAll { it.getString(0) }.toSet()
    }

    fun setActualFrozen(pkg: String, frozen: Boolean, now: Long, error: String? = null) {
        val d = writableDatabase
        val cv = listOf("package_name" to pkg, "actual_frozen" to frozen, "last_verified_at" to now, "last_error" to error).values()
        val updated = d.update("managed_freeze_state", cv, "package_name=?", arrayOf(pkg))
        if (updated == 0) d.insert("managed_freeze_state", null, cv)
    }

    // ---------------- backup / clear ----------------
    fun exportAll(): Map<String, List<Map<String, Any?>>> {
        val d = readableDatabase
        val out = LinkedHashMap<String, List<Map<String, Any?>>>()
        val tables = listOf(
            "presets", "monitored_apps", "freeze_lists", "freeze_list_apps", "plans", "plan_apps",
            "freeze_cycles", "usage_sessions", "freeze_records", "plan_occurrences"
        )
        for (t in tables) {
            val c = d.rawQuery("SELECT * FROM $t", null)
            val rows = ArrayList<Map<String, Any?>>()
            c.use {
                while (it.moveToNext()) {
                    val row = LinkedHashMap<String, Any?>()
                    for (i in 0 until it.columnCount) {
                        val name = it.getColumnName(i)
                        row[name] = when (it.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> null
                            Cursor.FIELD_TYPE_INTEGER -> it.getLong(i)
                            Cursor.FIELD_TYPE_FLOAT -> it.getDouble(i)
                            else -> it.getString(i)
                        }
                    }
                    rows += row
                }
            }
            out[t] = rows
        }
        return out
    }

    fun clearAllData() {
        val d = writableDatabase
        inTransaction {
            val tables = listOf("leases", "early_unfreeze_requests", "freeze_records", "freeze_cycles",
                "usage_sessions", "plan_occurrences", "plan_apps", "plans", "freeze_list_apps", "freeze_lists",
                "monitored_apps", "presets", "managed_freeze_state")
            for (t in tables) d.delete(t, null, null)
            seedPresets(d)
        }
    }

    fun replaceWithBackup(data: Map<String, List<Map<String, Any?>>>) {
        val d = writableDatabase
        inTransaction {
            val tables = listOf("leases", "early_unfreeze_requests", "freeze_records", "freeze_cycles",
                "usage_sessions", "plan_occurrences", "plan_apps", "plans", "freeze_list_apps", "freeze_lists",
                "monitored_apps", "presets", "managed_freeze_state")
            for (t in tables) d.delete(t, null, null)
            val importOrder = listOf("presets", "monitored_apps", "freeze_lists", "freeze_list_apps", "plans", "plan_apps",
                "freeze_cycles", "usage_sessions", "freeze_records", "plan_occurrences")
            for (t in importOrder) {
                val rows = data[t] ?: continue
                for (row in rows) {
                    val cv = ContentValues()
                    for ((k, v) in row) when (v) {
                        null -> cv.putNull(k)
                        is Number -> cv.put(k, v.toLong())
                        else -> cv.put(k, v.toString())
                    }
                    d.insertWithOnConflict(t, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
            if (getPresets(PresetKind.USAGE).isEmpty() || getPresets(PresetKind.FREEZE).isEmpty()) seedPresets(d)
        }
    }

    companion object {
        private const val DB_NAME = "refocus.db"
    }
}
