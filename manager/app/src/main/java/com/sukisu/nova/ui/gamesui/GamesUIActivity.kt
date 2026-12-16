package com.sukisu.nova.ui.gamesui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import com.sukisu.nova.ui.util.FormatGuard
import com.sukisu.nova.ui.util.getRootShell
import com.sukisu.nova.ui.util.shellQuote
import com.topjohnwu.superuser.ShellUtils
import com.topjohnwu.superuser.io.SuFile
import com.topjohnwu.superuser.io.SuFileInputStream
import com.topjohnwu.superuser.io.SuFileOutputStream
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class GamesUIActivity : ComponentActivity() {
    private var webView: WebView? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = WebView(this)
        webView = view
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.allowFileAccess = true
        view.settings.allowContentAccess = true
        view.webViewClient = WebViewClient()
        view.addJavascriptInterface(GamesBridge(this, view), "gamesu")
        setContentView(view)
        view.loadUrl("file:///android_asset/gamesui/index.html")
    }

    override fun onDestroy() {
        GamesTerminal.stop()
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    override fun onBackPressed() {
        val wv = webView
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            super.onBackPressed()
        }
    }
}

class GamesBridge(private val activity: GamesUIActivity, private val webView: WebView) {
    private fun sf(path: String): SuFile = SuFile(path).apply { shell = getRootShell() }

    private fun children(dir: SuFile): List<SuFile> =
        runCatching { dir.listFiles()?.map { sf(it.absolutePath) } ?: emptyList() }.getOrDefault(emptyList())

    private fun ok(block: () -> Boolean): Boolean = runCatching(block).getOrDefault(false)

    @JavascriptInterface
    fun roots(): String {
        val arr = JSONArray()
        listOf(
            "内部存储" to "/sdcard",
            "根目录" to "/",
            "data" to "/data",
            "ADB" to "/data/adb",
            "模块" to "/data/adb/modules",
            "系统" to "/system",
            "临时" to "/data/local/tmp"
        ).forEach { arr.put(JSONObject().put("name", it.first).put("path", it.second)) }
        return arr.toString()
    }

    @JavascriptInterface
    fun list(path: String, showHidden: Boolean, sort: String, asc: Boolean): String {
        val arr = JSONArray()
        runCatching {
            val dir = sf(path)
            val entries = children(dir).filter { showHidden || !it.name.startsWith(".") }
            val sorted = when (sort) {
                "size" -> entries.sortedBy { it.length() }
                "time" -> entries.sortedBy { it.lastModified() }
                "type" -> entries.sortedWith(compareBy({ !it.isDirectory }, { it.name.substringAfterLast('.', "").lowercase() }))
                else -> entries.sortedBy { it.name.lowercase() }
            }.let { if (asc) it else it.reversed() }
            sorted.forEach { f ->
                arr.put(JSONObject()
                    .put("name", f.name)
                    .put("path", f.absolutePath)
                    .put("isDir", f.isDirectory)
                    .put("size", runCatching { f.length() }.getOrDefault(0L))
                    .put("mtime", runCatching { f.lastModified() }.getOrDefault(0L))
                    .put("suffix", if (!f.isDirectory) f.name.substringAfterLast('.', "") else ""))
            }
        }
        return arr.toString()
    }

    @JavascriptInterface
    fun stat(path: String): String {
        return runCatching {
            val f = sf(path)
            JSONObject().put("name", f.name).put("path", f.absolutePath)
                .put("isDir", f.isDirectory).put("size", f.length())
                .put("mtime", f.lastModified()).put("exists", f.exists()).toString()
        }.getOrElse { JSONObject().put("error", it.message ?: "stat failed").toString() }
    }

    @JavascriptInterface
    fun mkdir(path: String): Boolean = ok { sf(path).mkdirs() }

    @JavascriptInterface
    fun rename(path: String, newName: String): Boolean = ok {
        if (newName.contains('/') || newName.isEmpty()) false
        else sf(path).renameTo(sf(path.substringBeforeLast('/', "") + "/" + newName))
    }

    @JavascriptInterface
    fun delete(paths: String): String = runCatching {
        val arr = JSONArray(paths)
        var n = 0
        for (i in 0 until arr.length()) {
            if (deleteTree(sf(arr.getString(i)), 0)) n++
        }
        "删除 $n 项"
    }.getOrElse { "删除失败: ${it.message}" }

    private fun deleteTree(f: SuFile, depth: Int): Boolean {
        if (depth > 64) return false
        if (f.isDirectory) children(f).forEach { deleteTree(it, depth + 1) }
        return runCatching { f.delete() }.getOrDefault(false)
    }

    private fun uniqueDest(dir: SuFile, name: String): SuFile {
        var out = SuFile(dir.absolutePath + "/" + name).apply { shell = getRootShell() }
        if (!out.exists()) return out
        val base = if (name.contains('.')) name.substringBeforeLast('.') else name
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (i < 10000) {
            out = SuFile(dir.absolutePath + "/" + base + " ($i)" + ext).apply { shell = getRootShell() }
            if (!out.exists()) return out
            i++
        }
        return out
    }

    private fun copyTree(src: SuFile, dst: SuFile, depth: Int = 0) {
        if (depth > 64) return
        if (src.isDirectory) {
            if (!dst.exists()) dst.mkdirs()
            children(src).forEach { child -> copyTree(child, sf(dst.absolutePath + "/" + child.name), depth + 1) }
        } else {
            SuFile(dst.absolutePath.substringBeforeLast('/', "")).apply { shell = getRootShell() }.mkdirs()
            SuFileInputStream.open(src).use { input -> SuFileOutputStream.open(dst, false).use { output -> input.copyTo(output) } }
        }
    }

    @JavascriptInterface
    fun copy(paths: String, dstDir: String): String = runCatching {
        val arr = JSONArray(paths)
        val dir = sf(dstDir)
        if (!dir.isDirectory) return "目标不是文件夹"
        for (i in 0 until arr.length()) {
            val src = sf(arr.getString(i))
            val dst = uniqueDest(dir, src.name)
            copyTree(src, dst)
        }
        "已复制 ${arr.length()} 项"
    }.getOrElse { "复制失败: ${it.message}" }

    @JavascriptInterface
    fun move(paths: String, dstDir: String): String = runCatching {
        val arr = JSONArray(paths)
        val dir = sf(dstDir)
        if (!dir.isDirectory) return "目标不是文件夹"
        for (i in 0 until arr.length()) {
            val src = sf(arr.getString(i))
            val dst = uniqueDest(dir, src.name)
            val moved = runCatching { src.renameTo(dst) }.getOrDefault(false)
            if (!moved) {
                copyTree(src, dst)
                deleteTree(src, 0)
            }
        }
        "已移动 ${arr.length()} 项"
    }.getOrElse { "移动失败: ${it.message}" }

    @JavascriptInterface
    fun zip(paths: String, outZip: String): String = runCatching {
        val arr = JSONArray(paths)
        val zos = ZipOutputStream(SuFileOutputStream.open(sf(outZip), false))
        zos.use { out ->
            for (i in 0 until arr.length()) {
                val f = sf(arr.getString(i))
                addZip(f, f.name, out, 0)
            }
        }
        "已压缩"
    }.getOrElse { "压缩失败: ${it.message}" }

    private fun addZip(f: SuFile, entryName: String, out: ZipOutputStream, depth: Int) {
        if (depth > 64) return
        if (f.isDirectory) {
            out.putNextEntry(ZipEntry("$entryName/"))
            out.closeEntry()
            children(f).forEach { child -> addZip(child, "$entryName/${child.name}", out, depth + 1) }
        } else {
            out.putNextEntry(ZipEntry(entryName))
            SuFileInputStream.open(f).use { input -> input.copyTo(out) }
            out.closeEntry()
        }
    }

    @JavascriptInterface
    fun unzip(zipPath: String, outDir: String): String = runCatching {
        val dest = sf(outDir)
        if (!dest.exists()) dest.mkdirs()
        val root = dest.absolutePath.trimEnd('/')
        ZipInputStream(SuFileInputStream.open(sf(zipPath))).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                    input.closeEntry(); continue
                }
                val target = SuFile("$root/$name").apply { shell = getRootShell() }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    SuFile(target.absolutePath.substringBeforeLast('/', "")).apply { shell = getRootShell() }.mkdirs()
                    SuFileOutputStream.open(target, false).use { output -> input.copyTo(output) }
                }
                input.closeEntry()
            }
        }
        "已解压"
    }.getOrElse { "解压失败: ${it.message}" }

    @JavascriptInterface
    fun readText(path: String, max: Int = 1024 * 1024): String = runCatching {
        SuFileInputStream.open(sf(path)).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (total < max) {
                val n = input.read(buf, 0, minOf(buf.size, max - total))
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            out.toString("UTF-8")
        }
    }.getOrElse { "读取失败: ${it.message}" }

    @JavascriptInterface
    fun writeText(path: String, text: String): Boolean = ok {
        SuFileOutputStream.open(sf(path), false).use { it.write(text.toByteArray()) }
        true
    }

    @JavascriptInterface
    fun search(root: String, query: String, max: Int = 200): String {
        val arr = JSONArray()
        val q = query.lowercase()
        if (q.isEmpty()) return arr.toString()
        fun walk(dir: SuFile, depth: Int) {
            if (depth > 24 || arr.length() >= max) return
            val sub = children(dir)
            for (f in sub) {
                if (f.name.lowercase().contains(q)) {
                    arr.put(JSONObject().put("name", f.name).put("path", f.absolutePath)
                        .put("isDir", f.isDirectory).put("size", runCatching { f.length() }.getOrDefault(0L)))
                    if (arr.length() >= max) return
                }
                if (f.isDirectory && !f.name.startsWith(".git")) walk(f, depth + 1)
                if (arr.length() >= max) return
            }
        }
        walk(sf(root), 0)
        return arr.toString()
    }

    @JavascriptInterface
    fun open(path: String): String {
        return runCatching {
            val src = sf(path)
            val cacheDir = File(activity.cacheDir, "gamesui_open").apply { mkdirs() }
            val out = File(cacheDir, src.name)
            SuFileInputStream.open(src).use { input -> java.io.FileOutputStream(out).use { output -> input.copyTo(output) } }
            val uri: Uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", out)
            val ext = src.name.substringAfterLast('.', "").lowercase()
            val mime = when (ext) {
                "html", "htm" -> "text/html"
                "mp3" -> "audio/mpeg"
                "mp4" -> "video/mp4"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "pdf" -> "application/pdf"
                "txt", "log", "sh", "json", "xml" -> "text/plain"
                else -> "*/*"
            }
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            activity.runOnUiThread {
                runCatching { activity.startActivity(Intent.createChooser(intent, src.name)) }
                    .onFailure { android.widget.Toast.makeText(activity, "无法打开", android.widget.Toast.LENGTH_SHORT).show() }
            }
            "ok"
        }.getOrElse { "无法打开: ${it.message}" }
    }

    @JavascriptInterface fun termStart(root: Boolean): Boolean = runCatching { GamesTerminal.start(root); true }.getOrDefault(false)
    @JavascriptInterface fun termRead(): String = runCatching { GamesTerminal.read() }.getOrDefault("")
    @JavascriptInterface fun termWrite(s: String): Boolean = runCatching { GamesTerminal.write(s) }.getOrDefault(false)
    @JavascriptInterface fun termStop(): Boolean = runCatching { GamesTerminal.stop(); true }.getOrDefault(false)
}

/** 简易持久 shell；优先用系统中的 script 命令分配 PTY，无则退回普通管道 shell。 */
object GamesTerminal {
    private var proc: Process? = null
    private val buffer = StringBuilder()
    private val lock = Any()

    private fun scriptPath(root: Boolean): String? {
        val fromShell = runCatching {
            if (root) ShellUtils.fastCmd(getRootShell(), "command -v script").trim()
            else ProcessBuilder("/system/bin/sh", "-c", "command -v script").redirectErrorStream(true).start()
                .inputStream.bufferedReader().use { it.readText().trim() }
        }.getOrNull()?.lineSequence()?.firstOrNull { it.startsWith("/") }
        if (!fromShell.isNullOrBlank()) return fromShell
        val candidates = listOf(
            "/data/data/com.termux/files/usr/bin/script",
            "/data/user/0/com.termux/files/usr/bin/script",
            "/system/bin/script",
            "/system/xbin/script"
        )
        return candidates.firstOrNull { runCatching { File(it).exists() }.getOrDefault(false) }
    }

    @Synchronized
    fun start(root: Boolean) {
        stop()
        val sp = scriptPath(root)
        val p = runCatching {
            when {
                root && sp != null -> ProcessBuilder("su", "-c", "exec ${sp.shellQuote()} -q -c sh /dev/null").redirectErrorStream(true).start()
                root -> ProcessBuilder("su").redirectErrorStream(true).start()
                sp != null -> ProcessBuilder(sp, "-q", "-c", "sh", "/dev/null").redirectErrorStream(true).start()
                else -> ProcessBuilder("/system/bin/sh", "-i").redirectErrorStream(true).start()
            }
        }.recoverCatching {
            ProcessBuilder("/system/bin/sh", "-i").redirectErrorStream(true).start()
        }.getOrNull() ?: return
        proc = p
        Thread({
            runCatching {
                p.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(lock) {
                        if (buffer.length > 400_000) buffer.setLength(buffer.length - 200_000)
                        buffer.append(line).append('\n')
                    }
                }
            }
        }, "GamesSU-term-reader").apply { isDaemon = true }.start()
        synchronized(lock) { buffer.setLength(0) }
    }

    fun read(): String = synchronized(lock) {
        val s = buffer.toString(); buffer.setLength(0); s
    }

    fun write(s: String): Boolean {
        if (FormatGuard.isBlocked(s)) {
            synchronized(lock) { buffer.append("[GamesSU] ⛔ 已拦截危险命令\n") }
            return false
        }
        val p = proc ?: return false
        return runCatching {
            p.outputStream.write((s + "\n").toByteArray())
            p.outputStream.flush()
            synchronized(lock) { buffer.append(s).append('\n') }
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun stop() {
        runCatching { proc?.destroy() }
        proc = null
    }
}
