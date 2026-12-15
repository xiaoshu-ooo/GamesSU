package com.sukisu.nova.ui.webui.manager

import com.sukisu.nova.ui.util.getKsuDaemonPath
import java.io.File

/**
 * Interactive terminal backed by a real PTY.
 *
 * `script -q -c sh /dev/null` allocates a pseudo terminal so scripts checking isatty() behave
 * like Termux. If no script(1) is available the fallback is a plain interactive shell.
 */
object TerminalSession {
    private var proc: Process? = null
    private val buffer = StringBuilder()
    private val lock = Any()

    private val scriptCandidates = listOf(
        "/data/data/com.termux/files/usr/bin/script",
        "/data/user/0/com.termux/files/usr/bin/script",
        "/system/bin/script",
        "/system/xbin/script",
    )

    private fun findScript(): String? =
        scriptCandidates.firstOrNull { File(it).canExecute() || File(it).canRead() }

    @Synchronized
    fun start(root: Boolean = true) {
        stop()
        val script = findScript()
        val shell = if (root) "su" else "/system/bin/sh"
        val candidates = ArrayList<ProcessBuilder>()
        if (root) {
            if (script != null) {
                candidates.add(ProcessBuilder("su", "-c", "$script -q -c sh /dev/null"))
                candidates.add(ProcessBuilder(getKsuDaemonPath(), "debug", "su", "-g"))
            }
            candidates.add(ProcessBuilder("su"))
        } else {
            if (script != null) {
                candidates.add(ProcessBuilder(script, "-q", "-c", "sh", "/dev/null"))
            }
            candidates.add(ProcessBuilder("/system/bin/sh", "-i"))
        }
        val p = candidates.firstNotNullOfOrNull { builder ->
            runCatching { builder.redirectErrorStream(true).start() }.getOrNull()
        } ?: return
        proc = p
        synchronized(lock) { buffer.setLength(0) }
        Thread({
            runCatching {
                p.inputStream.bufferedReader().use { reader ->
                    val bytes = CharArray(4096)
                    while (true) {
                        val n = reader.read(bytes)
                        if (n < 0) break
                        synchronized(lock) {
                            if (buffer.length > 300_000) buffer.delete(0, buffer.length - 200_000)
                            buffer.append(bytes, 0, n)
                        }
                        // Drain quickly: read(CharArray) returns whatever is available.
                    }
                }
            }
        }, "GamesSU-terminal-reader").apply { isDaemon = true; start() }
        if (shell.isEmpty()) return
        // Give the shell a moment to print its prompt.
        runCatching { Thread.sleep(120) }
    }

    @Synchronized
    fun read(): String = synchronized(lock) {
        if (buffer.isEmpty()) return ""
        val s = buffer.toString()
        buffer.setLength(0)
        s
    }

    @Synchronized
    fun write(s: String): Boolean {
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

    fun alive(): Boolean = proc?.isAlive == true
}
