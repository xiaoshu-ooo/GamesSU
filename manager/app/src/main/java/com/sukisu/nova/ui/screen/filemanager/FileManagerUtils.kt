package com.sukisu.nova.ui.screen.filemanager

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.sukisu.nova.ksuApp
import com.sukisu.nova.ui.util.withNewRootShell
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class FileEntry(
    val name: String,
    val isDirectory: Boolean,
    val size: Long?,
    val permissions: String,
    val modified: String,
    val symlink: Boolean = false,
)

data class FileStat(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val permissions: String,
    val owner: String,
    val group: String,
    val modified: String,
    val symlinkTarget: String,
    val elf: Boolean,
)

data class FileReadResult(
    val content: String,
    val size: Long,
    val truncated: Boolean,
    val binary: Boolean,
    val elf: Boolean,
)

data class FileOpResult(val success: Boolean, val output: String = "", val exitCode: Int = 0)

/**
 * GamesSU file-manager backend.
 *
 * Every filesystem operation runs through a root shell when necessary, so the whole
 * filesystem (including /data/data, /data/adb, /system and /proc) is visible and writable.
 * All shell arguments are single-quoted; nothing is interpolated unquoted.
 */
object FileManagerUtils {

    const val MAX_READ_BYTES = 4 * 1024 * 1024L
    private const val MAX_OUTPUT_BYTES = 2 * 1024 * 1024
    private const val SCRIPT_TIMEOUT_SECONDS = 1800L

    private fun q(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun joinPath(parent: String, child: String): String =
        if (parent == "/") "/$child" else "$parent/$child"

    fun parentOf(path: String): String {
        if (path == "/" || path.isEmpty()) return "/"
        val parts = path.split('/').filter { it.isNotEmpty() }
        return if (parts.isEmpty()) "/" else "/" + parts.dropLast(1).joinToString("/")
    }

    fun baseName(path: String): String =
        path.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }

    private fun ext(name: String): String =
        name.substringAfterLast('.', "").lowercase(Locale.US)

    fun isElfFile(file: File): Boolean = runCatching {
        FileInputStream(file).use { input ->
            val magic = ByteArray(4)
            input.read(magic) == 4 &&
                magic[0] == 0x7f.toByte() && magic[1] == 'E'.code.toByte() &&
                magic[2] == 'L'.code.toByte() && magic[3] == 'F'.code.toByte()
        }
    }.getOrDefault(false)

    /** Returns true when the first four bytes are the ELF magic (0x7f 'E' 'L' 'F'). */
    private fun shellIsElf(path: String): Boolean = runCatching {
        withNewRootShell(globalMnt = true) {
            val out = ArrayList<String>()
            newJob().add("head -c4 ${q(path)} 2>/dev/null | od -An -tx1 2>/dev/null | tr -d ' \\n'")
                .to(out, null).exec()
            out.joinToString("").trim().startsWith("7f454c46")
        }
    }.getOrDefault(false)

    fun shellSize(path: String): Long = runCatching {
        withNewRootShell(globalMnt = true) {
            val out = ArrayList<String>()
            newJob().add("stat -c %s ${q(path)} 2>/dev/null").to(out, null).exec().out
            out.firstOrNull()?.trim()?.toLongOrNull() ?: -1L
        }
    }.getOrDefault(-1L)

    fun readMagic(path: String): String = runCatching {
        withNewRootShell(globalMnt = true) {
            val out = ArrayList<String>()
            newJob().add("head -c4 ${q(path)} 2>/dev/null | od -An -tx1 2>/dev/null | tr -d ' \\n'")
                .to(out, null).exec().out.joinToString("").trim()
        }
    }.getOrDefault("")

    // ---------------------------------------------------------------- listing

    private fun fromFile(path: String, showHidden: Boolean): List<FileEntry> = runCatching {
        val dir = File(path)
        if (!dir.isDirectory) return emptyList()
        dir.listFiles()?.map { f ->
            FileEntry(
                name = f.name,
                isDirectory = f.isDirectory,
                size = if (f.isFile) f.length() else null,
                permissions = permissionString(f),
                modified = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(f.lastModified())),
                symlink = f.canonicalPath != f.absolutePath,
            )
        }?.filter { showHidden || !it.name.startsWith(".") }
            ?.sortedWith(compareByDescending<FileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
            ?: emptyList()
    }.getOrDefault(emptyList())

    private fun permissionString(f: File): String = buildString {
        append(if (f.isDirectory) 'd' else '-')
        append(if (f.canRead()) 'r' else '-')
        append(if (f.canWrite()) 'w' else '-')
        append(if (f.canExecute()) 'x' else '-')
        append("---")
    }

    private fun parseLsLine(line: String): FileEntry? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("total")) return null
        val fields = trimmed.split(Regex("\\s+"))
        if (fields.size < 8) return null
        val perms = fields[0]
        // Skip lines that are not ls -l entries (e.g. "ls: ...").
        if (perms.length < 10 || perms[0] !in "-dlcbsp") return null
        val isDir = perms.startsWith("d") || perms.startsWith("l")
        val sticky = perms.startsWith("l")
        val size = fields.getOrNull(4)?.toLongOrNull()
        val modified = fields.getOrNull(5) + " " + fields.getOrNull(6) + " " + fields.getOrNull(7)
        var name = if (fields.size > 8) fields.subList(8, fields.size).joinToString(" ") else fields.last()
        if ((name.startsWith("\"") && name.endsWith("\"")) || (name.startsWith("'") && name.endsWith("'"))) {
            name = name.substring(1, name.length - 1)
        }
        if (name == "." || name == "..") return null
        if (sticky && name.contains(" -> ")) name = name.substringBefore(" -> ")
        return FileEntry(name, isDir, size, perms, modified, symlink = sticky)
    }

    fun list(path: String, showHidden: Boolean = true): List<FileEntry> {
        val base = path.ifBlank { "/" }
        // App-readable directories (e.g. /sdcard) answer instantly without root.
        val direct = fromFile(base, true)
        val entries = if (direct.isNotEmpty() || !File(base).exists()) {
            if (direct.isNotEmpty()) direct else fromShell(base)
        } else fromShell(base)
        return entries.filter { showHidden || !it.name.startsWith(".") }
    }

    private fun fromShell(path: String): List<FileEntry> = runCatching {
        withNewRootShell(globalMnt = true) {
            val out = ArrayList<String>()
            val err = ArrayList<String>()
            newJob().add("ls -la ${q(path)} 2>&1").to(out, err).exec()
            out.mapNotNull { parseLsLine(it) }
        }
    }.getOrDefault(emptyList())

    fun stat(path: String): FileStat? = runCatching {
        withNewRootShell(globalMnt = true) {
            val out = ArrayList<String>()
            val cmd = "stat -c '%A|%a|%U|%G|%s|%y|%N' ${q(path)} 2>/dev/null"
            newJob().add(cmd).to(out, null).exec()
            val line = out.joinToString("\n").trim().lines().firstOrNull() ?: return@withNewRootShell null
            if (line.isBlank()) return@withNewRootShell null
            val p = line.split('|', limit = 7)
            if (p.size < 7) return@withNewRootShell null
            val perms = p[0]
            val nField = p[6]
            val name = nField.substringBefore(" -> ").trimStart().let {
                if (it.startsWith("'") && it.endsWith("'")) it.substring(1, it.length - 1) else it
            }
            val link = if (nField.contains(" -> ")) nField.substringAfter(" -> ").trim().trim('\'') else ""
            FileStat(
                path = path,
                name = name.substringAfterLast('/'),
                isDirectory = perms.startsWith("d"),
                size = p[4].toLongOrNull() ?: 0L,
                permissions = perms + " (" + p[1] + ")",
                owner = p[2],
                group = p[3],
                modified = p[5],
                symlinkTarget = link,
                elf = false,
            )
        }
    }.getOrNull()

    // ---------------------------------------------------------------- read/write

    fun readText(path: String): FileReadResult = runCatching {
        withNewRootShell(globalMnt = true) {
            val size = shellSize(path)
            val magic = readMagic(path)
            val elf = magic.startsWith("7f454c46")
            // Binary detection from a 512 byte probe; ELF scripts are handled by execution,
            // not by the text editor (shell.mtsx does the same).
            val probeOut = ArrayList<String>()
            newJob().add("head -c512 ${q(path)} 2>/dev/null | base64 2>/dev/null | tr -d '\\n'")
                .to(probeOut, null).exec()
            val probe = runCatching { Base64.decode(probeOut.joinToString("").trim(), Base64.DEFAULT) }
                .getOrDefault(ByteArray(0))
            val binary = elf || probe.any { it == 0.toByte() }
            val encoded = ArrayList<String>()
            newJob()
                .add("head -c $MAX_READ_BYTES ${q(path)} 2>/dev/null | base64 2>/dev/null | tr -d '\\n'")
                .to(encoded, null).exec()
            val bytes = runCatching {
                Base64.decode(encoded.joinToString("").trim(), Base64.DEFAULT)
            }.getOrDefault(ByteArray(0))
            FileReadResult(
                content = if (binary) "" else String(bytes, StandardCharsets.UTF_8),
                size = size,
                truncated = size > MAX_READ_BYTES,
                binary = binary,
                elf = elf,
            )
        }
    }.getOrElse { FileReadResult("", -1L, false, false, false) }

    fun writeText(path: String, content: String): Boolean = runCatching {
        val b64 = Base64.encodeToString(content.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        withNewRootShell(globalMnt = true) {
            newJob().add("printf '%s' ${q(b64)} | base64 -d > ${q(path)} 2>/dev/null").exec().isSuccess
        }
    }.getOrDefault(false)

    // ---------------------------------------------------------------- operations

    fun mkdir(path: String): Boolean = runCatching {
        withNewRootShell(globalMnt = true) {
            newJob().add("mkdir -p ${q(path)} 2>/dev/null").exec().isSuccess
        }
    }.getOrDefault(false)

    fun createFile(path: String): Boolean = runCatching {
        withNewRootShell(globalMnt = true) {
            newJob().add(": > ${q(path)} 2>/dev/null").exec().isSuccess
        }
    }.getOrDefault(false)

    fun delete(paths: List<String>): Boolean = runCatching {
        if (paths.isEmpty()) return@runCatching false
        withNewRootShell(globalMnt = true) {
            var ok = true
            // One job: delete each path, report any failure without aborting the rest.
            val script = paths.joinToString("\n") { p ->
                "rm -rf -- ${q(p)} 2>/dev/null || echo FAILED;"
            }
            val out = ArrayList<String>()
            newJob().add(script).to(out, null).exec()
            ok = out.none { it.trim() == "FAILED" }
            ok
        }
    }.getOrDefault(false)

    fun rename(path: String, newName: String): Boolean = runCatching {
        if (newName.isBlank() || newName.contains('/')) return@runCatching false
        val target = joinPath(parentOf(path), newName)
        withNewRootShell(globalMnt = true) {
            newJob().add("mv -- ${q(path)} ${q(target)} 2>/dev/null").exec().isSuccess
        }
    }.getOrDefault(false)

    fun copy(paths: List<String>, destDir: String, move: Boolean): Boolean = runCatching {
        if (paths.isEmpty()) return@runCatching false
        withNewRootShell(globalMnt = true) {
            val script = buildString {
                append("mkdir -p ").append(q(destDir)).append(" 2>/dev/null\n")
                paths.forEach { p ->
                    val base = baseName(p)
                    val dest = joinPath(destDir, base)
                    if (p == dest || dest.startsWith(p.trimEnd('/') + "/")) return@forEach
                    val cmd = if (move) "mv" else "cp -a"
                    append(cmd).append(" -- ").append(q(p)).append(' ').append(q(dest))
                        .append(" 2>/dev/null || echo FAILED\n")
                }
            }
            val out = ArrayList<String>()
            newJob().add(script).to(out, null).exec()
            out.none { it.trim() == "FAILED" }
        }
    }.getOrDefault(false)

    fun linkTarget(path: String): String = runCatching {
        withNewRootShell(globalMnt = true) {
            val out = ArrayList<String>()
            newJob().add("readlink -f ${q(path)} 2>/dev/null").to(out, null).exec().out
            out.firstOrNull()?.trim().orEmpty()
        }
    }.getOrDefault("")

    // ---------------------------------------------------------------- archives

    private fun stageDir(name: String): File =
        File(ksuApp.cacheDir, "fm_stage_${name}_${System.currentTimeMillis()}").apply { mkdirs() }

    /**
     * Zip selected files/directories into [dest].
     *
     * App-readable paths are streamed directly. Root-only paths are copied by the root shell into
     * an app cache staging directory first, so the archive never needs the app UID to read /data.
     */
    fun zip(paths: List<String>, dest: String): Boolean = runCatching {
        if (paths.isEmpty()) return@runCatching false
        val stage = stageDir("zip")
        val staged = ArrayList<Pair<String, File>>() // archive name -> file
        paths.forEach { p ->
            val f = File(p)
            val name = baseName(p)
            if (f.canRead()) {
                staged.add(name to f)
            } else {
                val target = File(stage, name)
                withNewRootShell(globalMnt = true) {
                    newJob().add("cp -a -- ${q(p)} ${q(target.absolutePath)} 2>/dev/null && chmod -R u+rwX,go+rX ${q(target.absolutePath)} 2>/dev/null").exec()
                }
                if (target.exists()) staged.add(name to target)
            }
        }
        if (staged.isEmpty()) return@runCatching false
        val outFile = File(stage, "result.zip")
        ZipOutputStream(FileOutputStream(outFile)).use { zos ->
            staged.forEach { (name, file) -> addZipEntry(zos, name, file) }
        }
        withNewRootShell(globalMnt = true) {
            newJob().add("cp -f ${q(outFile.absolutePath)} ${q(dest)} 2>/dev/null && chmod 644 ${q(dest)} 2>/dev/null").exec().isSuccess
        }
    }.getOrDefault(false)

    private fun addZipEntry(zos: ZipOutputStream, name: String, file: File) {
        if (file.isDirectory) {
            zos.putNextEntry(ZipEntry(name.trimEnd('/') + "/"))
            zos.closeEntry()
            file.listFiles()?.forEach { child -> addZipEntry(zos, "$name/${child.name}", child) }
        } else {
            zos.putNextEntry(ZipEntry(name))
            FileInputStream(file).use { it.copyTo(zos) }
            zos.closeEntry()
        }
    }

    fun unzip(zipPath: String, destDir: String): Boolean = runCatching {
        val stage = stageDir("unzip")
        val zipFile = File(stage, "input.zip")
        withNewRootShell(globalMnt = true) {
            newJob().add("cp -f ${q(zipPath)} ${q(zipFile.absolutePath)} 2>/dev/null && chmod 644 ${q(zipFile.absolutePath)} 2>/dev/null").exec()
        }
        if (!zipFile.isFile) return@runCatching false
        val root = stage.canonicalFile
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val out = File(root, entry.name)
                // Zip-slip guard.
                if (!out.canonicalPath.startsWith(root.canonicalPath + File.separator) &&
                    out.canonicalPath != root.canonicalPath
                ) {
                    zis.closeEntry()
                    continue
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { zis.copyTo(it) }
                }
                zis.closeEntry()
            }
        }
        // Copy staged contents into the requested destination with root.
        val dest = destDir.ifBlank { "/" }
        withNewRootShell(globalMnt = true) {
            val script = "mkdir -p ${q(dest)} 2>/dev/null && " +
                "cp -a ${q(stage.absolutePath)}/. ${q(dest)}/ 2>/dev/null"
            newJob().add(script).exec().isSuccess
        }
    }.getOrDefault(false)

    // ---------------------------------------------------------------- execution

    @Volatile private var cachedBash: String? = null

    private fun resolveBash(): String {
        cachedBash?.let { return it }
        val b = runCatching {
            withNewRootShell(true) {
                val out = ArrayList<String>()
                newJob().add(
                    "for b in /data/data/com.termux/files/usr/bin/bash /data/user/0/com.termux/files/usr/bin/bash " +
                        "/system/bin/bash /system/xbin/bash; do [ -x \"\$b\" ] && echo \"\$b\" && break; done; " +
                        "command -v bash 2>/dev/null"
                ).to(out, null).exec()
                out.firstOrNull { it.isNotBlank() }?.trim()
            }
        }.getOrNull()?.takeIf { !it.isNullOrBlank() } ?: "sh"
        cachedBash = b
        return b
    }

    /**
     * Execute a file.
     *
     * The script is never parsed or syntax-highlighted before execution. ELF files (including
     * ELF files named `.sh`) are executed directly; shell scripts are passed to bash/sh.
     */
    fun execute(path: String, useRoot: Boolean = true, input: String = ""): Result<FileOpResult> = runCatching {
        require(path.startsWith('/')) { "路径必须是绝对路径" }
        val file = File(path).absoluteFile
        if (useRoot) {
            withNewRootShell(globalMnt = true) {
                if (!isRoot) return@withNewRootShell FileOpResult(false, "Root Shell 不可用或未授权", 126)
                val script = q(file.absolutePath)
                val bash = q(resolveBash())
                val inp = q(input)
                val cmd = """
                    set +e
                    SCRIPT=$script
                    GS_INPUT=@@INPUT@@
                    [ -f "${'$'}SCRIPT" ] || { echo '[GamesSU] 文件不存在'; exit 127; }
                    # script must be executable; do not parse binary/ELF as shell text
                    chmod 755 "${'$'}SCRIPT" 2>/dev/null || echo '[GamesSU] 无法 chmod（只读文件系统？）' >&2
                    MAGIC=$(head -c4 "${'$'}SCRIPT" 2>/dev/null | od -An -tx1 | tr -d ' \n')
                    if [ "${'$'}MAGIC" = "7f454c46" ]; then
                      RUN=("${'$'}SCRIPT")
                    else
                      RUN=($bash "${'$'}SCRIPT")
                    fi
                    if command -v setsid >/dev/null 2>&1; then
                      if [ -n "${'$'}GS_INPUT" ]; then
                        printf '%s\n' "${'$'}GS_INPUT" | setsid "${'$'}{RUN[@]}" 2>&1
                      else
                        setsid "${'$'}{RUN[@]}" </dev/null 2>&1
                      fi
                    else
                      if [ -n "${'$'}GS_INPUT" ]; then
                        printf '%s\n' "${'$'}GS_INPUT" | "${'$'}{RUN[@]}" 2>&1
                      else
                        "${'$'}{RUN[@]}" </dev/null 2>&1
                      fi
                    fi
                    exit ${'$'}?
                """.replace("@@INPUT@@", inp).trimIndent()
                val out = ArrayList<String>()
                val err = ArrayList<String>()
                val result = newJob().add(cmd).to(out, err).exec()
                FileOpResult(
                    success = result.isSuccess,
                    output = (out + err).joinToString("\n").ifBlank { "(无输出)" },
                    exitCode = result.code,
                )
            }
        } else {
            require(file.isFile && file.canRead()) { "普通权限无法读取该文件，请使用 Root 执行" }
            val bash = resolveBash()
            val mag = readMagic(path)
            if (mag.startsWith("7f454c46")) runCatching { file.setExecutable(true) }
            val target = if (mag.startsWith("7f454c46")) file.absolutePath else bash
            val args = if (mag.startsWith("7f454c46")) arrayOf(file.absolutePath)
                       else arrayOf(bash, file.absolutePath)
            val process = ProcessBuilder(*args)
                .directory(file.parentFile ?: File("/"))
                .redirectErrorStream(true)
                .start()
            val out = ByteArrayOutputStream()
            val reader = Thread {
                runCatching { process.inputStream.use { it.copyTo(out) } }
            }.apply { isDaemon = true; start() }
            if (input.isNotEmpty()) process.outputStream.write((input + "\n").toByteArray()) else process.outputStream.close()
            val done = process.waitFor(SCRIPT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!done) {
                process.destroyForcibly()
                process.waitFor(3, TimeUnit.SECONDS)
            }
            reader.join(3000)
            FileOpResult(
                success = done && process.exitValue() == 0,
                output = String(out.toByteArray(), StandardCharsets.UTF_8).ifBlank {
                    if (done) "(无输出)" else "执行超时，已终止"
                },
                exitCode = if (done) process.exitValue() else 124,
            )
        }
    }

    fun runCommand(command: String, useRoot: Boolean): FileOpResult = runCatching {
        if (useRoot) {
            withNewRootShell(globalMnt = true) {
                val out = ArrayList<String>()
                val err = ArrayList<String>()
                val result = newJob().add(command).to(out, err).exec()
                FileOpResult(result.isSuccess, (out + err).joinToString("\n").ifBlank { "(无输出)" }, result.code)
            }
        } else {
            val p = ProcessBuilder("/system/bin/sh", "-c", command).redirectErrorStream(true).start()
            val bytes = ByteArrayOutputStream()
            val reader = Thread { runCatching { p.inputStream.use { it.copyTo(bytes) } } }.apply {
                isDaemon = true
                start()
            }
            p.outputStream.close()
            val done = p.waitFor(SCRIPT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            if (!done) p.destroyForcibly()
            reader.join(2000)
            FileOpResult(done && p.exitValue() == 0, String(bytes.toByteArray(), StandardCharsets.UTF_8), if (done) p.exitValue() else 124)
        }
    }.getOrElse { FileOpResult(false, "执行异常: ${it.message}", 1) }

    // ---------------------------------------------------------------- open / share

    fun openWith(path: String): Boolean = runCatching {
        val file = File(path)
        if (!file.canRead()) {
            // Root-only file: copy to cache so the receiving app can read it.
            val cache = File(ksuApp.cacheDir, "open_${baseName(path)}")
            withNewRootShell(globalMnt = true) {
                newJob().add("cp -f ${q(path)} ${q(cache.absolutePath)} 2>/dev/null && chmod 644 ${q(cache.absolutePath)} 2>/dev/null").exec()
            }
            return@runCatching openUri(cache)
        }
        openUri(file)
    }.getOrDefault(false)

    private fun openUri(file: File): Boolean {
        val uri: Uri = FileProvider.getUriForFile(ksuApp, ksuApp.packageName + ".fileprovider", file)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(file.name)) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ksuApp.startActivity(intent)
        return true
    }

    fun shareFile(path: String): Boolean = runCatching {
        val cache = File(ksuApp.cacheDir, "share_${baseName(path)}")
        val source = File(path)
        if (source.canRead() && source.isFile) {
            source.copyTo(cache, overwrite = true)
        } else {
            withNewRootShell(globalMnt = true) {
                newJob().add("cp -f ${q(path)} ${q(cache.absolutePath)} 2>/dev/null && chmod 644 ${q(cache.absolutePath)} 2>/dev/null").exec()
            }
        }
        val uri = FileProvider.getUriForFile(ksuApp, ksuApp.packageName + ".fileprovider", cache)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext(path)) ?: "*/*"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ksuApp.startActivity(Intent.createChooser(intent, "分享").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    // ---------------------------------------------------------------- search / misc

    fun search(root: String, query: String, showHidden: Boolean, limit: Int = 300): List<String> = runCatching {
        if (query.isBlank()) return emptyList()
        val max = limit.coerceIn(1, 1000)
        withNewRootShell(globalMnt = true) {
            val out = ArrayList<String>()
            val qq = query.replace("'", "").replace("\"", "")
            val hidden = if (showHidden) "" else " -not -path '*/.*'"
            val cmd = "find ${q(root)} -maxdepth 8 -iname ${q("*$qq*")}$hidden 2>/dev/null | head -n $max"
            newJob().add(cmd).to(out, null).exec().out
        }
    }.getOrDefault(emptyList())

    fun duSize(path: String): String = runCatching {
        withNewRootShell(globalMnt = true) {
            val out = ArrayList<String>()
            newJob().add("du -sh ${q(path)} 2>/dev/null | cut -f1").to(out, null).exec().out
            out.firstOrNull()?.trim().orEmpty()
        }
    }.getOrDefault("")

    fun installZip(path: String): Boolean = runCatching {
        withNewRootShell(true) { newJob().add("ksud module install ${q(path)} 2>&1").exec().isSuccess }
    }.getOrDefault(false)

    fun setPermissions(path: String, mode: String): Boolean = runCatching {
        if (!Regex("^[0-7]{3,4}$").matches(mode)) return@runCatching false
        withNewRootShell(true) { newJob().add("chmod $mode ${q(path)} 2>/dev/null").exec().isSuccess }
    }.getOrDefault(false)
}
