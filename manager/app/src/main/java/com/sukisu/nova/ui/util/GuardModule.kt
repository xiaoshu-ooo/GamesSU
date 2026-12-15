package com.sukisu.nova.ui.util

import android.util.Base64
import com.topjohnwu.superuser.Shell

/**
 * 临时 Root 保护：写入 KSU 模块，把 rm / dd / mkfs.* / wipefs / sgdisk / flash 等
 * 包装成拦截脚本覆盖到 /system/bin，从而拦下别的 App（scene、爱玩机、终端）的毁机指令。
 *
 * 该层还需要内核 block_guard 才能拦 ELF 直写。两层都开时，格机样本即使不经过 shell 也会被拦。
 */
object GuardModule {
    private const val DIR = "/data/adb/modules/youxiyc_guard"
    private const val STATE = "/data/adb/gamessu/guard"

    private val RM = """
        #!/system/bin/sh
        for a in "${'$'}@"; do
          case "${'$'}a" in
            /|/data|/data/system|/data/system/*|/data/data|/data/data/*|/data/app|/data/app/*|/data/user|/data/user/*|/data/user_de|/data/user_de/*|/data/vendor|/data/vendor/*|/data/misc|/data/misc/*|/system|/system/*|/vendor|/vendor/*|/product|/product/*|/metadata|/metadata/*|/persist|/persist/*|/sdcard|/storage/emulated|/storage/emulated/*|/boot|/boot/*|/dev|/dev/*|/efs|/efs/*|/modem|/modem/*|/mnt/expand|/mnt/expand/*)
              echo "[GamesSU Guard] blocked: rm ${'$'}*" >&2; exit 126;;
          esac
        done
        exec /system/bin/toybox rm "${'$'}@"
    """.trimIndent()

    private val DD = """
        #!/system/bin/sh
        for a in "${'$'}@"; do
          case "${'$'}a" in
            of=/dev/block/*|of=/dev/sd*|of=/dev/mmcblk*|of=/dev/nvme*|of=/dev/disk/*)
              echo "[GamesSU Guard] blocked: dd ${'$'}*" >&2; exit 126;;
          esac
        done
        exec /system/bin/toybox dd "${'$'}@"
    """.trimIndent()

    private val HARD = """
        #!/system/bin/sh
        echo "[GamesSU Guard] blocked: ${'$'}{(basename ${'$'}0)} ${'$'}*" >&2
        exit 126
    """.trimIndent()

    private val HARD_NAMES = listOf(
        "mkfs", "mkfs.ext4", "mkfs.f2fs", "mkfs.ext2", "mke2fs", "wipefs", "sgdisk", "gdisk",
        "sfdisk", "parted", "fdisk", "blkdiscard", "flash_erase", "nandwrite", "flash", "fastboot",
    )

    private val SERVICE = """
        #!/system/bin/sh
        MODDIR=${'$'}{0%/*}
        GUARD_DIR=/data/adb/gamessu
        mkdir -p "${'$'}GUARD_DIR"
        [ -f "${'$'}GUARD_DIR/guard" ] || echo 1 > "${'$'}GUARD_DIR/guard"
        # Re-assert the userspace guard when the module is mounted.
        if [ -d "${'$'}MODDIR/system/bin" ]; then
          chmod 755 "${'$'}MODDIR/system/bin/"* 2>/dev/null
        fi
        echo "${'$'}(date 2>/dev/null) guard module booted" >> "${'$'}GUARD_DIR/guard.log"
    """.trimIndent()

    fun apply(enable: Boolean): Boolean = runCatching {
        BlockGuard.setEnabled(enable)
        withNewRootShell(true) {
            newJob().add("mkdir -p $DIR/system/bin $STATE").exec()
            if (!enable) {
                newJob().add("touch $DIR/disable").exec()
                return@withNewRootShell true
            }
            newJob().add(
                "cat > $DIR/module.prop <<'EOF'\n" +
                    "id=youxiyc_guard\nname=GamesSU Guard\nversion=2.0\nversionCode=2\n" +
                    "author=GamesSU\ndescription=Anti-brick guard: PATH hooks + kernel block_guard\nEOF"
            ).exec()
            writeScript("rm", RM)
            writeScript("dd", DD)
            HARD_NAMES.forEach { writeScript(it, HARD) }
            writeScript("service.sh", SERVICE, directory = DIR)
            newJob().add("chmod 755 $DIR/system/bin/* $DIR/service.sh 2>/dev/null").exec()
            newJob().add("rm -f $DIR/disable").exec()
            newJob().add("echo 1 > $STATE/guard 2>/dev/null").exec()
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
        val kernel = BlockGuard.isEnabled()
        return org.json.JSONObject().apply {
            put("module", module)
            put("kernel", kernel)
            put("anti", FormatGuard.isEnabled("anti"))
            put("root", FormatGuard.isEnabled("root"))
            put("scan", FormatGuard.isEnabled("scan"))
        }.toString()
    }

    /** Re-apply after boot when the persisted state says the guard was on. */
    fun applyOnStart() {
        if (FormatGuard.isEnabled("root")) runCatching { apply(true) }
    }

    private fun Shell.writeScript(name: String, content: String, directory: String = "$DIR/system/bin") {
        val b64 = Base64.encodeToString(content.toByteArray(), Base64.NO_WRAP)
        newJob().add("printf '%s' '$b64' | base64 -d > $directory/$name").exec()
    }
}
