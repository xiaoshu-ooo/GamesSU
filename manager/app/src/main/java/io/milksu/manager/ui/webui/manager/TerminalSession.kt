package io.milksu.manager.ui.webui.manager

import io.milksu.manager.ui.util.FormatGuard
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Persistent shell session used by the WebUI terminal and interactive script runners.
 * Android does not ship util-linux `script` on many devices, so this deliberately uses
 * ordinary stdin/stdout pipes instead of depending on an optional PTY helper.
 * Line-oriented menus and `read` prompts remain interactive; full-screen TTY programs do not.
 */
object TerminalSession {
    private const val MAX_BUFFER_CHARS = 512 * 1024
    private const val KEEP_BUFFER_CHARS = 384 * 1024

    @Volatile private var proc: Process? = null
    private val buffer = StringBuilder()
    private val bufferLock = Any()
    private val inputLock = Any()

    @Synchronized
    fun start(root: Boolean = true): Boolean {
        stop()
        synchronized(bufferLock) { buffer.setLength(0) }

        val process = runCatching {
            if (root) {
                ProcessBuilder("su", "-c", rootShellBootstrap())
                    .redirectErrorStream(true)
                    .start()
            } else {
                ProcessBuilder("/system/bin/sh")
                    .redirectErrorStream(true)
                    .apply {
                        val env = environment()
                        env.putIfAbsent("TERM", "xterm-256color")
                        val prefix = "/data/data/com.termux/files/usr"
                        if (File("$prefix/bin").isDirectory) {
                            env["PREFIX"] = prefix
                            env["TERMUX_PREFIX"] = prefix
                            env["HOME"] = "/data/data/com.termux/files/home"
                            env["TMPDIR"] = "$prefix/tmp"
                            env["PATH"] = "$prefix/bin:/system/bin:/system/xbin:${env["PATH"].orEmpty()}"
                            env["LD_LIBRARY_PATH"] = "$prefix/lib:${env["LD_LIBRARY_PATH"].orEmpty()}"
                        }
                    }
                    .start()
            }
        }.getOrElse { error ->
            append("[终端启动失败] ${error.message ?: error.javaClass.simpleName}\n")
            return false
        }

        proc = process
        Thread({
            val chars = CharArray(4096)
            try {
                process.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                    while (true) {
                        val count = reader.read(chars)
                        if (count < 0) break
                        if (count > 0 && proc === process) append(String(chars, 0, count))
                    }
                }
            } catch (error: Throwable) {
                if (proc === process && process.isAlive) {
                    append("\n[读取终端输出失败] ${error.message ?: error.javaClass.simpleName}\n")
                }
            } finally {
                val code = runCatching { process.waitFor() }.getOrNull()
                if (proc === process) {
                    append("\n[Shell 已退出${code?.let { "，exit=$it" } ?: ""}]\n")
                    proc = null
                }
            }
        }, "MilkSU-terminal-reader").apply {
            isDaemon = true
            start()
        }
        return process.isAlive
    }

    /** Start a file in the same persistent shell so subsequent input reaches the script. */
    @Synchronized
    fun startFile(path: String, root: Boolean): Boolean {
        val cleanPath = path.trim()
        if (!cleanPath.startsWith('/') || cleanPath.any { it == '\n' || it == '\r' || it == '\u0000' }) {
            append("[执行失败] 文件路径必须是有效的绝对路径。\n")
            return false
        }
        if (!start(root)) return false

        val quotedPath = shellQuote(cleanPath)
        val parent = shellQuote(File(cleanPath).parentFile?.absolutePath ?: "/")
        val launcherBody = """
            SCRIPT=$quotedPath
            SCRIPT_DIR=$parent
            if [ ! -f "${'$'}SCRIPT" ]; then
              echo '[执行失败] 文件不存在或不可读。'
              exit 127
            fi
            TERMUX_PREFIX=/data/data/com.termux/files/usr
            if [ -d "${'$'}TERMUX_PREFIX/bin" ]; then
              export PREFIX="${'$'}TERMUX_PREFIX"
              export TERMUX_PREFIX
              export HOME=/data/data/com.termux/files/home
              export TMPDIR="${'$'}TERMUX_PREFIX/tmp"
              export PATH="${'$'}TERMUX_PREFIX/bin:/system/bin:/system/xbin:${'$'}PATH"
              export LD_LIBRARY_PATH="${'$'}TERMUX_PREFIX/lib${'$'}{LD_LIBRARY_PATH:+:${'$'}LD_LIBRARY_PATH}"
            fi
            cd "${'$'}SCRIPT_DIR" 2>/dev/null || true
            chmod u+x "${'$'}SCRIPT" 2>/dev/null || true
            MAGIC=${'$'}(head -c 4 "${'$'}SCRIPT" 2>/dev/null | od -An -tx1 2>/dev/null | tr -d ' \n')
            FIRST_LINE=${'$'}(head -n 1 "${'$'}SCRIPT" 2>/dev/null)
            BASH_BIN=${'$'}(command -v bash 2>/dev/null)
            if [ -z "${'$'}BASH_BIN" ]; then
              for CANDIDATE in /data/data/com.termux/files/usr/bin/bash /data/user/0/com.termux/files/usr/bin/bash /system/bin/bash /system/xbin/bash; do
                if [ -x "${'$'}CANDIDATE" ]; then BASH_BIN="${'$'}CANDIDATE"; break; fi
              done
            fi
            if [ "${'$'}MAGIC" = '7f454c46' ]; then
              "${'$'}SCRIPT"
            elif echo "${'$'}FIRST_LINE" | grep -q '^#!' && echo "${'$'}FIRST_LINE" | grep -qi 'bash'; then
              if [ -n "${'$'}BASH_BIN" ]; then "${'$'}BASH_BIN" "${'$'}SCRIPT"; else echo '[执行失败] 该脚本需要 Bash，但系统和 Termux 均未找到 Bash。'; exit 127; fi
            elif echo "${'$'}FIRST_LINE" | grep -q '^#!'; then
              "${'$'}SCRIPT"
            elif [ -n "${'$'}BASH_BIN" ]; then
              "${'$'}BASH_BIN" "${'$'}SCRIPT"
            else
              /system/bin/sh "${'$'}SCRIPT"
            fi
            exit ${'$'}?
        """.trimIndent()

        // Keep the launcher source in the -c argument, not on stdin. The child then inherits
        // the live pipe untouched, so `read` prompts consume user input rather than the launcher.
        val command = "/system/bin/sh -c ${shellQuote(launcherBody)}; __milksu_status=${'$'}?; printf '\\n[文件执行结束，exit=%s]\\n' \"${'$'}__milksu_status\"; exit \"${'$'}__milksu_status\""
        val started = write(command)
        if (!started) stop()
        return started
    }

    /** Start a shell then run a saved one-click command without closing stdin. */
    @Synchronized
    fun startCommand(command: String, root: Boolean): Boolean {
        if (command.isBlank()) {
            append("[执行失败] 命令不能为空。\n")
            return false
        }
        if (command.any { it == '\u0000' || it == '\n' || it == '\r' }) {
            append("[执行失败] 一键命令必须为单行命令。\n")
            return false
        }
        if (FormatGuard.isBlocked(command)) {
            append("[防格机保护] 已拦截疑似危险命令，Shell 未执行。\n")
            return false
        }
        if (!start(root)) return false
        val wrappedCommand = "$command; __milksu_status=${'$'}?; printf '\\n[命令执行结束，exit=%s]\\n' \"${'$'}__milksu_status\"; exit \"${'$'}__milksu_status\""
        return write(wrappedCommand)
    }

    fun read(): String = synchronized(bufferLock) {
        val result = buffer.toString()
        buffer.setLength(0)
        result
    }

    fun write(value: String): Boolean {
        if (value.indexOf('\u0000') >= 0) return false
        if (FormatGuard.isBlocked(value)) {
            append("\n[防格机保护] 已拦截疑似危险命令。\n")
            return false
        }
        val process = proc ?: return false
        return synchronized(inputLock) {
            if (!process.isAlive) return@synchronized false
            runCatching {
                val input = if (value.endsWith("\n")) value else "$value\n"
                process.outputStream.write(input.toByteArray(StandardCharsets.UTF_8))
                process.outputStream.flush()
                true
            }.getOrDefault(false)
        }
    }

    @Synchronized
    fun stop() {
        val process = proc ?: return
        proc = null
        runCatching { process.outputStream.close() }
        runCatching {
            if (!process.waitFor(250, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                process.destroy()
                if (!process.waitFor(250, java.util.concurrent.TimeUnit.MILLISECONDS)) process.destroyForcibly()
            }
        }
    }

    fun alive(): Boolean = proc?.isAlive == true

    private fun append(text: String) = synchronized(bufferLock) {
        if (text.isEmpty()) return@synchronized
        if (buffer.length + text.length > MAX_BUFFER_CHARS) {
            val remove = (buffer.length + text.length - KEEP_BUFFER_CHARS).coerceAtMost(buffer.length)
            if (remove > 0) buffer.delete(0, remove)
        }
        buffer.append(text)
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun rootShellBootstrap(): String = """
        export TERM=xterm-256color
        TERMUX_PREFIX=/data/data/com.termux/files/usr
        if [ -d "${'$'}TERMUX_PREFIX/bin" ]; then
          export PREFIX="${'$'}TERMUX_PREFIX"
          export TERMUX_PREFIX
          export HOME=/data/data/com.termux/files/home
          export TMPDIR="${'$'}TERMUX_PREFIX/tmp"
          export PATH="${'$'}TERMUX_PREFIX/bin:/system/bin:/system/xbin:${'$'}PATH"
          export LD_LIBRARY_PATH="${'$'}TERMUX_PREFIX/lib${'$'}{LD_LIBRARY_PATH:+:${'$'}LD_LIBRARY_PATH}"
        fi
        exec /system/bin/sh
    """.trimIndent()
}
