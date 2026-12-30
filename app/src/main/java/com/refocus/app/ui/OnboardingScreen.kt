package com.refocus.app.ui

import android.Manifest
import android.os.Build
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.refocus.app.R
import com.refocus.app.core.GuardEngine
import com.refocus.app.core.PermissionUtils
import com.refocus.app.data.Snapshot

@Composable
fun OnboardingScreen(snapshot: Snapshot, vm: AppViewModel, onFinish: () -> Unit) {
    val c = RcTheme.colors
    val context = LocalContext.current
    val prefs = snapshot.permissions
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refreshPermissions() }
    var finishing by remember { mutableStateOf(false) }

    fun finish() {
        if (finishing) return
        finishing = true
        vm.action(onDone = { result -> if (result == null) onFinish() else finishing = false }) {
            GuardEngine.setOnboardingDone()
            null
        }
    }

    Column(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
    ) {
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(c.blue))
            Spacer(Modifier.width(7.dp))
            Text("RE-FOCUS", color = c.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text("先把守护配置好", color = c.text, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp)
        Spacer(Modifier.height(8.dp))
        RcText("完成下面几步，ReFocus 才能在打开受管应用、临近冻结与到达解冻时刻时可靠工作。", 12.5.sp, c.text2)

        Spacer(Modifier.height(16.dp))
        // Hero
        val shape = RoundedCornerShape(24.dp)
        Column(
            Modifier.fillMaxWidth()
                .shadow(8.dp, shape, clip = false, ambientColor = Color(0x0F0F172A), spotColor = Color(0x140F172A))
                .clip(shape).background(Brush.linearGradient(listOf(c.heroStart, c.heroMid, c.heroEnd)))
                .border(1.dp, c.heroBorder, shape).padding(17.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp)).background(c.blue), contentAlignment = Alignment.Center) {
                    RcIcon(R.drawable.ic_shield_check, size = 24.dp, tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("专注由你做主", color = c.heroNum, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    RcText("冻结应用、控制时长、到点自动恢复", 11.5.sp, c.text2, modifier = Modifier.padding(top = 3.dp))
                }
            }
            Spacer(Modifier.height(13.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("限时使用", "手动冻结", "冻结计划").forEach { label ->
                    Text(
                        label, color = c.blueDeep, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(c.blueSoft).padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(11.dp))
            RcText("锁定期内无法修改提前解冻门槛、计划与导入备份，不能通过改设置绕过即将开始的冻结。", 10.5.sp, c.text3)
        }

        Spacer(Modifier.height(12.dp))
        // 冻结后端
        RcCard(Modifier.fillMaxWidth(), padding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepBadge("1")
                Spacer(Modifier.width(8.dp))
                Text("冻结后端", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (snapshot.backendReady) {
                    RcIcon(R.drawable.ic_check, size = 16.dp, tint = c.green)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RcIconTile(R.drawable.ic_shield, c.blue, c.blueSoft, size = 36.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (snapshot.backendReady) "已就绪 · 当前使用 ${snapshot.backendName}" else "尚未就绪",
                        color = if (snapshot.backendReady) c.text else c.red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold
                    )
                    RcText(
                        when {
                            snapshot.backendReady -> "优先使用 Root，没有 Root 时回退 Shizuku"
                            snapshot.shizukuAvailable && !snapshot.shizukuAuthorized -> "检测到 Shizuku，请授权后即可冻结应用"
                            else -> "需要 Root 授权，或安装并启动 Shizuku 服务"
                        },
                        10.5.sp, c.text3, modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RcButton("重新检测", { vm.refreshAll() }, Modifier.weight(1f), primary = !snapshot.backendReady, height = 40.dp, fontSize = 12.5.sp)
                if (!snapshot.shizukuAuthorized) {
                    RcButton("授权 Shizuku", { vm.requestShizukuPermission() }, Modifier.weight(1f), primary = false, height = 40.dp, fontSize = 12.5.sp)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        // 权限
        RcCard(Modifier.fillMaxWidth(), padding = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StepBadge("2")
                Spacer(Modifier.width(8.dp))
                Text("开启守护权限", color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                RcText("${prefs.coreCount}/4", 11.sp, c.muted, FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OnboardPermRow(R.drawable.ic_bell, c.amberSoft, c.amber, "通知权限", "最后一分钟提醒与倒计时通知", prefs.notification) {
                    if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else PermissionUtils.openAppNotificationSettings(context)
                }
                OnboardPermRow(R.drawable.ic_apps, c.greenSoft, c.green, "无障碍服务", "监听前台应用、弹出时长选择与拦截冻结应用", prefs.accessibility) {
                    PermissionUtils.openAccessibilitySettings(context)
                }
                OnboardPermRow(R.drawable.ic_home, c.purpleSoft, c.purple, "悬浮窗权限", "时长选择卡片与冻结拦截遮罩", prefs.overlay) {
                    PermissionUtils.openOverlaySettings(context)
                }
                OnboardPermRow(R.drawable.ic_clock, c.blueSoft, c.blue, "精确闹钟", "到点准确触发提醒、冻结与解冻", prefs.exactAlarm) {
                    PermissionUtils.openExactAlarmSettings(context)
                }
                OnboardPermRow(R.drawable.ic_bolt, c.fill3, c.text2, "电池优化白名单", "降低被系统清理进程的概率（建议）", prefs.batteryOk) {
                    PermissionUtils.openBatterySettings(context)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        RcCard(Modifier.fillMaxWidth(), padding = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RcIconTile(R.drawable.ic_info, c.text2, c.fill3, size = 32.dp)
                Spacer(Modifier.width(10.dp))
                RcText(
                    "Android 13+ 侧载安装如无法开启无障碍：进入「应用信息 → 右上角菜单 → 允许受限设置」后再开启。未授权时仅影响限时使用与拦截，手动冻结与计划仍可用。",
                    10.5.sp, c.text3
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        RcButton("开始守护", { finish() }, Modifier.fillMaxWidth(), enabled = snapshot.backendReady && !finishing, height = 50.dp, fontSize = 15.sp)
        if (!snapshot.backendReady) {
            Spacer(Modifier.height(6.dp))
            RcText("冻结后端未就绪，开始守护暂不可用；可先进入首页，稍后在设置中授权", 10.5.sp, c.amberText2, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(enabled = !finishing) { finish() }.padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            RcText("先进入首页（稍后配置）", 12.sp, c.text2, FontWeight.SemiBold)
        }
        Spacer(Modifier.height(10.dp))
        RcText("所有数据仅保存在本机，应用不申请网络权限。", 10.5.sp, c.text3, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun StepBadge(text: String) {
    val c = RcTheme.colors
    Box(Modifier.size(20.dp).clip(CircleShape).background(c.blueSoft), contentAlignment = Alignment.Center) {
        Text(text, color = c.blueDeep, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun OnboardPermRow(icon: Int, bg: Color, tint: Color, title: String, sub: String, ok: Boolean, onClick: () -> Unit) {
    val c = RcTheme.colors
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.fill2).then(if (!ok) Modifier.clickable(onClick = onClick) else Modifier).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RcIconTile(icon, tint, bg, size = 32.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            RcText(sub, 10.sp, if (ok) c.greenText else c.text3)
        }
        if (ok) RcIcon(R.drawable.ic_check, size = 16.dp, tint = c.green)
        else SmallPillButton("去开启", c.blueDeep, c.blueSoft, onClick = onClick)
    }
}
