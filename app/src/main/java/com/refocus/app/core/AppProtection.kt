package com.refocus.app.core

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

data class AppEntry(
    val packageName: String,
    val label: String,
    val system: Boolean
)

object AppProtection {

    @Volatile
    private var protectedCache: Set<String>? = null
    @Volatile
    private var protectedContext: Context? = null

    /** 硬保护名单：永远不可冻结（自身、系统关键组件、桌面、输入法、电话短信、安装器、Shizuku、Root 管理器等） */
    fun hardProtected(context: Context): Set<String> {
        val app = context.applicationContext
        if (protectedCache != null && protectedContext === app) return protectedCache!!
        val pm = app.packageManager
        val set = mutableSetOf<String>()
        set += app.packageName
        set += listOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.shell",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.mms",
            "com.google.android.apps.messaging",
            "com.android.messaging",
            "com.android.contacts",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.providers.settings",
            "com.android.providers.media",
            "com.android.providers.telephony",
            "com.android.providers.contacts",
            "com.android.externalstorage",
            "com.android.documentsui",
            "com.android.captiveportallogin",
            "com.android.cellbroadcastreceiver",
            "com.android.smspush",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.localtransport",
            "com.android.keychain",
            "com.android.certinstaller",
            "com.android.mtp",
            "com.android.ons",
            "com.android.stk",
            "com.android.se",
            "com.android.wallpaperpicker",
            "com.android.wallpaperbackup",
            "com.google.android.gms",
            "com.google.android.gsf",
            "com.google.android.vending",
            "com.android.vending",
            "com.google.android.webview",
            "com.android.webview",
            "moe.shizuku.privileged.api",
            "com.topjohnwu.magisk",
            "io.github.vvb2060.magisk",
            "me.weishu.kernelsu",
            "eu.chainfire.supersu",
            "com.noshufou.android.su",
            "com.kingroot.kinguser",
            "com.kingo.root",
            "com.devadvance.rootcloak",
            "de.robv.android.xposed.installer",
            "org.lsposed.manager"
        )
        // 桌面
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        runCatching {
            pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY).forEach {
                set += it.activityInfo.packageName
            }
        }
        // 输入法
        runCatching {
            val imm = app.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.forEach { set += it.packageName }
            imm.inputMethodList.forEach { set += it.packageName }
        }
        // 系统设置
        set += "com.android.settings"
        protectedCache = set
        protectedContext = app
        return set
    }

    fun isHardProtected(context: Context, packageName: String): Boolean =
        hardProtected(context).contains(packageName)

    @Volatile private var imeCache: Set<String>? = null

    fun isInputMethodPackage(context: Context, packageName: String): Boolean {
        val cached = imeCache
        if (cached != null) return cached.contains(packageName)
        val set = mutableSetOf<String>()
        runCatching {
            val imm = context.applicationContext.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.forEach { set += it.packageName }
            imm.inputMethodList.forEach { set += it.packageName }
        }
        imeCache = set
        return set.contains(packageName)
    }

    fun isLauncherPackage(context: Context, packageName: String): Boolean {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return runCatching {
            context.packageManager.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .any { it.activityInfo.packageName == packageName }
        }.getOrDefault(false)
    }

    fun appLabel(context: Context, packageName: String): String = runCatching {
        val pm = context.packageManager
        val ai = pm.getApplicationInfo(packageName, 0)
        pm.getApplicationLabel(ai).toString()
    }.getOrDefault(packageName)

    fun appIcon(context: Context, packageName: String): Drawable? = runCatching {
        context.packageManager.getApplicationIcon(packageName)
    }.getOrNull()

    fun isInstalled(context: Context, packageName: String): Boolean = runCatching {
        context.packageManager.getApplicationInfo(packageName, 0)
        true
    }.getOrDefault(false)

    /** 列出可选择的应用：默认仅用户安装应用；排除硬保护名单与自身 */
    fun loadApps(context: Context, includeSystem: Boolean): List<AppEntry> {
        val app = context.applicationContext
        val pm = app.packageManager
        val protected = hardProtected(app)
        val result = mutableListOf<AppEntry>()
        runCatching {
            val flags = if (includeSystem) 0 else PackageManager.GET_META_DATA
            val pkgs = pm.getInstalledApplications(flags)
            for (ai in pkgs) {
                val pkg = ai.packageName
                if (pkg in protected) continue
                val system = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 ||
                    (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
                if (!includeSystem && system) continue
                val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg)
                result += AppEntry(pkg, label, system)
            }
        }
        return result.sortedWith(compareBy({ it.label.lowercase() }, { it.packageName }))
    }

    fun packageNameValid(pkg: String): Boolean = pkg.matches(Regex("^[a-zA-Z0-9._]+$"))
}
