package com.refocus.app.core

import android.content.Context
import android.content.pm.PackageManager
import android.os.Process
import com.refocus.app.data.BackendPref
import com.refocus.app.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

data class BackendDetect(
    val kind: FreezeBackend.Kind,
    val rootAvailable: Boolean,
    val shizukuAvailable: Boolean,
    val shizukuAuthorized: Boolean
) {
    val ready: Boolean get() = kind != FreezeBackend.Kind.NONE
    val name: String?
        get() = when (kind) {
            FreezeBackend.Kind.ROOT -> "Root"
            FreezeBackend.Kind.SHIZUKU -> "Shizuku"
            FreezeBackend.Kind.NONE -> null
        }
}

object FreezeBackend {

    enum class Kind { ROOT, SHIZUKU, NONE }

    data class ShellOut(val code: Int, val out: String, val err: String)

    sealed class Result {
        object Ok : Result()
        data class Fail(val reason: String) : Result()
    }

    private val userId: Int get() = Process.myUid() / 100000

    fun shizukuRunning(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
    fun shizukuAuthorized(): Boolean = runCatching {
        shizukuRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    suspend fun rootAvailable(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val p = ProcessBuilder("su", "-c", "id").redirectErrorStream(true).start()
            val finished = p.waitFor(6, TimeUnit.SECONDS)
            if (!finished) { p.destroy(); return@runCatching false }
            val out = p.inputStream.bufferedReader().readText()
            out.contains("uid=0")
        }.getOrDefault(false)
    }

    /** 依据偏好与可用性解析当前后端（AUTO 优先 Root，不可用回退 Shizuku） */
    fun resolve(context: Context, pref: BackendPref, rootOk: Boolean): Kind {
        val shizukuOk = shizukuAuthorized()
        return when (pref) {
            BackendPref.ROOT -> if (rootOk) Kind.ROOT else Kind.NONE
            BackendPref.SHIZUKU -> if (shizukuOk) Kind.SHIZUKU else Kind.NONE
            BackendPref.AUTO -> when {
                rootOk -> Kind.ROOT
                shizukuOk -> Kind.SHIZUKU
                else -> Kind.NONE
            }
        }
    }

    suspend fun detect(context: Context): BackendDetect = withContext(Dispatchers.IO) {
        val pref = SettingsStore(context).read().backendPref
        val root = rootAvailable()
        val running = shizukuRunning()
        val authorized = shizukuAuthorized()
        val kind = resolve(context, pref, root)
        BackendDetect(kind, root, running, authorized)
    }

    private suspend fun exec(context: Context?, kind: Kind, command: String, timeoutSec: Long = 15): ShellOut =
        withContext(Dispatchers.IO) {
            runCatching {
                when (kind) {
                    Kind.ROOT -> {
                        val p = ProcessBuilder("su", "-c", command).start()
                        val out = p.inputStream.bufferedReader().readText()
                        val err = p.errorStream.bufferedReader().readText()
                        val ok = p.waitFor(timeoutSec, TimeUnit.SECONDS)
                        if (!ok) { p.destroy(); ShellOut(-1, out, err.ifEmpty { "timeout" }) }
                        else ShellOut(p.exitValue(), out, err)
                    }
                    Kind.SHIZUKU -> {
                        val p = Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
                        val out = p.inputStream.bufferedReader().readText()
                        val err = p.errorStream.bufferedReader().readText()
                        val ok = p.waitFor(timeoutSec, TimeUnit.SECONDS)
                        if (!ok) { p.destroy(); ShellOut(-1, out, err.ifEmpty { "timeout" }) }
                        else ShellOut(p.exitValue(), out, err)
                    }
                    Kind.NONE -> ShellOut(-1, "", "后端不可用")
                }
            }.getOrElse { ShellOut(-1, "", it.message ?: "执行异常") }
        }

    /** 查询单个包当前是否处于系统 suspend（冻结）状态；无法校验返回 null */
    suspend fun isSuspended(kind: Kind, pkg: String): Boolean? {
        if (kind == Kind.NONE) return null
        val out = exec(null, kind, "dumpsys package $pkg")
        if (out.code != 0 || !out.out.contains("Package [$pkg]")) return null
        val userIdx = out.out.indexOf("User $userId:")
        if (userIdx < 0) return null
        val line = out.out.substring(userIdx).lineSequence().firstOrNull() ?: return null
        return Regex("suspended=(true|false)").find(line)?.groupValues?.get(1)?.toBoolean() ?: false
    }

    /**
     * 冻结应用：使用系统 suspend（应用保留在桌面、图标变灰且无法打开），
     * 不再使用 disable-user（会把图标从桌面隐藏）。冻结前先 force-stop 结束进程。
     */
    suspend fun freeze(context: Context, kind: Kind, pkg: String): Result {
        if (!AppProtection.packageNameValid(pkg)) return Result.Fail("非法包名")
        if (kind == Kind.NONE) return Result.Fail("后端不可用")
        val cmd = "am force-stop $pkg; pm suspend --user $userId $pkg"
        val out = exec(context, kind, cmd)
        return if (isSuspended(kind, pkg) == true) Result.Ok
        else Result.Fail(out.err.ifBlank { out.out }.trim().ifEmpty { "冻结校验失败" }.take(120))
    }

    /** 解冻应用：撤销 suspend 状态，桌面图标恢复正常、可重新打开 */
    suspend fun unfreeze(context: Context, kind: Kind, pkg: String): Result {
        if (!AppProtection.packageNameValid(pkg)) return Result.Fail("非法包名")
        if (kind == Kind.NONE) return Result.Fail("后端不可用")
        val out = exec(context, kind, "pm unsuspend --user $userId $pkg")
        val suspended = isSuspended(kind, pkg)
        if (suspended == null) return Result.Fail("无法校验解冻结果")
        return if (!suspended) Result.Ok
        else Result.Fail(out.err.ifBlank { out.out }.trim().ifEmpty { "解冻校验失败" }.take(120))
    }
}
