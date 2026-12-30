package com.refocus.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.refocus.app.R
import com.refocus.app.core.AppEntry
import com.refocus.app.core.AppProtection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun AppPickerScreen(
    title: String,
    subtitle: String,
    initialSelected: List<String>,
    confirmLabel: String = "确定",
    onConfirm: (List<String>) -> Unit,
    onBack: () -> Unit
) {
    val c = RcTheme.colors
    val context = LocalContext.current
    var selected by remember { mutableStateOf(initialSelected.toSet()) }
    var query by remember { mutableStateOf("") }
    var includeSystem by remember { mutableStateOf(false) }
    var askSystem by remember { mutableStateOf(false) }
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(includeSystem) {
        loading = true
        apps = withContext(Dispatchers.IO) { AppProtection.loadApps(context, includeSystem) }
        loading = false
    }
    val filtered = remember(apps, query, selected) {
        val q = query.trim().lowercase()
        val base = if (q.isEmpty()) apps else apps.filter { it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q) }
        // 已选应用默认上移（置顶），与手动冻结的选择逻辑一致
        base.sortedWith(compareBy({ if (it.packageName in selected) 0 else 1 }, { it.label.lowercase() }, { it.packageName }))
    }

    Column(
        Modifier.fillMaxSize().background(c.bg).statusBarsPadding().imePadding().padding(horizontal = 18.dp)
    ) {
        Spacer(Modifier.height(6.dp))
        RcSubPageHeader(title, subtitle, onBack = onBack)
        Spacer(Modifier.height(10.dp))

        // 搜索框
        Row(
            Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(16.dp)).background(c.raised)
                .border(1.dp, c.line, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RcIcon(R.drawable.ic_search, size = 17.dp, tint = c.muted2)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) RcText("搜索应用名称或包名", 13.sp, c.text3)
                BasicTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    textStyle = TextStyle(color = c.text, fontSize = 13.5.sp),
                    cursorBrush = SolidColor(c.blue), modifier = Modifier.fillMaxWidth()
                )
            }
            if (query.isNotEmpty()) {
                Box(Modifier.size(22.dp).clip(RoundedCornerShape(50)).background(c.fill).clickable { query = "" }, contentAlignment = Alignment.Center) {
                    RcIcon(R.drawable.ic_x, size = 12.dp, tint = c.text2)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            RcText("显示系统应用", 12.sp, c.text2, FontWeight.Medium, modifier = Modifier.weight(1f))
            RcSwitch(checked = includeSystem, onCheckedChange = { on ->
                if (on) askSystem = true else includeSystem = false
            })
        }
        Spacer(Modifier.height(6.dp))

        if (loading) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                RcText("正在读取应用列表…", 12.sp, c.text3)
            }
        } else if (filtered.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                RcText("没有匹配的应用", 12.sp, c.text3)
            }
        } else {
            LazyColumn(
                Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(filtered, key = { it.packageName }) { app ->
                    val checked = app.packageName in selected
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.card)
                            .border(1.dp, c.cardBorder, RoundedCornerShape(16.dp))
                            .clickable {
                                selected = if (checked) selected - app.packageName else selected + app.packageName
                            }.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppIcon(app.packageName, 36.dp)
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(app.label, color = c.text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                if (app.system) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "系统", color = c.text3, fontSize = 9.sp, fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(c.fill3).padding(horizontal = 5.dp, vertical = 1.5.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            RcText(app.packageName, 10.sp, c.text3, maxLines = 1)
                        }
                        Spacer(Modifier.width(8.dp))
                        CheckCircle(checked)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(vertical = 10.dp)) {
            RcButton(
                text = if (selected.isEmpty()) "$confirmLabel · 未选择" else "$confirmLabel · 已选 ${selected.size} 个",
                onClick = { onConfirm(selected.toList()) }, modifier = Modifier.fillMaxWidth(),
                enabled = selected.isNotEmpty(), height = 48.dp
            )
        }
    }

    if (askSystem) {
        RcDialog(
            title = "显示系统应用？",
            message = "系统应用和关键组件可能被冻结后影响设备正常使用。硬保护名单（桌面、输入法、系统设置、电话短信、系统 UI、Shizuku、Root 管理器等）始终不可勾选。",
            confirmText = "显示", dismissText = "取消",
            onConfirm = { askSystem = false; includeSystem = true },
            onDismiss = { askSystem = false }
        )
    }
}
