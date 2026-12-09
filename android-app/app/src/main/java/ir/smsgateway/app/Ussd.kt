package ir.smsgateway.app

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Runs a USSD code on a SIM (Android 8+, needs the CALL_PHONE permission). Returns (ok, error, replyText). */
object Ussd {
    @SuppressLint("MissingPermission")
    fun run(ctx: Context, sim: Sim?, code: String): Triple<Boolean, String, String> {
        if (Build.VERSION.SDK_INT < 26) return Triple(false, "USSD نیاز به اندروید ۸ یا بالاتر دارد", "")
        return try {
            val base = ctx.getSystemService(TelephonyManager::class.java)
            val tm = if (sim != null) base.createForSubscriptionId(sim.subId) else base
            val latch = CountDownLatch(1)
            var result = Triple(false, "پاسخی از شبکه نرسید", "")
            val cb = object : TelephonyManager.UssdResponseCallback() {
                override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) {
                    result = Triple(true, "", response.toString()); latch.countDown()
                }

                override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) {
                    result = Triple(false, "شبکه یا گوشی USSD را رد کرد (کد $failureCode)", ""); latch.countDown()
                }
            }
            tm.sendUssdRequest(code, cb, Handler(Looper.getMainLooper()))
            latch.await(45, TimeUnit.SECONDS)
            result
        } catch (e: SecurityException) {
            Triple(false, "مجوز تماس (CALL_PHONE) داده نشده است", "")
        } catch (e: Exception) {
            Triple(false, "خطا: ${e.message}", "")
        }
    }
}
