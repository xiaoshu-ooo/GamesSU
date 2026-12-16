package com.sukisu.nova.ui.util

import android.util.Base64
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import org.json.JSONObject

/** 临时 Root 保护：安装 PATH 拦截模块，并打开内核 block_guard（运行期不可关闭）。 */
object GuardModule {
    private const val DIR = "/data/adb/modules/youxiyc_guard"

    private val RM = """
        #!/system/bin/sh
        for a in "${'$'}@"; do
          case "${'$'}a" in
            /|/data|/data/*|/system|/system/*|/vendor|/vendor/*|/product|/product/*|/metadata|/metadata/*|/persist|/persist/*|/sdcard|/storage/emulated|/storage/emulated/*|/boot|/boot/*|/dev|/dev/*|/efs|/efs/*|/modem|/modem/*|/mnt/expand|/mnt/expand/*)
              echo "[GamesSU] ⛔ 已拦截: rm ${'$'}*" >&2; exit 126;;
          esac
        done
        exec /system/bin/toybox rm "${'$'}@"
    """.trimIndent()

    private val DD = """
        #!/system/bin/sh
        for a in "${'$'}@"; do
          case "${'$'}a" in
            of=/dev/block/*|of=/dev/sd*|of=/dev/mmcblk*|of=/dev/nvme*)
              echo "[GamesSU] ⛔ 已拦截: dd ${'$'}*" >&2; exit 126;;
          esac
        done
        exec /system/bin/toybox dd "${'$'}@"
    """.trimIndent()

    private val HARD = """
        #!/system/bin/sh
        echo "[GamesSU] ⛔ 已拦截: ${'$'}{(basename ${'$'}0)} ${'$'}*" >&2
        exit 126
    """.trimIndent()

    private fun writeScript(shell: Shell, name: String, content: String) {
        val b64 = Base64.encodeToString(content.toByteArray(), Base64.NO_WRAP)
        shell.newJob().add("echo $b64 | base64 -d > $DIR/system/bin/$name").exec()
    }

    fun apply(enable: Boolean): Boolean = runCatching {
        if (enable) runCatching { execKsud("feature set block_guard 1", true); execKsud("feature save", true) }
        withNewRootShell(true) {
            newJob().add("mkdir -p $DIR/system/bin").exec()
            if (!enable) {
                newJob().add("touch $DIR/disable").exec()
                return@withNewRootShell true
            }
            newJob().add("cat > $DIR/module.prop <<'EOF'\nid=youxiyc_guard\nname=GamesSU Guard\nversion=2.0\nauthor=GamesSU\ndescription=HOOK 拦截 rm/dd/mkfs/flash\nEOF").exec()
            writeScript(this, "rm", RM)
            writeScript(this, "dd", DD)
            listOf("mkfs", "mkfs.ext4", "mkfs.f2fs", "mkfs.ext2", "mke2fs", "wipefs", "sgdisk", "flash").forEach {
                writeScript(this, it, HARD)
            }
            newJob().add("chmod 755 $DIR/system/bin/* 2>/dev/null").exec()
            newJob().add("rm -f $DIR/disable").exec()
            true
        }
    }.getOrDefault(false)

    fun isModuleInstalled(): Boolean = runCatching {
        withNewRootShell(true) {
            newJob().add("test -f $DIR/module.prop && test ! -f $DIR/disable").exec().code == 0
        }
    }.getOrDefault(false)

    fun kernelEnabled(): Boolean = runCatching {
        withNewRootShell(true) {
            ShellUtils.fastCmd(this, "${getKsuDaemonPath()} feature get block_guard").contains("Value: 1")
        }
    }.getOrDefault(false)

    fun status(): String = JSONObject().apply {
        put("module", isModuleInstalled())
        put("kernel", kernelEnabled())
        put("anti", FormatGuard.isEnabled("anti"))
        put("root", FormatGuard.isEnabled("root"))
        put("scan", FormatGuard.isEnabled("scan"))
    }.toString()

    fun applyOnStart() {
        if (!FormatGuard.isEnabled("root")) return
        runCatching {
            if (isModuleInstalled()) { execKsud("feature set block_guard 1", true); execKsud("feature save", true) }
            else apply(true)
        }
    }
}
