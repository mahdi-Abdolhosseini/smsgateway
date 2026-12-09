package ir.smsgateway.app

import android.Manifest
import android.app.Dialog
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.os.PowerManager
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.Toast
import androidx.core.content.ContextCompat

/** Calls [f] with the new text after every change. */
fun EditText.onChanged(f: (String) -> Unit) {
    addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) { f(s?.toString() ?: "") }
    })
}

object UiUtil {
    fun color(c: Context, res: Int): Int = ContextCompat.getColor(c, res)

    fun tint(v: View, color: Int) {
        v.backgroundTintList = ColorStateList.valueOf(color)
    }

    fun toast(c: Context, s: String) = Toast.makeText(c, s, Toast.LENGTH_LONG).show()

    /** Dialogs do not inherit the layout direction of the app: force right-to-left. */
    fun rtl(d: Dialog) {
        d.window?.decorView?.layoutDirection = View.LAYOUT_DIRECTION_RTL
    }

    /** Connection status: text + color (green = connected, orange = connecting, red = not connected). */
    fun connState(c: Context): Pair<String, Int> {
        val green = color(c, R.color.green)
        val red = color(c, R.color.red)
        val orange = color(c, R.color.orange)
        if (Prefs.url(c).isEmpty()) return "آدرس سرور تنظیم نشده" to red
        if (!Prefs.paired(c)) return "قطع (جفت‌سازی نشده)" to red
        return when (GatewayService.state) {
            GatewayService.State.ONLINE -> "متصل به سرور" to green
            GatewayService.State.CONNECTING -> "در حال اتصال…" to orange
            GatewayService.State.ERROR -> GatewayService.detail.ifEmpty { "خطا در اتصال" } to red
            GatewayService.State.STOPPED -> GatewayService.detail.ifEmpty { "قطع (سرویس متوقف است)" } to red
        }
    }

    fun pairState(c: Context): Pair<String, Int> =
        if (Prefs.paired(c)) "جفت‌سازی با سرور انجام شده" to color(c, R.color.green)
        else "جفت‌سازی با سرور انجام نشده" to color(c, R.color.red)
}

object Perms {
    fun needed(): List<String> {
        val l = mutableListOf(
            Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE
        )
        if (Build.VERSION.SDK_INT >= 26) l.add(Manifest.permission.READ_PHONE_NUMBERS)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l
    }

    fun missing(c: Context): List<String> = needed().filter {
        ContextCompat.checkSelfPermission(c, it) != PackageManager.PERMISSION_GRANTED
    }

    fun title(p: String): String = when (p.substringAfterLast('.')) {
        "SEND_SMS" -> "ارسال پیامک"
        "RECEIVE_SMS" -> "دریافت پیامک"
        "READ_PHONE_STATE", "READ_PHONE_NUMBERS" -> "وضعیت و شماره سیم‌کارت"
        "CALL_PHONE" -> "تماس (برای USSD)"
        "POST_NOTIFICATIONS" -> "اعلان"
        else -> p
    }

    fun batteryOk(c: Context): Boolean {
        val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(c.packageName)
    }
}
