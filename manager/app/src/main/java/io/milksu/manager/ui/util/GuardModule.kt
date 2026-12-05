package io.milksu.manager.ui.util

import android.util.Base64
import com.topjohnwu.superuser.Shell
import io.milksu.manager.Natives

/**
 * 临时Root保护：写入 ksu/magisk 模块，把 rm / dd / mkfs.* / wipefs / sgdisk / flash
 * 包装成拦截脚本覆盖到 /system/bin，从而拦下「别的 App」（scene、爱玩机、终端）的刷入与毁机指令。
 */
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

    fun apply(enable: Boolean): Boolean = runCatching {
        runCatching { Natives.setBlockGuardEnabled(enable) }
        withNewRootShell(true) {
            newJob().add("mkdir -p $DIR/system/bin").exec()
            if (!enable) {
                newJob().add("touch $DIR/disable").exec()
                return@withNewRootShell true
            }
            newJob().add("cat > $DIR/module.prop <<'EOF'\nid=youxiyc_guard\nname=GamesSU Guard\nversion=1.0\nauthor=GamesSU\ndescription=HOOK 拦截 rm/dd/mkfs/flash\nEOF").exec()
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

    fun status(): String {
        val module = isModuleInstalled()
        val kernel = runCatching { io.milksu.manager.Natives.isBlockGuardEnabled() }.getOrDefault(false)
        return org.json.JSONObject().apply {
            put("module", module)
            put("kernel", kernel)
            put("anti", io.milksu.manager.ui.util.FormatGuard.isEnabled("anti"))
            put("root", io.milksu.manager.ui.util.FormatGuard.isEnabled("root"))
        }.toString()
    }

    fun applyOnStart() {
        if (io.milksu.manager.ui.util.FormatGuard.isEnabled("root")) runCatching { apply(true) }
    }

    private fun writeScript(shell: Shell, name: String, content: String) {
        val b64 = Base64.encodeToString(content.toByteArray(), Base64.NO_WRAP)
        shell.newJob().add("echo $b64 | base64 -d > $DIR/system/bin/$name").exec()
    }
}
