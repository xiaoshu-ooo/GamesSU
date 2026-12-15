package com.sukisu.nova.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.sukisu.nova.R
import com.sukisu.nova.data.disguise.DisguiseManager

/**
 * Restore entry via the dial code *#*#78#*#*.
 *
 * Android delivers `*#*#CODE#*#*` from the dialer as a `android.provider.Telephony.SECRET_CODE`
 * broadcast with data `android_secret_code://CODE`.
 */
class SecretCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val host = intent.data?.host ?: return
        if (host != "78") return

        if (DisguiseManager.isEnabled || DisguiseManager.isLauncherHidden()) {
            DisguiseManager.disable()
            if (!DisguiseManager.isLauncherHidden()) {
                DisguiseManager.setLauncherHidden(false)
            }
        }
        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        context.startActivity(launch)
        Toast.makeText(context, R.string.disguise_restored, Toast.LENGTH_SHORT).show()
    }
}
