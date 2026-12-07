package ir.smsgateway.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the gateway service after the phone reboots (if it was paired and switched on). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Prefs.token(context).isNotEmpty() && Prefs.run(context)) {
            GatewayService.start(context)
        }
    }
}
