package bin.mt2.plus.utils

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.topjohnwu.superuser.io.SuFile
import com.topjohnwu.superuser.io.SuFileInputStream
import com.topjohnwu.superuser.io.SuFileOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object FileOps {
    private fun children(dir: SuFile): List<SuFile> = runCatching {
        dir.listFiles()?.map { Mt2Root.file(it.absolutePath) } ?: emptyList()
    }.getOrDefault(emptyList())

    fun deleteTree(path: File, depth: Int = 0): Boolean {
        if (depth > 64) return false
        val f = Mt2Root.file(path.absolutePath)
        if (f.isDirectory) children(f).forEach { deleteTree(it, depth + 1) }
        return runCatching { f.delete() }.getOrDefault(false)
    }

    fun rename(file: File, newName: String): Boolean = runCatching {
        if (newName.isBlank() || newName.contains('/')) return@runCatching false
        val parent = file.absolutePath.substringBeforeLast('/', "")
        Mt2Root.file(file.absolutePath).renameTo(Mt2Root.file("$parent/$newName"))
    }.getOrDefault(false)

    fun mkdir(parent: String, name: String): Boolean = runCatching {
        Mt2Root.file("${parent.trimEnd('/')}/$name").mkdirs()
    }.getOrDefault(false)

    fun createFile(parent: String, name: String): Boolean = runCatching {
        val f = Mt2Root.file("${parent.trimEnd('/')}/$name")
        if (!f.exists()) SuFileOutputStream.open(f, false).use { it.write(ByteArray(0)) }
        true
    }.getOrDefault(false)

    private fun uniqueDest(dir: SuFile, name: String): SuFile {
        var out = Mt2Root.file("${dir.absolutePath.trimEnd('/')}/$name")
        if (!out.exists()) return out
        val base = if (name.contains('.')) name.substringBeforeLast('.') else name
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 1
        while (i < 10000) {
            out = Mt2Root.file("${dir.absolutePath.trimEnd('/')}/$base ($i)$ext")
            if (!out.exists()) return out
            i++
        }
        return out
    }

    private fun copyTree(src: SuFile, dst: SuFile, depth: Int = 0) {
        if (depth > 64) return
        if (src.isDirectory) {
            if (!dst.exists()) dst.mkdirs()
            children(src).forEach { c ->
                copyTree(c, Mt2Root.file("${dst.absolutePath.trimEnd('/')}/${c.name}"), depth + 1)
            }
        } else {
            Mt2Root.file(dst.absolutePath.substringBeforeLast('/', "")).mkdirs()
            SuFileInputStream.open(src).use { input ->
                SuFileOutputStream.open(dst, false).use { output -> input.copyTo(output) }
            }
        }
    }

    fun copy(paths: List<File>, dstDir: File): Boolean = runCatching {
        val dir = Mt2Root.file(dstDir.absolutePath)
        if (!dir.isDirectory) return@runCatching false
        paths.forEach { p ->
            val src = Mt2Root.file(p.absolutePath)
            copyTree(src, uniqueDest(dir, src.name))
        }
        true
    }.getOrDefault(false)

    fun move(paths: List<File>, dstDir: File): Boolean = runCatching {
        val dir = Mt2Root.file(dstDir.absolutePath)
        if (!dir.isDirectory) return@runCatching false
        paths.forEach { p ->
            val src = Mt2Root.file(p.absolutePath)
            val dst = uniqueDest(dir, src.name)
            if (!runCatching { src.renameTo(dst) }.getOrDefault(false)) {
                copyTree(src, dst); deleteTree(p)
            }
        }
        true
    }.getOrDefault(false)

    private fun addZip(f: SuFile, entry: String, out: ZipOutputStream, depth: Int) {
        if (depth > 64) return
        if (f.isDirectory) {
            out.putNextEntry(ZipEntry("$entry/"))
            out.closeEntry()
            children(f).forEach { addZip(it, "$entry/${it.name}", out, depth + 1) }
        } else {
            out.putNextEntry(ZipEntry(entry))
            SuFileInputStream.open(f).use { it.copyTo(out) }
            out.closeEntry()
        }
    }

    fun zip(paths: List<File>, outFile: File): Boolean = runCatching {
        ZipOutputStream(SuFileOutputStream.open(Mt2Root.file(outFile.absolutePath), false)).use { out ->
            paths.forEach { p ->
                val f = Mt2Root.file(p.absolutePath)
                addZip(f, f.name, out, 0)
            }
        }
        true
    }.getOrDefault(false)

    fun unzip(zip: File, destDir: File): Boolean = runCatching {
        val dest = Mt2Root.file(destDir.absolutePath)
        if (!dest.exists()) dest.mkdirs()
        val root = dest.absolutePath.trimEnd('/')
        ZipInputStream(SuFileInputStream.open(Mt2Root.file(zip.absolutePath))).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                    input.closeEntry(); continue
                }
                val target = Mt2Root.file("$root/$name")
                if (entry.isDirectory) target.mkdirs()
                else {
                    Mt2Root.file(target.absolutePath.substringBeforeLast('/', "")).mkdirs()
                    SuFileOutputStream.open(target, false).use { output -> input.copyTo(output) }
                }
                input.closeEntry()
            }
        }
        true
    }.getOrDefault(false)

    fun permissions(file: File): String {
        val q = "'" + file.absolutePath.replace("'", "'\\''") + "'"
        return Mt2Root.run("stat -c '%A %a %U %G' $q 2>/dev/null").trim().ifBlank { Mt2Root.run("ls -ld $q 2>/dev/null").trim() }
    }

    fun chmod(file: File, mode: String): Boolean {
        if (!mode.matches(Regex("^[0-7]{3,4}$"))) return false
        val q = "'" + file.absolutePath.replace("'", "'\\''") + "'"
        return Mt2Root.run("chmod $mode $q && echo ok").contains("ok")
    }

    fun isElf(file: File): Boolean = runCatching {
        SuFileInputStream.open(Mt2Root.file(file.absolutePath)).use { input ->
            val b = ByteArray(4); input.read(b)
            b[0] == 0x7f.toByte() && b[1] == 'E'.code.toByte() && b[2] == 'L'.code.toByte() && b[3] == 'F'.code.toByte()
        }
    }.getOrDefault(false)

    fun execute(context: Context, file: File, useRoot: Boolean, input: String): String {
        val quote = { s: String -> "'" + s.replace("'", "'\\''") + "'" }
        val path = quote(file.absolutePath)
        val elf = isElf(file)
        val bash = Mt2Root.run("command -v bash 2>/dev/null").trim()
        val runner = if (elf) path else if (bash.startsWith("/")) "${quote(bash)} $path" else "sh $path"
        val cmd = if (input.isNotEmpty()) "printf '%s\\n' ${quote(input)} | $runner 2>&1" else "$runner </dev/null 2>&1"
        return runCatching {
            if (useRoot) {
                val out = ArrayList<String>(); val err = ArrayList<String>()
                Mt2Root.shell().newJob().add(cmd).to(out, err).exec()
                (out + err).joinToString("\n").ifBlank { "(无输出)" }
            } else {
                ProcessBuilder("/system/bin/sh", "-c", cmd).redirectErrorStream(true).start()
                    .inputStream.bufferedReader().use { it.readText() }.ifBlank { "(无输出)" }
            }
        }.getOrElse { "[GamesSU] 执行异常: ${it.message}" }
    }

    fun search(rootDir: File, query: String, max: Int = 200): List<File> {
        val q = query.lowercase()
        val out = ArrayList<File>()
        if (q.isEmpty()) return out
        fun walk(dir: SuFile, depth: Int) {
            if (depth > 20 || out.size >= max) return
            children(dir).forEach { f ->
                if (f.name.lowercase().contains(q)) out.add(f)
                if (out.size < max && f.isDirectory && !f.name.startsWith(".git")) walk(f, depth + 1)
            }
        }
        walk(Mt2Root.file(rootDir.absolutePath), 0)
        return out
    }

    private fun copyToCache(context: Context, src: File): File {
        val dir = File(context.cacheDir, "mt2_share").apply { mkdirs() }
        val out = File(dir, src.name)
        SuFileInputStream.open(Mt2Root.file(src.absolutePath)).use { input ->
            FileOutputStream(out).use { output -> input.copyTo(output) }
        }
        return out
    }

    fun openWith(context: Context, file: File): Boolean = runCatching {
        val out = copyToCache(context, file)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
        val ext = file.name.substringAfterLast('.', "").lowercase()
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
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(Intent.createChooser(intent, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.onFailure {
        android.widget.Toast.makeText(context, "无法打开", android.widget.Toast.LENGTH_SHORT).show()
    }.getOrDefault(false)

    fun share(context: Context, file: File): Boolean = runCatching {
        val out = copyToCache(context, file)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
        val intent = Intent(Intent.ACTION_SEND).setType("*/*").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(Intent.createChooser(intent, file.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
}
