package com.refocus.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.refocus.app.R
import com.refocus.app.core.GuardEngine
import com.refocus.app.core.PermissionUtils
import com.refocus.app.data.BackendPref
import com.refocus.app.data.EarlyUnfreezeMode
import com.refocus.app.data.PresetKind
import com.refocus.app.data.Snapshot
import com.refocus.app.data.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    snapshot: Snapshot, now: Long, vm: AppViewModel,
    onOpenPresets: () -> Unit, onEmergency: () -> Unit, onOpenOnboarding: () -> Unit
) {
    val c = RcTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = snapshot.settings
    val locked = snapshot.locked
    val lockedMsg = snapshot.lockReason ?: "锁定期内无法修改提前解冻限制"

    var showPermissions by remember { mutableStateOf(false) }
    var backendMenu by remember { mutableStateOf(false) }
    var appearanceMenu by remember { mutableStateOf(false) }
    var backupMenu by remember { mutableStateOf(false) }
    var aboutDialog by remember { mutableStateOf(false) }
    var confirmMode by remember { mutableStateOf<EarlyUnfreezeMode?>(null) }
    var confirmPrelockOff by remember { mutableStateOf(false) }
    var clearConfirm by remember { mutableStateOf(false) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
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
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val text = withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } }.getOrNull()
                }
                if (text == null) showToast(context, "读取备份文件失败") else pendingImportJson = text
            }
        }
    }

    fun guardLock(): Boolean {
        if (locked) { showToast(context, lockedMsg); return true }
        return false
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("设置", color = c.text, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                    Spacer(Modifier.height(4.dp))
                    RcText("后端授权、解冻门槛与数据管理", 11.5.sp, c.text3)
                }
            }
        }

        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 后端 + 权限
            RcCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 15.dp)) {
                    SettingRow(
                        icon = R.drawable.ic_shield_check, tint = c.blue, bg = c.blueSoft,
                        title = "冻结后端", sub = if (snapshot.backendReady) "${snapshot.backendName} 已授权 · 已检测到可用后端" else "未就绪 · 请授权 Root 或启动并授权 Shizuku",
                        value = if (snapshot.backendReady) "正常" else "未就绪", valueOk = snapshot.backendReady
                    ) { backendMenu = true }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    SettingRow(
                        icon = R.drawable.ic_check, tint = c.green, bg = c.greenSoft,
                        title = "权限检查", sub = "无障碍 · 悬浮窗 · 通知 · 精确闹钟",
                        value = "${snapshot.permissions.coreCount}/4", valueOk = snapshot.permissions.coreCount == 4
                    ) { showPermissions = true }
                }
            }

            // 提前解冻限制
            RcCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                Column(Modifier.alpha(if (locked) 0.62f else 1f)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text("提前解冻限制", color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                            RcText(
                                if (locked) "${snapshot.lockReason ?: "冻结中"}，结束后可修改" else "冻结锁定期内本设置锁定，结束后可修改",
                                10.5.sp, c.text3, modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        Row(
                            Modifier.clip(RoundedCornerShape(7.dp)).background(c.amberSoft).padding(horizontal = 7.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RcIcon(R.drawable.ic_lock, size = 9.dp, tint = c.amber)
                            Spacer(Modifier.width(3.dp))
                            Text(if (locked) "已锁定" else "冻结时只读", color = c.amberText2, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    // 随时解冻
                    RadioRow(
                        selected = settings.earlyUnfreezeMode == EarlyUnfreezeMode.ANYTIME,
                        title = "随时解冻", sub = "确认后立即解除全部冻结，无需等待",
                        onClick = {
                            if (!guardLock() && settings.earlyUnfreezeMode != EarlyUnfreezeMode.ANYTIME) {
                                vm.action { GuardEngine.setEarlyUnfreezeMode(EarlyUnfreezeMode.ANYTIME) }
                            }
                        }
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    // 延迟解冻 + 步进器
                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
                        RadioMark(settings.earlyUnfreezeMode == EarlyUnfreezeMode.DELAY) {
                            if (!guardLock() && settings.earlyUnfreezeMode != EarlyUnfreezeMode.DELAY) confirmMode = EarlyUnfreezeMode.DELAY
                        }
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("延迟解冻", color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable {
                                    if (!guardLock() && settings.earlyUnfreezeMode != EarlyUnfreezeMode.DELAY) confirmMode = EarlyUnfreezeMode.DELAY
                                })
                                Spacer(Modifier.width(8.dp))
                                Stepper(
                                    minutes = settings.delayMinutes,
                                    onMinus = {
                                        if (!guardLock() && settings.delayMinutes > 1) vm.action { GuardEngine.setDelayMinutes(settings.delayMinutes - 1) }
                                    },
                                    onPlus = {
                                        if (!guardLock() && settings.delayMinutes < 60) vm.action { GuardEngine.setDelayMinutes(settings.delayMinutes + 1) }
                                    }
                                )
                            }
                            RcText("提交申请后需等待，倒计时结束再次确认才解冻", 10.5.sp, c.text3, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    RadioRow(
                        selected = settings.earlyUnfreezeMode == EarlyUnfreezeMode.NEVER,
                        title = "不允许提前解冻", sub = "只能等到各应用自动解冻时间",
                        onClick = {
                            if (!guardLock() && settings.earlyUnfreezeMode != EarlyUnfreezeMode.NEVER) confirmMode = EarlyUnfreezeMode.NEVER
                        }
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    Row(Modifier.fillMaxWidth().padding(top = 11.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("预告期锁定", color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            RcText(
                                "开启后最后 1 分钟提醒 / 计划预告即锁定；关闭后仅真正冻结时锁定",
                                10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        RcSwitch(
                            checked = settings.prelockOnWarning,
                            onCheckedChange = if (locked) null else { on ->
                                if (!on) confirmPrelockOff = true else vm.action { GuardEngine.setPrelock(true) }
                            }
                        )
                    }
                }
            }

            // 提醒 / 外观 / 预设
            RcCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 15.dp)) {
                    SettingRow(
                        icon = R.drawable.ic_bolt, tint = c.blue, bg = c.blueSoft,
                        title = "解冻通知", sub = "解冻、紧急解冻后发送结果通知", value = null, trailingSwitch = settings.unfreezeNotify,
                        onSwitch = { on -> vm.actionQuiet { GuardEngine.setUnfreezeNotify(on) } }
                    )
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    SettingRow(
                        icon = R.drawable.ic_sun, tint = c.purple, bg = c.purpleSoft,
                        title = "外观", sub = "浅色 / 深色主题",
                        value = when (settings.themeMode) { ThemeMode.SYSTEM -> "跟随系统"; ThemeMode.LIGHT -> "浅色"; ThemeMode.DARK -> "深色" }
                    ) { appearanceMenu = true }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    SettingRow(
                        icon = R.drawable.ic_timer, tint = c.blue, bg = c.blueSoft,
                        title = "时长预设", sub = "使用时长与冻结时长两组预设"
                    ) { onOpenPresets() }
                }
            }

            // 数据
            RcCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 15.dp)) {
                    SettingRow(
                        icon = R.drawable.ic_upload, tint = c.text2, bg = c.fill3,
                        title = "备份与恢复", sub = if (locked) "可导出；冻结期间不可导入与清空" else "导出或导入 JSON 备份"
                    ) { backupMenu = true }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    SettingRow(
                        icon = R.drawable.ic_trash, tint = c.text2, bg = c.fill3,
                        title = "清空数据", sub = "仅全部解冻后可用"
                    ) { if (!guardLock()) clearConfirm = true }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    SettingRow(
                        icon = R.drawable.ic_shield, tint = c.text2, bg = c.fill3,
                        title = "守护引导", sub = "重新查看冻结后端与权限说明"
                    ) { onOpenOnboarding() }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    SettingRow(
                        icon = R.drawable.ic_info, tint = c.text2, bg = c.fill3,
                        title = "关于 ReFocus", sub = "版本 2.0.0 · 完全离线", value = null
                    ) { aboutDialog = true }
                }
            }

            RcText("提前解冻还可从首页的“紧急解冻”入口发起（受当前门槛约束）", 11.sp, c.text3, modifier = Modifier.clickable {
                if (snapshot.hasFreeze) onEmergency() else showToast(context, "当前没有冻结中的应用")
            }.padding(horizontal = 4.dp))
            Spacer(Modifier.height(18.dp))
        }
    }

    if (showPermissions) PermissionChecklistDialog(snapshot, vm) { showPermissions = false }

    if (backendMenu) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += ("自动（优先 Root，回退 Shizuku）" to { vm.actionQuiet { GuardEngine.setBackendPref(BackendPref.AUTO) } })
        actions += ("仅使用 Root" to { vm.actionQuiet { GuardEngine.setBackendPref(BackendPref.ROOT) } })
        actions += ("仅使用 Shizuku" to { vm.actionQuiet { GuardEngine.setBackendPref(BackendPref.SHIZUKU) } })
        if (!snapshot.shizukuAuthorized) actions += ("授权 Shizuku" to { vm.requestShizukuPermission() })
        actions += ("重新检测后端" to { vm.refreshAll() })
        RcMenuDialog("冻结后端 · 当前 ${snapshot.backendName ?: "未就绪"}", actions, onDismiss = { backendMenu = false })
    }
    if (appearanceMenu) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += ("跟随系统" to { vm.actionQuiet { GuardEngine.setThemeMode(ThemeMode.SYSTEM) } })
        actions += ("浅色" to { vm.actionQuiet { GuardEngine.setThemeMode(ThemeMode.LIGHT) } })
        actions += ("深色" to { vm.actionQuiet { GuardEngine.setThemeMode(ThemeMode.DARK) } })
        RcMenuDialog("外观 · 当前${when (settings.themeMode) { ThemeMode.SYSTEM -> "跟随系统"; ThemeMode.LIGHT -> "浅色"; ThemeMode.DARK -> "深色" }}", actions, onDismiss = { appearanceMenu = false })
    }
    if (backupMenu) {
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += ("导出 JSON 备份" to { exportLauncher.launch("refocus-backup.json") })
        actions += (if (locked) "导入 JSON 备份（冻结期间不可用）" else "导入 JSON 备份") to {
            if (locked) showToast(context, "冻结进行中，请先结束冻结后再导入") else importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        RcMenuDialog("备份与恢复", actions, onDismiss = { backupMenu = false })
    }
    confirmMode?.let { mode ->
        val title = if (mode == EarlyUnfreezeMode.DELAY) "开启延迟解冻？" else "不允许提前解冻？"
        val msg = if (mode == EarlyUnfreezeMode.DELAY) {
            "冻结锁定期内（含最后 1 分钟提醒 / 计划预告）无法修改本设置，直到锁定结束。延迟解冻提交申请后需等待，倒计时结束还需再次确认。"
        } else {
            "开启后，锁定期内将无法提前解冻，且不能通过修改本设置、恢复备份或修改计划来解除，直到自动解冻时间到达。"
        }
        RcDialog(
            title = title, message = msg, confirmText = "确认开启", dismissText = "取消",
            onConfirm = {
                confirmMode = null
                vm.action { GuardEngine.setEarlyUnfreezeMode(mode) }
            }, onDismiss = { confirmMode = null }
        )
    }
    if (confirmPrelockOff) {
        RcDialog(
            title = "关闭预告期锁定？",
            message = "关闭后，可在最后 1 分钟取消或修改计划、放松门槛，直到真正冻结才锁定。",
            confirmText = "关闭", dismissText = "保持开启",
            onConfirm = { confirmPrelockOff = false; vm.action { GuardEngine.setPrelock(false) } },
            onDismiss = { confirmPrelockOff = false }
        )
    }
    if (clearConfirm) {
        RcDialog(
            title = "清空全部数据？",
            message = "将清除预设、受管应用、名单、计划、历史统计与设置，且不可恢复。\n\n注意：从系统设置强行清除数据或卸载会导致被冻结应用无法自动解冻，需要手动恢复。",
            confirmText = "清空", dismissText = "取消",
            onConfirm = {
                clearConfirm = false
                vm.action { GuardEngine.clearAllData() }
            }, onDismiss = { clearConfirm = false }
        )
    }
    pendingImportJson?.let { json ->
        RcDialog(
            title = "导入备份？",
            message = "将覆盖当前预设、受管应用、名单、计划、历史统计与设置；活动中的冻结与申请不会被恢复。",
            confirmText = "覆盖导入", dismissText = "取消",
            onConfirm = {
                pendingImportJson = null
                vm.action { GuardEngine.importBackup(json) }
            }, onDismiss = { pendingImportJson = null }
        )
    }
    if (aboutDialog) {
        RcDialog(
            title = "ReFocus 2.0.0",
            message = "通过 Root 或 Shizuku 冻结应用，控制单次使用时长，支持手动冻结、冻结计划与提前解冻门槛。\n\n所有数据仅保存在本机，应用不申请网络权限。\n\n开源组件：Kotlin、Jetpack Compose、Kotlin Coroutines、Shizuku API。",
            confirmText = "好的", dismissText = null, onConfirm = { aboutDialog = false }, onDismiss = { aboutDialog = false }
        )
    }
}

@Composable
private fun SettingRow(
    icon: Int, tint: Color, bg: Color, title: String, sub: String,
    value: String? = null, valueOk: Boolean? = null, trailingSwitch: Boolean? = null,
    onSwitch: ((Boolean) -> Unit)? = null, onClick: (() -> Unit)? = null
) {
    val c = RcTheme.colors
    Row(
        Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }.padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RcIconTile(icon, tint, bg, size = 34.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            RcText(sub, 10.5.sp, c.text3, maxLines = 2)
        }
        if (trailingSwitch != null) {
            Spacer(Modifier.width(8.dp))
            RcSwitch(checked = trailingSwitch, onCheckedChange = onSwitch)
        } else if (value != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                value, color = if (valueOk == true) c.greenText else if (valueOk == false) c.red else c.text3,
                fontSize = 11.sp, fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.width(3.dp))
            RcIcon(R.drawable.ic_chev, size = 15.dp, tint = c.faint)
        } else if (onClick != null) {
            RcIcon(R.drawable.ic_chev, size = 15.dp, tint = c.faint)
        }
    }
}

@Composable
private fun RadioMark(selected: Boolean, onClick: () -> Unit) {
    val c = RcTheme.colors
    Box(
        Modifier.padding(top = 1.dp).size(20.dp).clip(CircleShape).background(if (selected) c.blue else c.raised)
            .border(1.8.dp, if (selected) c.blue else c.track2, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(c.card))
    }
}

@Composable
private fun RadioRow(selected: Boolean, title: String, sub: String, onClick: () -> Unit) {
    val c = RcTheme.colors
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
        RadioMark(selected, onClick)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            RcText(sub, 10.5.sp, c.text3, modifier = Modifier.padding(top = 3.dp))
        }
    }
}

@Composable
private fun Stepper(minutes: Int, onMinus: () -> Unit, onPlus: () -> Unit) {
    val c = RcTheme.colors
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(c.fill3).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(21.dp).clip(RoundedCornerShape(8.dp)).background(c.raised).clickable(onClick = onMinus), contentAlignment = Alignment.Center) {
            RcText("−", 13.sp, c.text2, FontWeight.Bold)
        }
        Text(
            "等待 $minutes 分钟", color = c.textStrong, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Box(Modifier.size(21.dp).clip(RoundedCornerShape(8.dp)).background(c.raised).clickable(onClick = onPlus), contentAlignment = Alignment.Center) {
            RcText("+", 13.sp, c.text2, FontWeight.Bold)
        }
    }
}

// ======================= 时长预设管理页 =======================
@Composable
fun PresetsScreen(snapshot: Snapshot, vm: AppViewModel, onBack: () -> Unit) {
    val c = RcTheme.colors
    val context = LocalContext.current
    var addKind by remember { mutableStateOf<PresetKind?>(null) }
    var editTarget by remember { mutableStateOf<Pair<PresetKind, com.refocus.app.data.Preset>?>(null) }
    var deleteTarget by remember { mutableStateOf<Pair<PresetKind, com.refocus.app.data.Preset>?>(null) }

    Column(Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(6.dp))
        RcSubPageHeader("时长预设", "使用时长 1–480 分钟 · 冻结时长 1–1440 分钟", onBack = onBack)
        Spacer(Modifier.height(10.dp))
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PresetSection(
                title = "本次使用时长", desc = "打开受管应用时供选择，默认项带“默认”标记",
                items = snapshot.presetsUsage,
                onSetDefault = { vm.actionQuiet { GuardEngine.setDefaultPreset(it) } },
                onEdit = { editTarget = PresetKind.USAGE to it },
                onDelete = { deleteTarget = PresetKind.USAGE to it }
            )
            PresetSection(
                title = "冻结时长", desc = "手动冻结与限时到期后的冻结时长；默认项即到期后的冻结时长",
                items = snapshot.presetsFreeze,
                onSetDefault = { vm.actionQuiet { GuardEngine.setDefaultPreset(it) } },
                onEdit = { editTarget = PresetKind.FREEZE to it },
                onDelete = { deleteTarget = PresetKind.FREEZE to it }
            )
            RcButton("添加使用时长", { addKind = PresetKind.USAGE }, Modifier.fillMaxWidth(), primary = false, icon = R.drawable.ic_plus, height = 44.dp)
            RcButton("添加冻结时长", { addKind = PresetKind.FREEZE }, Modifier.fillMaxWidth(), primary = false, icon = R.drawable.ic_plus, height = 44.dp)
            RcText("删除默认项后，列表顺序中的第一个剩余项会自动成为默认；至少保留一个预设。", 11.sp, c.text3, modifier = Modifier.padding(horizontal = 4.dp))
            Spacer(Modifier.height(16.dp))
        }
    }

    addKind?.let { kind ->
        RcInputDialog(
            title = "新增${if (kind == PresetKind.USAGE) "使用" else "冻结"}时长（${if (kind == PresetKind.USAGE) "1–480" else "1–1440"} 分钟）",
            initial = "", placeholder = "输入分钟数", number = true,
            onConfirm = { text ->
                addKind = null
                val v = text.toIntOrNull()
                if (v == null) showToast(context, "请输入整数分钟") else vm.action { GuardEngine.addPreset(kind, v) }
            }, onDismiss = { addKind = null }
        )
    }
    editTarget?.let { (_, preset) ->
        RcInputDialog(
            title = "修改时长（${if (preset.kind == PresetKind.USAGE) "1–480" else "1–1440"} 分钟）",
            initial = preset.minutes.toString(), number = true,
            onConfirm = { text ->
                editTarget = null
                val v = text.toIntOrNull()
                if (v == null) showToast(context, "请输入整数分钟") else vm.action { GuardEngine.updatePreset(preset, v) }
            }, onDismiss = { editTarget = null }
        )
    }
    deleteTarget?.let { (_, preset) ->
        RcDialog(
            title = "删除 ${preset.minutes} 分钟预设？",
            message = if (preset.isDefault) "它是默认项，删除后将由列表中的第一个剩余项成为默认。" else "删除后不影响已产生的会话与租约。",
            confirmText = "删除", onConfirm = {
                deleteTarget = null
                vm.action { GuardEngine.deletePreset(preset) }
            }, onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
private fun PresetSection(
    title: String, desc: String, items: List<com.refocus.app.data.Preset>,
    onSetDefault: (com.refocus.app.data.Preset) -> Unit,
    onEdit: (com.refocus.app.data.Preset) -> Unit,
    onDelete: (com.refocus.app.data.Preset) -> Unit
) {
    val c = RcTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RcSectionHeader(title)
        RcCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 15.dp)) {
                RcText(desc, 10.5.sp, c.text3, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                items.forEachIndexed { index, preset ->
                    if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${preset.minutes} 分钟", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        if (preset.isDefault) {
                            Spacer(Modifier.width(7.dp))
                            Text(
                                "默认", color = c.blueDeep, fontSize = 9.5.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(c.blueSoft).padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (!preset.isDefault) {
                            SmallPillButton("设为默认", c.blueDeep, c.blueSoft) { onSetDefault(preset) }
                            Spacer(Modifier.width(5.dp))
                        }
                        RcIconButton(R.drawable.ic_edit, { onEdit(preset) }, size = 32.dp)
                        Spacer(Modifier.width(5.dp))
                        RcIconButton(R.drawable.ic_trash, { onDelete(preset) }, size = 32.dp, tint = c.text2)
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}
