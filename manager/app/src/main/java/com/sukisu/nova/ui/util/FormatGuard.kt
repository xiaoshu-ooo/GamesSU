package com.sukisu.nova.ui.util

import android.content.Context
import android.content.SharedPreferences

/** 命令层防格机：拦截明显的整盘/分区擦除命令（ELF 由内核 block_guard 负责）。 */
object FormatGuard {
    private val DANGER = listOf(
        Regex("""(?:^|[;&|]\s*)rm\s+(?:-[^\s]+\s+)*/(?=\s|$|[;&|])"""),
        Regex("""(?:^|[;&|]\s*)rm\s+(?:-[^\s]+\s+)*/(?:data|system|vendor|product|metadata|persist|sdcard|storage/emulated|mnt/expand|boot|dev|efs|modem)(?:/?|/\*)?(?=\s|$|[;&|])"""),
        Regex("""\bmke2fs(\.\w+)?\b"""),
        Regex("""\bfastboot\b[\s\S]*\bflash\b"""),
        Regex("""\bdd\b[^|;&]*\bof=\s*/dev/block"""),
        Regex("""\bmkfs(\.\w+)?\b"""),
        Regex("""\bwipefs\b"""),
        Regex("""\bsgdisk\b"""),
        Regex("""\bflash\s+/dev/block"""),
        Regex(""">+\s*/dev/block"""),
        Regex("""\bwrite\s+/dev/block"""),
        Regex("""\bdd\b[^|;&]*\bof=\s*/dev/(sd[a-z]|mmcblk|nvme)"""),
    )

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    val enabled: Boolean get() = isEnabled("anti")

    fun isEnabled(name: String): Boolean = prefs?.getBoolean("guard_$name", true) ?: true

    fun setEnabled(name: String, value: Boolean) {
        prefs?.edit()?.putBoolean("guard_$name", value)?.apply()
    }

    fun isBlocked(cmd: String): Boolean = enabled && DANGER.any { it.containsMatchIn(cmd) }
}
