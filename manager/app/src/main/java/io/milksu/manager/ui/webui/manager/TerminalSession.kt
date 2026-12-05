package io.milksu.manager.ui.webui.manager

/** 简易交互终端：持久 sh -i 进程，WebView 轮询输出、写入输入（用系统输入法）。 */
object TerminalSession {
    private var proc: Process? = null
    private val buffer = StringBuilder()
    private val lock = Any()

    @Synchronized
    fun start(root: Boolean = true) {
        stop()
        val scriptBin = listOf(
            "/data/data/com.termux/files/usr/bin/script",
            "/data/user/0/com.termux/files/usr/bin/script",
            "/system/bin/script",
            "/system/xbin/script",
        ).firstOrNull { runCatching { java.io.File(it).canRead() }.getOrDefault(false) } ?: "script"
        val p = runCatching {
            if (root) {
                // script -q -c sh /dev/null：分配真 PTY，让脚本的 isatty() 通过
                ProcessBuilder("su", "-c", "$scriptBin -q -c sh /dev/null").redirectErrorStream(true).start()
            } else {
                ProcessBuilder(scriptBin, "-q", "-c", "sh", "/dev/null").redirectErrorStream(true).start()
            }
        }.getOrElse {
            runCatching {
                if (root) ProcessBuilder("su").redirectErrorStream(true).start()
                else ProcessBuilder("/system/bin/sh", "-i").redirectErrorStream(true).start()
            }.getOrNull()
        } ?: return
        proc = p
        Thread({
            runCatching {
                p.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(lock) {
                        if (buffer.length > 200_000) buffer.setLength(0)
                        buffer.append(line).append('\n')
                    }
                }
            }
        }, "GamesSU-term-reader").apply { isDaemon = true }.start()
        synchronized(lock) { buffer.setLength(0) }
    }

    fun read(): String = synchronized(lock) {
        val s = buffer.toString()
        buffer.setLength(0)
        s
    }

    fun write(s: String): Boolean {
        val p = proc ?: return false
        return runCatching {
            p.outputStream.write((s + "\n").toByteArray())
            p.outputStream.flush()
            true
        }.getOrDefault(false) && synchronized(lock) { buffer.append(s).append('\n'); true }
    }

    @Synchronized
    fun stop() {
        runCatching { proc?.destroy() }
        proc = null
    }

    fun alive(): Boolean = proc?.isAlive == true
}
