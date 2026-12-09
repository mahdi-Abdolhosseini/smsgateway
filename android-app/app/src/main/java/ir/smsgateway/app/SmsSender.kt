package ir.smsgateway.app

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object SmsSender {
    @Suppress("DEPRECATION")
    private fun manager(ctx: Context, sim: Sim?): SmsManager {
        if (Build.VERSION.SDK_INT >= 31) {
            val base = ctx.getSystemService(SmsManager::class.java)
            return if (sim == null) base else base.createForSubscriptionId(sim.subId)
        }
        return if (sim == null) SmsManager.getDefault() else SmsManager.getSmsManagerForSubscriptionId(sim.subId)
    }

    private fun describe(rc: Int) = when (rc) {
        1 -> "خطای عمومی ارسال (اعتبار یا شبکه سیم‌کارت را بررسی کنید)"
        2 -> "حالت پرواز روشن است"
        3 -> "پیام نامعتبر است"
        4 -> "سیم‌کارت آنتن ندارد"
        5 -> "سقف ارسال پیامک اندروید پر شده است"
        7, 8 -> "ارسال به این شماره مجاز نیست"
        else -> "خطای ارسال (کد $rc)"
    }

    /** Sends [text] (any length, Persian OK) and waits until the radio reports success or failure for every part. */
    fun send(ctx: Context, sim: Sim?, to: String, text: String): Pair<Boolean, String> {
        val mgr = manager(ctx, sim)
        val parts = mgr.divideMessage(text)
        val action = "ir.smsgateway.app.SENT_" + System.nanoTime()
        val latch = CountDownLatch(parts.size)
        val errors = Collections.synchronizedList(mutableListOf<String>())
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (resultCode != Activity.RESULT_OK) errors.add(describe(resultCode))
                latch.countDown()
            }
        }
        ContextCompat.registerReceiver(ctx, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            val sent = ArrayList<PendingIntent>()
            for (i in parts.indices) {
                sent.add(
                    PendingIntent.getBroadcast(
                        ctx, i, Intent(action).setPackage(ctx.packageName),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                )
            }
            if (parts.size == 1) mgr.sendTextMessage(to, null, text, sent[0], null)
            else mgr.sendMultipartTextMessage(to, null, parts, sent, null)
            if (!latch.await(40, TimeUnit.SECONDS)) return false to "پاسخی از شبکه نرسید"
        } finally {
            runCatching { ctx.unregisterReceiver(receiver) }
        }
        return if (errors.isEmpty()) true to "" else false to errors.first()
    }
}
