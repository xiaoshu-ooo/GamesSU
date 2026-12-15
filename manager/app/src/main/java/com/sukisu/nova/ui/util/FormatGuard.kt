package com.sukisu.nova.ui.util

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/**
 * 防格机 / 临时 Root 保护的指令层拦截。
 *
 * 防的是「指令特征」：无论脚本如何拆参数、加引号/反斜杠、用 ${IFS} 混淆，归一化后都会被匹配。
 * ELF 文件不依赖文本特征，由编译器层 block_guard 与 /system/bin HOOK 拦截。
 *
 * 豁免：仅用于文件检测（scan）的忽略列表，不能在命令层绕过拦截。
 */
object FormatGuard {
    private const val PREFS = "gamessu_guard"
    private const val KEY_EXEMPT = "scan_exempt"

    private val DANGER: List<Regex> = listOf(
        // 清空根 / 关键分区
        Regex("""\brm\s+(?:-[a-zA-Z]+\s+)*/(?:\s|$|[*])"""),
        Regex("""\brm\s+(?:-[a-zA-Z]+\s+)*/(data|system|vendor|product|metadata|persist|boot|dev|proc|sys|efs|modem|mnt|storage)\b"""),
        Regex("""\brm\s+(?:-[a-zA-Z]+\s+)*/(storage/emulated|mnt/expand|dev/block|data/system|data/data|data/app|data/user|data/user_de|data/vendor)\b"""),
        Regex("""\brm\s+(?:-[a-zA-Z]+\s+)*/sdcard/?\s*$"""),
        Regex("""\brm\s+(?:-[a-zA-Z]+\s+)*/data/adb/(?:modules/(?:youxiyc|youxiyc_guard)|ksu)\b"""),
        // 擦除 / 格式化 / 分区表
        Regex("""\b(?:mkfs(?:\.[a-z0-9]+)?|mke2fs|wipefs|sgdisk|gdisk|sfdisk|parted|fdisk|blkdiscard|flash_erase|nandwrite)\b"""),
        Regex("""\bflash\s+/dev/block"""),
        Regex("""\bfastboot\b[\s\S]*\b(?:flash|erase|format)\b"""),
        // 直接写块设备
        Regex("""\bdd\b[^|;&]*\bof=\s*/dev/(?:block|sd[a-z]|mmcblk|nvme|disk)"""),
        Regex("""(?:>|>>|\btee\b[^|;&]*)\s*/dev/(?:block|sd[a-z]|mmcblk|nvme|disk)"""),
        Regex("""\bwrite\s+/dev/block"""),
        Regex("""\b(?:cat|printf|echo)\b[^|;&]*>[^|;&]*/dev/(?:block|sd[a-z]|mmcblk|nvme)"""),
        // 删除 / 停用保护模块（绕过尝试）
        Regex("""\b(?:rm|mv|chattr|sed\s+-i)\b[^|;&]*/data/adb/modules/(?:youxiyc_guard|youxiyc)(?:\b|/)"""),
        Regex(""">\s*/data/adb/modules/(?:youxiyc_guard|youxiyc)/(?:disable|remove|service\.sh)"""),
        Regex("""\b(?:pm|cmd)\s+(?:disable|uninstall)[^|;&]*youxiyc"""),
    )

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    val enabled: Boolean get() = isEnabled("anti")

    fun isEnabled(name: String): Boolean = prefs?.getBoolean("guard_$name", true) ?: true

    fun setEnabled(name: String, value: Boolean) {
        prefs?.edit()?.putBoolean("guard_$name", value)?.apply()
    }

    /** Remove quoting, escapes and command separators so obfuscated commands still match. */
    private fun normalize(cmd: String): String {
        var s = cmd.lowercase()
        // ${IFS} / $IFS / ${IFS%??} are whitespace in shell.
        s = s.replace(Regex("""\$\{ifs[a-z%:-]*\}"""), " ")
        s = s.replace(Regex("""\${'$'}ifs\b"""), " ")
        s = s.replace("\\\n", " ")
        s = s.replace("\\", "")
        s = s.replace("'", "").replace("\"", "")
        s = s.replace(Regex("""\s+"""), " ")
        return s
    }

    private fun isSdcardSubpath(cmd: String): Boolean {
        val n = normalize(cmd)
        // Ordinary deletes under /sdcard/foo are fine; /sdcard itself is not.
        return Regex("""\brm\s+(?:-[a-z]+\s+)*/sdcard/[a-z0-9_.\-]+""").containsMatchIn(n) &&
            !Regex("""\brm\s+(?:-[a-z]+\s+)*/sdcard(?:/\*)?(?:\s|$)""").containsMatchIn(n) &&
            !Regex("""\brm\s+(?:-[a-z]+\s+)*/storage/emulated/0(?:\s|$)""").containsMatchIn(n)
    }

    fun isBlocked(cmd: String): Boolean {
        if (!enabled) return false
        if (cmd.isBlank()) return false
        val n = normalize(cmd)
        if (isSdcardSubpath(cmd)) {
            // Still run the other matchers below for embedded destructive clauses.
        }
        return DANGER.any { it.containsMatchIn(n) }
    }

    // ---- scan exemptions ----

    fun exemptList(): List<String> = runCatching {
        val raw = prefs?.getString(KEY_EXEMPT, "[]") ?: "[]"
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())

    fun addExempt(path: String): Boolean {
        val p = path.trim()
        if (p.isEmpty() || p == "/" || p == "/sdcard") return false
        val list = exemptList().toMutableList()
        if (p !in list) list.add(p)
        return saveExempt(list)
    }

    fun removeExempt(path: String): Boolean {
        val list = exemptList().toMutableList()
        val removed = list.remove(path.trim())
        return saveExempt(list) && removed
    }

    fun isExempt(path: String): Boolean {
        val p = path.trim()
        return exemptList().any { it == p || p.startsWith(it.trimEnd('/') + "/") }
    }

    private fun saveExempt(list: List<String>): Boolean = runCatching {
        prefs?.edit()?.putString(KEY_EXEMPT, JSONArray(list).toString())?.apply()
        true
    }.getOrDefault(false)
}
