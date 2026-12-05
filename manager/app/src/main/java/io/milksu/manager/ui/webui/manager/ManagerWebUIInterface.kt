package io.milksu.manager.ui.webui.manager

import android.webkit.JavascriptInterface
import io.milksu.manager.Natives
import io.milksu.manager.ui.util.FormatGuard
import io.milksu.manager.ui.util.GuardModule
import io.milksu.manager.data.disguise.DisguiseManager
import io.milksu.manager.data.system.HideAppModule
import io.milksu.manager.ui.util.listModules as listModulesUtil
import io.milksu.manager.ui.util.toggleModule as toggleModuleUtil
import io.milksu.manager.ui.webui.webUIApps
import org.json.JSONArray
import org.json.JSONObject

/**
 * JS bridge for the built-in management WebUI (disguise entry point).
 * Exposed as `ksu_manager` inside the WebView; `ksu` (exec/io/pm) is also injected.
 */
class ManagerWebUIInterface {

    @JavascriptInterface
    fun verifyPassword(password: String): Boolean = DisguiseManager.verifyPassword(password)

    @JavascriptInterface
    fun setPassword(password: String): Boolean {
        DisguiseManager.setPassword(password)
        return true
    }

    @JavascriptInterface
    fun getDisguiseState(): String = JSONObject().apply {
        put("enabled", DisguiseManager.isEnabled)
        put("targetPackage", DisguiseManager.state.value.targetPackage ?: JSONObject.NULL)
    }.toString()

    @JavascriptInterface
    fun listApps(): String {
        val arr = JSONArray()
        webUIApps().filterNot { it.special }.sortedBy { it.label }.forEach { info ->
            arr.put(JSONObject().apply {
                put("packageName", info.packageName)
                put("label", info.label)
                put("uid", info.packageInfo.applicationInfo?.uid ?: 0)
            })
        }
        return arr.toString()
    }

    @JavascriptInterface
    fun listModules(): String = listModulesUtil()

    @JavascriptInterface
    fun toggleModule(id: String, enabled: Boolean): Boolean = toggleModuleUtil(id, enabled)

    @JavascriptInterface
    fun getHideApps(): String {
        val arr = JSONArray()
        HideAppModule.readHiddenApps().forEach(arr::put)
        return arr.toString()
    }

    @JavascriptInterface
    fun setHideApps(packagesJson: String): Boolean = runCatching {
        val arr = JSONArray(packagesJson)
        val list = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
        HideAppModule.writeHiddenApps(list)
    }.getOrDefault(false)

    /** Apps currently granted root (allowSu = true). */
    @JavascriptInterface
    fun listSuperusers(): String {
        return runCatching {
            val arr = JSONArray()
            webUIApps().filterNot { it.special }.forEach { info ->
                val uid = runCatching { info.packageInfo.applicationInfo?.uid }.getOrNull() ?: return@forEach
                val allow = runCatching { Natives.getAppProfile(null, uid).allowSu }.getOrDefault(false)
                if (allow) {
                    arr.put(JSONObject().apply {
                        put("packageName", info.packageName)
                        put("label", info.label)
                        put("uid", uid)
                    })
                }
            }
            arr.toString()
        }.getOrDefault("[]")
    }

    @JavascriptInterface
    fun getGuard(): String = JSONObject().apply {
        put("anti", FormatGuard.isEnabled("anti"))
        put("root", FormatGuard.isEnabled("root"))
        put("scan", FormatGuard.isEnabled("scan"))
    }.toString()

    @JavascriptInterface
    fun runCommand(cmd: String, useRoot: Boolean): String {
        return try {
            kotlinx.coroutines.runBlocking {
                if (useRoot) {
                    io.milksu.manager.ui.util.withNewRootShell(true) {
                        com.topjohnwu.superuser.ShellUtils.fastCmd(this, cmd)
                    }
                } else {
                    val p = ProcessBuilder("/system/bin/sh", "-c", cmd)
                        .redirectErrorStream(true).start()
                    p.inputStream.bufferedReader().use { it.readText() }
                }
            }
        } catch (e: Throwable) {
            "[GamesSU] 执行异常: ${e.message}"
        }
    }

    @JavascriptInterface
    fun runList(path: String): String {
        return try {
            kotlinx.coroutines.runBlocking {
                val list = io.milksu.manager.ui.screen.filemanager.FileManagerUtils.list(path)
                    .getOrNull() ?: emptyList()
                org.json.JSONArray().apply {
                    list.forEach { e ->
                        put(org.json.JSONObject().apply {
                            put("name", e.name)
                            put("dir", e.isDirectory)
                            put("size", e.size ?: 0L)
                            put("perms", e.permissions)
                            put("modified", e.modified)
                        })
                    }
                }.toString()
            }
        } catch (e: Throwable) { "[]" }
    }

    private fun safeId(id: String) = id.replace(Regex("[^A-Za-z0-9_.-]"), "")

    @JavascriptInterface
    fun removeModule(id: String): Boolean = runCatching {
        io.milksu.manager.ui.util.withNewRootShell(true) {
            newJob().add("rm -rf /data/adb/modules/" + safeId(id)).exec().isSuccess
        }
    }.getOrDefault(false)

    @JavascriptInterface
    fun runModuleAction(id: String): String {
        return try {
            io.milksu.manager.ui.util.withNewRootShell(true) {
                val dir = "/data/adb/modules/" + safeId(id)
                val exists = newJob().add("test -f $dir/action.sh").exec().code == 0
                if (!exists) return@withNewRootShell "[GamesSU] 该模块没有 action.sh"
                val out = ArrayList<String>(); val err = ArrayList<String>()
                newJob().add("sh $dir/action.sh 2>&1 </dev/null").to(out, err).exec()
                (out + err).joinToString("\n").ifBlank { "(无输出)" }
            }
        } catch (e: Throwable) { "[GamesSU] $e" }
    }

    @JavascriptInterface
    fun openModuleWebUi(id: String): Boolean = runCatching {
        val ctx = io.milksu.manager.ksuApp
        val intent = android.content.Intent(ctx, io.milksu.manager.ui.webui.WebUIActivity::class.java)
            .setData(android.net.Uri.parse("gamesu://module?id=" + android.net.Uri.encode(safeId(id))))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
        true
    }.getOrDefault(false)

    @JavascriptInterface
    fun setInjectApp(pkg: String?): Boolean = runCatching {
        io.milksu.manager.data.disguise.DisguiseManager.setInjectApp(pkg)
    }.getOrDefault(false)

    @JavascriptInterface
    fun termStart(root: Boolean): Boolean = runCatching { TerminalSession.start(root) }.getOrDefault(false)

    @JavascriptInterface
    fun termRead(): String = runCatching { TerminalSession.read() }.getOrDefault("")

    @JavascriptInterface
    fun termWrite(s: String): Boolean = runCatching { TerminalSession.write(s) }.getOrDefault(false)

    @JavascriptInterface
    fun termAlive(): Boolean = runCatching { TerminalSession.alive() }.getOrDefault(false)

    @JavascriptInterface
    fun termStop(): Boolean = runCatching { TerminalSession.stop(); true }.getOrDefault(false)

    @JavascriptInterface
    fun termRunFile(path: String, useRoot: Boolean): Boolean =
        runCatching { TerminalSession.startFile(path, useRoot) }.getOrDefault(false)

    @JavascriptInterface
    fun termRunCommand(command: String, useRoot: Boolean): Boolean =
        runCatching { TerminalSession.startCommand(command, useRoot) }.getOrDefault(false)

    /** Backwards-compatible bridge: start an interactive session instead of collecting EOF output. */
    @JavascriptInterface
    fun runScript(path: String, useRoot: Boolean, input: String?): String {
        return try {
            if (!TerminalSession.startFile(path, useRoot)) return "[GamesSU] 交互执行启动失败，请检查路径、权限或 Root 授权。"
            // Do not auto-submit the legacy initial input: the child may not have reached
            // its prompt yet, which can feed an answer back to the parent shell.
            "[GamesSU] 交互执行已启动；请等脚本出现提示后再手动发送输入。"
        } catch (e: Throwable) {
            "[GamesSU] 执行异常: ${e.message}"
        }
    }

    /** Backwards-compatible bridge used by older WebUI pages. */
    @JavascriptInterface
    fun runViaTerminal(path: String, useRoot: Boolean): String =
        if (runCatching { TerminalSession.startFile(path, useRoot) }.getOrDefault(false)) {
            "[GamesSU] 交互执行已启动；请在执行面板中输入后续选项。"
        } else {
            "[GamesSU] 交互执行启动失败，请检查路径、权限或 Root 授权。"
        }

    @JavascriptInterface
    fun getGuardStatus(): String = GuardModule.status()

    @JavascriptInterface
    fun setGuard(name: String, value: Boolean): Boolean = runCatching {
        FormatGuard.setEnabled(name, value)
        if (name == "root") {
            val ok = GuardModule.apply(value)
            if (value && !ok) { FormatGuard.setEnabled("root", false); return false }
            return ok
        }
        true
    }.getOrDefault(false)

    @JavascriptInterface
    fun setSuperuser(uid: Int, allow: Boolean): Boolean = runCatching {
        val profile = Natives.getAppProfile(null, uid)
        Natives.setAppProfile(profile.copy(allowSu = allow))
    }.getOrDefault(false)
}
