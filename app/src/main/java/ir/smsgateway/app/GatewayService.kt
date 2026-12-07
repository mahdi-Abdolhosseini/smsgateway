package ir.smsgateway.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject

/**
 * Foreground service: long-polls the computer for SMS jobs, sends them with SmsManager on the requested SIM
 * and reports the result. Also sends a "hello" (SIM list, signal, battery) about every 45 seconds.
 */
class GatewayService : Service() {
    @Volatile private var running = false
    private var thread: Thread? = null
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        private const val CHANNEL = "gw"
        @Volatile var status: String = "متوقف"

        fun start(c: Context) = ContextCompat.startForegroundService(c, Intent(c, GatewayService::class.java))
        fun stop(c: Context) { c.stopService(Intent(c, GatewayService::class.java)) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground("در حال اتصال…")
        if (!running) {
            running = true
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "smsgateway:loop").apply {
                setReferenceCounted(false); acquire()
            }
            thread = Thread({ loop() }, "gw-loop").also { it.start() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        thread?.interrupt()
        wakeLock?.let { if (it.isHeld) it.release() }
        status = "متوقف"
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "اتصال به کامپیوتر", NotificationManager.IMPORTANCE_LOW))
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("دروازه پیامک")
            .setContentText(text)
            .setOngoing(true)
            .build()
    }

    private fun goForeground(text: String) {
        val n = notification(text)
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun setStatus(s: String) {
        if (s == status) return
        status = s
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, notification(s))
    }

    private fun hello(base: String, token: String) {
        val sims = JSONArray()
        for (s in SimReader.read(this)) {
            sims.put(JSONObject().put("slot", s.slot).put("carrier", s.carrier).put("number", s.number)
                .put("signal", s.signal).put("state", s.state))
        }
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val body = JSONObject().put("sims", sims).put("battery", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
        Http.post("$base/api/agent/app/hello", body, token)
    }

    private fun handle(base: String, token: String, job: JSONObject) {
        val slot = job.optInt("slot", 0)
        val sims = SimReader.read(this)
        val sim = sims.firstOrNull { it.slot == slot }
        val isUssd = job.optString("type", "sms") == "ussd"
        var text = ""
        val (ok, err) = try {
            if (sim == null && sims.isNotEmpty()) false to "سیم‌کارت اسلات ${slot + 1} روی گوشی پیدا نشد"
            else if (isUssd) {
                val r = Ussd.run(this, sim, job.getString("code"))
                text = r.third
                r.first to r.second
            } else SmsSender.send(this, sim, job.getString("to"), job.getString("text"))
        } catch (e: SecurityException) {
            false to "مجوز لازم داده نشده است (Restricted settings را بررسی کنید)"
        } catch (e: Exception) {
            false to "خطا: ${e.message}"
        }
        val body = JSONObject().put("job_id", job.getString("id")).put("ok", ok).put("error", err).put("text", text)
        for (attempt in 1..3) {
            try { Http.post("$base/api/agent/app/report", body, token); break }
            catch (e: Exception) { Thread.sleep(1500L * attempt) }
        }
    }

    private fun loop() {
        var lastHello = 0L
        while (running) {
            val base = Prefs.url(this)
            val token = Prefs.token(this)
            if (base.isEmpty() || token.isEmpty()) { setStatus("جفت‌سازی نشده"); break }
            try {
                if (System.currentTimeMillis() - lastHello > 45_000) { hello(base, token); lastHello = System.currentTimeMillis() }
                Inbox.flush(this)
                val r = Http.post("$base/api/agent/app/poll", JSONObject(), token, 35_000)
                setStatus("متصل به کامپیوتر")
                val job = r.optJSONObject("job")
                if (job != null) handle(base, token, job)
            } catch (e: HttpError) {
                if (e.code == 401) { setStatus("توکن نامعتبر است؛ دوباره جفت‌سازی کنید"); break }
                setStatus("خطای سرور (${e.code})")
                pause(5000)
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                setStatus("ارتباط قطع است؛ تلاش دوباره…")
                lastHello = 0
                pause(5000)
            }
        }
        running = false
        stopSelf()
    }

    private fun pause(ms: Long) { try { Thread.sleep(ms) } catch (e: InterruptedException) { running = false } }
}
