package ir.smsgateway.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** Receives every incoming SMS, queues it and tries to upload it to the computer right away. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return
        val from = parts[0].originatingAddress ?: ""
        val text = parts.joinToString("") { it.messageBody ?: "" }
        val timeSec = (parts[0].timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis()) / 1000

        // which SIM received it: subscription id -> physical slot
        val subId = intent.getIntExtra("subscription", intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1))
        val slot = SimReader.read(context).firstOrNull { it.subId == subId }?.slot
            ?: intent.getIntExtra("slot", 0)

        Inbox.add(context, slot, from, text, timeSec)
        val pending = goAsync()
        Thread {
            try { Inbox.flush(context) } finally { pending.finish() }
        }.start()
    }
}
