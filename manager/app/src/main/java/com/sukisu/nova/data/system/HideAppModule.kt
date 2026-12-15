package com.sukisu.nova.data.system

import android.content.Context
import android.util.Base64
import com.sukisu.nova.ksuApp
import com.sukisu.nova.ui.util.createRootShell
import org.json.JSONArray
import org.json.JSONObject

/**
 * Built-in "hide apps" module scaffolding.
 *
 * The hidden-apps list lives under the module config path `/data/adb/modules/youxiyc/`. The actual
 * hiding is performed by the module's own scripts; the manager only writes the config so the module
 * picks it up on the next boot (or via its webroot config page).
 */
object HideAppModule {
    private const val PREFS = "gamessu_hide_apps"
    private const val KEY_ENABLED = "enabled"

    fun isHideEnabled(): Boolean =
        ksuApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setHideEnabled(enabled: Boolean) {
        ksuApp.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ENABLED, enabled).apply()
    }

    const val MODULE_ID = "youxiyc"
    const val MODULE_DIR = "/data/adb/modules/$MODULE_ID"
    const val CONFIG_PATH = "$MODULE_DIR/config.json"
    const val PROP_PATH = "$MODULE_DIR/module.prop"
    const val WEBROOT_DIR = "$MODULE_DIR/webroot"

    private val SERVICE_SH = """
        #!/system/bin/sh
        MODDIR=${'$'}{0%/*}
        HIDDEN="${'$'}MODDIR/hidden.txt"
        APPLIED="${'$'}MODDIR/applied.txt"
        [ -f "${'$'}HIDDEN" ] || : > "${'$'}HIDDEN"
        [ -f "${'$'}APPLIED" ] || : > "${'$'}APPLIED"
        while IFS= read -r pkg; do
          [ -n "${'$'}pkg" ] && { pm enable "${'$'}pkg" >/dev/null 2>&1; pm unhide "${'$'}pkg" >/dev/null 2>&1; }
        done < "${'$'}APPLIED"
        while IFS= read -r pkg; do
          [ -n "${'$'}pkg" ] && { pm disable-user --user 0 "${'$'}pkg" >/dev/null 2>&1 || pm hide "${'$'}pkg" >/dev/null 2>&1; }
        done < "${'$'}HIDDEN"
        cp "${'$'}HIDDEN" "${'$'}APPLIED"
    """.trimIndent()

    fun ensureModule(): Boolean = runCatching {
        val shell = createRootShell(true)
        val mkdir = "mkdir -p $WEBROOT_DIR"
        shell.newJob().add(mkdir).exec()
        // module.prop
        val prop = "cat > $PROP_PATH <<'EOF'\n" +
            "id=youxiyc\n" +
            "name=Youxiyc Hide Apps\n" +
            "version=1.0\n" +
            "versionCode=1\n" +
            "author=GamesSU\n" +
            "description=Hide apps configured from the GamesSU manager\n" +
            "EOF"
        shell.newJob().add(prop).exec()
        val b64 = Base64.encodeToString(SERVICE_SH.toByteArray(), Base64.NO_WRAP)
        shell.newJob().add("echo $b64 | base64 -d > $MODULE_DIR/service.sh && chmod 755 $MODULE_DIR/service.sh").exec()
        true
    }.getOrDefault(false)

    /** Read the hidden apps list as a JSON array of package names. */
    fun readHiddenApps(): List<String> = runCatching {
        val shell = createRootShell(true)
        val out = shell.newJob().add("cat $CONFIG_PATH 2>/dev/null").to(ArrayList(), null).exec().out
        val text = out.joinToString("\n").trim()
        if (text.isBlank()) return emptyList()
        val arr = JSONArray(text)
        (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
    }.getOrDefault(emptyList())

    /** Write the hidden apps list as a JSON array. Returns true on success. */
    fun writeHiddenApps(packages: Collection<String>): Boolean = runCatching {
        ensureModule()
        val shell = createRootShell(true)
        val arr = JSONArray()
        packages.filter(String::isNotBlank).distinct().forEach(arr::put)
        val escaped = arr.toString().replace("'", "'\\''")
        val cmd = "printf '%s' '$escaped' > $CONFIG_PATH"
        val result = shell.newJob().add(cmd).exec()
        val txt = packages.filter(String::isNotBlank).distinct().joinToString("\n")
        val b64txt = Base64.encodeToString(txt.toByteArray(), Base64.NO_WRAP)
        shell.newJob().add("echo $b64txt | base64 -d > $MODULE_DIR/hidden.txt").exec()
        result.isSuccess
    }.getOrDefault(false)
}
