package com.refocus.app.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.refocus.app.core.GuardEngine
import com.refocus.app.data.Snapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

class AppViewModel(app: Application) : AndroidViewModel(app) {

    val snapshot: StateFlow<Snapshot> = GuardEngine.state

    private val _tabRequest = MutableStateFlow<Tab?>(null)
    val tabRequest: StateFlow<Tab?> = _tabRequest.asStateFlow()

    private val _emergencyRequest = MutableStateFlow(false)
    val emergencyRequest: StateFlow<Boolean> = _emergencyRequest.asStateFlow()

    private val _openPlanId = MutableStateFlow<Long?>(null)

    fun onNewIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.getStringExtra("open_tab")) {
            "home" -> _tabRequest.value = Tab.HOME
            "apps" -> _tabRequest.value = Tab.APPS
            "plans" -> _tabRequest.value = Tab.PLANS
            "stats" -> _tabRequest.value = Tab.STATS
            "settings" -> _tabRequest.value = Tab.SETTINGS
        }
        if (intent.getBooleanExtra("open_emergency", false)) {
            _emergencyRequest.value = true
        }
        intent.removeExtra("open_tab")
        intent.removeExtra("open_emergency")
    }

    fun consumeTabRequest() { _tabRequest.value = null }
    fun consumeEmergencyRequest() { _emergencyRequest.value = false }

    /** 在 IO 线程执行引擎操作，并把非空结果 Toast 给用户；onDone 在主线程回调（null 表示成功） */
    fun action(onDone: ((String?) -> Unit)? = null, block: suspend () -> String?) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { block() }.getOrElse { it.message ?: "操作失败" }
            }
            if (!result.isNullOrBlank()) {
                showToast(getApplication(), result)
            }
            onDone?.invoke(result)
        }
    }

    fun actionQuiet(block: suspend () -> Unit) {
        viewModelScope.launch { withContext(Dispatchers.IO) { runCatching { block() } } }
    }

    fun requestShizukuPermission() {
        runCatching {
            if (!Shizuku.pingBinder()) {
                showToast(getApplication(), "请先启动 Shizuku 服务")
                return
            }
            Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
        }.onFailure {
            showToast(getApplication(), "无法发起 Shizuku 授权：${it.message ?: "未知错误"}")
        }
    }

    fun refreshAll() {
        actionQuiet { GuardEngine.refreshAll(true) }
    }

    fun refreshPermissions() {
        actionQuiet { GuardEngine.refreshPermissions() }
    }

    companion object {
        const val SHIZUKU_REQUEST_CODE = 1001
    }
}
