package com.sukisu.nova.data.disguise

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.edit
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.graphics.drawable.toBitmap
import com.sukisu.nova.ksuApp
import com.sukisu.nova.ui.webui.manager.ManagerWebUIActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 伪装 / 注入：隐藏管理器入口并保留密码保护的 WebUI 入口。 */
object DisguiseManager {
    private const val PREFS = "disguise"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_TARGET = "target_package"
    private const val KEY_PASSWORD = "webui_password"
    private const val KEY_LAUNCHER_HIDDEN = "launcher_hidden"
    private const val KEY_ENABLED_ALIASES = "enabled_aliases"
    const val DEFAULT_PASSWORD = "917813"

    private val prefs get() = ksuApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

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

    fun verifyPassword(candidate: String?): Boolean =
        !candidate.isNullOrBlank() && candidate == mutableState.value.password

    fun setPassword(value: String) {
        val normalized = value.trim()
        if (normalized.isEmpty()) return
        prefs.edit { putString(KEY_PASSWORD, normalized) }
        mutableState.update { it.copy(password = normalized) }
    }

    fun setInjectApp(targetPackage: String?): Boolean = runCatching {
        setTarget(targetPackage)
        if (targetPackage == null) return true
        val pm = ksuApp.packageManager
        val appInfo = pm.getApplicationInfo(targetPackage, 0)
        val label = pm.getApplicationLabel(appInfo).toString()
        val bmp = pm.getApplicationIcon(appInfo).toBitmap()
        val intent = Intent(ksuApp, ManagerWebUIActivity::class.java)
            .putExtra("page", "disguise")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val shortcut = ShortcutInfoCompat.Builder(ksuApp, "inject_$targetPackage")
            .setShortLabel(label)
            .setLongLabel(label)
            .setIcon(IconCompat.createWithBitmap(bmp))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(ksuApp, shortcut)
        true
    }.onFailure { Log.e("Disguise", "setInjectApp failed", it) }.getOrDefault(false)

    fun setTarget(packageName: String?) {
        prefs.edit { if (packageName == null) remove(KEY_TARGET) else putString(KEY_TARGET, packageName) }
        mutableState.update { it.copy(targetPackage = packageName) }
    }

    fun enable(targetPackage: String?) {
        if (targetPackage != null) setTarget(targetPackage)
        setLauncherHidden(true)
        prefs.edit { putBoolean(KEY_ENABLED, true) }
        mutableState.update { it.copy(enabled = true) }
    }

    fun disable() {
        setLauncherHidden(false)
        prefs.edit { putBoolean(KEY_ENABLED, false) }
        mutableState.update { it.copy(enabled = false) }
    }

    private fun launcherAliases(): List<ComponentName> {
        val pm = ksuApp.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(ksuApp.packageName)
        val enabled = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
            .mapNotNull { it.activityInfo }
            .filter { it.name.contains("MainActivityAlias") }
            .map { ComponentName(it.packageName, it.name) }
        if (enabled.isNotEmpty()) return enabled.distinct()
        return listOf(
            "MainActivityAliasDefault", "MainActivityAlias", "MainActivityAliasLogo", "MainActivityAliasZako",
            "MainActivityAliasDefaultStatic", "MainActivityAliasStatic", "MainActivityAliasLogoStatic", "MainActivityAliasZakoStatic"
        ).map { ComponentName(ksuApp.packageName, "com.sukisu.nova.ui.$it") }
    }

    fun setLauncherHidden(hidden: Boolean): Boolean = runCatching {
        val pm = ksuApp.packageManager
        val all = launcherAliases()
        if (hidden) {
            val currentlyEnabled = all.filter {
                pm.getComponentEnabledSetting(it) != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }.map { it.className }.toSet()
            if (currentlyEnabled.isNotEmpty()) prefs.edit { putStringSet(KEY_ENABLED_ALIASES, currentlyEnabled) }
            all.forEach {
                pm.setComponentEnabledSetting(it, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
            }
        } else {
            val stored = prefs.getStringSet(KEY_ENABLED_ALIASES, emptySet()).orEmpty()
            val toEnable = stored.ifEmpty { setOf("MainActivityAliasDefault") }
            all.forEach {
                pm.setComponentEnabledSetting(
                    it,
                    if (it.className in toEnable) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
            prefs.edit { remove(KEY_ENABLED_ALIASES) }
        }
        prefs.edit { putBoolean(KEY_LAUNCHER_HIDDEN, hidden) }
        mutableState.update { it.copy(launcherHidden = hidden) }
        true
    }.onFailure { Log.e("Disguise", "launcher hide=$hidden failed", it) }.getOrDefault(false)

    fun isLauncherHidden(): Boolean = prefs.getBoolean(KEY_LAUNCHER_HIDDEN, false)
}
