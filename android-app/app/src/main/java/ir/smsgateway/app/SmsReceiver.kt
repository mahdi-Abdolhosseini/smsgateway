package ir.smsgateway.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

/** Receives every incoming SMS, stores it locally (status "pending") and uploads it to the server. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return
        val from = parts[0].originatingAddress ?: ""
        val text = parts.joinToString("") { it.messageBody ?: "" }
        val ts = parts[0].timestampMillis.takeIf { it > 0 } ?: System.currentTimeMillis()

        // which SIM received it: subscription id -> physical slot
        val subId = intent.getIntExtra("subscription", intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1))
        val sims = SimReader.read(context)
        val slot = sims.firstOrNull { it.subId == subId }?.slot ?: intent.getIntExtra("slot", 0)
        val view = Sims.find(context, slot)

        Db.get(context).insert(
            "recv", "${ts}_${System.nanoTime()}", "", from, slot, view?.number ?: "",
            view?.title() ?: "سیم ${slot + 1}", text, ts, "pending"
        )
        val pending = goAsync()
        Thread {
            try { Inbox.flush(context) } finally { pending.finish() }
        }.start()
    }
}
