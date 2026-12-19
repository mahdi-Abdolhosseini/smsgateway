package ir.smsgateway.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the gateway service after the phone reboots (if paired and auto-start is on). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val a = intent.action
        // after a reboot, and after the app itself was updated (updating stops the service)
        if ((a == Intent.ACTION_BOOT_COMPLETED || a == Intent.ACTION_MY_PACKAGE_REPLACED) &&
            Prefs.paired(context) && Prefs.run(context) && Prefs.autoStart(context)
        ) {
            GatewayService.start(context)
        }
    }
}
