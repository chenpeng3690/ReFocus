package com.refocus.app.core

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Space
import android.widget.TextView
import com.refocus.app.MainActivity
import com.refocus.app.data.AppSettings
import com.refocus.app.data.Preset
import com.refocus.app.data.PresetKind
import com.refocus.app.data.SettingsStore

/** 浮层与引擎交互的宿主接口，由 GuardEngine 实现 */
interface PickerHost {
    fun usagePresets(): List<Preset>
    fun onStartSession(packageName: String, minutes: Int)
    fun onLeaveApp()
    fun addOrSelectPreset(minutes: Int): Int?          // 返回最终选中的分钟数；非法/重复处理由宿主完成
    fun updatePresetMinutes(preset: Preset, minutes: Int): Boolean
    fun deletePreset(preset: Preset): Boolean
    fun lastUsageMinutes(): Int
    fun onUsageMinutesSelected(minutes: Int)
}

/**
 * 系统浮层（经典 View 实现，保证在任意前台应用之上稳定显示）：
 * 1. 受管应用时长选择（底部卡片）
 * 2. 已冻结拦截遮罩
 */
object OverlayController {

    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    lateinit var host: PickerHost

    private var wm: WindowManager? = null
    private var pickerRoot: FrameLayout? = null
    private var pickerPkg: String? = null
    private var pickerSelectedId: Long = -1
    private var pickerPresets: List<Preset> = emptyList()
    private var pickerGrid: GridLayout? = null
    private var pickerStartBtn: TextView? = null
    private var pickerSheet: LinearLayout? = null

    private var blockRoot: FrameLayout? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        wm = appContext!!.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        NotificationHelper.init(appContext!!)
    }

    private fun isNight(c: Context): Boolean =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private data class C(
        val card: Int, val text: Int, val text2: Int, val text3: Int, val line: Int,
        val fill: Int, val blue: Int, val blueDeep: Int, val blueSoft: Int,
        val red: Int, val redSoft: Int, val handle: Int, val track: Int
    )

    private fun colors(c: Context): C = if (isNight(c)) C(
        card = Color.parseColor("#1A1E26"), text = Color.parseColor("#F2F4F9"),
        text2 = Color.parseColor("#A7B0BF"), text3 = Color.parseColor("#7D8899"),
        line = Color.parseColor("#22FFFFFF"), fill = Color.parseColor("#14FFFFFF"),
        blue = Color.parseColor("#4C8DFF"), blueDeep = Color.parseColor("#82B0FF"),
        blueSoft = Color.parseColor("#2B4C8DFF"), red = Color.parseColor("#FF7070"),
        redSoft = Color.parseColor("#24FF7070"), handle = Color.parseColor("#38FFFFFF"),
        track = Color.parseColor("#2E333F")
    ) else C(
        card = Color.WHITE, text = Color.parseColor("#0F1115"),
        text2 = Color.parseColor("#5C6675"), text3 = Color.parseColor("#8A93A1"),
        line = Color.parseColor("#0E0F172A"), fill = Color.parseColor("#F4F5F8"),
        blue = Color.parseColor("#3482FF"), blueDeep = Color.parseColor("#2563EB"),
        blueSoft = Color.parseColor("#E9F1FF"), red = Color.parseColor("#E5484D"),
        redSoft = Color.parseColor("#FFF0EF"), handle = Color.parseColor("#DADEE4"),
        track = Color.parseColor("#E2E5EA")
    )

    private fun dp(c: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()

    private fun rounded(color: Int, radiusDp: Int, c: Context, strokeColor: Int? = null, strokeDp: Int = 1): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(c, radiusDp).toFloat()
            if (strokeColor != null) setStroke(dp(c, strokeDp), strokeColor)
        }

    private fun topRounded(c: Context, color: Int, radiusDp: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadii = floatArrayOf(
                dp(c, radiusDp).toFloat(), dp(c, radiusDp).toFloat(),
                dp(c, radiusDp).toFloat(), dp(c, radiusDp).toFloat(),
                0f, 0f, 0f, 0f
            )
        }

    private fun tv(c: Context, text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(c).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            setTextColor(color)
            includeFontPadding = false
            if (bold) typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }

    private fun appBadge(c: Context, pkg: String, sizeDp: Int): View {
        val label = AppProtection.appLabel(c, pkg)
        val icon = AppProtection.appIcon(c, pkg)
        if (icon != null) {
            return ImageView(c).apply {
                layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
        }
        val bgColors = intArrayOf(0xFF4A95FF.toInt(), 0xFFFF8200.toInt(), 0xFF12B76A.toInt(), 0xFF7C5CFF.toInt(), 0xFFF04438.toInt(), 0xFFEE1B3E.toInt())
        val col = bgColors[(pkg.hashCode() and 0x7fffffff) % bgColors.size]
        return TextView(c).apply {
            layoutParams = LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp))
            text = label.take(1)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, (sizeDp * 0.4f))
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            background = rounded(col, (sizeDp * 0.28f).toInt(), c)
        }
    }

    // ---------------- picker ----------------
    fun pickerShowing(): Boolean = pickerRoot != null
    fun pickerPackage(): String? = pickerPkg
    private fun canOverlay(): Boolean {
        val c = appContext ?: return false
        return PermissionUtils.overlayAllowed(c)
    }

    @SuppressLint("ClickableViewAccessibility")
    fun showPicker(pkg: String) {
        main.post {
            val c = appContext ?: return@post
            if (!canOverlay()) return@post
            if (pickerRoot != null) {
                if (pickerPkg == pkg) return@post
                pickerPkg = pkg
                pickerSelectedId = -1L
                rebuildPickerContent()
                return@post
            }
            pickerPkg = pkg
            pickerSelectedId = -1L
            val col = colors(c)
            val root = FrameLayout(c).apply {
                setBackgroundColor(Color.parseColor("#73000000"))
                isClickable = true
                setOnClickListener { }
                isFocusable = true
                isFocusableInTouchMode = true
                setOnKeyListener { _, keyCode, event ->
                    if (keyCode == android.view.KeyEvent.KEYCODE_BACK && event.action == android.view.KeyEvent.ACTION_UP) {
                        host.onLeaveApp(); true
                    } else false
                }
            }
            val sheet = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                background = topRounded(c, col.card, 30)
                elevation = dp(c, 18).toFloat()
                setPadding(dp(c, 18), dp(c, 10), dp(c, 18), dp(c, 26))
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
            }
            pickerSheet = sheet
            val handle = View(c).apply {
                background = rounded(col.handle, 2, c)
                layoutParams = LinearLayout.LayoutParams(dp(c, 38), dp(c, 4)).apply { gravity = Gravity.CENTER_HORIZONTAL }
            }
            sheet.addView(handle)
            root.addView(sheet)
            val lp = WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS,
                android.graphics.PixelFormat.TRANSLUCENT
            ).apply {
                softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            }
            pickerRoot = root
            rebuildPickerContent()
            runCatching { wm?.addView(root, lp) }.onSuccess { root.requestFocus() }.onFailure { pickerRoot = null; pickerSheet = null }
        }
    }

    fun hidePicker() {
        main.post {
            val root = pickerRoot ?: return@post
            runCatching { wm?.removeView(root) }
            pickerRoot = null
            pickerPkg = null
            pickerSheet = null
            pickerGrid = null
            pickerStartBtn = null
            GuardEngine.onOverlayDismissed()
        }
    }

    private fun rebuildPickerContent() {
        val c = appContext ?: return
        val pkg = pickerPkg ?: return
        val sheet = pickerSheet ?: return
        val col = colors(c)
        // 移除除 handle 外的所有内容
        while (sheet.childCount > 1) sheet.removeViewAt(1)

        pickerPresets = host.usagePresets()
        if (pickerSelectedId == -1L || pickerPresets.none { it.id == pickerSelectedId }) {
            // 不再有默认项：恢复上次选择的时长，找不到则取第一个预设
            pickerSelectedId = pickerPresets.firstOrNull { it.minutes == host.lastUsageMinutes() }?.id
                ?: pickerPresets.firstOrNull()?.id ?: -1L
        }
        val label = AppProtection.appLabel(c, pkg)

        val header = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(c, 14)
            }
        }
        header.addView(appBadge(c, pkg, 44))
        val titleCol = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(tv(c, label, 16f, col.text, true))
        titleCol.addView(tv(c, "本次可以使用多久？", 11.5f, col.text2).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 4) }
        })
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(c, 12)
        })
        sheet.addView(header)

        val grid = GridLayout(c).apply {
            columnCount = 3
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(c, 16)
            }
        }
        pickerGrid = grid
        val totalCells = pickerPresets.size + 1
        val cellW = (c.resources.displayMetrics.widthPixels - dp(c, 36) - dp(c, 18) - dp(c, 16)) / 3
        val cellH = dp(c, 44)
        for (p in pickerPresets) {
            val cell = presetCell(c, col, p, cellW, cellH)
            grid.addView(cell)
        }
        val custom = TextView(c).apply {
            text = "＋ 自定义"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(col.text2)
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            background = rounded(col.fill, 15, c, col.line, 1)
            layoutParams = GridLayout.LayoutParams().apply {
                width = cellW; height = cellH
                setMargins(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4))
            }
            setOnClickListener { showCustomMinutesDialog(col) { minutes ->
                val finalMinutes = host.addOrSelectPreset(minutes) ?: return@showCustomMinutesDialog
                pickerPresets = host.usagePresets()
                pickerSelectedId = pickerPresets.firstOrNull { it.minutes == finalMinutes }?.id ?: pickerSelectedId
                host.onUsageMinutesSelected(finalMinutes)
                rebuildPickerContent()
            } }
        }
        grid.addView(custom)
        sheet.addView(grid)

        sheet.addView(tv(c, "点击切换时长，长按可修改或删除", 10f, col.text3).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 11) }
        })

        val selectedMinutes = pickerPresets.firstOrNull { it.id == pickerSelectedId }?.minutes ?: 15
        val startBtn = TextView(c).apply {
            text = "开始使用 · 至 ${TimeUtils.formatHm(Clock.now() + selectedMinutes * 60_000L)}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            background = rounded(col.blue, 25, c)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 50)).apply { topMargin = dp(c, 14) }
            setOnClickListener {
                val m = pickerPresets.firstOrNull { it.id == pickerSelectedId }?.minutes ?: return@setOnClickListener
                val target = pickerPkg ?: return@setOnClickListener
                host.onStartSession(target, m)
            }
        }
        pickerStartBtn = startBtn
        sheet.addView(startBtn)

        val leave = TextView(c).apply {
            text = "离开，回到桌面"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(col.text2)
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 44)).apply { topMargin = dp(c, 8) }
            setOnClickListener { host.onLeaveApp() }
        }
        sheet.addView(leave)
    }

    private fun presetCell(c: Context, col: C, p: Preset, cellW: Int, cellH: Int): TextView {
        val selected = p.id == pickerSelectedId
        return TextView(c).apply {
            text = "${p.minutes} 分"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(if (selected) col.blueDeep else col.text)
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            background = if (selected) rounded(col.blueSoft, 15, c, col.blue, 1) else rounded(col.fill, 15, c)
            layoutParams = GridLayout.LayoutParams().apply {
                width = cellW; height = cellH
                setMargins(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4))
            }
            setTapAndLongPress(
                onTap = {
                    pickerSelectedId = p.id
                    host.onUsageMinutesSelected(p.minutes)
                    rebuildPickerContent()
                },
                onLongPress = { showPresetMenu(c, col, p) }
            )
        }
    }

    /** 单击立即响应，长按使用更长的阈值（默认 500ms 容易误触） */
    @SuppressLint("ClickableViewAccessibility")
    private fun View.setTapAndLongPress(longPressMs: Long = 650L, onTap: () -> Unit, onLongPress: (() -> Unit)? = null) {
        if (onLongPress == null) {
            setOnClickListener { onTap() }
            return
        }
        isClickable = true
        var longPressed = false
        var pending: Runnable? = null
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    longPressed = false
                    v.isPressed = true
                    val r = Runnable {
                        if (!longPressed) {
                            longPressed = true
                            v.isPressed = false
                            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                            onLongPress()
                        }
                    }
                    pending = r
                    v.postDelayed(r, longPressMs)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    pending?.let { v.removeCallbacks(it) }
                    pending = null
                    v.isPressed = false
                    if (!longPressed) onTap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    pending?.let { v.removeCallbacks(it) }
                    pending = null
                    v.isPressed = false
                    true
                }
                else -> true
            }
        }
    }

    private fun showPresetMenu(c: Context, col: C, p: Preset) {
        val dialog = Dialog(c)
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        val wrap = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(col.card, 24, c)
            setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 12))
        }
        wrap.addView(tv(c, "「${p.minutes} 分钟」预设", 14f, col.text, true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        fun action(text: String, color: Int, onClick: () -> Unit) {
            wrap.addView(tv(c, text, 14f, color, false).apply {
                gravity = Gravity.CENTER
                background = rounded(col.fill, 14, c)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 44)).apply { topMargin = dp(c, 10) }
                setOnClickListener { dialog.dismiss(); onClick() }
            })
        }
        action("修改数值", col.text) {
            showInputDialog(c, "修改时长（1–480 分钟）", p.minutes.toString()) { value ->
                if (host.updatePresetMinutes(p, value)) {
                    pickerPresets = host.usagePresets()
                    pickerSelectedId = p.id
                    host.onUsageMinutesSelected(value)
                    rebuildPickerContent()
                }
            }
        }
        if (pickerPresets.size > 1) action("删除", col.red) {
            if (host.deletePreset(p)) {
                pickerPresets = host.usagePresets()
                if (pickerSelectedId == p.id) pickerSelectedId = -1L
                rebuildPickerContent()
            }
        }
        action("取消", col.text2) { }
        dialog.setContentView(wrap)
        runCatching {
            dialog.show()
            dialog.window?.setLayout((c.resources.displayMetrics.widthPixels * 0.82f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun showCustomMinutesDialog(col: C, onDone: (Int) -> Unit) {
        val c = appContext ?: return
        showInputDialog(c, "自定义本次使用时长（1–480 分钟）", "15") { minutes ->
            if (minutes !in 1..480) {
                toast(c, "请输入 1–480 之间的整数分钟")
                return@showInputDialog
            }
            onDone(minutes)
        }
    }

    private fun showInputDialog(c: Context, title: String, initial: String, onOk: (Int) -> Unit) {
        val col = colors(c)
        val dialog = Dialog(c)
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        val wrap = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(col.card, 24, c)
            setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 16))
        }
        wrap.addView(tv(c, title, 14.5f, col.text, true))
        val edit = EditText(c).apply {
            setText(initial)
            setTextColor(col.text)
            setHintTextColor(col.text3)
            textSize = 15f
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            background = rounded(col.fill, 14, c)
            setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 12) }
            setSelection(text.length)
        }
        wrap.addView(edit)
        val buttons = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 14) }
        }
        fun btn(text: String, primary: Boolean, onClick: () -> Unit): TextView = tv(c, text, 13.5f, if (primary) Color.WHITE else col.text, true).apply {
            gravity = Gravity.CENTER
            background = if (primary) rounded(col.blue, 21, c) else rounded(col.fill, 21, c)
            layoutParams = LinearLayout.LayoutParams(0, dp(c, 42), 1f).apply {
                if (text == "取消") marginEnd = dp(c, 8) else marginStart = dp(c, 8)
            }
            setOnClickListener { onClick() }
        }
        val cancel = btn("取消", false) { dialog.dismiss() }
        val ok = btn("确定", true) {
            val v = edit.text.toString().trim().toIntOrNull()
            dialog.dismiss()
            if (v != null) onOk(v) else toast(c, "请输入整数分钟")
        }
        buttons.addView(cancel)
        buttons.addView(ok)
        wrap.addView(buttons)
        dialog.setContentView(wrap)
        runCatching {
            dialog.show()
            dialog.window?.setLayout((c.resources.displayMetrics.widthPixels * 0.84f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    private fun toast(c: Context, text: String) {
        runCatching { android.widget.Toast.makeText(c, text, android.widget.Toast.LENGTH_SHORT).show() }
    }

    // ---------------- block mask ----------------
    fun showBlock(pkg: String, unfreezeAt: Long) {
        main.post {
            val c = appContext ?: return@post
            if (!canOverlay()) return@post
            if (blockRoot != null) {
                updateBlockContent(pkg, unfreezeAt)
                return@post
            }
            hidePickerInternal()
            val col = colors(c)
            val root = FrameLayout(c).apply {
                setBackgroundColor(Color.parseColor("#B3000000"))
                isClickable = true
            }
            val card = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                background = rounded(col.card, 26, c)
                setPadding(dp(c, 22), dp(c, 22), dp(c, 22), dp(c, 18))
                layoutParams = FrameLayout.LayoutParams(dp(c, 300), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            }
            card.addView(appBadge(c, pkg, 52))
            card.addView(tv(c, "${AppProtection.appLabel(c, pkg)} 已冻结", 17f, col.text, true).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 12) }
            })
            card.addView(tv(c, "${TimeUtils.formatHm(unfreezeAt)} 自动解冻 · 现在无法打开", 11.5f, col.text2).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(c, 6) }
            })
            card.addView(tv(c, "回到桌面", 14f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = rounded(col.blue, 23, c)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 46)).apply { topMargin = dp(c, 16) }
                setOnClickListener {
                    hideBlock()
                    RefocusAccessibilityService.goHome()
                }
            })
            root.addView(card)
            val lp = WindowManager.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT
            )
            blockRoot = root
            runCatching { wm?.addView(root, lp) }.onFailure { blockRoot = null }
            RefocusAccessibilityService.goHome()
            main.postDelayed({
                if (blockRoot === root) hideBlock()
            }, 2200)
        }
    }

    private fun updateBlockContent(pkg: String, unfreezeAt: Long) {
        // 简化：移除旧遮罩重新展示
        hideBlock()
        showBlock(pkg, unfreezeAt)
    }

    private fun hidePickerInternal() {
        val root = pickerRoot ?: return
        runCatching { wm?.removeView(root) }
        pickerRoot = null; pickerPkg = null; pickerSheet = null; pickerGrid = null; pickerStartBtn = null
    }

    fun hideBlock() {
        main.post {
            val r = blockRoot ?: return@post
            runCatching { wm?.removeView(r) }
            blockRoot = null
        }
    }
}
