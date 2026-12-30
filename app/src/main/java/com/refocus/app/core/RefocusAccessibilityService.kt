package com.refocus.app.core

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

class RefocusAccessibilityService : AccessibilityService() {

    private var lastPkg: String? = null
    private var lastAt: Long = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        GuardEngine.init(applicationContext)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        if (pkg == "com.android.systemui") return
        val now = System.currentTimeMillis()
        if (pkg == lastPkg && now - lastAt < 250) return
        lastPkg = pkg
        lastAt = now
        GuardEngine.onForegroundApp(pkg)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        @Volatile
        var instance: RefocusAccessibilityService? = null

        fun goHome() {
            val s = instance
            if (s != null) {
                runCatching { s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
            } else {
                runCatching {
                    val ctx = s?.applicationContext
                    if (ctx != null) {
                        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
                            .addCategory(android.content.Intent.CATEGORY_HOME)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(intent)
                    }
                }
            }
        }
    }
}
