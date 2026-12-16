package com.sukisu.nova.ui.util

import android.content.Context
import com.sukisu.nova.ksuApp
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import com.topjohnwu.superuser.io.SuFile
import com.topjohnwu.superuser.io.SuFileOutputStream
import org.json.JSONObject

/** 安装/同步 /data/adb/modules/youxiyc_guard 完整模块（含 WebUI）。 */
object GuardModule {
    const val DIR = "/data/adb/modules/youxiyc_guard"
    private const val ASSET_ROOT = "guard_module"

    private fun suFile(path: String): SuFile = SuFile(path).apply { shell = getRootShell() }

    private fun writeAssetFile(assetPath: String, dest: String) {
        val f = suFile(dest)
        suFile(dest.substringBeforeLast('/')).mkdirs()
        SuFileOutputStream.open(f, false).use { out ->
            ksuApp.assets.open(assetPath).use { input -> input.copyTo(out) }
        }
    }

    private fun copyAssetTree(assetPath: String, destDir: String) {
        val children = ksuApp.assets.list(assetPath).orEmpty()
        if (children.isEmpty()) {
            writeAssetFile(assetPath, destDir)
            return
        }
        for (name in children) {
            val childAsset = "$assetPath/$name"
            val childDest = "$destDir/$name"
            val sub = ksuApp.assets.list(childAsset).orEmpty()
            if (sub.isEmpty()) {
                if (name == "guard.conf" && suFile(childDest).exists()) continue
                writeAssetFile(childAsset, childDest)
            } else {
                suFile(childDest).mkdirs()
                copyAssetTree(childAsset, childDest)
            }
        }
    }

    private fun chmodModule() {
        withNewRootShell(true) {
            newJob().add("chmod 755 $DIR/guardctl $DIR/service.sh $DIR/post-fs-data.sh $DIR/system/bin/* 2>/dev/null").exec()
        }
    }

    private fun enableKernelGuard(enabled: Boolean): Boolean {
        if (!enabled) return true
        return runCatching {
            execKsud("feature set block_guard 1", true) && execKsud("feature save", true)
        }.getOrDefault(false)
    }

    fun apply(enable: Boolean): Boolean = runCatching {
        if (!enable) {
            withNewRootShell(true) { newJob().add("mkdir -p $DIR && touch $DIR/disable").exec() }
            return@runCatching true
        }
        copyAssetTree(ASSET_ROOT, DIR)
        val conf = suFile("$DIR/guard.conf")
        if (!conf.exists()) {
            ksuApp.assets.open("$ASSET_ROOT/guard.conf").use { input ->
                SuFileOutputStream.open(conf, false).use { out -> input.copyTo(out) }
            }
        }
        withNewRootShell(true) {
            newJob().add("rm -f $DIR/disable").exec()
        }
        chmodModule()
        if (FormatGuard.isEnabled("root")) enableKernelGuard(true)
        true
    }.getOrDefault(false)

    fun isModuleInstalled(): Boolean = runCatching {
        withNewRootShell(true) {
            newJob().add("test -f $DIR/module.prop && test -f $DIR/guardctl && test ! -f $DIR/disable").exec().code == 0
        }
    }.getOrDefault(false)

    fun kernelEnabled(): Boolean = runCatching {
        withNewRootShell(true) {
            ShellUtils.fastCmd(this, "${getKsuDaemonPath()} feature get block_guard").contains("Value: 1")
        }
    }.getOrDefault(false)

    fun setFeature(name: String, value: Boolean): Boolean = runCatching {
        withNewRootShell(true) {
            ShellUtils.fastCmd(this, "$DIR/guardctl set $name ${if (value) 1 else 0}")
        }
        true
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
            if (isModuleInstalled()) {
                chmodModule()
                enableKernelGuard(true)
            } else {
                apply(true)
            }
        }
    }
}
