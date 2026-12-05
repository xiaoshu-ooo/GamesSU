package io.milksu.manager.ui.screen.filemanager

import io.milksu.manager.ui.util.withNewRootShell
import android.util.Base64
import android.system.Os
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class FileEntry(
    val name: String,
    val isDirectory: Boolean,
    val size: Long?,
    val permissions: String,
    val modified: String,
)

data class FileOpResult(val success: Boolean, val output: String = "", val exitCode: Int = 0)

/**
 * MT-style file manager backend. Every operation runs through a root shell so the whole
 * filesystem (including `/data/adb`, `/system`, `/proc`) is visible and writable.
 */
object FileManagerUtils {

    private const val MAX_READ_BYTES = 4 * 1024 * 1024L

    suspend fun list(path: String): Result<List<FileEntry>> = withContext(Dispatchers.IO) {
        // Direct file access first: / and /sdcard list fine without root.
        val byFile = fileFallback(path)
        if (byFile.isNotEmpty()) return@withContext Result.success(sortEntries(byFile))
        val fromShell = runCatching {
            withNewRootShell(globalMnt = true) {
                val cmd = "ls -la " + quote(path)
                val out = newJob().add(cmd).to(ArrayList(), ArrayList()).exec().out
                out.mapNotNull { line -> parseLine(line) }
            }
        }.getOrNull()
        Result.success(sortEntries(fromShell ?: emptyList()))
    }

    private fun sortEntries(list: List<FileEntry>): List<FileEntry> =
        list.sortedWith(compareByDescending<FileEntry> { it.isDirectory }.thenBy { it.name.lowercase() })

    private fun fileFallback(path: String): List<FileEntry> = runCatching {
        File(path).listFiles()?.map { f ->
            FileEntry(
                name = f.name,
                isDirectory = f.isDirectory,
                size = if (f.isFile) f.length() else null,
                permissions = if (f.canRead()) "r" else "-",
                modified = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
                    .format(java.util.Date(f.lastModified())),
            )
        }?.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
    }.getOrDefault(emptyList())

    suspend fun read(path: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            withNewRootShell(globalMnt = true) {
                val cmd = "if [ -f " + quote(path) + " ]; then head -c $MAX_READ_BYTES " + quote(path) +
                    "; else echo '__IS_DIR__'; fi"
                newJob().add(cmd).to(ArrayList(), ArrayList()).exec().out.joinToString("\n")
            }
        }
    }

    suspend fun write(path: String, content: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            val b64 = Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            withNewRootShell(globalMnt = true) {
                val cmd = "echo " + quote(b64) + " | base64 -d > " + quote(path)
                newJob().add(cmd).exec().isSuccess
            }
        }
    }

    /**
     * Run shell scripts with Bash (not Android's limited /system/bin/sh).
     * Root mode sets the requested 0777 permission before starting the script.
     */
    @Volatile private var cachedBash: String? = null

    private fun resolveBash(): String {
        cachedBash?.let { return it }
        val b = runCatching {
            withNewRootShell(true) {
                val out = ArrayList<String>()
                newJob().add("command -v bash 2>/dev/null || { for c in /data/data/com.termux/files/usr/bin/bash /data/user/0/com.termux/files/usr/bin/bash /system/bin/bash /system/xbin/bash; do [ -x \"${'$'}c\" ] && echo \"${'$'}c\" && break; done; }").to(out, ArrayList()).exec()
                out.firstOrNull()?.trim()
            }
        }.getOrNull()?.takeIf { !it.isNullOrBlank() } ?: "sh"
        cachedBash = b
        return b
    }

    suspend fun execute(path: String, useRoot: Boolean = true, input: String = ""): Result<FileOpResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(path.startsWith('/')) { "脚本路径必须是绝对路径" }
                val requestedFile = File(path).absoluteFile
                // Root-only directories cannot be stat'ed by the app UID; validate those in su.
                val file = if (useRoot) requestedFile else requestedFile.canonicalFile

                if (useRoot) {
                    withNewRootShell(globalMnt = true) {
                        if (!isRoot) {
                            return@withNewRootShell FileOpResult(
                                success = false,
                                output = "Root Shell 不可用或未授权，请授予 GamesSU Root 权限后重试。",
                                exitCode = 126,
                            )
                        }
                        val script = quote(file.absolutePath)
                        val parent = quote(file.parentFile?.absolutePath ?: "/")
                        val command = """
                            set +e
                            SCRIPT=$script
                            GS_INPUT=${quote(input)}
                            SCRIPT_DIR=$parent
                            [ -f "${'$'}SCRIPT" ] || { echo '[GamesSU] 脚本不存在'; exit 127; }
                            chmod 777 "${'$'}SCRIPT" || { echo '[GamesSU] chmod 777 失败：请检查文件系统是否只读'; exit 126; }
                            TERMUX_PREFIX=/data/data/com.termux/files/usr
                            if [ -d "${'$'}TERMUX_PREFIX/bin" ]; then
                              export PREFIX="${'$'}TERMUX_PREFIX"
                              export HOME=/data/data/com.termux/files/home
                              export TMPDIR="${'$'}TERMUX_PREFIX/tmp"
                              export PATH="${'$'}TERMUX_PREFIX/bin:${'$'}PATH"
                              export LD_LIBRARY_PATH="${'$'}TERMUX_PREFIX/lib${'$'}{LD_LIBRARY_PATH:+:${'$'}LD_LIBRARY_PATH}"
                            fi
                            BASH_BIN=${quote(resolveBash())}
                            [ -n "${'$'}BASH_BIN" ] || { echo '[GamesSU] 未找到 Bash：不能使用 sh 执行该脚本'; exit 127; }
                            cd /data/data/com.termux/files/home 2>/dev/null || cd "${'$'}SCRIPT_DIR" || { exit 126; }
                            if head -c4 "${'$'}SCRIPT" 2>/dev/null | od -An -tx1 | tr -d ' \n' | grep -q '7f454c46'; then
                              RUN_TARGET=("${'$'}SCRIPT")
                            else
                              RUN_TARGET=("${'$'}BASH_BIN" "${'$'}SCRIPT")
                            fi
                            if [ -n "${'$'}GS_INPUT" ]; then
                              printf '%s\n' "${'$'}GS_INPUT" | setsid "${'$'}{RUN_TARGET[@]}" 2>&1
                            else
                              setsid "${'$'}{RUN_TARGET[@]}" </dev/null 2>&1
                            fi
                            exit ${'$'}?
                        """.trimIndent()
                        val out = ArrayList<String>()
                        val err = ArrayList<String>()
                        val result = newJob().add(command).to(out, err).exec()
                        FileOpResult(
                            success = result.isSuccess,
                            output = (out + err).joinToString("\n").ifBlank { "(无输出)" },
                            exitCode = result.code,
                        )
                    }
                } else {
                    require(file.isFile && file.canRead()) {
                        "普通权限无法读取该文件。/data/adb 下的脚本通常必须选择 Root 执行。"
                    }
                    val bash = findBashExecutable()
                        ?: error("普通权限环境未找到 Bash，不能用 sh 代替执行含 Bash 语法的脚本。请安装 Bash，或选择 Root 执行。")
                    val chmodWarning = runCatching {
                        Os.chmod(file.absolutePath, 0x1FF)
                        ""
                    }.getOrElse {
                        "[提示] 普通权限无法将脚本改为 777：${it.message ?: "权限不足"}\n"
                    }
                    val process = ProcessBuilder(bash.absolutePath, file.name)
                        .directory(file.parentFile ?: File("/"))
                        .redirectErrorStream(true)
                        .start()
                    val captured = ByteArrayOutputStream()
                    var truncated = false
                    val reader = Thread({
                        process.inputStream.use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                val remaining = (MAX_OUTPUT_BYTES - captured.size()).coerceAtLeast(0)
                                if (remaining > 0) captured.write(buffer, 0, minOf(count, remaining))
                                if (count > remaining) truncated = true
                            }
                        }
                    }, "GamesSU-file-script-output").apply {
                        isDaemon = true
                        start()
                    }
                    process.outputStream.close()
                    val completed = process.waitFor(SCRIPT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                    if (!completed) {
                        process.destroyForcibly()
                        process.waitFor(3, TimeUnit.SECONDS)
                    }
                    reader.join(3_000)
                    val output = chmodWarning + String(captured.toByteArray(), Charsets.UTF_8) +
                        if (truncated) "\n\n[输出已截断：超过 2 MiB]" else ""
                    FileOpResult(
                        success = completed && process.exitValue() == 0,
                        output = output.ifBlank { if (completed) "(无输出)" else "脚本执行超时，已终止" },
                        exitCode = if (completed) process.exitValue() else 124,
                    )
                }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(it) },
            )
        }

    private fun findBashExecutable(): File? {
        val fromPath = System.getenv("PATH").orEmpty()
            .split(File.pathSeparator)
            .filter(String::isNotBlank)
            .map { File(it, "bash") }
        val known = listOf(
            File("/data/data/com.termux/files/usr/bin/bash"),
            File("/data/user/0/com.termux/files/usr/bin/bash"),
            File("/system/bin/bash"),
            File("/system/xbin/bash"),
        )
        return (fromPath + known).firstOrNull { it.isFile && it.canExecute() }
    }

    private const val MAX_OUTPUT_BYTES = 2 * 1024 * 1024
    private const val SCRIPT_TIMEOUT_SECONDS = 1800L

    suspend fun delete(path: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            withNewRootShell(globalMnt = true) {
                newJob().add("rm -rf " + quote(path)).exec().isSuccess
            }
        }
    }

    suspend fun rename(from: String, to: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            withNewRootShell(globalMnt = true) {
                newJob().add("mv " + quote(from) + " " + quote(to)).exec().isSuccess
            }
        }
    }

    suspend fun mkdir(path: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            withNewRootShell(globalMnt = true) {
                newJob().add("mkdir -p " + quote(path)).exec().isSuccess
            }
        }
    }

    suspend fun createFile(path: String): Result<Boolean> = withContext(Dispatchers.IO) {
        runCatching {
            withNewRootShell(globalMnt = true) {
                newJob().add("touch " + quote(path)).exec().isSuccess
            }
        }
    }

    private fun parseLine(line: String): FileEntry? {
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("total")) return null
        val fields = trimmed.split(Regex("\\s+"))
        if (fields.size < 8) return null
        val perms = fields[0]
        val isDir = perms.startsWith("d")
        val size = fields[4].toLongOrNull()
        val modified = fields[5] + " " + fields[6] + " " + fields.getOrElse(7) { "" }
        // Name is everything after field index 7 (handles spaces).
        var name = if (fields.size > 8) fields.subList(8, fields.size).joinToString(" ") else fields.last()
        if ((name.startsWith("\"") && name.endsWith("\"")) ||
            (name.startsWith("'") && name.endsWith("'"))) {
            name = name.substring(1, name.length - 1)
        }
        if (name == "." || name == "..") return null
        return FileEntry(name = name, isDirectory = isDir, size = size, permissions = perms, modified = modified)
    }

    fun joinPath(parent: String, child: String): String =
        if (parent == "/") "/$child" else "$parent/$child"

    fun parentOf(path: String): String {
        if (path == "/") return "/"
        val parts = path.split('/').filter { it.isNotEmpty() }
        return if (parts.isEmpty()) "/" else "/" + parts.dropLast(1).joinToString("/")
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
