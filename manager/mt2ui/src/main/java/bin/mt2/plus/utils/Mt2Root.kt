package bin.mt2.plus.utils

import android.content.Context
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import com.topjohnwu.superuser.io.SuFile

object Mt2Root {
    private var appContext: Context? = null
    @Volatile private var cached: Shell? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun shell(): Shell {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val ctx = appContext
            val builder = Shell.Builder.create()
            val created = runCatching {
                val native = if (ctx != null) ctx.applicationInfo.nativeLibraryDir + "/libksud.so" else ""
                if (native.isNotEmpty() && java.io.File(native).exists()) {
                    builder.build(native, "debug", "su")
                } else builder.build("su")
            }.getOrElse {
                runCatching { builder.build("su") }.getOrElse { builder.build() }
            }
            cached = created
            return created
        }
    }

    fun file(path: String): SuFile = SuFile(path).apply { shell = shell() }
    fun run(cmd: String): String = runCatching { ShellUtils.fastCmd(shell(), cmd) }.getOrDefault("")
}
