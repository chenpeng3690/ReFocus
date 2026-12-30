package com.refocus.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.refocus.app.R
import com.refocus.app.core.GuardEngine
import com.refocus.app.core.PermissionUtils
import com.refocus.app.data.EarlyUnfreezeMode as Mode
import com.refocus.app.data.RequestStatus
import com.refocus.app.data.Snapshot

@Composable
fun PermissionChecklistDialog(snapshot: Snapshot, vm: AppViewModel, onDismiss: () -> Unit) {
    val c = RcTheme.colors
    val context = LocalContext.current
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.refreshPermissions()
    }
    val perms = snapshot.permissions
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
            RcCard(radius = 26.dp, padding = 18.dp, modifier = Modifier.fillMaxWidth()) {
                Text("守护状态", color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                RcText("以下项目全部开启后，限时使用、浮层与提醒才会完整生效", 11.sp, c.text3)
                Spacer(Modifier.height(12.dp))
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PermRow(
                        R.drawable.ic_shield_check, c.blueSoft, c.blue,
                        "冻结后端", if (snapshot.backendReady) "${snapshot.backendName} 已就绪" else "Root 未授权或 Shizuku 未运行", snapshot.backendReady,
                        if (snapshot.backendReady) null else "去处理"
                    ) {
                        if (snapshot.shizukuAvailable && !snapshot.shizukuAuthorized) vm.requestShizukuPermission() else vm.refreshAll()
                    }
                    PermRow(
                        R.drawable.ic_bell, c.amberSoft, c.amber,
                        "通知权限", if (perms.notification) "已开启" else "用于最后一分钟提醒与倒计时通知", perms.notification,
                        if (perms.notification) null else "去开启"
                    ) {
                        if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else PermissionUtils.openAppNotificationSettings(context)
                    }
                    PermRow(
                        R.drawable.ic_apps, c.greenSoft, c.green,
                        "无障碍服务", if (perms.accessibility) "已开启" else "监听前台应用、弹出时长选择与拦截冻结应用", perms.accessibility,
                        if (perms.accessibility) null else "去开启"
                    ) { PermissionUtils.openAccessibilitySettings(context) }
                    PermRow(
                        R.drawable.ic_home, c.purpleSoft, c.purple,
                        "悬浮窗权限", if (perms.overlay) "已开启" else "时长选择卡片与冻结拦截遮罩", perms.overlay,
                        if (perms.overlay) null else "去开启"
                    ) { PermissionUtils.openOverlaySettings(context) }
                    PermRow(
                        R.drawable.ic_clock, c.blueSoft, c.blue,
                        "精确闹钟", if (perms.exactAlarm) "已开启" else "到点准确触发提醒、冻结与解冻", perms.exactAlarm,
                        if (perms.exactAlarm) null else "去开启"
                    ) { PermissionUtils.openExactAlarmSettings(context) }
                    PermRow(
                        R.drawable.ic_bolt, c.fill3, c.text2,
                        "电池优化白名单", if (perms.batteryOk) "已忽略电池优化" else "降低被系统清理进程的概率", perms.batteryOk,
                        if (perms.batteryOk) null else "去设置"
                    ) { PermissionUtils.openBatterySettings(context) }
                }
                Spacer(Modifier.height(12.dp))
                RcText("Android 13+ 侧载安装如无法开启无障碍：应用信息 → 右上角菜单 → 允许受限设置", 10.sp, c.text3)
                Spacer(Modifier.height(12.dp))
                RcButton("完成", onDismiss, Modifier.fillMaxWidth(), height = 44.dp)
            }
        }
    }
}

@Composable
private fun PermRow(
    icon: Int, bg: Color, tint: Color, title: String, sub: String, ok: Boolean,
    action: String?, onClick: () -> Unit
) {
    val c = RcTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.fill2).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RcIconTile(icon, tint, bg, size = 34.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            RcText(sub, 10.sp, if (ok) c.greenText else c.text3)
        }
        if (ok) {
            RcIcon(R.drawable.ic_check, size = 16.dp, tint = c.green)
        } else if (action != null) {
            SmallPillButton(action, c.blueDeep, c.blueSoft, onClick)
        }
    }
}

/** 紧急解冻 / 延迟解冻申请的全局确认对话框 */
@Composable
fun EmergencyDialogHost(snapshot: Snapshot, show: Boolean, vm: AppViewModel, onDismiss: () -> Unit) {
    if (!show) return
    val cycle = snapshot.cycle ?: return
    when (cycle.mode) {
        Mode.ANYTIME -> RcDialog(
            title = "紧急解冻？",
            message = "将立即解除全部冻结，并中止当前正在进行的计划发生（本时段不再回冻）。",
            confirmText = "立即解冻", dismissText = "再等等",
            onConfirm = { onDismiss(); vm.action { GuardEngine.confirmEmergencyUnfreeze() } },
            onDismiss = onDismiss
        )
        Mode.DELAY -> when (snapshot.request?.status) {
            null -> RcDialog(
                title = "申请提前解冻？",
                message = "提交后需等待 ${cycle.delayMinutes} 分钟；倒计时结束后还需在 ReFocus 内再次确认，才会解除全部冻结。",
                confirmText = "提交申请", dismissText = "取消",
                onConfirm = { onDismiss(); vm.action { GuardEngine.requestEarlyUnfreeze() } },
                onDismiss = onDismiss
            )
            RequestStatus.WAITING -> RcDialog(
                title = "提前解冻等待中",
                message = "等待结束后还需再次确认才会解冻，可在首页查看倒计时或取消申请。",
                confirmText = "知道了", dismissText = null,
                onConfirm = onDismiss, onDismiss = onDismiss
            )
            RequestStatus.READY -> RcDialog(
                title = "确认解冻？",
                message = "等待已完成。确认后将解除全部冻结，并中止当前正在进行的计划发生（本时段不再回冻）。",
                confirmText = "立即解冻", dismissText = "取消",
                onConfirm = { onDismiss(); vm.action { GuardEngine.confirmEmergencyUnfreeze() } },
                onDismiss = onDismiss
            )
            else -> RcDialog(
                title = "申请已失效",
                message = "冻结可能已自然结束，请重新提交提前解冻申请。",
                confirmText = "知道了", dismissText = null,
                onConfirm = onDismiss, onDismiss = onDismiss
            )
        }
        Mode.NEVER -> RcDialog(
            title = "提前解冻已关闭",
            message = "当前设置为不允许提前解冻，只能等待各应用自动解冻。",
            confirmText = "知道了", dismissText = null,
            onConfirm = onDismiss, onDismiss = onDismiss
        )
    }
}
