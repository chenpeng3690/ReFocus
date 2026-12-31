package com.refocus.app.ui

import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.graphics.drawable.toBitmap
import com.refocus.app.R
import com.refocus.app.core.AppProtection
import com.refocus.app.core.Clock
import kotlinx.coroutines.delay

// ---------------- icons / typography ----------------
@Composable
fun RcIcon(@DrawableRes id: Int, size: Dp = 20.dp, tint: Color = RcTheme.colors.text, modifier: Modifier = Modifier) {
    Icon(painterResource(id), contentDescription = null, modifier = modifier.size(size), tint = tint)
}

@Composable
fun RcText(
    text: String, size: TextUnit = 14.sp, color: Color = RcTheme.colors.text,
    weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE, textAlign: TextAlign? = null
) {
    Text(
        text = text, modifier = modifier, color = color, fontSize = size, fontWeight = weight,
        lineHeight = (size.value * 1.4f).sp, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        textAlign = textAlign, letterSpacing = (-0.1).sp
    )
}

fun showToast(context: android.content.Context, message: String) {
    runCatching { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
}

@Composable
fun rememberNow(): State<Long> {
    val state = remember { mutableStateOf(Clock.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            state.value = Clock.now()
            delay(400)
        }
    }
    return state
}

// ---------------- app icon ----------------
private val badgeColors = listOf(
    Color(0xFF4A95FF), Color(0xFFFF8200), Color(0xFF12B76A),
    Color(0xFF7C5CFF), Color(0xFFF04438), Color(0xFFEE1B3E)
)

@Composable
fun AppIcon(pkg: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val radius = size * 0.29f
    val bmp = remember(pkg) {
        runCatching { AppProtection.appIcon(context, pkg)?.toBitmap(128, 128)?.asImageBitmap() }.getOrNull()
    }
    if (bmp != null) {
        Image(
            bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(RoundedCornerShape(radius))
        )
    } else {
        val label = remember(pkg) { AppProtection.appLabel(context, pkg) }
        val color = badgeColors[(pkg.hashCode() and 0x7fffffff) % badgeColors.size]
        Box(
            modifier = modifier.size(size).clip(RoundedCornerShape(radius)).background(color),
            contentAlignment = Alignment.Center
        ) {
            Text(label.take(1), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.42f).sp)
        }
    }
}

// ---------------- containers ----------------
@Composable
fun RcCard(
    modifier: Modifier = Modifier,
    radius: Dp = 22.dp,
    padding: Dp = 0.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val c = RcTheme.colors
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier
            .shadow(
                elevation = if (c.isDark) 8.dp else 6.dp, shape = shape, clip = false,
                ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.35f else 0.05f),
                spotColor = Color.Black.copy(alpha = if (c.isDark) 0.35f else 0.06f)
            )
            .clip(shape)
            .background(c.card)
            .border(1.dp, c.cardBorder, shape)
            .padding(padding),
        content = content
    )
}

@Composable
fun RcSectionHeader(title: String, trailing: String? = null, modifier: Modifier = Modifier) {
    val c = RcTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (trailing != null) RcText(trailing, 11.sp, c.text3)
    }
}

@Composable
fun RcProgress(fraction: Float, color: Color, track: Color, modifier: Modifier = Modifier, height: Dp = 3.dp) {
    Box(modifier.height(height).clip(RoundedCornerShape(height / 2)).background(track)) {
        Box(
            Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f))
                .clip(RoundedCornerShape(height / 2)).background(color)
        )
    }
}

// ---------------- switch ----------------
@Composable
fun RcSwitch(
    checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier,
    locked: Boolean = false, enabled: Boolean = true
) {
    val c = RcTheme.colors
    val thumbOffset by animateDpAsState(if (checked) 21.dp else 2.dp, tween(180), label = "sw")
    val track = when {
        !enabled -> c.track2.copy(alpha = 0.55f)
        checked && locked -> c.blueLock
        checked -> c.blue
        else -> c.track2
    }
    Box(
        modifier = modifier.width(46.dp).height(27.dp).clip(RoundedCornerShape(14.dp)).background(track)
            .then(
                if (enabled && onCheckedChange != null) Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null
                ) { onCheckedChange(!checked) } else Modifier
            )
    ) {
        Box(
            Modifier.offset(x = thumbOffset, y = 2.dp).size(23.dp).clip(CircleShape)
                .shadow(2.dp, CircleShape, clip = false).background(Color.White)
        )
    }
}

// ---------------- chips / buttons ----------------
/** 把长按判定的阈值调长（默认系统 500ms 容易误触），只影响包裹内容的点击手势 */
@Composable
private fun LongerLongPress(content: @Composable () -> Unit) {
    val base = LocalViewConfiguration.current
    val config = remember(base) {
        object : ViewConfiguration by base {
            override val longPressTimeoutMillis: Long = 650L
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides config) { content() }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RcChip(
    text: String, selected: Boolean = false, onClick: () -> Unit, modifier: Modifier = Modifier,
    suffix: String? = null, height: Dp = 32.dp, muted: Boolean = false, enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null
) {
    val c = RcTheme.colors
    val bg = when {
        selected -> c.blueSoft
        muted -> Color.Transparent
        else -> c.raised
    }
    val border = when {
        selected -> BorderStroke(1.dp, c.blueBorder)
        muted -> BorderStroke(1.dp, c.line)
        else -> BorderStroke(1.dp, c.line)
    }
    LongerLongPress {
        Row(
            modifier = modifier.height(height).clip(RoundedCornerShape(height / 2)).background(bg).border(border, RoundedCornerShape(height / 2))
                .combinedClickable(enabled = enabled, onClick = onClick, onLongClick = onLongClick).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text, color = if (selected) c.blueDeep else if (muted) c.muted else c.textStrong,
                fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
            )
            if (suffix != null) {
                Spacer(Modifier.width(4.dp))
                Text(suffix, color = if (selected) c.blueDeep.copy(alpha = 0.8f) else c.muted2, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun RcButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true,
    enabled: Boolean = true, @DrawableRes icon: Int? = null, height: Dp = 46.dp, fontSize: TextUnit = 14.sp
) {
    val c = RcTheme.colors
    val shape = RoundedCornerShape(height / 2)
    val bg = if (primary) (if (enabled) c.blue else c.blue.copy(alpha = 0.38f)) else c.raised
    val fg = if (primary) Color.White else c.text
    Row(
        modifier = modifier.height(height)
            .then(
                if (primary && enabled) Modifier.shadow(
                    elevation = 8.dp, shape = shape, clip = false,
                    ambientColor = c.blue.copy(alpha = 0.35f), spotColor = c.blue.copy(alpha = 0.35f)
                ) else Modifier
            )
            .clip(shape).background(bg)
            .then(if (!primary) Modifier.border(1.dp, c.line, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            RcIcon(icon, size = 17.dp, tint = fg)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = fg, fontSize = fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun RcIconButton(@DrawableRes icon: Int, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 36.dp, enabled: Boolean = true, tint: Color = RcTheme.colors.textStrong) {
    val c = RcTheme.colors
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(c.raised).border(1.dp, c.line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        RcIcon(icon, size = if (size >= 36.dp) 18.dp else 16.dp, tint = if (enabled) tint else c.faint)
    }
}

@Composable
fun RcSegmented(
    options: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier
) {
    val c = RcTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().height(42.dp).clip(RoundedCornerShape(20.dp)).background(c.track).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEachIndexed { index, label ->
            val on = index == selectedIndex
            val shape = RoundedCornerShape(17.dp)
            Box(
                modifier = Modifier.weight(1f).fillMaxHeight().clip(shape)
                    .then(if (on) Modifier.shadow(3.dp, shape, clip = false) else Modifier)
                    .background(if (on) c.raised else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() }, indication = null
                    ) { onSelect(index) },
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = if (on) c.text else c.text2, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** 3 列预设网格 */
@Composable
fun PresetGrid(
    items: List<Pair<String, String?>>, selectedIndex: Int, onSelect: (Int) -> Unit,
    onLongPress: ((Int) -> Unit)? = null, extra: (@Composable () -> Unit)? = null, modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        val total = items.size + if (extra != null) 1 else 0
        val rows = (total + 2) / 3
        var index = 0
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                for (col in 0 until 3) {
                    when {
                        index < items.size -> {
                            val i = index
                            RcChip(
                                text = items[i].first, selected = i == selectedIndex, suffix = items[i].second,
                                onClick = { onSelect(i) }, modifier = Modifier.weight(1f), height = 34.dp,
                                onLongClick = onLongPress?.let { { it(i) } }
                            )
                        }
                        index == items.size && extra != null -> {
                            Box(Modifier.weight(1f).height(34.dp)) { extra() }
                        }
                        else -> Spacer(Modifier.weight(1f))
                    }
                    index++
                }
            }
        }
    }
}

// ---------------- dialogs ----------------
@Composable
fun RcDialog(
    title: String, message: String? = null, confirmText: String = "确定", dismissText: String? = "取消",
    danger: Boolean = false, confirmEnabled: Boolean = true,
    onConfirm: () -> Unit, onDismiss: () -> Unit,
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    val c = RcTheme.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
            RcCard(radius = 26.dp, padding = 20.dp, modifier = Modifier.fillMaxWidth()) {
                Text(title, color = c.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 23.sp)
                if (message != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(message, color = c.text2, fontSize = 13.sp, lineHeight = 20.sp)
                }
                if (content != null) {
                    Spacer(Modifier.height(12.dp))
                    content()
                }
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    if (dismissText != null) {
                        RcButton(dismissText, onDismiss, Modifier.weight(1f), primary = false, height = 44.dp)
                    }
                    RcButton(
                        confirmText, onConfirm, Modifier.weight(1f), primary = true, enabled = confirmEnabled, height = 44.dp
                    )
                }
            }
        }
    }
}

@Composable
private fun RcInputField(value: String, onValueChange: (String) -> Unit, placeholder: String, number: Boolean, modifier: Modifier = Modifier) {
    val c = RcTheme.colors
    Box(
        modifier = modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(14.dp)).background(c.fill2).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) Text(placeholder, color = c.text3, fontSize = 14.sp)
        BasicTextField(
            value = value, onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(color = c.text, fontSize = 15.sp, fontWeight = FontWeight.Medium),
            cursorBrush = SolidColor(c.blue),
            keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun RcInputDialog(
    title: String, initial: String, placeholder: String = "", number: Boolean = false,
    confirmText: String = "确定", onConfirm: (String) -> Unit, onDismiss: () -> Unit
) {
    var value by remember { mutableStateOf(initial) }
    RcDialog(title, confirmText = confirmText, confirmEnabled = value.trim().isNotEmpty(), onConfirm = { onConfirm(value.trim()) }, onDismiss = onDismiss) {
        RcInputField(value, { value = it }, placeholder, number)
    }
}

@Composable
fun RcMenuDialog(title: String, actions: List<Pair<String, () -> Unit>>, onDismiss: () -> Unit, dangerIndices: Set<Int> = emptySet()) {
    val c = RcTheme.colors
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
            RcCard(radius = 26.dp, padding = 16.dp, modifier = Modifier.fillMaxWidth()) {
                Text(title, color = c.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
                Spacer(Modifier.height(8.dp))
                actions.forEachIndexed { i, (label, block) ->
                    Row(
                        Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(14.dp)).background(c.fill2).clickable {
                            onDismiss(); block()
                        }.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(label, color = if (i in dangerIndices) c.red else c.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                    if (i != actions.lastIndex) Spacer(Modifier.height(8.dp))
                }
                Spacer(Modifier.height(12.dp))
                RcButton("取消", onDismiss, Modifier.fillMaxWidth(), primary = false, height = 44.dp)
            }
        }
    }
}

// ---------------- header / navigation ----------------
@Composable
fun RcSubPageHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, actions: (@Composable RowScope.() -> Unit)? = null) {
    val c = RcTheme.colors
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            RcIconButton(R.drawable.ic_back, onBack)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
            if (subtitle != null) Text(subtitle, color = c.text3, fontSize = 11.5.sp, modifier = Modifier.padding(top = 3.dp))
        }
        if (actions != null) actions()
    }
}

enum class Tab(val label: String, @DrawableRes val icon: Int) {
    HOME("守护", R.drawable.ic_shield),
    APPS("应用", R.drawable.ic_apps),
    PLANS("计划", R.drawable.ic_cal),
    STATS("统计", R.drawable.ic_chart),
    SETTINGS("设置", R.drawable.ic_settings)
}

@Composable
fun RcTabBar(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val c = RcTheme.colors
    val shape = RoundedCornerShape(32.dp)
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).height(64.dp)
            .shadow(14.dp, shape, clip = false, ambientColor = Color.Black.copy(alpha = if (c.isDark) 0.55f else 0.14f), spotColor = Color.Black.copy(alpha = if (c.isDark) 0.55f else 0.14f))
            .clip(shape).background(c.tabbar).border(1.dp, c.line, shape).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Tab.entries.forEach { tab ->
            val on = tab == current
            Column(
                modifier = Modifier.weight(1f).clickable(
                    interactionSource = remember { MutableInteractionSource() }, indication = null
                ) { onSelect(tab) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.width(44.dp).height(28.dp).clip(RoundedCornerShape(14.dp)).background(if (on) c.blueSoft else Color.Transparent),
                    contentAlignment = Alignment.Center
                ) {
                    RcIcon(tab.icon, size = 19.dp, tint = if (on) c.blue else c.muted2)
                }
                Spacer(Modifier.height(2.dp))
                Text(tab.label, color = if (on) c.blue else c.muted2, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** 统一的设置类圆角图标块 */
@Composable
fun RcIconTile(@DrawableRes icon: Int, tint: Color, bg: Color, size: Dp = 34.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(11.dp)).background(bg), contentAlignment = Alignment.Center) {
        RcIcon(icon, size = 17.dp, tint = tint)
    }
}
