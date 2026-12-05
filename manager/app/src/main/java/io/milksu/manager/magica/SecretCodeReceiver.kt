package io.milksu.manager.magica

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import io.milksu.manager.R
import io.milksu.manager.data.disguise.DisguiseManager
import io.milksu.manager.ui.MainActivity

/**
 * Restore / management entry via the dial code *#*#78#*#*.
 *
 * Android delivers `*#*#CODE#*#*` from the dialer as a `android.provider.Telephony.SECRET_CODE`
 * broadcast with data `android_secret_code://CODE`, so host "91" matches the requested code.
 */
class SecretCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val host = intent.data?.host ?: return
        if (host != "78" && host != "91") return

        // Restore the launcher icon if it was hidden, then open the manager.
        if (DisguiseManager.isEnabled || DisguiseManager.isLauncherHidden()) {
            DisguiseManager.setLauncherHidden(false)
        }

        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(launch)

        Toast.makeText(context, R.string.disguise_restored, Toast.LENGTH_SHORT).show()
    }
}
