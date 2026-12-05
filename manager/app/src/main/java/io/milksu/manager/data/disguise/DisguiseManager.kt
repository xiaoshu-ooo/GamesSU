package io.milksu.manager.data.disguise

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.graphics.drawable.toBitmap
import androidx.core.content.edit
import io.milksu.manager.ksuApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Lightweight "disguise / injection" controller.
 *
 * Per the clarified specification this does NOT modify the target app's code, does NOT hijack its
 * process and does NOT move su into it. The "injection" is only the ability to open the manager's
 * own WebUI/management interface; the target app keeps its normal behaviour and never obtains root.
 *
 * Concretely it:
 *  - hides the manager launcher icon (via the [LauncherAlias] component),
 *  - remembers the chosen "target" app (label only, for bookkeeping),
 *  - exposes a password-protected management WebUI (default password 917813),
 *  - restores the launcher icon on demand or via the *#*#78#*#* secret-code receiver.
 */
object DisguiseManager {
    private const val PREFS = "disguise"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_TARGET = "target_package"
    private const val KEY_PASSWORD = "webui_password"
    private const val KEY_LAUNCHER_HIDDEN = "launcher_hidden"
    const val DEFAULT_PASSWORD = "917813"

    private val prefs get() = ksuApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val launcherComponent = ComponentName(ksuApp, "io.milksu.manager.ui.LauncherAlias")

    data class State(
        val enabled: Boolean = false,
        val targetPackage: String? = null,
        val password: String = DEFAULT_PASSWORD,
        val launcherHidden: Boolean = false,
    )

    private val mutableState = MutableStateFlow(load())
    val state = mutableState.asStateFlow()

    private fun load(): State = State(
        enabled = prefs.getBoolean(KEY_ENABLED, false),
        targetPackage = prefs.getString(KEY_TARGET, null),
        password = prefs.getString(KEY_PASSWORD, null) ?: DEFAULT_PASSWORD,
        launcherHidden = prefs.getBoolean(KEY_LAUNCHER_HIDDEN, false),
    )

    val isEnabled get() = mutableState.value.enabled
    val password get() = mutableState.value.password

    /** Verify the WebUI unlock password. */
    fun verifyPassword(candidate: String?): Boolean =
        !candidate.isNullOrBlank() && candidate == mutableState.value.password

    /** Change the WebUI password (never blank). */
    fun setPassword(value: String) {
        val normalized = value.trim()
        if (normalized.isEmpty()) return
        prefs.edit { putString(KEY_PASSWORD, normalized) }
        mutableState.update { it.copy(password = normalized) }
    }

    /** 选一个应用：把「它的图标+名字」钉一个桌面快捷方式，点它进管理 WebUI。 */
    fun setInjectApp(targetPackage: String?): Boolean = runCatching {
        setTarget(targetPackage)
        if (targetPackage == null) return true
        val pm = ksuApp.packageManager
        val appInfo = pm.getApplicationInfo(targetPackage, 0)
        val label = pm.getApplicationLabel(appInfo).toString()
        val bmp = pm.getApplicationIcon(appInfo).toBitmap()
        val intent = android.content.Intent(ksuApp, io.milksu.manager.ui.webui.manager.ManagerWebUIActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        val shortcut = androidx.core.content.pm.ShortcutInfoCompat.Builder(ksuApp, "inject_" + targetPackage)
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(bmp))
            .setIntent(intent)
            .build()
        androidx.core.content.pm.ShortcutManagerCompat.pushDynamicShortcut(ksuApp, shortcut)
        true
    }.onFailure { Log.e("Disguise", "setInjectApp failed", it) }.getOrDefault(false)

    fun setTarget(packageName: String?) {
        prefs.edit { if (packageName == null) remove(KEY_TARGET) else putString(KEY_TARGET, packageName) }
        mutableState.update { it.copy(targetPackage = packageName) }
    }

    /** Enable disguise: record target, hide launcher icon. */
    fun enable(targetPackage: String?) {
        if (targetPackage != null) setTarget(targetPackage)
        setLauncherHidden(true)
        prefs.edit { putBoolean(KEY_ENABLED, true) }
        mutableState.update { it.copy(enabled = true) }
    }

    /** Disable disguise: restore launcher icon. */
    fun disable() {
        setLauncherHidden(false)
        prefs.edit { putBoolean(KEY_ENABLED, false) }
        mutableState.update { it.copy(enabled = false) }
    }

    /** Hide or restore the launcher alias without touching the main activity. */
    fun setLauncherHidden(hidden: Boolean): Boolean {
        return runCatching {
            val pm = ksuApp.packageManager
            val desired = if (hidden) PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                          else PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            pm.setComponentEnabledSetting(launcherComponent, desired, PackageManager.DONT_KILL_APP)
            var state = pm.getComponentEnabledSetting(launcherComponent)
            var ok = if (hidden) state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                     else state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            // 部分安卓 13+ 需要 DISABLED_USER 才真正生效
            if (hidden && !ok) {
                pm.setComponentEnabledSetting(
                    launcherComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                    PackageManager.DONT_KILL_APP,
                )
                state = pm.getComponentEnabledSetting(launcherComponent)
                ok = state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            }
            Log.i("Disguise", "launcher hidden=$hidden ok=$ok state=$state")
            prefs.edit { putBoolean(KEY_LAUNCHER_HIDDEN, ok) }
            mutableState.update { it.copy(launcherHidden = ok) }
            ok
        }.onFailure {
            Log.e("Disguise", "failed to change launcher state to $hidden", it)
        }.getOrDefault(false)
    }

    fun isLauncherHidden(): Boolean =
        ksuApp.packageManager.getComponentEnabledSetting(launcherComponent) ==
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED

    fun refresh() {
        mutableState.update {
            it.copy(launcherHidden = isLauncherHidden())
        }
    }
}
