package com.refocus.app.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.refocus.app.core.GuardEngine
import com.refocus.app.data.Snapshot

private sealed interface AppPage {
    data object Main : AppPage
    data object Onboarding : AppPage
    data class PlanEdit(val planId: Long?) : AppPage
    data object Presets : AppPage
    data object Records : AppPage
}

private data class PickerConfig(
    val title: String,
    val subtitle: String,
    val initial: List<String>,
    val confirmLabel: String,
    val onConfirm: (List<String>) -> Unit
)

@Composable
fun AppRoot(viewModel: AppViewModel) {
    val snapshot by viewModel.snapshot.collectAsState()
    RefocusTheme(snapshot.settings.themeMode) {
        val c = RcTheme.colors
        val view = LocalView.current
        val dark = c.isDark
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
        if (!snapshot.loaded) {
            Box(Modifier.fillMaxSize().background(c.bg), contentAlignment = Alignment.Center) {
                Text("ReFocus", color = c.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            LoadedApp(viewModel, snapshot)
        }
    }
}

@Composable
private fun LoadedApp(viewModel: AppViewModel, snapshot: Snapshot) {
    val c = RcTheme.colors
    val now by rememberNow()
    var page by remember {
        mutableStateOf<AppPage>(if (snapshot.settings.onboardingDone) AppPage.Main else AppPage.Onboarding)
    }
    var tab by remember { mutableStateOf(Tab.HOME) }
    var appsSegment by remember { mutableStateOf(0) }
    var picker by remember { mutableStateOf<PickerConfig?>(null) }
    var showEmergency by remember { mutableStateOf(false) }

    // 清空数据后回到引导
    LaunchedEffect(snapshot.settings.onboardingDone) {
        if (!snapshot.settings.onboardingDone && page != AppPage.Onboarding) page = AppPage.Onboarding
    }
    // 通知点击切换 Tab / 唤起紧急解冻确认
    val tabRequest by viewModel.tabRequest.collectAsState()
    LaunchedEffect(tabRequest) {
        tabRequest?.let {
            tab = it
            page = AppPage.Main
            viewModel.consumeTabRequest()
        }
    }
    val emergencyRequest by viewModel.emergencyRequest.collectAsState()
    LaunchedEffect(emergencyRequest) {
        if (emergencyRequest) {
            if (snapshot.hasFreeze) showEmergency = true
            viewModel.consumeEmergencyRequest()
        }
    }

    BackHandler(enabled = picker != null || page != AppPage.Main || tab != Tab.HOME) {
        when {
            picker != null -> picker = null
            page != AppPage.Main -> page = AppPage.Main
            tab != Tab.HOME -> tab = Tab.HOME
        }
    }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        when (val p = page) {
            AppPage.Main -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        Tab.HOME -> HomeScreen(
                            snapshot = snapshot, now = now, vm = viewModel,
                            onOpenSettings = { tab = Tab.SETTINGS },
                            onGoManualFreeze = { appsSegment = 1; tab = Tab.APPS },
                            onNewPlan = { page = AppPage.PlanEdit(null) },
                            onEmergency = { showEmergency = true }
                        )
                        Tab.APPS -> AppsScreen(
                            snapshot = snapshot, now = now, vm = viewModel,
                            segment = appsSegment, onSegmentChange = { appsSegment = it },
                            onAddApps = {
                                picker = PickerConfig(
                                    title = "添加受管应用", subtitle = "勾选打开时需要先选择时长的应用 · 已选应用默认置顶",
                                    initial = emptyList(), confirmLabel = "添加"
                                ) { pkgs ->
                                    picker = null
                                    viewModel.actionQuiet { GuardEngine.addMonitored(pkgs) }
                                }
                            },
                            onPickApps = { title, subtitle, initial, confirmLabel, onDone ->
                                picker = PickerConfig(title, subtitle, initial, confirmLabel, onDone)
                            }
                        )
                        Tab.PLANS -> PlansScreen(
                            snapshot = snapshot, now = now, vm = viewModel,
                            onNewPlan = { page = AppPage.PlanEdit(null) },
                            onEditPlan = { id -> page = AppPage.PlanEdit(id) }
                        )
                        Tab.STATS -> StatsScreen(
                            snapshot = snapshot, now = now, vm = viewModel,
                            onOpenRecords = { page = AppPage.Records }
                        )
                        Tab.SETTINGS -> SettingsScreen(
                            snapshot = snapshot, now = now, vm = viewModel,
                            onOpenPresets = { page = AppPage.Presets },
                            onEmergency = { showEmergency = true },
                            onOpenOnboarding = { page = AppPage.Onboarding }
                        )
                    }
                }
                RcTabBar(tab, { tab = it }, Modifier.navigationBarsPadding())
            }
            AppPage.Onboarding -> OnboardingScreen(snapshot, viewModel) {
                tab = Tab.HOME
                page = AppPage.Main
            }
            is AppPage.PlanEdit -> PlanEditScreen(snapshot, p.planId, viewModel) {
                tab = Tab.PLANS
                page = AppPage.Main
            }
            AppPage.Presets -> PresetsScreen(snapshot, viewModel) {
                tab = Tab.SETTINGS
                page = AppPage.Main
            }
            AppPage.Records -> RecordsScreen(snapshot, now) {
                tab = Tab.STATS
                page = AppPage.Main
            }
        }

        picker?.let { cfg ->
            AppPickerScreen(
                title = cfg.title, subtitle = cfg.subtitle, initialSelected = cfg.initial,
                confirmLabel = cfg.confirmLabel, onConfirm = { cfg.onConfirm(it) }, onBack = { picker = null }
            )
        }
    }

    EmergencyDialogHost(snapshot, showEmergency && snapshot.hasFreeze, viewModel) { showEmergency = false }
}
