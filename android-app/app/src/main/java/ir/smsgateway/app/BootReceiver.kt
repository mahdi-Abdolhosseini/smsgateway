package ir.smsgateway.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the gateway service after the phone reboots (if paired and auto-start is on). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Prefs.paired(context) && Prefs.run(context) && Prefs.autoStart(context)) {
            GatewayService.start(context)
        }
    }
}
