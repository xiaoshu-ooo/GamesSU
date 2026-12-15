package com.sukisu.nova.ui.util

import com.sukisu.nova.Natives
import com.topjohnwu.superuser.ShellUtils

/**
 * Kernel block_guard control.
 *
 * Preferred path is the new JNI entry; when the manager is used with an older
 * libkernelsu.so the linked symbol is absent, so fall back to ksud's feature CLI.
 */
object BlockGuard {
    private const val FEATURE = "block_guard"

    fun isEnabled(): Boolean {
        val native = runCatching { Natives.isBlockGuardEnabled() }
        if (native.isSuccess) return native.getOrDefault(false)
        return runCatching {
            withNewRootShell(true) {
                val out = ShellUtils.fastCmd(this, "${getKsuDaemonPath()} feature get $FEATURE 2>/dev/null")
                Regex("""Value:\s*1\b""").containsMatchIn(out)
            }
        }.getOrDefault(false)
    }

    fun setEnabled(enabled: Boolean): Boolean {
        val native = runCatching { Natives.setBlockGuardEnabled(enabled) }
        if (native.isSuccess) {
            if (native.getOrDefault(false)) {
                runCatching {
                    withNewRootShell(true) {
                        ShellUtils.fastCmdResult(this, "${getKsuDaemonPath()} feature save 2>&1")
                    }
                }
            }
            return native.getOrDefault(false)
        }
        return runCatching {
            val ok = withNewRootShell(true) {
                ShellUtils.fastCmdResult(this, "${getKsuDaemonPath()} feature set $FEATURE ${if (enabled) 1 else 0} 2>&1")
            }
            withNewRootShell(true) {
                runCatching { ShellUtils.fastCmdResult(this, "${getKsuDaemonPath()} feature save 2>&1") }
            }
            ok
        }.getOrDefault(false)
    }
}
