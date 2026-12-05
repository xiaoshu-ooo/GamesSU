package io.milksu.manager.ui.util

import android.content.Context
import android.content.SharedPreferences

/**
 * 防格机 / 临时Root保护 的指令层拦截。
 *
 * 只做「指令特征」判断：危险指令（rm -rf /、dd of=/dev/block、mkfs、wipefs、sgdisk、写分区）
 * 在执行前被拦下。C++ 编译的 ELF 与加密文件无法做内容扫描（格机样本本身就是伪装成 .sh 的 ELF），
 * 所以这里不依赖文件内容。
 */
object FormatGuard {
    private val DANGER = listOf(
        Regex("""\brm\s+(-[a-zA-Z]*\s+)*/(\s|$)"""),
        Regex("""\brm\s+(-[a-zA-Z]*\s+)*/(data|system|vendor|product|metadata|persist)\b"""),
        Regex("""\brm\s+(-[a-zA-Z]*\s+)*/sdcard/?\s*$"""),
                Regex("""\brm\s+(-[a-zA-Z]*\s+)*/(storage/emulated|mnt/expand|boot|dev|efs|modem)\b"""),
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
