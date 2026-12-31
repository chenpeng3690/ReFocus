package com.refocus.app.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.refocus.app.R
import com.refocus.app.core.AppEntry
import com.refocus.app.core.AppProtection
import com.refocus.app.core.GuardEngine
import com.refocus.app.core.TimeUtils
import com.refocus.app.data.FreezeList
import com.refocus.app.data.Preset
import com.refocus.app.data.PresetKind
import com.refocus.app.data.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class PresetTarget(val kind: PresetKind, val preset: Preset)

typealias PickAppsLauncher = (
    title: String, subtitle: String, initial: List<String>, confirmLabel: String, onDone: (List<String>) -> Unit
) -> Unit

@Composable
fun AppsScreen(
    snapshot: Snapshot, now: Long, vm: AppViewModel, segment: Int, onSegmentChange: (Int) -> Unit,
    onAddApps: () -> Unit, onPickApps: PickAppsLauncher
) {
    when (segment) {
        0 -> ManagedAppsTab(snapshot, now, vm, onSegmentChange, onAddApps)
        else -> ManualFreezeTab(snapshot, now, vm, onSegmentChange, onPickApps)
    }
}

@Composable
private fun AppsHeader(snapshot: Snapshot, segment: Int, onSegmentChange: (Int) -> Unit, onPlus: () -> Unit, sub: String) {
    val c = RcTheme.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("应用", color = c.text, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
                Spacer(Modifier.height(4.dp))
                RcText(sub, 11.5.sp, c.text3)
            }
            RcIconButton(R.drawable.ic_plus, onPlus)
        }
        Spacer(Modifier.height(12.dp))
        RcSegmented(listOf("受管应用", "手动冻结"), segment, onSegmentChange)
    }
}

@Composable
private fun ManagedAppsTab(
    snapshot: Snapshot, now: Long, vm: AppViewModel, onSegmentChange: (Int) -> Unit, onAddApps: () -> Unit
) {
    val c = RcTheme.colors
    val context = LocalContext.current
    var presetMenu by remember { mutableStateOf<PresetTarget?>(null) }
    var editPreset by remember { mutableStateOf<PresetTarget?>(null) }
    var inputKind by remember { mutableStateOf<PresetKind?>(null) }

    val todayStart = TimeUtils.startOfDay(now)
    fun todayMinutes(pkg: String): Long =
        snapshot.sessions.filter { it.packageName == pkg && it.startedAt >= todayStart }
            .sumOf { ((it.endedAt ?: now) - it.startedAt) / 60000 }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppsHeader(snapshot, 0, onSegmentChange, onAddApps, "受管应用打开时先选择本次使用时长")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (snapshot.monitored.isEmpty()) {
                RcCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        RcIconTile(R.drawable.ic_apps, c.blue, c.blueSoft, size = 44.dp)
                        Spacer(Modifier.height(10.dp))
                        Text("还没有受管应用", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        RcText("添加后，打开这些应用时会先弹出时长选择", 11.sp, c.text3)
                        Spacer(Modifier.height(12.dp))
                        RcButton("添加受管应用", onAddApps, Modifier.width(180.dp), icon = R.drawable.ic_plus, height = 42.dp)
                    }
                }
            } else {
                RcCard(Modifier.fillMaxWidth()) {
                    snapshot.monitored.forEachIndexed { index, pkg ->
                        if (index > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 15.dp).height(1.dp).background(c.line))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            AppIcon(pkg, 38.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(AppProtection.appLabel(context, pkg), color = c.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(3.dp))
                                RcText(
                                    if (pkg in snapshot.monitoredEnabled)
                                        "今日 ${todayMinutes(pkg)} 分钟 · 打开需选时长"
                                    else "已关闭 · 打开不受限制",
                                    10.5.sp, c.text3
                                )
                            }
                            RcSwitch(checked = pkg in snapshot.monitoredEnabled, onCheckedChange = { on ->
                                vm.actionQuiet { GuardEngine.setMonitored(pkg, on) }
                            })
                        }
                    }
                }
            }

            RcSectionHeader("打开时的时长选项", "点击切换 · 长按编辑", modifier = Modifier.padding(top = 2.dp))
            RcCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    val usage = snapshot.presetsUsage
                    PresetGrid(
                        items = usage.map { "${it.minutes} 分" to null },
                        selectedIndex = usage.indexOfFirst { it.minutes == snapshot.resolvedUsageMinutes() },
                        onSelect = { idx ->
                            usage.getOrNull(idx)?.let { preset ->
                                vm.actionQuiet { GuardEngine.selectUsageMinutes(preset.minutes) }
                            }
                        },
                        onLongPress = { idx -> usage.getOrNull(idx)?.let { presetMenu = PresetTarget(PresetKind.USAGE, it) } },
                        extra = {
                            RcChip("＋ 自定义", onClick = { inputKind = PresetKind.USAGE }, muted = true, modifier = Modifier.fillMaxWidth(), height = 34.dp)
                        }
                    )
                    Spacer(Modifier.height(11.dp))
                    RcText("点击切换时长（下次打开仍用这个时长），长按可修改或删除；至少保留一个时长。", 11.sp, c.text3)
                }
            }

            RcCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RcIconTile(R.drawable.ic_info, c.blue, c.blueSoft, size = 34.dp)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("未开启的应用不受限制", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        RcText("关闭开关后，打开时不再弹出时长选择", 10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp))
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }

    presetMenu?.let { target ->
        PresetMenuDialog(
            target, vm, canDelete = snapshot.presetsUsage.size > 1, onDismiss = { presetMenu = null },
            onEdit = { editPreset = target }
        )
    }
    editPreset?.let { target ->
        RcInputDialog(
            title = "修改时长（${if (target.kind == PresetKind.USAGE) "1–480" else "1–1440"} 分钟）",
            initial = target.preset.minutes.toString(), number = true,
            onConfirm = { text ->
                editPreset = null
                val value = text.toIntOrNull()
                if (value == null) showToast(context, "请输入整数分钟")
                else vm.action { GuardEngine.updatePreset(target.preset, value) }
            }, onDismiss = { editPreset = null }
        )
    }
    inputKind?.let { kind ->
        RcInputDialog(
            title = "新增${if (kind == PresetKind.USAGE) "使用" else "冻结"}时长（${if (kind == PresetKind.USAGE) "1–480" else "1–1440"} 分钟）",
            initial = "", placeholder = "输入分钟数", number = true,
            onConfirm = { text ->
                inputKind = null
                val value = text.toIntOrNull()
                if (value == null) showToast(context, "请输入整数分钟")
                else vm.action { GuardEngine.addPreset(kind, value) }
            }, onDismiss = { inputKind = null }
        )
    }
}

@Composable
private fun PresetMenuDialog(
    target: PresetTarget, vm: AppViewModel, canDelete: Boolean, onDismiss: () -> Unit,
    onEdit: () -> Unit
) {
    val actions = ArrayList<Pair<String, () -> Unit>>()
    actions += ("修改数值" to onEdit)
    if (canDelete) actions += ("删除" to {
        vm.action { GuardEngine.deletePreset(target.preset) }
    })
    RcMenuDialog(
        title = "「${target.preset.minutes} 分钟」预设", actions = actions, onDismiss = onDismiss,
        dangerIndices = if (canDelete) setOf(actions.lastIndex) else emptySet()
    )
}

private data class PendingNewList(val apps: List<String>, val name: String)

@Composable
private fun ManualFreezeTab(
    snapshot: Snapshot, now: Long, vm: AppViewModel, onSegmentChange: (Int) -> Unit, onPickApps: PickAppsLauncher
) {
    val c = RcTheme.colors
    val context = LocalContext.current
    val initialList = snapshot.freezeLists.firstOrNull { it.id == snapshot.settings.lastFreezeListId }
    var selected by remember { mutableStateOf(initialList?.packages?.toSet() ?: emptySet()) }
    var selectedListId by remember { mutableStateOf(initialList?.id) }
    var selectedFreezeMinutes by remember { mutableStateOf(snapshot.resolvedFreezeMinutes()) }
    LaunchedEffect(snapshot.presetsFreeze, snapshot.settings.lastFreezeMinutes) {
        selectedFreezeMinutes = snapshot.resolvedFreezeMinutes()
    }
    var listMenu by remember { mutableStateOf<FreezeList?>(null) }
    var renameList by remember { mutableStateOf<FreezeList?>(null) }
    var pendingNewList by remember { mutableStateOf<PendingNewList?>(null) }
    var pendingSelectListName by remember { mutableStateOf<String?>(null) }
    var presetMenu by remember { mutableStateOf<PresetTarget?>(null) }
    var editPreset by remember { mutableStateOf<PresetTarget?>(null) }
    var addFreezeMin by remember { mutableStateOf(false) }
    var confirmFirstFreeze by remember { mutableStateOf(false) }

    val todayStart = TimeUtils.startOfDay(now)
    fun todayMinutes(pkg: String): Long =
        snapshot.sessions.filter { it.packageName == pkg && it.startedAt >= todayStart }
            .sumOf { ((it.endedAt ?: now) - it.startedAt) / 60000 }
    val selectedList = snapshot.freezeLists.firstOrNull { it.id == selectedListId }
    val selectedSorted = remember(selected) { selected.sortedBy { AppProtection.appLabel(context, it).lowercase() } }

    // 新建名单的保存成功后自动选中它
    LaunchedEffect(snapshot.freezeLists, pendingSelectListName) {
        val name = pendingSelectListName ?: return@LaunchedEffect
        val list = snapshot.freezeLists.firstOrNull { it.name == name }
        if (list != null) {
            selected = list.packages.toSet()
            selectedListId = list.id
            pendingSelectListName = null
            vm.actionQuiet { GuardEngine.selectFreezeList(list.id) }
        }
    }
    // 当前选中的名单被删除时清理选中状态（最近名单在进入页面时由 remember 自动套用）
    LaunchedEffect(snapshot.freezeLists) {
        if (selectedListId != null && snapshot.freezeLists.none { it.id == selectedListId }) selectedListId = null
    }

    fun startNewList() {
        val initial = selected.toList()
        onPickApps("新建名单", "勾选要加入名单的应用 · 已选应用默认置顶", initial, "下一步") { picked ->
            if (picked.isEmpty()) {
                showToast(context, "请至少选择 1 个应用")
            } else {
                pendingNewList = PendingNewList(picked, "名单 ${snapshot.freezeLists.size + 1}")
            }
        }
    }

    fun doFreeze() {
        vm.action { GuardEngine.manualFreeze(selected.toList(), selectedFreezeMinutes) }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppsHeader(snapshot, 1, onSegmentChange, onPlus = { startNewList() }, sub = "选择应用或套用名单，立即冻结一段时间")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RcSectionHeader("冻结名单", "点击套用 · 长按编辑", modifier = Modifier.padding(top = 2.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                snapshot.freezeLists.forEach { list ->
                    RcChip(
                        text = list.name, suffix = "${list.packages.size}", selected = list.id == selectedListId,
                        onClick = {
                            selected = list.packages.toSet()
                            selectedListId = list.id
                            vm.actionQuiet { GuardEngine.selectFreezeList(list.id) }
                        },
                        onLongClick = { listMenu = list }
                    )
                }
                RcChip("＋ 新建名单", onClick = { startNewList() }, muted = true)
            }

            // 已选应用（二级页面选择）
            RcCard(Modifier.fillMaxWidth(), padding = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("已选应用", color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        RcText(
                            if (selected.isEmpty()) "还没有选择应用" else "已选 ${selected.size} 个应用${if (selectedList != null) " · 来自「${selectedList.name}」" else ""}",
                            10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                    SmallPillButton(if (selected.isEmpty()) "选择应用" else "更换", c.blueDeep, c.blueSoft) {
                        val snapshotSelected = selected.toSet()
                        onPickApps("选择应用", "勾选本次要冻结的应用 · 已选应用默认置顶", selected.toList(), "确定") { picked ->
                            val matchedListId = selectedList?.id?.takeIf { selectedList.packages.toSet() == picked.toSet() }
                            selected = picked.toSet()
                            selectedListId = matchedListId
                            if (selectedList != null && matchedListId == null) {
                                vm.actionQuiet { GuardEngine.selectFreezeList(null) }
                            }
                            if (picked == snapshotSelected) return@onPickApps
                        }
                    }
                }
                if (selected.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    RcText("从受管应用或任意应用中选择要冻结的对象；手动冻结不会修改受管应用或计划名单。", 10.5.sp, c.text3)
                } else {
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    selectedSorted.forEach { pkg ->
                        Row(
                            Modifier.fillMaxWidth().padding(top = 9.dp).clickable {
                                selected = selected - pkg
                                if (selectedList != null && selectedList.packages.toSet() != selected) {
                                    selectedListId = null
                                    vm.actionQuiet { GuardEngine.selectFreezeList(null) }
                                }
                            },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppIcon(pkg, 30.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(AppProtection.appLabel(context, pkg), color = c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                                RcText("最近使用 ${todayMinutes(pkg)} 分钟", 10.sp, c.text3, modifier = Modifier.padding(top = 1.dp))
                            }
                            Box(
                                Modifier.size(24.dp).clip(CircleShape).background(c.fill2),
                                contentAlignment = Alignment.Center
                            ) { RcIcon(R.drawable.ic_x, size = 12.dp, tint = c.text2) }
                        }
                    }
                }
            }

            RcSectionHeader("冻结时长", "到点自动解冻", modifier = Modifier.padding(top = 2.dp))
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                val presets = snapshot.presetsFreeze
                for (row in presets.chunked(3)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        row.forEach { preset ->
                            RcChip(
                                text = "${preset.minutes} 分", suffix = null,
                                selected = preset.minutes == selectedFreezeMinutes,
                                onClick = {
                                    selectedFreezeMinutes = preset.minutes
                                    vm.actionQuiet { GuardEngine.selectFreezeMinutes(preset.minutes) }
                                },
                                onLongClick = { presetMenu = PresetTarget(PresetKind.FREEZE, preset) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Row(Modifier.fillMaxWidth()) {
                    RcChip("＋ 自定义", onClick = { addFreezeMin = true }, modifier = Modifier.weight(1f), muted = true)
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.weight(1f))
                }
            }

            Spacer(Modifier.height(2.dp))
            RcButton(
                text = if (selected.isEmpty()) "立即冻结 · 请先选择应用" else "立即冻结 · ${selected.size} 个应用 · ${selectedFreezeMinutes} 分钟",
                onClick = {
                    if (selected.isNotEmpty()) {
                        if (!snapshot.settings.freezeConfirmShown) confirmFirstFreeze = true else doFreeze()
                    }
                },
                modifier = Modifier.fillMaxWidth(), enabled = selected.isNotEmpty()
            )
            RcText(
                "已选应用若正在限时使用，会立即结束会话并冻结；冻结后桌面图标保留但变灰、无法打开，也收不到消息与提醒，解冻后恢复。",
                11.sp, c.text3, modifier = Modifier.padding(horizontal = 4.dp)
            )
            Spacer(Modifier.height(18.dp))
        }
    }

    if (confirmFirstFreeze) {
        RcDialog(
            title = "冻结说明",
            message = "冻结后应用仍留在桌面，图标会变灰且无法打开，期间收不到消息与提醒；应用数据会保留，到点自动解冻后恢复。",
            confirmText = "我知道了并冻结", dismissText = "取消",
            onConfirm = {
                confirmFirstFreeze = false
                vm.actionQuiet { GuardEngine.setFreezeConfirmShown() }
                doFreeze()
            }, onDismiss = { confirmFirstFreeze = false }
        )
    }
    pendingNewList?.let { nl ->
        RcInputDialog(
            title = "新建名单", initial = nl.name, placeholder = "名单名称（1–30 字）",
            onConfirm = { name ->
                pendingNewList = null
                selected = nl.apps.toSet()
                selectedListId = null
                vm.action(onDone = { res -> if (res == null) pendingSelectListName = name.trim() }) {
                    GuardEngine.saveFreezeList(null, name, nl.apps)
                }
            }, onDismiss = { pendingNewList = null }
        )
    }
    renameList?.let { list ->
        RcInputDialog(
            title = "重命名名单", initial = list.name, placeholder = "名单名称",
            onConfirm = { name ->
                renameList = null
                vm.action { GuardEngine.saveFreezeList(list.id, name, list.packages) }
            }, onDismiss = { renameList = null }
        )
    }
    listMenu?.let { list ->
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += ("编辑名单" to {
            onPickApps("编辑名单 · ${list.name}", "勾选名单内应用 · 已选应用默认置顶", list.packages, "保存") { picked ->
                if (picked.isEmpty()) {
                    showToast(context, "名单至少保留 1 个应用")
                } else {
                    vm.action(onDone = { res ->
                        if (res == null) {
                            selected = picked.toSet()
                            selectedListId = list.id
                            vm.actionQuiet { GuardEngine.selectFreezeList(list.id) }
                        }
                    }) { GuardEngine.saveFreezeList(list.id, list.name, picked) }
                }
            }
        })
        actions += ("重命名" to { renameList = list })
        actions += ("删除" to {
            vm.actionQuiet { GuardEngine.deleteFreezeList(list.id) }
            if (selectedListId == list.id) selectedListId = null
        })
        RcMenuDialog("名单 · ${list.name}", actions, onDismiss = { listMenu = null }, dangerIndices = setOf(actions.lastIndex))
    }
    presetMenu?.let { target ->
        val actions = ArrayList<Pair<String, () -> Unit>>()
        actions += ("修改数值" to { editPreset = target })
        val canDelete = snapshot.presetsFreeze.size > 1
        if (canDelete) actions += ("删除" to { vm.action { GuardEngine.deletePreset(target.preset) } })
        RcMenuDialog(
            "「${target.preset.minutes} 分钟」预设", actions, onDismiss = { presetMenu = null },
            dangerIndices = if (canDelete) setOf(actions.lastIndex) else emptySet()
        )
    }
    editPreset?.let { target ->
        RcInputDialog(
            title = "修改冻结时长（1–1440 分钟）", initial = target.preset.minutes.toString(), number = true,
            onConfirm = { text ->
                editPreset = null
                text.toIntOrNull()?.let { v -> vm.action { GuardEngine.updatePreset(target.preset, v) } }
            }, onDismiss = { editPreset = null }
        )
    }
    if (addFreezeMin) {
        RcInputDialog(
            title = "新增冻结时长（1–1440 分钟）", initial = "", placeholder = "输入分钟数", number = true,
            onConfirm = { text ->
                addFreezeMin = false
                val v = text.toIntOrNull()
                if (v != null) vm.action {
                    val r = GuardEngine.addPreset(PresetKind.FREEZE, v)
                    if (r == null) {
                        selectedFreezeMinutes = v
                        GuardEngine.selectFreezeMinutes(v)
                    }
                    r
                }
            }, onDismiss = { addFreezeMin = false }
        )
    }
}

@Composable
fun CheckCircle(checked: Boolean, modifier: Modifier = Modifier) {
    val c = RcTheme.colors
    Box(
        modifier = modifier.size(22.dp).clip(CircleShape)
            .background(if (checked) c.blue else c.raised)
            .border(1.7.dp, if (checked) c.blue else c.track2, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (checked) RcIcon(R.drawable.ic_check, size = 12.dp, tint = Color.White)
    }
}
