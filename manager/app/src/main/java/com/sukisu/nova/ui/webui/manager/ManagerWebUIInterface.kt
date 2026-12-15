package com.sukisu.nova.ui.webui.manager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.webkit.JavascriptInterface
import android.widget.Toast
import com.sukisu.nova.Natives
import com.sukisu.nova.data.disguise.DisguiseManager
import com.sukisu.nova.data.system.HideAppModule
import com.sukisu.nova.ksuApp
import com.sukisu.nova.ui.screen.filemanager.FileManagerUtils
import com.sukisu.nova.ui.util.BlockGuard
import com.sukisu.nova.ui.util.FormatGuard
import com.sukisu.nova.ui.util.GuardModule
import com.sukisu.nova.ui.util.listModules as listModulesUtil
import com.sukisu.nova.ui.util.toggleModule as toggleModuleUtil
import com.sukisu.nova.ui.webui.WebUIState
import com.sukisu.nova.ui.webui.webUIApps
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * JavaScript bridge for the built-in GamesSU management WebUI.
 *
 * Exposed as `ksu_manager`. `ksu` (exec/io/pm from [WebViewInterface]) is also injected.
 * All file operations go through [FileManagerUtils]; nothing builds a shell command in JS.
 */
class ManagerWebUIInterface(private val state: WebUIState) {

    companion object {
        private val ioExecutor = Executors.newCachedThreadPool { r ->
            Thread(r, "GamesSU-ManagerWebUI").apply { isDaemon = true }
        }
    }

    // ------------------------------------------------------------ auth / identity

    @JavascriptInterface
    fun verifyPassword(password: String): Boolean = DisguiseManager.verifyPassword(password)

    @JavascriptInterface
    fun setPassword(password: String): Boolean {
        if (password.trim().length < 4) return false
        DisguiseManager.setPassword(password)
        return true
    }

    @JavascriptInterface
    fun getDisguiseState(): String = JSONObject().apply {
        put("enabled", DisguiseManager.isEnabled)
        put("targetPackage", DisguiseManager.state.value.targetPackage ?: JSONObject.NULL)
        put("launcherHidden", DisguiseManager.isLauncherHidden())
        put("passwordDefault", DisguiseManager.password == DisguiseManager.DEFAULT_PASSWORD)
    }.toString()

    @JavascriptInterface
    fun getTheme(): String {
        val dark = (ksuApp.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        var accent = 0xFFFF7FB0.toInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val id = ksuApp.resources.getIdentifier("system_accent1_500", "color", "android")
            if (id != 0) accent = runCatching { ksuApp.getColor(id) }.getOrDefault(accent)
        }
        return JSONObject().apply {
            put("dark", dark)
            put("accent", String.format("#%06X", accent and 0xFFFFFF))
        }.toString()
    }

    @JavascriptInterface
    fun copyText(text: String) {
        ksuApp.getSystemService(Context.CLIPBOARD_SERVICE)?.let { service ->
            (service as? ClipboardManager)?.setPrimaryClip(ClipData.newPlainText("GamesSU", text))
        }
    }

    @JavascriptInterface
    fun toast(message: String) {
        state.webView?.post { Toast.makeText(ksuApp, message, Toast.LENGTH_SHORT).show() }
    }

    // ------------------------------------------------------------ file manager

    private fun entryJson(entry: com.sukisu.nova.ui.screen.filemanager.FileEntry): JSONObject =
        JSONObject().apply {
            put("name", entry.name)
            put("dir", entry.isDirectory)
            put("size", entry.size ?: -1L)
            put("perms", entry.permissions)
            put("modified", entry.modified)
            put("symlink", entry.symlink)
        }

    @JavascriptInterface
    fun list(path: String, showHidden: Boolean, sort: String, desc: Boolean): String {
        val entries = FileManagerUtils.list(path, showHidden).toMutableList()
        val comparator: Comparator<com.sukisu.nova.ui.screen.filemanager.FileEntry> = when (sort) {
            "size" -> compareBy { it.size ?: -1L }
            "time" -> compareBy { it.modified }
            "type" -> compareBy<com.sukisu.nova.ui.screen.filemanager.FileEntry> {
                it.name.substringAfterLast('.', "").lowercase()
            }.thenBy { it.name.lowercase() }
            else -> compareBy { it.name.lowercase() }
        }
        val sorted = entries.sortedWith(
            compareByDescending<com.sukisu.nova.ui.screen.filemanager.FileEntry> { it.isDirectory }
                .then(if (desc) comparator.reversed() else comparator)
        )
        val array = JSONArray()
        sorted.forEach { array.put(entryJson(it)) }
        return array.toString()
    }

    @JavascriptInterface
    fun search(root: String, query: String, showHidden: Boolean) {
        ioExecutor.execute {
            val results = FileManagerUtils.search(root, query, showHidden)
            val array = JSONArray().apply { results.forEach(::put) }
            val payload = JSONObject.quote(array.toString())
            state.webView?.post {
                state.webView?.evaluateJavascript(
                    "window.__gsSearch && window.__gsSearch($payload)", null
                )
            }
        }
    }

    @JavascriptInterface
    fun stat(path: String): String {
        val st = FileManagerUtils.stat(path)
        return JSONObject().apply {
            if (st == null) {
                put("ok", false)
            } else {
                put("ok", true)
                put("path", st.path)
                put("name", st.name)
                put("dir", st.isDirectory)
                put("size", st.size)
                put("perms", st.permissions)
                put("owner", st.owner)
                put("group", st.group)
                put("modified", st.modified)
                put("link", st.symlinkTarget)
                put("du", FileManagerUtils.duSize(path))
                put("elf", FileManagerUtils.readMagic(path).startsWith("7f454c46"))
            }
        }.toString()
    }

    @JavascriptInterface
    fun readText(path: String): String {
        val result = FileManagerUtils.readText(path)
        return JSONObject().apply {
            put("ok", result.size >= 0)
            put("content", result.content)
            put("size", result.size)
            put("truncated", result.truncated)
            put("binary", result.binary)
            put("elf", result.elf)
        }.toString()
    }

    @JavascriptInterface
    fun writeText(path: String, content: String): Boolean = FileManagerUtils.writeText(path, content)

    @JavascriptInterface
    fun mkdir(path: String): Boolean = FileManagerUtils.mkdir(path)

    @JavascriptInterface
    fun createFile(path: String): Boolean = FileManagerUtils.createFile(path)

    @JavascriptInterface
    fun deletePaths(pathsJson: String): Boolean = runCatching {
        val arr = JSONArray(pathsJson)
        FileManagerUtils.delete((0 until arr.length()).map { arr.getString(it) })
    }.getOrDefault(false)

    @JavascriptInterface
    fun renamePath(path: String, newName: String): Boolean =
        FileManagerUtils.rename(path, newName)

    @JavascriptInterface
    fun copyPaths(pathsJson: String, destDir: String, move: Boolean): Boolean = runCatching {
        val arr = JSONArray(pathsJson)
        FileManagerUtils.copy((0 until arr.length()).map { arr.getString(it) }, destDir, move)
    }.getOrDefault(false)

    @JavascriptInterface
    fun zipPaths(pathsJson: String, dest: String): Boolean = runCatching {
        val arr = JSONArray(pathsJson)
        FileManagerUtils.zip((0 until arr.length()).map { arr.getString(it) }, dest)
    }.getOrDefault(false)

    @JavascriptInterface
    fun unzipTo(zipPath: String, destDir: String): Boolean =
        FileManagerUtils.unzip(zipPath, destDir)

    @JavascriptInterface
    fun setPermissions(path: String, mode: String): Boolean =
        FileManagerUtils.setPermissions(path, mode)

    @JavascriptInterface
    fun openFile(path: String): Boolean = FileManagerUtils.openWith(path)

    @JavascriptInterface
    fun shareFile(path: String): Boolean = FileManagerUtils.shareFile(path)

    @JavascriptInterface
    fun execute(path: String, useRoot: Boolean, input: String?): String {
        return FileManagerUtils.execute(path, useRoot, input ?: "").fold(
            onSuccess = { "${it.output}\n(exit=${it.exitCode})" },
            onFailure = { "[GamesSU] 执行失败: ${it.message}" },
        )
    }

    @JavascriptInterface
    fun runCommand(cmd: String, useRoot: Boolean): String {
        if (FormatGuard.isBlocked(cmd)) return "[GamesSU] ⛔ 已拦截疑似格机/毁机指令"
        val result = FileManagerUtils.runCommand(cmd, useRoot)
        return "${result.output}\n(exit=${result.exitCode})"
    }

    /** Async script execution; result is delivered to window[callbackName](resultText). */
    @JavascriptInterface
    fun executeAsync(path: String, useRoot: Boolean, input: String?, callbackName: String) {
        val cb = callbackName.replace(Regex("[^A-Za-z0-9_$.]"), "")
        if (cb.isEmpty()) return
        ioExecutor.execute {
            val out = FileManagerUtils.execute(path, useRoot, input ?: "").fold(
                onSuccess = { "${it.output}\n(exit=${it.exitCode})" },
                onFailure = { "[GamesSU] 执行失败: ${it.message}" },
            )
            val payload = JSONObject.quote(out)
            state.webView?.post {
                state.webView?.evaluateJavascript("window[\"$cb\"] && window[\"$cb\"]($payload)", null)
            }
        }
    }

    /** Async shell-command execution with the userspace guard applied first. */
    @JavascriptInterface
    fun runCommandAsync(cmd: String, useRoot: Boolean, callbackName: String) {
        val cb = callbackName.replace(Regex("[^A-Za-z0-9_$.]"), "")
        if (cb.isEmpty()) return
        ioExecutor.execute {
            val out = if (FormatGuard.isBlocked(cmd)) {
                "[GamesSU] ⛔ 已拦截疑似格机/毁机指令"
            } else {
                val r = FileManagerUtils.runCommand(cmd, useRoot)
                "${r.output}\n(exit=${r.exitCode})"
            }
            val payload = JSONObject.quote(out)
            state.webView?.post {
                state.webView?.evaluateJavascript("window[\"$cb\"] && window[\"$cb\"]($payload)", null)
            }
        }
    }

    @JavascriptInterface
    fun runViaTerminal(path: String, useRoot: Boolean): String {
        return runCatching {
            TerminalSession.start(useRoot)
            Thread.sleep(250)
            TerminalSession.write("su -c " + shellQuote(path))
            Thread.sleep(1200)
            TerminalSession.read()
        }.getOrElse { "[GamesSU] 执行异常: ${it.message}" }
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    // ------------------------------------------------------------ modules / apps / root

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
    fun removeModule(id: String): Boolean = runCatching {
        val safe = id.replace(Regex("[^A-Za-z0-9_.-]"), "")
        com.sukisu.nova.ui.util.withNewRootShell(true) {
            newJob().add("rm -rf /data/adb/modules/$safe").exec().isSuccess
        }
    }.getOrDefault(false)

    @JavascriptInterface
    fun runModuleAction(id: String): String = runCatching {
        val safe = id.replace(Regex("[^A-Za-z0-9_.-]"), "")
        com.sukisu.nova.ui.util.withNewRootShell(true) {
            val dir = "/data/adb/modules/$safe"
            val out = ArrayList<String>()
            newJob().add("if [ -f $dir/action.sh ]; then sh $dir/action.sh 2>&1; else echo '[GamesSU] 该模块没有 action.sh'; fi")
                .to(out, null).exec()
            out.joinToString("\n").ifBlank { "(无输出)" }
        }
    }.getOrElse { "[GamesSU] $it" }

    @JavascriptInterface
    fun openModuleWebUi(id: String): Boolean = runCatching {
        val safe = id.replace(Regex("[^A-Za-z0-9_.-]"), "")
        val intent = Intent(ksuApp, com.sukisu.nova.ui.webui.WebUIActivity::class.java)
            .setData(Uri.parse("ksu://webui?id=" + Uri.encode(safe)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ksuApp.startActivity(intent)
        true
    }.getOrDefault(false)

    @JavascriptInterface
    fun listSuperusers(): String = runCatching {
        val arr = JSONArray()
        webUIApps().filterNot { it.special }.forEach { info ->
            val uid = info.packageInfo.applicationInfo?.uid ?: return@forEach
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

    @JavascriptInterface
    fun setSuperuser(uid: Int, allow: Boolean): Boolean = runCatching {
        val profile = Natives.getAppProfile(null, uid)
        Natives.setAppProfile(profile.copy(allowSu = allow))
    }.getOrDefault(false)

    // ------------------------------------------------------------ hide apps / disguise

    @JavascriptInterface
    fun getHideApps(): String = runCatching {
        JSONArray(HideAppModule.readHiddenApps()).toString()
    }.getOrDefault("[]")

    @JavascriptInterface
    fun setHideApps(packagesJson: String): Boolean = runCatching {
        val arr = JSONArray(packagesJson)
        HideAppModule.writeHiddenApps((0 until arr.length()).map { arr.getString(it) })
    }.getOrDefault(false)

    @JavascriptInterface
    fun setInjectApp(pkg: String?): Boolean = runCatching { DisguiseManager.setInjectApp(pkg) }
        .getOrDefault(false)

    @JavascriptInterface
    fun setLauncherHidden(hidden: Boolean): Boolean = DisguiseManager.setLauncherHidden(hidden)

    // ------------------------------------------------------------ guard

    @JavascriptInterface
    fun getGuard(): String = JSONObject().apply {
        put("anti", FormatGuard.isEnabled("anti"))
        put("root", FormatGuard.isEnabled("root"))
        put("scan", FormatGuard.isEnabled("scan"))
        put("exempt", JSONArray(FormatGuard.exemptList()))
    }.toString()

    @JavascriptInterface
    fun setGuard(name: String, value: Boolean): Boolean {
        if (name !in setOf("anti", "root", "scan")) return false
        if (name == "anti" && !value) return false
        FormatGuard.setEnabled(name, value)
        if (name == "root") {
            val ok = GuardModule.apply(value)
            if (value && !ok) {
                FormatGuard.setEnabled("root", false)
                return false
            }
            if (!value) BlockGuard.setEnabled(false)
        }
        return true
    }

    @JavascriptInterface
    fun getGuardStatus(): String = GuardModule.status()

    @JavascriptInterface
    fun addGuardExempt(path: String): Boolean = FormatGuard.addExempt(path)

    @JavascriptInterface
    fun removeGuardExempt(path: String): Boolean = FormatGuard.removeExempt(path)

    @JavascriptInterface
    fun isGuardExempt(path: String): Boolean = FormatGuard.isExempt(path)

    // ------------------------------------------------------------ terminal

    @JavascriptInterface
    fun termStart(root: Boolean): Boolean = runCatching { TerminalSession.start(root); true }
        .getOrDefault(false)

    @JavascriptInterface
    fun termRead(): String = runCatching { TerminalSession.read() }.getOrDefault("")

    @JavascriptInterface
    fun termWrite(s: String): Boolean = runCatching { TerminalSession.write(s) }
        .getOrDefault(false)

    @JavascriptInterface
    fun termStop(): Boolean = runCatching { TerminalSession.stop(); true }.getOrDefault(false)

    @JavascriptInterface
    fun termAlive(): Boolean = TerminalSession.alive()
}
