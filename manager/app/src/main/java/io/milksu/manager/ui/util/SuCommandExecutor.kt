package io.milksu.manager.ui.util

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

data class SuExecutionResult(
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean = false,
)

/** Runs commands through the device's `su -c` entry point. */
object SuCommandExecutor {
    private const val MAX_OUTPUT_BYTES = 2 * 1024 * 1024
    private const val DEFAULT_TIMEOUT_SECONDS = 30L * 60L

    fun runCommand(
        command: String,
        input: String = "",
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
    ): SuExecutionResult {
        require(command.isNotBlank()) { "命令不能为空" }
        val process = ProcessBuilder("su", "-c", command)
            .redirectErrorStream(true)
            .start()
        return collect(process, input, timeoutSeconds)
    }

    /**
     * Execute a file as root. Native ELF files and shebang scripts are started directly;
     * plain text scripts without a shebang use Bash when available, otherwise Android sh.
     */
    fun runScript(
        path: String,
        input: String = "",
        timeoutSeconds: Long = DEFAULT_TIMEOUT_SECONDS,
    ): SuExecutionResult {
        require(path.startsWith('/')) { "脚本路径必须是绝对路径" }
        val file = File(path).absoluteFile
        val scriptPath = shellQuote(file.path)
        val scriptParent = shellQuote(file.parentFile?.path ?: "/")
        val command = """
            set +e
            SCRIPT=$scriptPath
            SCRIPT_DIR=$scriptParent
            [ -f "${'$'}SCRIPT" ] || { echo '[GamesSU] 文件不存在'; exit 127; }
            chmod 777 "${'$'}SCRIPT" 2>/dev/null || { echo '[GamesSU] chmod 777 失败：无法设置执行权限'; exit 126; }
            cd "${'$'}SCRIPT_DIR" 2>/dev/null || { echo '[GamesSU] 无法进入脚本目录'; exit 126; }

            MAGIC=${'$'}(od -An -tx1 -N4 "${'$'}SCRIPT" 2>/dev/null | tr -d ' \n')
            if [ "${'$'}MAGIC" = '7f454c46' ]; then
                exec "${'$'}SCRIPT"
            fi

            FIRST_LINE=${'$'}(head -n 1 "${'$'}SCRIPT" 2>/dev/null)
            case "${'$'}FIRST_LINE" in
                '#!'*) exec "${'$'}SCRIPT" ;;
            esac

            for BASH_BIN in ${'$'}(command -v bash 2>/dev/null) \
                /data/data/com.termux/files/usr/bin/bash \
                /data/user/0/com.termux/files/usr/bin/bash \
                /system/bin/bash /system/xbin/bash; do
                if [ -n "${'$'}BASH_BIN" ] && [ -x "${'$'}BASH_BIN" ]; then
                    TERMUX_PREFIX=/data/data/com.termux/files/usr
                    if [ -d "${'$'}TERMUX_PREFIX/bin" ]; then
                        export PREFIX="${'$'}TERMUX_PREFIX"
                        export HOME=/data/data/com.termux/files/home
                        export TMPDIR="${'$'}TERMUX_PREFIX/tmp"
                        export PATH="${'$'}TERMUX_PREFIX/bin:${'$'}PATH"
                        export LD_LIBRARY_PATH="${'$'}TERMUX_PREFIX/lib${'$'}{LD_LIBRARY_PATH:+:${'$'}LD_LIBRARY_PATH}"
                    fi
                    exec "${'$'}BASH_BIN" "${'$'}SCRIPT"
                fi
            done
            exec /system/bin/sh "${'$'}SCRIPT"
        """.trimIndent()
        return runCommand(command, input, timeoutSeconds)
    }

    private fun collect(
        process: Process,
        input: String,
        timeoutSeconds: Long,
    ): SuExecutionResult {
        val captured = ByteArrayOutputStream()
        val truncated = AtomicBoolean(false)
        val reader = Thread({
            runCatching {
                process.inputStream.use { stream ->
                    val buffer = ByteArray(8192)
                    var stored = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        val remaining = (MAX_OUTPUT_BYTES - stored).coerceAtLeast(0)
                        if (remaining > 0) {
                            val amount = minOf(count, remaining)
                            captured.write(buffer, 0, amount)
                            stored += amount
                        }
                        if (count > remaining) truncated.set(true)
                    }
                }
            }
        }, "GamesSU-su-output-reader").apply {
            isDaemon = true
            start()
        }

        try {
            process.outputStream.use { stream ->
                if (input.isNotEmpty()) {
                    stream.write(input.toByteArray(StandardCharsets.UTF_8))
                    if (!input.endsWith('\n')) stream.write('\n'.code)
                    stream.flush()
                }
            }
            val completed = process.waitFor(timeoutSeconds.coerceAtLeast(1L), TimeUnit.SECONDS)
            if (!completed) {
                process.destroy()
                if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
            }
            reader.join(3_000)
            val output = buildString {
                append(String(captured.toByteArray(), StandardCharsets.UTF_8))
                if (truncated.get()) append("\n\n[输出已截断：超过 2 MiB]")
                if (!completed) append("\n\n[脚本执行超时，已终止]")
            }.ifBlank { if (completed) "(无输出)" else "脚本执行超时，已终止" }
            val exitCode = if (completed) runCatching { process.exitValue() }.getOrDefault(1) else 124
            return SuExecutionResult(exitCode, output, timedOut = !completed)
        } catch (interrupted: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw interrupted
        } catch (failure: Throwable) {
            process.destroyForcibly()
            throw failure
        }
    }

    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
