package com.refocus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.refocus.app.R
import com.refocus.app.core.AppProtection
import com.refocus.app.core.GuardEngine
import com.refocus.app.core.TimeUtils
import com.refocus.app.data.EarlyUnfreezeMode
import com.refocus.app.data.FrozenAppUi
import com.refocus.app.data.LeaseSource
import com.refocus.app.data.RequestStatus
import com.refocus.app.data.Snapshot
import com.refocus.app.data.UsageSession

@Composable
fun HomeScreen(
    snapshot: Snapshot, now: Long, vm: AppViewModel,
    onOpenSettings: () -> Unit, onGoManualFreeze: () -> Unit, onNewPlan: () -> Unit,
    onEmergency: () -> Unit
) {
    val c = RcTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    var showPermissions by remember { mutableStateOf(false) }
    val frozen = snapshot.frozenApps.sortedBy { it.unfreezeAt }
    var pendingFreezePkg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Spacer(Modifier.height(2.dp))
        // header
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ReFocus", color = c.text, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                Spacer(Modifier.height(4.dp))
                val perms = snapshot.permissions
                val healthy = snapshot.backendReady && perms.accessibility && perms.overlay && perms.notification
                RcText(
                    "${TimeUtils.formatDateWithWeekday(now)} · ${if (healthy) "守护中" else "守护待完善"}",
                    11.5.sp, c.text3
                )
            }
            RcIconButton(R.drawable.ic_settings, onOpenSettings)
        }

        StatusCard(snapshot, onClick = { showPermissions = true })

        if (frozen.isNotEmpty()) {
            HeroActiveCard(snapshot, frozen, now)
        } else {
            HeroIdleCard(snapshot, now)
        }

        if (snapshot.activeSessions.isNotEmpty()) {
            RcSectionHeader("使用中", "${snapshot.activeSessions.size} 个应用")
            RcCard {
                snapshot.activeSessions.forEachIndexed { index, session ->
                    if (index > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 15.dp).height(1.dp).background(c.line))
                    SessionRow(session, now, onFreezeNow = { pendingFreezePkg = session.packageName })
                }
            }
        }

        if (frozen.isNotEmpty()) {
            RcSectionHeader("冻结中", "${frozen.size} 个应用")
            RcCard {
                frozen.forEachIndexed { index, app ->
                    if (index > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 15.dp).height(1.dp).background(c.line))
                    FrozenRow(app, now)
                }
            }
        }

        if (snapshot.hasFreeze) {
            EarlyUnfreezeRow(snapshot, now, vm, onEmergency)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            RcButton("手动冻结", onGoManualFreeze, Modifier.weight(1f), primary = true, icon = R.drawable.ic_plus)
            RcButton("新建计划", onNewPlan, Modifier.weight(1f), primary = false, icon = R.drawable.ic_cal)
        }

        TodayLine(snapshot, now)
        Spacer(Modifier.height(18.dp))
    }

    if (showPermissions) {
        PermissionChecklistDialog(snapshot, vm, onDismiss = { showPermissions = false })
    }

    pendingFreezePkg?.let { pkg ->
        val label = AppProtection.appLabel(context, pkg)
        RcDialog(
            title = "立即冻结 $label？",
            message = "将结束本次使用，并按上次选择的冻结时长冻结；之后可在首页使用紧急解冻（受当前门槛限制）。",
            confirmText = "立即冻结", onConfirm = {
                pendingFreezePkg = null
                vm.action { GuardEngine.freezeNow(pkg) }
            }, onDismiss = { pendingFreezePkg = null }
        )
    }
}

@Composable
private fun StatusCard(snapshot: Snapshot, onClick: () -> Unit) {
    val c = RcTheme.colors
    val perms = snapshot.permissions
    val backendOk = snapshot.backendReady
    val missing = buildList {
        if (!backendOk) add("冻结后端")
        if (!perms.accessibility) add("无障碍")
        if (!perms.overlay) add("悬浮窗")
        if (!perms.notification) add("通知")
    }
    val healthy = missing.isEmpty()
    RcCard(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(17.dp).clip(RoundedCornerShape(50)).background((if (healthy) c.green else c.amber).copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(9.dp).clip(RoundedCornerShape(50)).background(if (healthy) c.green else c.amber))
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(if (healthy) "守护正常" else "守护不完整", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    StatusChip(snapshot.backendName ?: "未授权", backendOk)
                    StatusChip("无障碍", perms.accessibility)
                    StatusChip("悬浮窗", perms.overlay)
                    StatusChip("通知", perms.notification)
                }
            }
            RcIcon(R.drawable.ic_chev, size = 18.dp, tint = c.faint)
        }
    }
}

@Composable
private fun StatusChip(label: String, ok: Boolean) {
    val c = RcTheme.colors
    Row(
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (ok) c.greenSoft else c.redSoft)
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (ok) RcIcon(R.drawable.ic_check, size = 9.dp, tint = c.greenText, modifier = Modifier.padding(end = 2.dp))
        Text(label, color = if (ok) c.greenText else c.red, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Pill(text: String, bg: Color, fg: Color, icon: Int? = null) {
    Row(
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            RcIcon(icon, size = 10.dp, tint = fg)
            Spacer(Modifier.width(3.dp))
        }
        Text(text, color = fg, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
    }
}

private fun sourceOf(app: FrozenAppUi): Pair<String, String> {
    val sources = app.leases.map { it.source }.toSet()
    return when {
        sources.contains(LeaseSource.PLAN) -> "计划冻结" to "计划冻结"
        sources.contains(LeaseSource.MANUAL) -> "手动冻结" to "手动冻结"
        else -> "限时使用" to "限时使用到期"
    }
}

@Composable
private fun HeroActiveCard(snapshot: Snapshot, frozen: List<FrozenAppUi>, now: Long) {
    val c = RcTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val nearest = frozen.first()
    val label = AppProtection.appLabel(context, nearest.packageName)
    val remain = (nearest.unfreezeAt - now).coerceAtLeast(0)
    val minStart = frozen.minOf { it.leases.minOf { l -> l.startAt } }
    val total = (nearest.unfreezeAt - minStart).coerceAtLeast(1L)
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = Modifier.fillMaxWidth()
            .shadow(8.dp, shape, clip = false, ambientColor = Color(0x0F0F172A), spotColor = Color(0x140F172A))
            .clip(shape)
            .background(Brush.linearGradient(listOf(c.heroStart, c.heroMid, c.heroEnd)))
            .border(1.dp, c.heroBorder, shape)
            .padding(start = 17.dp, end = 17.dp, top = 16.dp, bottom = 15.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill("最近解冻", c.blue, Color.White, R.drawable.ic_timer)
            Spacer(Modifier.width(8.dp))
            RcText("$label · ${sourceOf(nearest).second}", 12.sp, c.text2)
        }
        Text(
            TimeUtils.formatCountdown(remain), color = c.heroNum, fontSize = 54.sp,
            fontWeight = FontWeight.Bold, letterSpacing = (-2).sp, lineHeight = 58.sp,
            modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            RcText("${TimeUtils.formatHm(nearest.unfreezeAt)} 自动解冻", 11.5.sp, c.text2)
            Spacer(Modifier.width(6.dp))
            Box(Modifier.size(3.dp).clip(RoundedCornerShape(50)).background(c.faint))
            Spacer(Modifier.width(6.dp))
            RcText("共 ${frozen.size} 个应用冻结中", 11.5.sp, c.text2)
        }
        RcProgress(
            fraction = remain.toFloat() / total.toFloat(), color = c.blue, track = c.blue.copy(alpha = 0.15f),
            height = 4.dp, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
        )
        Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            RcText("到点自动解冻，无需手动操作", 10.5.sp, c.muted)
            RcText("已冻结 ${TimeUtils.formatDurationFromMs(now - minStart)}", 10.5.sp, c.muted)
        }
    }
}

@Composable
private fun HeroIdleCard(snapshot: Snapshot, now: Long) {
    val c = RcTheme.colors
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier = Modifier.fillMaxWidth()
            .shadow(8.dp, shape, clip = false, ambientColor = Color(0x0F0F172A), spotColor = Color(0x140F172A))
            .clip(shape)
            .background(Brush.linearGradient(listOf(c.heroStart, c.heroMid, c.heroEnd)))
            .border(1.dp, c.heroBorder, shape)
            .padding(17.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill("守护中", c.blueSmart(), c.blueDeep, R.drawable.ic_shield_check)
        }
        Text("暂无冻结", color = c.heroNum, fontSize = 27.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        RcText("打开受管应用时选择本次使用时长，或手动冻结一批应用。", 11.5.sp, c.text2)
        RcProgress(fraction = 1f, color = c.blue.copy(alpha = 0.25f), track = c.blue.copy(alpha = 0.12f), height = 4.dp, modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
        Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            RcText("到点自动解冻，无需手动操作", 10.5.sp, c.muted)
            RcText("今天 ${TimeUtils.formatDateWithWeekday(now)}", 10.5.sp, c.muted)
        }
    }
}

private fun RcColors.blueSmart(): Color = blueSoft

@Composable
private fun SessionRow(session: UsageSession, now: Long, onFreezeNow: () -> Unit) {
    val c = RcTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val label = AppProtection.appLabel(context, session.packageName)
    val remain = (session.plannedFreezeAt - now).coerceAtLeast(0)
    val total = (session.plannedFreezeAt - session.startedAt).coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(session.packageName, 38.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("使用中", c.amberSoft, c.amber)
                Spacer(Modifier.width(5.dp))
                RcText("可用至 ${TimeUtils.formatHm(session.plannedFreezeAt)}", 10.5.sp, c.text3)
            }
            RcProgress(
                fraction = remain.toFloat() / total.toFloat(), color = c.amber, track = c.fill, height = 3.dp,
                modifier = Modifier.fillMaxWidth().padding(top = 7.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(TimeUtils.formatCountdown(remain), color = c.amber, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            RcText("后冻结", 9.5.sp, c.text3)
            Spacer(Modifier.height(5.dp))
            Text(
                "立即冻结", color = c.blueDeep, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(c.blueSoft).clickable(onClick = onFreezeNow)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun FrozenRow(app: FrozenAppUi, now: Long) {
    val c = RcTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val label = AppProtection.appLabel(context, app.packageName)
    val remain = (app.unfreezeAt - now).coerceAtLeast(0)
    val minStart = app.leases.minOf { it.startAt }
    val total = (app.unfreezeAt - minStart).coerceAtLeast(1L)
    val src = app.leases.map { it.source }.toSet()
    val planLike = src.contains(LeaseSource.PLAN)
    val tagText = when {
        planLike -> "计划"
        src.contains(LeaseSource.MANUAL) -> "手动冻结"
        else -> "限时使用"
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp).padding(top = 11.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.packageName, 38.dp)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(label, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        tagText, color = if (planLike) c.purpleText else c.blueDeep,
                        fontSize = 9.5.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(if (planLike) c.purpleSoft else c.blueSoft)
                            .padding(horizontal = 5.5.dp, vertical = 1.5.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    RcText("${TimeUtils.formatHm(app.unfreezeAt)} 解冻", 10.5.sp, c.text3)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(TimeUtils.formatCountdown(remain), color = c.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                RcText("后自动解冻", 9.5.sp, c.text3)
            }
        }
        RcProgress(
            fraction = remain.toFloat() / total.toFloat(),
            color = if (planLike) c.purple else c.blue, track = c.fill, height = 3.dp,
            modifier = Modifier.fillMaxWidth().padding(start = 49.dp, top = 7.dp)
        )
    }
}

@Composable
private fun EarlyUnfreezeRow(snapshot: Snapshot, now: Long, vm: AppViewModel, onEmergency: () -> Unit) {
    val c = RcTheme.colors
    val mode = snapshot.cycle?.mode ?: snapshot.settings.earlyUnfreezeMode
    val delayMinutes = snapshot.cycle?.delayMinutes ?: snapshot.settings.delayMinutes
    val req = snapshot.request
    val nearestUnfreeze = snapshot.frozenApps.maxOfOrNull { it.unfreezeAt }

    RcCard(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RcIconTile(
                icon = when (mode) {
                    EarlyUnfreezeMode.ANYTIME -> R.drawable.ic_bolt
                    EarlyUnfreezeMode.DELAY -> R.drawable.ic_timer
                    EarlyUnfreezeMode.NEVER -> R.drawable.ic_lock
                },
                tint = if (mode == EarlyUnfreezeMode.NEVER) c.text2 else c.red,
                bg = if (mode == EarlyUnfreezeMode.NEVER) c.fill3 else c.redSoft
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                when {
                    mode == EarlyUnfreezeMode.ANYTIME -> {
                        Text("提前解冻：随时解冻", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        RcText("确认后立即解除全部冻结", 10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
                    }
                    mode == EarlyUnfreezeMode.NEVER -> {
                        Text("提前解冻已关闭", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        RcText("最近将于 ${nearestUnfreeze?.let { TimeUtils.formatHm(it) } ?: "--:--"} 自动解冻", 10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
                    }
                    else -> {
                        when (req?.status) {
                            RequestStatus.WAITING -> {
                                Text("提前解冻申请等待中", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                RcText("倒计时结束后还需再次确认", 10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
                            }
                            RequestStatus.READY -> {
                                Text("等待已完成，可以确认解冻", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                RcText("立即解冻会解除全部冻结并中止当前计划", 10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
                            }
                            else -> {
                                Text("提前解冻：延迟解冻", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                RcText("提交申请后需等待 $delayMinutes 分钟，就绪后再次确认", 10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            when {
                mode == EarlyUnfreezeMode.ANYTIME -> {
                    SmallPillButton("紧急解冻", c.red, c.redSoft, onEmergency)
                }
                mode == EarlyUnfreezeMode.NEVER -> Unit
                req?.status == RequestStatus.WAITING -> {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(TimeUtils.formatCountdown((req.readyAt - now).coerceAtLeast(0)), color = c.blueDeep, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        SmallPillButton("取消申请", c.text2, c.fill2) { vm.action { GuardEngine.cancelUnfreezeRequest(); null } }
                    }
                }
                req?.status == RequestStatus.READY -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmallPillButton("立即解冻", c.red, c.redSoft, onEmergency)
                        SmallPillButton("取消", c.text2, c.fill2) { vm.action { GuardEngine.cancelUnfreezeRequest(); null } }
                    }
                }
                else -> {
                    SmallPillButton("申请提前解冻", c.blueDeep, c.blueSoft, onEmergency)
                }
            }
        }
    }
}

@Composable
fun SmallPillButton(text: String, fg: Color, bg: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier.clip(RoundedCornerShape(17.dp)).background(bg).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun TodayLine(snapshot: Snapshot, now: Long) {
    val c = RcTheme.colors
    val todayStart = TimeUtils.startOfDay(now)
    val todaySessions = snapshot.sessions.filter { it.startedAt >= todayStart }
    val usedMs = todaySessions.sumOf { (it.endedAt ?: now) - it.startedAt }
    val todayFreeze = snapshot.records.count { it.freezeAt >= todayStart }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        RcText("今日使用 ", 11.sp, c.text3)
        RcText("${todaySessions.size} 次 · ${TimeUtils.formatDurationFromMs(usedMs)}", 11.sp, c.text2, FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(3.dp).clip(RoundedCornerShape(50)).background(c.faint))
        Spacer(Modifier.width(8.dp))
        RcText("冻结 ", 11.sp, c.text3)
        RcText("${todayFreeze} 次", 11.sp, c.text2, FontWeight.SemiBold)
    }
}
