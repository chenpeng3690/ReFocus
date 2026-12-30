package com.refocus.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.refocus.app.R
import com.refocus.app.core.AppProtection
import com.refocus.app.core.GuardEngine
import com.refocus.app.core.TimeUtils
import com.refocus.app.data.LockKind
import com.refocus.app.data.OccurrenceStatus
import com.refocus.app.data.Plan
import com.refocus.app.data.PlanUi
import com.refocus.app.data.RepeatType
import com.refocus.app.data.Snapshot
import java.time.LocalDate

private sealed interface PlanDialog {
    data class Disable(val ui: PlanUi) : PlanDialog
    data class EnableWindow(val ui: PlanUi) : PlanDialog
    data class Delete(val ui: PlanUi) : PlanDialog
    data class Duplicate(val ui: PlanUi) : PlanDialog
}

private fun relativeNext(next: Long, now: Long): String {
    val diff = next - now
    if (diff <= 0) return "即将开始"
    val minutes = diff / 60000
    return when {
        minutes < 60 -> "约 $minutes 分钟后"
        minutes < 24 * 60 -> "约 ${minutes / 60} 小时后"
        else -> "约 ${minutes / 1440} 天后"
    }
}

@Composable
fun PlansScreen(
    snapshot: Snapshot, now: Long, vm: AppViewModel, onNewPlan: () -> Unit, onEditPlan: (Long) -> Unit
) {
    val c = RcTheme.colors
    val context = LocalContext.current
    var dialog by remember { mutableStateOf<PlanDialog?>(null) }
    val locked = snapshot.locked
    val lockedMsg = snapshot.lockReason ?: "计划已锁定"

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("计划", color = c.text, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                    Spacer(Modifier.height(4.dp))
                    RcText("到点自动冻结，按固定时段守护", 11.5.sp, c.text3)
                }
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .background(if (locked) c.fill3 else c.raised)
                        .border(1.dp, c.line, CircleShape)
                        .clickable {
                            if (locked) showToast(context, lockedMsg) else onNewPlan()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    RcIcon(R.drawable.ic_plus, size = 18.dp, tint = if (locked) c.faint else c.textStrong)
                }
            }
        }

        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (locked) {
                RcCard(Modifier.fillMaxWidth(), radius = 20.dp) {
                    Row(
                        Modifier.fillMaxWidth().background(c.amberSoft).padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(32.dp).clip(RoundedCornerShape(11.dp)).background(c.amberBadge), contentAlignment = Alignment.Center) {
                            RcIcon(R.drawable.ic_lock, size = 16.dp, tint = c.amber)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                when (snapshot.lockKind) {
                                    LockKind.WARN_PRELOCK -> snapshot.lockReason ?: "计划即将开始，已锁定"
                                    else -> snapshot.lockReason ?: "冻结进行中，计划已锁定"
                                },
                                color = c.amberText, fontSize = 12.5.sp, fontWeight = FontWeight.Bold
                            )
                            RcText(
                                if (snapshot.lockKind == LockKind.WARN_PRELOCK) "预告期间已锁定，计划将按时开始；解冻后可修改"
                                else "全部解冻后可修改，进行中的计划不可被中断",
                                10.5.sp, c.amberText2, modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }

            if (snapshot.plans.isEmpty()) {
                RcCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        RcIconTile(R.drawable.ic_cal, c.blue, c.blueSoft, size = 44.dp)
                        Spacer(Modifier.height(10.dp))
                        Text("还没有计划", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        RcText("设置固定时段，自动冻结计划名单内的应用", 11.sp, c.text3)
                        Spacer(Modifier.height(12.dp))
                        RcButton(
                            "新建第一个计划", { if (locked) showToast(context, lockedMsg) else onNewPlan() },
                            Modifier.width(190.dp), enabled = !locked, icon = R.drawable.ic_plus, height = 42.dp
                        )
                    }
                }
            }

            snapshot.plans.forEach { ui ->
                val plan = ui.plan
                val running = ui.running
                val warned = ui.warned
                val shape = RoundedCornerShape(22.dp)
                val bgBrush = if (running != null) Brush.linearGradient(listOf(c.planRunStart, c.planRunEnd)) else Brush.linearGradient(listOf(c.card, c.card))
                Column(
                    Modifier.fillMaxWidth()
                        .shadow(if (c.isDark) 8.dp else 6.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.35f else 0.05f), spotColor = Color.Black.copy(alpha = if (c.isDark) 0.35f else 0.06f))
                        .clip(shape).background(bgBrush)
                        .border(1.dp, if (running != null) c.planRunBorder else c.cardBorder, shape)
                        .padding(horizontal = 15.dp, vertical = 13.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Text(plan.name, color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            if (running != null) {
                                Spacer(Modifier.width(7.dp))
                                Row(
                                    Modifier.clip(RoundedCornerShape(50)).background(c.blueSoft).padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(5.dp).clip(CircleShape).background(c.blue))
                                    Spacer(Modifier.width(4.dp))
                                    Text("进行中", color = c.blueDeep, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                }
                            } else if (warned != null) {
                                Spacer(Modifier.width(7.dp))
                                Row(
                                    Modifier.clip(RoundedCornerShape(50)).background(c.amberSoft).padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(Modifier.size(5.dp).clip(CircleShape).background(c.amber))
                                    Spacer(Modifier.width(4.dp))
                                    Text("即将开始", color = c.amber, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (locked) {
                            RcIcon(R.drawable.ic_lock, size = 12.dp, tint = c.muted2)
                            Spacer(Modifier.width(6.dp))
                        }
                        RcSwitch(
                            checked = plan.enabled,
                            onCheckedChange = if (locked) null else { on ->
                                if (!on) dialog = PlanDialog.Disable(ui)
                                else {
                                    val cur = TimeUtils.currentWindow(plan, System.currentTimeMillis())
                                    if (cur != null) dialog = PlanDialog.EnableWindow(ui)
                                    else vm.action { GuardEngine.setPlanEnabled(plan.id, true, false) }
                                }
                            },
                            locked = locked
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RcIcon(R.drawable.ic_clock, size = 13.dp, tint = c.muted2)
                        Spacer(Modifier.width(6.dp))
                        RcText(TimeUtils.planScheduleText(plan), 11.5.sp, c.text2)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RcText("冻结 ", 10.5.sp, c.text3)
                        RcText("${ui.apps.size} 个应用", 10.5.sp, c.text2, FontWeight.SemiBold)
                        Spacer(Modifier.width(7.dp))
                        Box(Modifier.size(3.dp).clip(CircleShape).background(c.faint))
                        Spacer(Modifier.width(7.dp))
                        val foot = when {
                            running != null -> "进行中，${TimeUtils.formatHm(running.scheduledEnd)} 结束"
                            warned != null -> "即将开始，${TimeUtils.formatHm(warned.scheduledStart)} 开始"
                            !plan.enabled -> "已关闭，不会触发"
                            ui.nextStartAt != null -> "下次 ${TimeUtils.formatHm(ui.nextStartAt)}（${relativeNext(ui.nextStartAt, now)}）"
                            else -> "没有后续发生"
                        }
                        RcText(foot, 10.5.sp, c.text2, FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    Spacer(Modifier.height(9.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PlanAction(R.drawable.ic_edit, "编辑", !locked, Modifier.weight(1f)) {
                            if (locked) showToast(context, lockedMsg) else onEditPlan(plan.id)
                        }
                        PlanAction(R.drawable.ic_copy, "复制", !locked, Modifier.weight(1f)) {
                            if (locked) showToast(context, lockedMsg) else dialog = PlanDialog.Duplicate(ui)
                        }
                        PlanAction(R.drawable.ic_trash, "删除", !locked, Modifier.weight(1f)) {
                            if (locked) showToast(context, lockedMsg) else dialog = PlanDialog.Delete(ui)
                        }
                    }
                }
            }

            if (snapshot.plans.isNotEmpty()) {
                RcText("锁定期间仍可查看计划与倒计时；全部解冻后自动恢复编辑", 11.sp, c.text3, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
            Spacer(Modifier.height(18.dp))
        }
    }

    when (val d = dialog) {
        is PlanDialog.Disable -> RcDialog(
            title = "停用「${d.ui.plan.name}」？",
            message = "关闭后不再产生未来发生；当前正在进行的计划不受影响。",
            confirmText = "停用", onConfirm = {
                dialog = null
                vm.action { GuardEngine.setPlanEnabled(d.ui.plan.id, false, false) }
            }, onDismiss = { dialog = null }
        )
        is PlanDialog.EnableWindow -> RcDialog(
            title = "当前正处于该计划时段",
            message = "「${d.ui.plan.name}」的时段正在进行中。是否立即冻结名单内应用，直到本时段结束？",
            confirmText = "立即冻结", dismissText = "暂不冻结",
            onConfirm = {
                dialog = null
                vm.action { GuardEngine.setPlanEnabled(d.ui.plan.id, true, true) }
            },
            onDismiss = {
                dialog = null
                vm.action { GuardEngine.setPlanEnabled(d.ui.plan.id, true, false) }
            }
        )
        is PlanDialog.Delete -> RcDialog(
            title = "删除「${d.ui.plan.name}」？",
            message = "删除后不会产生未来发生；历史统计仍保留。",
            confirmText = "删除", onConfirm = {
                dialog = null
                vm.action { GuardEngine.deletePlan(d.ui.plan.id) }
            }, onDismiss = { dialog = null }
        )
        is PlanDialog.Duplicate -> RcDialog(
            title = "复制「${d.ui.plan.name}」？",
            message = "将创建一个停用状态的副本，确认可再次编辑并启用。",
            confirmText = "复制", onConfirm = {
                dialog = null
                vm.action { GuardEngine.duplicatePlan(d.ui.plan.id) }
            }, onDismiss = { dialog = null }
        )
        null -> Unit
    }
}

@Composable
private fun PlanAction(icon: Int, label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = RcTheme.colors
    val fg = if (enabled) c.textStrong else c.disabledText
    Row(
        modifier = modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(c.fill2).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center
    ) {
        RcIcon(icon, size = 12.dp, tint = fg)
        Spacer(Modifier.width(4.dp))
        Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ======================= 计划编辑 =======================
@Composable
fun PlanEditScreen(snapshot: Snapshot, existingId: Long?, vm: AppViewModel, onBack: () -> Unit) {
    val c = RcTheme.colors
    val context = LocalContext.current
    val existing: Plan? = existingId?.let { id -> snapshot.allPlans.firstOrNull { it.id == id } }
    val wallNow = System.currentTimeMillis()
    val initialStart = remember {
        existing?.startMinute ?: run {
            val cal = java.util.Calendar.getInstance()
            val m = cal.get(java.util.Calendar.MINUTE) + cal.get(java.util.Calendar.HOUR_OF_DAY) * 60
            ((m / 30 + 1) * 30) % 1440
        }
    }
    var name by remember { mutableStateOf(existing?.name ?: "计划 ${snapshot.allPlans.size + 1}") }
    var repeatType by remember { mutableStateOf(existing?.repeatType ?: RepeatType.WEEKLY) }
    var onceDate by remember {
        mutableStateOf(existing?.onceDate ?: LocalDate.now().toString())
    }
    var weekdaysMask by remember {
        mutableStateOf(
            if (existing != null && existing.repeatType == RepeatType.WEEKLY) existing.weekdaysMask
            else (1 shl (LocalDate.now().dayOfWeek.value - 1))
        )
    }
    var startMinute by remember { mutableStateOf(initialStart) }
    var endMinute by remember { mutableStateOf(existing?.endMinute ?: ((initialStart + 60) % 1440)) }
    var apps by remember { mutableStateOf(existingId?.let { appListOf(snapshot, it) } ?: emptyList()) }
    var enabled by remember { mutableStateOf(existing?.enabled ?: true) }
    var showPicker by remember { mutableStateOf(false) }
    var pendingRunCurrent by remember { mutableStateOf<Boolean?>(null) }

    if (showPicker) {
        AppPickerScreen(
            title = "选择应用", subtitle = "勾选计划要冻结的应用 · 已选应用默认置顶",
            initialSelected = apps, confirmLabel = "确定",
            onConfirm = { picked -> apps = picked; showPicker = false }, onBack = { showPicker = false }
        )
        return
    }

    fun save(runCurrent: Boolean) {
        vm.action(onDone = { result -> if (result == null) onBack() }) {
            GuardEngine.savePlan(
                planId = existingId, name = name, enabled = enabled, repeatType = repeatType,
                onceDate = if (repeatType == RepeatType.ONCE) onceDate else null,
                weekdaysMask = if (repeatType == RepeatType.WEEKLY) weekdaysMask else 0,
                startMinute = startMinute, endMinute = endMinute, apps = apps, runCurrentWindow = runCurrent
            )
        }
    }

    Column(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding().imePadding().padding(horizontal = 18.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        RcSubPageHeader(if (existingId == null) "新建计划" else "编辑计划", "到点自动冻结名单内的应用", onBack = onBack)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 名称 + 启用
            RcCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                RcText("计划名称", 11.sp, c.text3, FontWeight.Medium)
                Spacer(Modifier.height(7.dp))
                Box(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(14.dp)).background(c.fill2).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                    if (name.isEmpty()) RcText("如：学习时间", 14.sp, c.text3)
                    BasicTextField(
                        value = name, onValueChange = { if (it.length <= 30) name = it }, singleLine = true,
                        textStyle = TextStyle(color = c.text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold),
                        cursorBrush = SolidColor(c.blue), modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("启用计划", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        RcText("关闭后仅保存，不产生发生", 10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
                    }
                    RcSwitch(checked = enabled, onCheckedChange = { enabled = it })
                }
            }

            // 重复规则
            RcCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                RcText("重复规则", 11.sp, c.text3, FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                RcSegmented(listOf("单次", "每周重复"), if (repeatType == RepeatType.ONCE) 0 else 1, {
                    repeatType = if (it == 0) RepeatType.ONCE else RepeatType.WEEKLY
                })
                Spacer(Modifier.height(12.dp))
                if (repeatType == RepeatType.ONCE) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.fill2).clickable {
                            val d = runCatching { LocalDate.parse(onceDate) }.getOrDefault(LocalDate.now())
                            val dlgTheme = if (c.isDark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
                            DatePickerDialog(context, dlgTheme, { _, y, m, day ->
                                onceDate = LocalDate.of(y, m + 1, day).toString()
                            }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                        }.padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RcIcon(R.drawable.ic_cal, size = 17.dp, tint = c.blue)
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            RcText("开始日期", 10.5.sp, c.text3)
                            Text(onceDate, color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
                        }
                        RcIcon(R.drawable.ic_chev, size = 16.dp, tint = c.faint)
                    }
                } else {
                    RcText("开始日（可多选）", 10.5.sp, c.text3)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        val names = listOf("一", "二", "三", "四", "五", "六", "日")
                        names.forEachIndexed { index, label ->
                            val bit = 1 shl index
                            val on = weekdaysMask and bit != 0
                            Box(
                                Modifier.weight(1f).height(38.dp).clip(RoundedCornerShape(12.dp))
                                    .background(if (on) c.blue else c.fill2)
                                    .clickable { weekdaysMask = if (on) weekdaysMask and bit.inv() else weekdaysMask or bit },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, color = if (on) Color.White else c.text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // 时间
            RcCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                RcText("时间范围", 11.sp, c.text3, FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Column(Modifier.weight(1f)) {
                        TimeBox("开始时间", startMinute) {
                            val dlgTheme = if (c.isDark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
                            TimePickerDialog(context, dlgTheme, { _, h, m -> startMinute = h * 60 + m }, startMinute / 60, startMinute % 60, true).show()
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        TimeBox("结束时间", endMinute) {
                            val dlgTheme = if (c.isDark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert
                            TimePickerDialog(context, dlgTheme, { _, h, m -> endMinute = h * 60 + m }, endMinute / 60, endMinute % 60, true).show()
                        }
                    }
                }
                if (endMinute == startMinute) {
                    RcText("开始时间和结束时间不能相同", 10.5.sp, c.red, modifier = Modifier.padding(top = 8.dp))
                } else if (endMinute < startMinute) {
                    RcText("结束时间早于开始时间，视为次日结束（跨午夜）", 10.5.sp, c.text3, modifier = Modifier.padding(top = 8.dp))
                }
            }

            // 应用名单
            RcCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("应用名单", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        RcText(if (apps.isEmpty()) "至少选择 1 个应用" else "已选 ${apps.size} 个应用，仅本计划冻结它们", 10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
                    }
                    SmallPillButton("选择应用", c.blueDeep, c.blueSoft) { showPicker = true }
                }
                if (apps.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    apps.forEach { pkg ->
                        Row(Modifier.fillMaxWidth().padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(pkg, 30.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(AppProtection.appLabel(context, pkg), color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Box(
                                Modifier.size(24.dp).clip(CircleShape).background(c.fill2).clickable { apps = apps - pkg },
                                contentAlignment = Alignment.Center
                            ) { RcIcon(R.drawable.ic_x, size = 12.dp, tint = c.text2) }
                        }
                    }
                }
            }
            RcText("保存后从下一次发生生效；若保存时距开始不足 1 分钟会立即进入最后一分钟提醒。", 11.sp, c.text3, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(8.dp))
        }
        RcButton(
            text = if (snapshot.locked) "计划已锁定，全部解冻后可修改" else "保存计划",
            onClick = {
                if (snapshot.locked) {
                    showToast(context, snapshot.lockReason ?: "计划或门槛已锁定，全部解冻后可修改")
                    return@RcButton
                }
                if (name.isBlank()) {
                    showToast(context, "计划名称不能为空")
                    return@RcButton
                }
                if (apps.isEmpty()) {
                    showToast(context, "至少选择 1 个应用")
                    return@RcButton
                }
                val proposed = Plan(
                    id = existingId ?: 0, name = name.trim(), enabled = enabled, repeatType = repeatType,
                    onceDate = if (repeatType == RepeatType.ONCE) onceDate else null,
                    weekdaysMask = if (repeatType == RepeatType.WEEKLY) weekdaysMask else 0,
                    startMinute = startMinute, endMinute = endMinute, createdAt = 0, updatedAt = 0
                )
                val cur = if (enabled && repeatType == RepeatType.WEEKLY) TimeUtils.currentWindow(proposed, System.currentTimeMillis()) else null
                if (cur != null) {
                    pendingRunCurrent = true
                } else {
                    save(false)
                }
            },
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 10.dp), enabled = !snapshot.locked, height = 48.dp
        )
    }

    if (pendingRunCurrent == true) {
        val proposedName = name
        RcDialog(
            title = "当前正处于该计划时段",
            message = "「$proposedName」的时段正在进行中。是否立即冻结名单内应用，直到本时段结束？",
            confirmText = "立即冻结", dismissText = "暂不冻结",
            onConfirm = { pendingRunCurrent = false; save(true) },
            onDismiss = { pendingRunCurrent = false; save(false) }
        )
    }
}

private fun appListOf(snapshot: Snapshot, planId: Long): List<String> =
    snapshot.plans.firstOrNull { it.plan.id == planId }?.apps ?: emptyList()

@Composable
private fun TimeBox(label: String, minute: Int, onClick: () -> Unit) {
    val c = RcTheme.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.fill2).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 11.dp)
    ) {
        RcText(label, 10.5.sp, c.text3)
        Spacer(Modifier.height(3.dp))
        Text(TimeUtils.formatMinuteOfDay(minute), color = c.text, fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
    }
}
