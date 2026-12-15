package com.sukisu.nova.ui.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Re-apply the anti-brick guard after each unlock/boot. */
class GuardBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) return
        FormatGuard.init(context)
        GuardModule.applyOnStart()
    }
}
