package com.sukisu.nova.ui.webui.manager

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.text.InputType
import android.widget.EditText
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import com.topjohnwu.superuser.io.SuFileOutputStream
import com.topjohnwu.superuser.io.SuFileInputStream
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.sukisu.nova.BuildConfig
import bin.mt2.plus.activity.MainActivity as Mt2FileManagerActivity
import com.sukisu.nova.Natives
import com.sukisu.nova.data.disguise.DisguiseManager
import com.sukisu.nova.data.system.HideAppModule
import com.sukisu.nova.ksuApp
import com.sukisu.nova.ui.gamesui.GamesTerminal
import com.sukisu.nova.ui.util.FormatGuard
import com.sukisu.nova.ui.util.GuardModule
import com.sukisu.nova.ui.util.getRootShell
import com.sukisu.nova.ui.util.shellQuote
import com.sukisu.nova.ui.util.listModules as listModulesUtil
import com.sukisu.nova.ui.util.toggleModule as toggleModuleUtil
import com.sukisu.nova.ui.util.uninstallModule as uninstallModuleUtil
import com.sukisu.nova.ui.util.withNewRootShell
import com.sukisu.nova.ui.webui.WebUIActivity
import com.sukisu.nova.ui.webui.webUIApps
import com.topjohnwu.superuser.ShellUtils
import com.topjohnwu.superuser.io.SuFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

@SuppressLint("SetJavaScriptEnabled")
class ManagerWebUIActivity : ComponentActivity() {
    private var pageFile: String = "disguise.html"

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pageFile = when (intent?.getStringExtra("page")) {
            "hide" -> "hide_apps.html"
            "sh" -> "sh_exec.html"
            "guard" -> "guard.html"
            "term" -> "terminal.html"
            "disguise" -> "disguise.html"
            else -> "disguise.html"
        }
        val view = WebView(this)
        view.setBackgroundColor(Color.parseColor("#120d1c"))
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowFileAccessFromFileURLs = false
            allowContentAccess = true
            setSupportZoom(false)
            builtInZoomControls = false
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                val u = req?.url?.toString() ?: return false
                return !u.startsWith("file:///android_asset/")
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onJsAlert(v: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                result?.confirm()
                return true
            }
        }
        view.addJavascriptInterface(KsuExecBridge(), "ksu")
        view.addJavascriptInterface(ManagerWebUIInterface(), "ksu_manager")
        setContentView(view)
        if (pageFile == "disguise.html") {
            val input = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
                hint = "WebUI 密码"
            }
            AlertDialog.Builder(this)
                .setTitle("管理 WebUI")
                .setMessage("请输入密码解锁（默认 917813）")
                .setView(input)
                .setCancelable(false)
                .setPositiveButton("确定") { _, _ ->
                    if (DisguiseManager.verifyPassword(input.text.toString())) {
                        view.loadUrl("file:///android_asset/manager_webui/$pageFile")
                    } else {
                        android.widget.Toast.makeText(this, "密码错误", android.widget.Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
                .setNegativeButton("取消") { _, _ -> finish() }
                .show()
        } else {
            view.loadUrl("file:///android_asset/manager_webui/$pageFile")
        }
    }
}

class KsuExecBridge {
    @JavascriptInterface
    fun exec(cmd: String): String {
        if (FormatGuard.isBlocked(cmd)) return "[GamesSU] ⛔ 已拦截危险命令"
        return runCatching {
            withNewRootShell(true) { ShellUtils.fastCmd(this, cmd) }
        }.getOrElse { "[GamesSU] 执行异常: ${it.message}" }
    }
}

class ManagerWebUIInterface {
    @JavascriptInterface fun verifyPassword(password: String): Boolean = DisguiseManager.verifyPassword(password)
    @JavascriptInterface fun setPassword(password: String): Boolean { DisguiseManager.setPassword(password); return true }
    @JavascriptInterface fun getDisguiseState(): String = JSONObject().apply {
        put("enabled", DisguiseManager.isEnabled)
        put("targetPackage", DisguiseManager.state.value.targetPackage ?: JSONObject.NULL)
    }.toString()

    @JavascriptInterface fun listApps(): String {
        val arr = JSONArray()
        webUIApps().filterNot { it.special }.sortedBy { it.label }.forEach { info ->
            arr.put(JSONObject().apply {
                put("packageName", info.packageName)
                put("label", info.label)
                val ai = info.packageInfo.applicationInfo
                put("uid", ai?.uid ?: 0)
            })
        }
        return arr.toString()
    }

    @JavascriptInterface fun listModules(): String = listModulesUtil()
    @JavascriptInterface fun toggleModule(id: String, enabled: Boolean): Boolean = toggleModuleUtil(id, enabled)
    @JavascriptInterface fun getHideApps(): String = JSONArray(HideAppModule.readHiddenApps()).toString()
    @JavascriptInterface fun setHideApps(packagesJson: String): Boolean = runCatching {
        val arr = JSONArray(packagesJson)
        val list = (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
        HideAppModule.writeHiddenApps(list)
    }.getOrDefault(false)

    @JavascriptInterface fun listSuperusers(): String {
        val arr = JSONArray()
        webUIApps().filterNot { it.special }.forEach { info ->
            if (info.allowSu) {
                arr.put(JSONObject().apply {
                    put("packageName", info.packageName); put("label", info.label); put("uid", info.uid)
                })
            }
        }
        return arr.toString()
    }

    @JavascriptInterface fun setSuperuser(uid: Int, allow: Boolean): Boolean = runCatching {
        val profile = Natives.getAppProfile(null, uid)
        Natives.setAppProfile(profile.copy(allowSu = allow))
    }.getOrDefault(false)

    @JavascriptInterface fun getGuard(): String = JSONObject().apply {
        put("anti", FormatGuard.isEnabled("anti"))
        put("root", FormatGuard.isEnabled("root"))
        put("scan", FormatGuard.isEnabled("scan"))
    }.toString()

    @JavascriptInterface fun getGuardStatus(): String = GuardModule.status()

    @JavascriptInterface fun setGuard(name: String, value: Boolean): Boolean = runCatching {
        FormatGuard.setEnabled(name, value)
        when (name) {
            "root" -> {
                if (value && !GuardModule.isModuleInstalled()) {
                    val ok = GuardModule.apply(true)
                    if (!ok) {
                        FormatGuard.setEnabled("root", false)
                        return@runCatching false
                    }
                }
                GuardModule.setFeature("kernel_guard", value)
                true
            }
            "anti" -> GuardModule.setFeature("anti", value)
            "scan" -> GuardModule.setFeature("scan_guard", value)
            else -> true
        }
    }.getOrDefault(false)

    @JavascriptInterface fun runCommand(cmd: String, useRoot: Boolean): String {
        if (FormatGuard.isBlocked(cmd)) return "[GamesSU] ⛔ 已拦截危险命令"
        return runCatching {
            if (useRoot) {
                withNewRootShell(true) { ShellUtils.fastCmd(this, cmd) }
            } else {
                val p = ProcessBuilder("/system/bin/sh", "-c", cmd).redirectErrorStream(true).start()
                p.inputStream.bufferedReader().use { it.readText() }
            }
        }.getOrElse { "[GamesSU] 执行异常: ${it.message}" }
    }

    @JavascriptInterface fun runList(path: String): String {
        val arr = JSONArray()
        runCatching {
            val dir = SuFile(path).apply { shell = getRootShell() }
            dir.listFiles()?.forEach { f ->
                val sf = SuFile(f.absolutePath).apply { shell = getRootShell() }
                arr.put(JSONObject().apply {
                    put("name", sf.name); put("dir", sf.isDirectory)
                    put("size", runCatching { sf.length() }.getOrDefault(0L))
                    put("perms", "")
                    put("modified", runCatching { sf.lastModified() }.getOrDefault(0L))
                })
            }
        }
        return arr.toString()
    }

    private fun sf(path: String): SuFile = SuFile(path).apply { shell = getRootShell() }
    private fun children(dir: SuFile): List<SuFile> = runCatching {
        dir.listFiles()?.map { sf(it.absolutePath) } ?: emptyList()
    }.getOrDefault(emptyList())

    @JavascriptInterface fun listFiles(path: String, showHidden: Boolean, sort: String, asc: Boolean): String {
        val arr = JSONArray()
        runCatching {
            val dir = sf(path)
            val items = children(dir).filter { showHidden || !it.name.startsWith(".") }
            val sorted = when (sort) {
                "size" -> items.sortedBy { runCatching { it.length() }.getOrDefault(0L) }
                "time" -> items.sortedBy { runCatching { it.lastModified() }.getOrDefault(0L) }
                "type" -> items.sortedWith(compareBy({ !it.isDirectory }, { it.name.substringAfterLast('.', "").lowercase() }))
                else -> items.sortedBy { it.name.lowercase() }
            }.let { if (asc) it else it.reversed() }
            sorted.forEach { f ->
                arr.put(JSONObject().apply {
                    put("name", f.name); put("path", f.absolutePath); put("isDir", f.isDirectory)
                    put("size", runCatching { f.length() }.getOrDefault(0L))
                    put("mtime", runCatching { f.lastModified() }.getOrDefault(0L))
                    put("suffix", if (f.isDirectory) "" else f.name.substringAfterLast('.', ""))
                })
            }
        }
        return arr.toString()
    }

    @JavascriptInterface fun statFile(path: String): String = runCatching {
        val f = sf(path)
        JSONObject().put("name", f.name).put("path", f.absolutePath).put("isDir", f.isDirectory)
            .put("size", f.length()).put("mtime", f.lastModified()).put("exists", f.exists()).toString()
    }.getOrElse { JSONObject().put("error", it.message ?: "stat failed").toString() }

    @JavascriptInterface fun mkdirPath(path: String): Boolean = runCatching { sf(path).mkdirs() }.getOrDefault(false)
    @JavascriptInterface fun renamePath(path: String, newName: String): Boolean = runCatching {
        if (newName.isBlank() || newName.contains('/')) return@runCatching false
        sf(path).renameTo(sf(path.substringBeforeLast('/', "") + "/" + newName))
    }.getOrDefault(false)

    private fun deleteTree(f: SuFile, depth: Int): Boolean {
        if (depth > 64) return false
        if (f.isDirectory) children(f).forEach { deleteTree(it, depth + 1) }
        return runCatching { f.delete() }.getOrDefault(false)
    }

    @JavascriptInterface fun deletePaths(pathsJson: String): String = runCatching {
        val arr = JSONArray(pathsJson)
        var ok = 0
        for (i in 0 until arr.length()) {
            val path = arr.getString(i)
            if (path == "/" || path == "/data" || path == "/system" || path == "/sdcard") continue
            if (deleteTree(sf(path), 0)) ok++
        }
        "已删除 $ok 项"
    }.getOrElse { "删除失败: ${it.message}" }

    private fun uniqueDest(dir: SuFile, name: String): SuFile {
        var out = sf(dir.absolutePath + "/" + name)
        if (!out.exists()) return out
        val base = if (name.contains('.')) name.substringBeforeLast('.') else name
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (i < 10000) {
            out = sf(dir.absolutePath + "/" + base + " ($i)" + ext)
            if (!out.exists()) return out
            i++
        }
        return out
    }

    private fun copyTree(src: SuFile, dst: SuFile, depth: Int = 0) {
        if (depth > 64) return
        if (src.isDirectory) {
            if (!dst.exists()) dst.mkdirs()
            children(src).forEach { c -> copyTree(c, sf(dst.absolutePath + "/" + c.name), depth + 1) }
        } else {
            sf(dst.absolutePath.substringBeforeLast('/', "")).mkdirs()
            SuFileInputStream.open(src).use { input -> SuFileOutputStream.open(dst, false).use { output -> input.copyTo(output) } }
        }
    }

    @JavascriptInterface fun copyPaths(pathsJson: String, dstDir: String): String = runCatching {
        val arr = JSONArray(pathsJson)
        val dir = sf(dstDir)
        if (!dir.isDirectory) return@runCatching "目标不是文件夹"
        for (i in 0 until arr.length()) {
            val src = sf(arr.getString(i))
            copyTree(src, uniqueDest(dir, src.name))
        }
        "已复制 ${arr.length()} 项"
    }.getOrElse { "复制失败: ${it.message}" }

    @JavascriptInterface fun movePaths(pathsJson: String, dstDir: String): String = runCatching {
        val arr = JSONArray(pathsJson)
        val dir = sf(dstDir)
        if (!dir.isDirectory) return@runCatching "目标不是文件夹"
        for (i in 0 until arr.length()) {
            val src = sf(arr.getString(i))
            val dst = uniqueDest(dir, src.name)
            if (!runCatching { src.renameTo(dst) }.getOrDefault(false)) {
                copyTree(src, dst); deleteTree(src, 0)
            }
        }
        "已移动 ${arr.length()} 项"
    }.getOrElse { "移动失败: ${it.message}" }

    @JavascriptInterface fun zipPaths(pathsJson: String, outZip: String): String = runCatching {
        val arr = JSONArray(pathsJson)
        ZipOutputStream(SuFileOutputStream.open(sf(outZip), false)).use { out ->
            for (i in 0 until arr.length()) {
                val f = sf(arr.getString(i))
                addZipEntry(f, f.name, out, 0)
            }
        }
        "已压缩"
    }.getOrElse { "压缩失败: ${it.message}" }

    private fun addZipEntry(f: SuFile, entryName: String, out: ZipOutputStream, depth: Int) {
        if (depth > 64) return
        if (f.isDirectory) {
            out.putNextEntry(ZipEntry("$entryName/")); out.closeEntry()
            children(f).forEach { c -> addZipEntry(c, "$entryName/${c.name}", out, depth + 1) }
        } else {
            out.putNextEntry(ZipEntry(entryName))
            SuFileInputStream.open(f).use { input -> input.copyTo(out) }
            out.closeEntry()
        }
    }

    @JavascriptInterface fun unzipFile(zipPath: String, outDir: String): String = runCatching {
        val dest = sf(outDir)
        if (!dest.exists()) dest.mkdirs()
        val root = dest.absolutePath.trimEnd('/')
        ZipInputStream(SuFileInputStream.open(sf(zipPath))).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("/") || name.split('/').any { it == ".." }) { input.closeEntry(); continue }
                val target = sf("$root/$name")
                if (entry.isDirectory) target.mkdirs()
                else {
                    sf(target.absolutePath.substringBeforeLast('/', "")).mkdirs()
                    SuFileOutputStream.open(target, false).use { output -> input.copyTo(output) }
                }
                input.closeEntry()
            }
        }
        "已解压"
    }.getOrElse { "解压失败: ${it.message}" }

    @JavascriptInterface fun searchFiles(rootPath: String, query: String, max: Int = 200): String {
        val arr = JSONArray(); val q = query.lowercase()
        if (q.isEmpty()) return arr.toString()
        fun walk(dir: SuFile, depth: Int) {
            if (depth > 24 || arr.length() >= max) return
            for (f in children(dir)) {
                if (f.name.lowercase().contains(q)) {
                    arr.put(JSONObject().put("name", f.name).put("path", f.absolutePath).put("isDir", f.isDirectory)
                        .put("size", runCatching { f.length() }.getOrDefault(0L))
                        .put("mtime", runCatching { f.lastModified() }.getOrDefault(0L)))
                    if (arr.length() >= max) return
                }
                if (f.isDirectory && !f.name.startsWith(".git")) walk(f, depth + 1)
                if (arr.length() >= max) return
            }
        }
        walk(sf(rootPath), 0)
        return arr.toString()
    }

    @JavascriptInterface fun readTextFile(path: String, max: Int = 1024 * 1024): String = runCatching {
        SuFileInputStream.open(sf(path)).use { input ->
            val out = ByteArrayOutputStream(); val buf = ByteArray(8192); var total = 0
            while (total < max) {
                val n = input.read(buf, 0, minOf(buf.size, max - total)); if (n <= 0) break
                out.write(buf, 0, n); total += n
            }
            out.toString("UTF-8")
        }
    }.getOrElse { "读取失败: ${it.message}" }

    @JavascriptInterface fun writeTextFile(path: String, text: String): Boolean = runCatching {
        SuFileOutputStream.open(sf(path), false).use { it.write(text.toByteArray()) }; true
    }.getOrDefault(false)

    @JavascriptInterface fun openFileWith(path: String): String = runCatching {
        val src = sf(path)
        val cacheDir = File(ksuApp.cacheDir, "gamesu_open").apply { mkdirs() }
        val out = File(cacheDir, src.name)
        SuFileInputStream.open(src).use { input -> FileOutputStream(out).use { output -> input.copyTo(output) } }
        val uri = FileProvider.getUriForFile(ksuApp, "${ksuApp.packageName}.fileprovider", out)
        val ext = src.name.substringAfterLast('.', "").lowercase()
        val mime = when (ext) {
            "html", "htm" -> "text/html"; "mp3" -> "audio/mpeg"; "mp4" -> "video/mp4"
            "jpg", "jpeg" -> "image/jpeg"; "png" -> "image/png"; "pdf" -> "application/pdf"
            "txt", "log", "sh", "json", "xml" -> "text/plain"; else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ksuApp.startActivity(Intent.createChooser(intent, src.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { android.widget.Toast.makeText(ksuApp, "无法打开", android.widget.Toast.LENGTH_SHORT).show() }
        "ok"
    }.getOrElse { "无法打开: ${it.message}" }

    @JavascriptInterface fun shareFile(path: String): String = runCatching {
        val src = sf(path)
        val cacheDir = File(ksuApp.cacheDir, "gamesu_share").apply { mkdirs() }
        val out = File(cacheDir, src.name)
        SuFileInputStream.open(src).use { input -> FileOutputStream(out).use { output -> input.copyTo(output) } }
        val uri = FileProvider.getUriForFile(ksuApp, "${ksuApp.packageName}.fileprovider", out)
        val intent = Intent(Intent.ACTION_SEND).setType("*/*").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ksuApp.startActivity(Intent.createChooser(intent, src.name))
        "ok"
    }.getOrElse { "分享失败: ${it.message}" }

    @JavascriptInterface fun runScript(path: String, useRoot: Boolean, input: String?): String {
        if (FormatGuard.isBlocked(path)) return "[GamesSU] ⛔ 已拦截危险命令"
        val q = path.shellQuote()
        val inp = input ?: ""
        val isElf = runCatching {
            val f = SuFile(path).apply { shell = getRootShell() }
            val head = SuFileInputStream.open(f).use { s ->
                val b = ByteArray(4); s.read(b); b
            }
            head[0] == 0x7f.toByte() && head[1] == 'E'.code.toByte() &&
                head[2] == 'L'.code.toByte() && head[3] == 'F'.code.toByte()
        }.getOrDefault(false)
        val bash = runCatching {
            withNewRootShell(true) { ShellUtils.fastCmd(this, "command -v bash 2>/dev/null").trim() }
        }.getOrDefault("")
        val execCmd = if (isElf) q else if (bash.isNotBlank()) "${bash.shellQuote()} $q" else "sh $q"
        val cmd = if (inp.isNotEmpty()) {
            "printf '%s\\n' ${inp.shellQuote()} | $execCmd 2>&1"
        } else {
            "$execCmd </dev/null 2>&1"
        }
        return runCatching {
            if (useRoot) withNewRootShell(true) { ShellUtils.fastCmd(this, cmd) }
            else ProcessBuilder("/system/bin/sh", "-c", cmd).redirectErrorStream(true).start()
                .inputStream.bufferedReader().use { it.readText() }
        }.getOrElse { "[GamesSU] 执行异常: ${it.message}" }
    }

    @JavascriptInterface fun removeModule(id: String): Boolean = runCatching { uninstallModuleUtil(id) }.getOrDefault(false)

    @JavascriptInterface fun runModuleAction(id: String): String = runCatching {
        withNewRootShell(true) {
            val dir = "/data/adb/modules/" + id.replace(Regex("[^A-Za-z0-9_.-]"), "")
            val out = ArrayList<String>(); val err = ArrayList<String>()
            newJob().add("sh $dir/action.sh 2>&1 </dev/null").to(out, err).exec()
            (out + err).joinToString("\n").ifBlank { "(无输出)" }
        }
    }.getOrElse { "[GamesSU] $it" }

    @JavascriptInterface fun openBuiltInFileManager(): Boolean = runCatching {
        val intent = Intent(ksuApp, Mt2FileManagerActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ksuApp.startActivity(intent)
        true
    }.getOrDefault(false)

    @JavascriptInterface fun openModuleWebUi(id: String): Boolean = runCatching {
        val intent = Intent(ksuApp, WebUIActivity::class.java)
            .putExtra("id", id.replace(Regex("[^A-Za-z0-9_.-]"), ""))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ksuApp.startActivity(intent)
        true
    }.getOrDefault(false)

    @JavascriptInterface fun setInjectApp(pkg: String?): Boolean = runCatching { DisguiseManager.setInjectApp(pkg) }.getOrDefault(false)

    @JavascriptInterface fun termStart(root: Boolean): Boolean = runCatching { GamesTerminal.start(root); true }.getOrDefault(false)
    @JavascriptInterface fun termRead(): String = runCatching { GamesTerminal.read() }.getOrDefault("")
    @JavascriptInterface fun termWrite(s: String): Boolean = runCatching { GamesTerminal.write(s) }.getOrDefault(false)
    @JavascriptInterface fun termStop(): Boolean = runCatching { GamesTerminal.stop(); true }.getOrDefault(false)

    @JavascriptInterface fun runViaTerminal(path: String, useRoot: Boolean): String = try {
        GamesTerminal.start(useRoot)
        Thread.sleep(250)
        GamesTerminal.write(if (useRoot) "su -c " + path.shellQuote() else path.shellQuote())
        Thread.sleep(1500)
        GamesTerminal.read()
    } catch (e: Throwable) { "[GamesSU] 执行异常: ${e.message}" }
}
