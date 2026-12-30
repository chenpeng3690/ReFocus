package com.refocus.app.ui

import android.app.DatePickerDialog
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.refocus.app.R
import com.refocus.app.core.AppProtection
import com.refocus.app.core.GuardEngine
import com.refocus.app.core.TimeUtils
import com.refocus.app.data.FreezeRecord
import com.refocus.app.data.LeaseSource
import com.refocus.app.data.OccurrenceStatus
import com.refocus.app.data.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private data class DayBucket(val label: String, val usageMs: Long, val freezeMs: Long)

private data class AppAgg(
    val pkg: String, val useCount: Int, val useMs: Long, val maxUseMs: Long, val freezeCount: Int
)

@Composable
fun StatsScreen(
    snapshot: Snapshot, now: Long, vm: AppViewModel,
    onOpenRecords: () -> Unit
) {
    val c = RcTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rangeIndex by remember { mutableStateOf(1) }
    var customRange by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var chartMode by remember { mutableStateOf(0) } // 0 按时长 1 按次数
    var menu by remember { mutableStateOf(false) }
    var pendingCustomStart by remember { mutableStateOf<Long?>(null) }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) { GuardEngine.exportCsv() }
                val ok = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } }.isSuccess
                }
                showToast(context, if (ok) "已导出 CSV" else "导出失败")
            }
        }
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) { GuardEngine.exportBackup() }
                val ok = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } }.isSuccess
                }
                showToast(context, if (ok) "已导出备份" else "导出失败")
            }
        }
    }

    val rangeStart: Long
    val rangeEnd: Long
    if (customRange != null) {
        rangeStart = customRange!!.first; rangeEnd = customRange!!.second
    } else {
        val todayStart = TimeUtils.startOfDay(now)
        rangeEnd = now
        rangeStart = when (rangeIndex) {
            0 -> todayStart
            1 -> todayStart - 6 * 86_400_000L
            else -> todayStart - 29 * 86_400_000L
        }
    }

    // ---------------- 聚合 ----------------
    val sessionsIn = snapshot.sessions.filter { it.startedAt in rangeStart..rangeEnd }
    val recordsIn = snapshot.records.filter { it.freezeAt in rangeStart..rangeEnd }

    val useCount = sessionsIn.size
    val useMs = sessionsIn.sumOf { ((it.endedAt ?: now).coerceAtMost(rangeEnd) - it.startedAt).coerceAtLeast(0) }
    val freezeCount = recordsIn.size
    val freezeMs = recordsIn.sumOf { ((it.actualUnfreezeAt ?: now).coerceAtMost(rangeEnd) - it.freezeAt).coerceAtLeast(0) }
    val extendedRecords = recordsIn.filter { it.extendedByPlan }
    val extendedMs = extendedRecords.sumOf { ((it.actualUnfreezeAt ?: now) - it.requestedUnfreezeAt).coerceAtLeast(0) }
    val earlyRecords = recordsIn.filter { it.earlyRelease }
    val avgUse = if (useCount > 0) useMs / useCount else 0L
    val maxFreeze = recordsIn.maxOfOrNull { ((it.actualUnfreezeAt ?: now) - it.freezeAt).coerceAtLeast(0) } ?: 0L

    // 每日趋势（最多 31 天）
    val minuteBucket = now / 60_000
    val chartDays: List<DayBucket> = remember(snapshot.sessions, snapshot.records, rangeStart, rangeEnd, minuteBucket) {
        val startDay = TimeUtils.startOfDay(rangeStart)
        val endDay = TimeUtils.startOfDay(rangeEnd.coerceAtMost(now))
        val totalDays = ((endDay - startDay) / 86_400_000L).toInt() + 1
        val days = if (totalDays > 31) totalDays - 31 else 0
        val list = ArrayList<DayBucket>()
        for (i in days until totalDays) {
            val dayStart = startDay + i * 86_400_000L
            val dayEnd = dayStart + 86_400_000L
            val usage = snapshot.sessions.filter { it.startedAt in dayStart until dayEnd }
                .sumOf { ((it.endedAt ?: now).coerceAtMost(dayEnd) - it.startedAt).coerceAtLeast(0) }
            val freeze = snapshot.records.filter { it.freezeAt in dayStart until dayEnd }
                .sumOf { ((it.actualUnfreezeAt ?: now).coerceAtMost(dayEnd) - it.freezeAt).coerceAtLeast(0) }
            val label = if (totalDays <= 7) {
                TimeUtils.weekdayShort(java.time.Instant.ofEpochMilli(dayStart).atZone(TimeUtils.zone()).toLocalDate())
            } else {
                ""
            }
            list += DayBucket(label, usage, freeze)
        }
        list
    }
    val chartMax = maxOf(1L, chartDays.maxOfOrNull { maxOf(it.usageMs, it.freezeMs) } ?: 1L)

    // 应用聚合
    val appAggs: List<AppAgg> = remember(snapshot.sessions, snapshot.records, rangeStart, rangeEnd, minuteBucket) {
        val pkgs = (sessionsIn.map { it.packageName } + recordsIn.map { it.packageName }).distinct()
        pkgs.map { pkg ->
            val ss = sessionsIn.filter { it.packageName == pkg }
            val rrs = recordsIn.filter { it.packageName == pkg }
            AppAgg(
                pkg = pkg,
                useCount = ss.size,
                useMs = ss.sumOf { ((it.endedAt ?: now).coerceAtMost(rangeEnd) - it.startedAt).coerceAtLeast(0) },
                maxUseMs = ss.maxOfOrNull { ((it.endedAt ?: now) - it.startedAt).coerceAtLeast(0) } ?: 0L,
                freezeCount = rrs.size
            )
        }.sortedWith(if (chartMode == 0) compareByDescending<AppAgg> { it.useMs }.thenByDescending { it.freezeCount }
        else compareByDescending<AppAgg> { it.freezeCount }.thenByDescending { it.useMs }).take(5)
    }

    // ---------------- UI ----------------
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("统计", color = c.text, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                    Spacer(Modifier.height(4.dp))
                    RcText("查看使用、冻结与提前解冻记录", 11.5.sp, c.text3)
                }
                RcIconButton(R.drawable.ic_upload, onClick = { menu = true })
            }
        }
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RcSegmented(
                listOf("今日", "近 7 天", "近 30 天"), rangeIndex,
                onSelect = { rangeIndex = it; customRange = null }
            )
            if (customRange != null) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.blueSoft).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RcIcon(R.drawable.ic_cal, size = 14.dp, tint = c.blueDeep)
                    Spacer(Modifier.width(7.dp))
                    RcText(
                        "自定义：${TimeUtils.formatMd(customRange!!.first)} – ${TimeUtils.formatMd(customRange!!.second - 1)}",
                        11.5.sp, c.blueDeep, FontWeight.SemiBold, modifier = Modifier.weight(1f)
                    )
                    Box(Modifier.size(22.dp).clip(CircleShape).background(c.raised.copy(alpha = 0.6f)).clickable { customRange = null }, contentAlignment = Alignment.Center) {
                        RcIcon(R.drawable.ic_x, size = 11.dp, tint = c.blueDeep)
                    }
                }
            }

            // 概览 2x2
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    StatTile("使用", R.drawable.ic_timer, "${useCount} 次 · ${TimeUtils.formatDurationFromMs(useMs)}", "平均每次 ${TimeUtils.formatDurationFromMs(avgUse)}", Modifier.weight(1f))
                    StatTile("冻结", R.drawable.ic_lock, "${freezeCount} 次 · ${TimeUtils.formatDurationFromMs(freezeMs)}", "最长一次 ${TimeUtils.formatDurationFromMs(maxFreeze)}", Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    StatTile("顺延", R.drawable.ic_clock, "${extendedRecords.size} 次 · ${TimeUtils.formatDurationFromMs(extendedMs)}", "由计划吸收剩余时长", Modifier.weight(1f))
                    StatTile("紧急解冻", R.drawable.ic_bolt, "${earlyRecords.size} 次", if (earlyRecords.isEmpty()) "没有被提前解除的冻结" else "含随时解冻与延迟确认", Modifier.weight(1f))
                }
            }

            // 趋势图
            RcCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("使用与冻结时长", color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            LegendDot(c.blue, "使用")
                            LegendDot(Color(0xFFA99BF9), "冻结")
                        }
                    }
                    if (chartDays.all { it.usageMs == 0L && it.freezeMs == 0L }) {
                        Box(Modifier.fillMaxWidth().height(84.dp), contentAlignment = Alignment.Center) {
                            RcText("这段时间还没有记录", 11.5.sp, c.text3)
                        }
                    } else {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            chartDays.forEach { bucket ->
                                val uH = (bucket.usageMs.toFloat() / chartMax * 64f).dp
                                val fH = (bucket.freezeMs.toFloat() / chartMax * 64f).dp
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Row(Modifier.height(68.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
                                        if (bucket.usageMs > 0) Box(Modifier.width(7.dp).height(uH.coerceAtLeast(2.dp)).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 2.dp, bottomEnd = 2.dp)).background(c.blue))
                                        if (bucket.freezeMs > 0) Box(Modifier.width(7.dp).height(fH.coerceAtLeast(2.dp)).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 2.dp, bottomEnd = 2.dp)).background(Color(0xFFA99BF9)))
                                    }
                                    Spacer(Modifier.height(5.dp))
                                    RcText(bucket.label, 9.sp, c.muted2, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                }
            }

            // 应用排行
            if (appAggs.isNotEmpty()) {
                RcCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 15.dp, vertical = 11.dp)) {
                        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("应用排行", color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MiniToggle("按时长", chartMode == 0) { chartMode = 0 }
                                MiniToggle("按次数", chartMode == 1) { chartMode = 1 }
                            }
                        }
                        val maxVal = (if (chartMode == 0) appAggs.maxOfOrNull { it.useMs } else appAggs.maxOfOrNull { it.freezeCount }?.toLong()) ?: 1L
                        appAggs.forEach { agg ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                AppIcon(agg.pkg, 24.dp)
                                Spacer(Modifier.width(9.dp))
                                Text(AppProtection.appLabel(context, agg.pkg), color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.width(66.dp))
                                val value = if (chartMode == 0) agg.useMs else agg.freezeCount.toLong()
                                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.fill)) {
                                    Box(Modifier.fillMaxWidth((value.toFloat() / maxVal.coerceAtLeast(1L)).coerceIn(0.04f, 1f)).height(6.dp).clip(RoundedCornerShape(3.dp)).background(c.blue))
                                }
                                Spacer(Modifier.width(8.dp))
                                RcText(
                                    if (chartMode == 0) TimeUtils.formatDurationFromMs(agg.useMs) else "${agg.freezeCount} 次",
                                    10.5.sp, c.text2, FontWeight.SemiBold, modifier = Modifier.width(42.dp), textAlign = TextAlign.End
                                )
                            }
                        }
                    }
                }
            }

            // 最近记录预览
            RcCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 15.dp, vertical = 3.dp)) {
                    val preview = recordsIn.sortedByDescending { it.freezeAt }.take(2)
                    if (preview.isEmpty()) {
                        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center) {
                            RcText("还没有冻结记录", 11.5.sp, c.text3)
                        }
                    } else {
                        preview.forEachIndexed { index, rec ->
                            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                            RecordRow(rec, now)
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    Row(
                        Modifier.fillMaxWidth().clickable { onOpenRecords() }.padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically
                    ) {
                        RcText("查看全部明细", 11.5.sp, c.blueDeep, FontWeight.SemiBold)
                        RcIcon(R.drawable.ic_chev, size = 13.dp, tint = c.blueDeep)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }

    if (menu) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += ("导出 CSV 明细" to { csvLauncher.launch("refocus-records.csv") })
        actions += ("导出 JSON 备份" to { backupLauncher.launch("refocus-backup.json") })
        actions += ("选择自定义日期区间" to {
            val today = LocalDate.now()
            val dlgTheme = if (c.isDark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
            DatePickerDialog(context, dlgTheme, { _, y, m, d ->
                val start = TimeUtils.startOfDay(TimeUtils.millisOf(LocalDate.of(y, m + 1, d), 0, 0))
                pendingCustomStart = start
                DatePickerDialog(context, dlgTheme, { _, y2, m2, d2 ->
                    val end = TimeUtils.millisOf(LocalDate.of(y2, m2 + 1, d2), 0, 0) + 86_400_000L
                    if (end <= start) showToast(context, "结束日期需不早于开始日期")
                    else customRange = start to end
                }, y, m, d).show()
            }, today.year, today.monthValue - 1, today.dayOfMonth).show()
        })
        RcMenuDialog("统计与导出", actions, onDismiss = { menu = false })
    }
}

@Composable
private fun StatTile(title: String, icon: Int, value: String, sub: String, modifier: Modifier = Modifier) {
    val c = RcTheme.colors
    RcCard(modifier, radius = 20.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RcIcon(icon, size = 12.dp, tint = c.muted)
                Spacer(Modifier.width(4.dp))
                Text(title, color = c.muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(5.dp))
            Text(value, color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp, maxLines = 1)
            Spacer(Modifier.height(3.dp))
            RcText(sub, 10.sp, c.muted2, maxLines = 1)
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    val c = RcTheme.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(RoundedCornerShape(2.5.dp)).background(color))
        Spacer(Modifier.width(4.dp))
        RcText(label, 9.5.sp, c.muted)
    }
}

@Composable
private fun MiniToggle(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = RcTheme.colors
    Text(
        text, color = if (selected) c.blueDeep else c.muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) c.blueSoft else c.fill2)
            .clickable(onClick = onClick).padding(horizontal = 7.dp, vertical = 3.dp)
    )
}

@Composable
fun RecordRow(rec: FreezeRecord, now: Long) {
    val c = RcTheme.colors
    val context = LocalContext.current
    val label = AppProtection.appLabel(context, rec.packageName)
    val end = rec.actualUnfreezeAt ?: now
    val minutes = ((end - rec.freezeAt).coerceAtLeast(0)) / 60000
    val sourceText = when (rec.source) {
        LeaseSource.MANUAL -> "手动冻结"
        LeaseSource.TIMED_USAGE -> "限时冻结"
        LeaseSource.PLAN -> "计划冻结"
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(rec.packageName, 22.dp)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "$label · " + (if (rec.earlyRelease) "提前解冻" else sourceText),
                color = c.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            RcText(
                "${TimeUtils.formatRecordTime(rec.freezeAt)}–${if (rec.actualUnfreezeAt != null) TimeUtils.formatRecordTime(rec.actualUnfreezeAt) else "冻结中"} · $sourceText" +
                    (if (rec.extendedByPlan) " · 顺延" else "") + (if (rec.earlyRelease) " · 提前释放" else ""),
                10.sp, c.text3, maxLines = 1
            )
        }
        Spacer(Modifier.width(8.dp))
        RcText("${minutes} 分钟", 11.5.sp, c.textStrong, FontWeight.Bold)
    }
}

// ======================= 明细记录页 =======================
@Composable
fun RecordsScreen(snapshot: Snapshot, now: Long, onBack: () -> Unit) {
    val c = RcTheme.colors
    var sourceFilter by remember { mutableStateOf<LeaseSource?>(null) }
    var earlyOnly by remember { mutableStateOf(false) }
    val filtered = snapshot.records.filter { rec ->
        (sourceFilter == null || rec.source == sourceFilter) && (!earlyOnly || rec.earlyRelease)
    }.sortedByDescending { it.freezeAt }

    Column(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        RcSubPageHeader("明细记录", "共 ${filtered.size} 条 · 时间倒序", onBack = onBack)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            RcChip("全部", sourceFilter == null, { sourceFilter = null }, suffix = null)
            RcChip("限时冻结", sourceFilter == LeaseSource.TIMED_USAGE, { sourceFilter = LeaseSource.TIMED_USAGE })
            RcChip("手动冻结", sourceFilter == LeaseSource.MANUAL, { sourceFilter = LeaseSource.MANUAL })
            RcChip("计划冻结", sourceFilter == LeaseSource.PLAN, { sourceFilter = LeaseSource.PLAN })
            RcChip("提前解冻", earlyOnly, { earlyOnly = !earlyOnly })
        }
        Spacer(Modifier.height(10.dp))
        if (filtered.isEmpty()) {
            RcCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    RcIconTile(R.drawable.ic_chart, c.blue, c.blueSoft, size = 44.dp)
                    Spacer(Modifier.height(10.dp))
                    Text("没有匹配的记录", color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    RcText("改变筛选条件，或先去冻结一个应用", 11.sp, c.text3)
                }
            }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                RcCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 15.dp, vertical = 4.dp)) {
                        filtered.forEachIndexed { index, rec ->
                            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                            RecordRow(rec, now)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
