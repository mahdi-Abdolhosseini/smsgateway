package ir.smsgateway.app

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Shared state between [Ussd] and the accessibility service that reads the USSD dialog. */
object UssdBridge {
    class Waiter {
        val latch = CountDownLatch(1)
        @Volatile var text = ""
    }

    @Volatile var waiting: Waiter? = null
    /** true while a USSD menu dialog with an input field is still open on the phone */
    @Volatile var sessionOpen = false
}

class UssdRes(val ok: Boolean, val err: String, val text: String, val failCode: Int = 0)

/**
 * Runs USSD codes. First the official API (TelephonyManager.sendUssdRequest). Many phones/operators answer it with
 * failure code -1; then, if the accessibility service is switched on, the code is dialled through the phone app and
 * the reply is read from the dialog (this path also supports menu follow-ups such as "1").
 * Returns (ok, error, replyText).
 */
object Ussd {
    fun run(ctx: Context, sim: Sim?, code: String): Triple<Boolean, String, String> {
        val slot = sim?.slot ?: -1
        val mode = Prefs.ussdMode(ctx)
        val dialerReady = mode != 2 && Prefs.ussdFallback(ctx) && UssdAccessibilityService.instance != null
        val followUp = code.length <= 3 && code.all { it.isDigit() || it == '#' }

        // a menu dialog is already open on the phone: answer it there
        if (dialerReady && UssdBridge.sessionOpen && followUp) {
            val d = dialer(ctx, sim, code)
            if (d.ok) return Triple(true, "", d.text)
        }
        // chosen / learned: go straight to the dialer method
        if (dialerReady && (mode == 1 || (mode == 0 && Prefs.ussdApiBad(ctx, slot)))) {
            val d = dialer(ctx, sim, code)
            if (d.ok) return Triple(true, "", d.text)
            val r = api(ctx, sim, code)
            return if (r.ok) Triple(true, "", r.text) else Triple(false, "روش جایگزین: ${d.err} | روش رسمی: ${r.err}", "")
        }
        var r = api(ctx, sim, code)
        if (!r.ok && r.failCode == -1) {            // one more try: the first request after idle often fails
            try { Thread.sleep(2000) } catch (e: InterruptedException) { }
            r = api(ctx, sim, code)
        }
        if (r.ok) return Triple(true, "", r.text)
        if (dialerReady) {
            val d = dialer(ctx, sim, code)
            if (d.ok) {
                if (slot >= 0) Prefs.setUssdApiBad(ctx, slot, true)     // next time start with the method that works
                return Triple(true, "", d.text)
            }
            return Triple(false, "${r.err} | روش جایگزین: ${d.err}", "")
        }
        val hint = if (mode != 2 && Prefs.ussdFallback(ctx)) " (برای روش جایگزین: تنظیمات اپ ← «USSD جایگزین» ← روشن کردن سرویس دسترسی‌پذیری)" else ""
        return Triple(false, r.err + hint, "")
    }

    @SuppressLint("MissingPermission")
    private fun api(ctx: Context, sim: Sim?, code: String): UssdRes {
        if (Build.VERSION.SDK_INT < 26) return UssdRes(false, "USSD نیاز به اندروید ۸ یا بالاتر دارد", "")
        return try {
            val base = ctx.getSystemService(TelephonyManager::class.java)
            val tm = if (sim != null) base.createForSubscriptionId(sim.subId) else base
            val latch = CountDownLatch(1)
            var result = UssdRes(false, "پاسخی از شبکه نرسید", "")
            val cb = object : TelephonyManager.UssdResponseCallback() {
                override fun onReceiveUssdResponse(t: TelephonyManager, request: String, response: CharSequence) {
                    result = UssdRes(true, "", response.toString()); latch.countDown()
                }

                override fun onReceiveUssdResponseFailed(t: TelephonyManager, request: String, failureCode: Int) {
                    val why = when (failureCode) {
                        -1 -> "شبکه یا گوشی درخواست USSD را رد کرد (کد -۱)"
                        -2 -> "سرویس USSD روی این سیم‌کارت در دسترس نیست (کد -۲)"
                        else -> "خطای USSD (کد $failureCode)"
                    }
                    result = UssdRes(false, why, "", failureCode); latch.countDown()
                }
            }
            tm.sendUssdRequest(code, cb, Handler(Looper.getMainLooper()))
            latch.await(45, TimeUnit.SECONDS)
            result
        } catch (e: SecurityException) {
            UssdRes(false, "مجوز تماس (CALL_PHONE) داده نشده است", "")
        } catch (e: Exception) {
            UssdRes(false, "خطا: ${e.message}", "")
        }
    }

    @SuppressLint("MissingPermission")
    private fun accountFor(ctx: Context, sim: Sim?): PhoneAccountHandle? {
        if (sim == null || Build.VERSION.SDK_INT < 30) return null
        return try {
            val tel = ctx.getSystemService(TelecomManager::class.java) ?: return null
            val tm = ctx.getSystemService(TelephonyManager::class.java) ?: return null
            tel.callCapablePhoneAccounts.firstOrNull { tm.getSubscriptionId(it) == sim.subId }
        } catch (e: Exception) {
            null
        }
    }

    /** Dials the code through the phone app and reads the answer from the dialog via the accessibility service. */
    @SuppressLint("MissingPermission")
    private fun dialer(ctx: Context, sim: Sim?, code: String): UssdRes {
        val svc = UssdAccessibilityService.instance ?: return UssdRes(false, "سرویس دسترسی‌پذیری روشن نیست", "")
        val w = UssdBridge.Waiter()
        UssdBridge.waiting = w
        try {
            var replied = false
            val followUp = code.length <= 3 && code.all { it.isDigit() || it == '#' }
            if (UssdBridge.sessionOpen && followUp) replied = svc.replyToDialog(code)
            if (!replied) {
                UssdBridge.sessionOpen = false
                val tel = ctx.getSystemService(TelecomManager::class.java)
                val extras = Bundle()
                accountFor(ctx, sim)?.let { extras.putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) }
                tel.placeCall(Uri.parse("tel:" + Uri.encode(code)), extras)
            }
            if (!w.latch.await(35, TimeUnit.SECONDS)) {
                return UssdRes(false, "پاسخی روی صفحه گوشی ظاهر نشد (صفحه روشن و قفل‌نشده باشد)", "")
            }
            return UssdRes(true, "", w.text)
        } catch (e: SecurityException) {
            return UssdRes(false, "مجوز تماس (CALL_PHONE) داده نشده است", "")
        } catch (e: Exception) {
            return UssdRes(false, "خطا: ${e.message}", "")
        } finally {
            UssdBridge.waiting = null
        }
    }
}
