package ir.smsgateway.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.util.concurrent.locks.LockSupport

/**
 * Foreground service: long-polls the server for jobs (SMS / USSD), sends them on the requested SIM, logs
 * every message in the local database and reports the result. Also sends "hello" (enabled SIMs, signal,
 * battery) about every 45 seconds and uploads received messages.
 */
class GatewayService : Service() {
    enum class State { STOPPED, CONNECTING, ONLINE, ERROR }

    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile private var fails = 0            // consecutive connection failures (for the retry delay)
    @Volatile private var wakeNow = false      // set when the network comes back: stop waiting and retry at once
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var wakeLock: PowerManager.WakeLock? = null

    companion object {
        private const val CHANNEL = "gw"
        @Volatile var state: State = State.STOPPED
        @Volatile var detail: String = ""
        @Volatile var lastOk: Long = 0
        @Volatile var helloNow: Boolean = false

        fun start(c: Context) {
            detail = ""
            ContextCompat.startForegroundService(c, Intent(c, GatewayService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, GatewayService::class.java))
        }

        /** Tells the service to re-announce the SIM list at its next opportunity. */
        fun requestHello() { helloNow = true }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground("در حال اتصال…")
        if (!running) {
            running = true
            state = State.CONNECTING
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "smsgateway:loop").apply {
                setReferenceCounted(false); acquire()
            }
            thread = Thread({
                // if anything unexpected kills the loop, start it again instead of staying dead
                while (running) {
                    try {
                        loop()
                    } catch (t: Throwable) {
                        setState(State.ERROR, "خطای غیرمنتظره؛ تلاش دوباره…")
                        pause(5000)
                    }
                }
            }, "gw-loop").also { it.start() }
            watchNetwork()
        }
        return START_STICKY
    }

    /** When Wi-Fi / mobile data comes back, reconnect immediately instead of waiting for the retry timer. */
    private fun watchNetwork() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    fails = 0
                    helloNow = true
                    wakeNow = true
                    thread?.let { LockSupport.unpark(it) }
                }
            }
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb
            )
            netCb = cb
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        running = false
        netCb?.let {
            try { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } catch (e: Exception) { }
        }
        netCb = null
        thread?.interrupt()
        wakeLock?.let { if (it.isHeld) it.release() }
        state = State.STOPPED
        super.onDestroy()
    }

    private fun notification(text: String): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "اتصال به سرور", NotificationManager.IMPORTANCE_LOW))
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

    private fun setState(s: State, d: String) {
        val changed = s != state || d != detail
        state = s
        detail = d
        if (changed) {
            val text = when (s) {
                State.ONLINE -> "متصل به سرور"
                State.CONNECTING -> "در حال اتصال…"
                State.ERROR -> d.ifEmpty { "خطا در اتصال" }
                State.STOPPED -> "متوقف"
            }
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(1, notification(text))
        }
    }

    private fun handle(base: String, token: String, job: JSONObject) {
        val jobId = job.getString("id")
        val slot = job.optInt("slot", 0)
        val isUssd = job.optString("type", "sms") == "ussd"
        val to = job.optString("to", "")
        val text = job.optString("text", "")
        val user = job.optString("user", "")
        val raw = SimReader.read(this)
        val sim = raw.firstOrNull { it.slot == slot }
        val view = Sims.find(this, slot)
        val db = Db.get(this)
        if (!isUssd) {
            db.insert(
                "sent", jobId, user, to, slot, view?.number ?: "", view?.title() ?: "سیم ${slot + 1}",
                text, System.currentTimeMillis(), "sending"
            )
        }
        var reply = ""
        val (ok, err) = try {
            if (view != null && !view.enabled) false to "این سیم‌کارت در برنامه برای سرور غیرفعال شده است"
            else if (sim == null && raw.isNotEmpty()) false to "سیم‌کارت اسلات ${slot + 1} روی گوشی پیدا نشد"
            else if (isUssd) {
                val r = Ussd.run(this, sim, job.getString("code"))
                reply = r.third
                r.first to r.second
            } else SmsSender.send(this, sim, to, text)
        } catch (e: SecurityException) {
            false to "مجوز لازم داده نشده است (Restricted settings را بررسی کنید)"
        } catch (e: Exception) {
            false to "خطا: ${e.message}"
        }
        if (!isUssd) db.updateSent(jobId, if (ok) "sent" else "failed", err)
        val body = JSONObject().put("job_id", jobId).put("ok", ok).put("error", err).put("text", reply)
        for (attempt in 1..3) {
            try { Http.post("$base/api/agent/app/report", body, token); break }
            catch (e: Exception) { Thread.sleep(1500L * attempt) }
        }
    }

    private fun loop() {
        var lastHello = 0L
        var lastPrune = 0L
        while (running) {
            val base = Prefs.url(this)
            val token = Prefs.token(this)
            if (base.isEmpty() || token.isEmpty()) { setState(State.ERROR, "جفت‌سازی یا آدرس سرور تنظیم نشده است"); break }
            try {
                val now = System.currentTimeMillis()
                if (helloNow || now - lastHello > 45_000) {
                    helloNow = false
                    Http.post("$base/api/agent/app/hello", Sims.hello(this), token)
                    lastHello = now
                }
                Inbox.flush(this)
                if (now - lastPrune > 3_600_000) {
                    Db.get(this).prune(Prefs.retention(this))
                    lastPrune = now
                }
                val r = Http.post("$base/api/agent/app/poll", JSONObject(), token, 35_000)
                lastOk = System.currentTimeMillis()
                fails = 0
                setState(State.ONLINE, "")
                val job = r.optJSONObject("job")
                if (job != null) handle(base, token, job)
            } catch (e: HttpError) {
                if (e.code == 401) {
                    setState(State.ERROR, "جفت‌سازی نامعتبر شد؛ دوباره جفت‌سازی کنید")
                    Prefs.clearPairing(this)
                    break
                }
                setState(State.ERROR, "خطای سرور (${e.code}) — تلاش دوباره")
                fails++
                pause(retryDelay())
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                setState(State.ERROR, "ارتباط با سرور برقرار نیست — تلاش خودکار ادامه دارد")
                lastHello = 0
                fails++
                pause(retryDelay())
            }
        }
        running = false
        stopSelf()
    }

    /** 5 s, 10 s, 20 s, then 30 s between attempts while the server is unreachable (power cut, server restarting ...). */
    private fun retryDelay(): Long = minOf(30_000L, 5_000L shl minOf(maxOf(fails - 1, 0), 3))

    private fun pause(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (running) {
            val left = end - System.currentTimeMillis()
            if (left <= 0) return
            LockSupport.parkNanos(left * 1_000_000L)
            if (Thread.interrupted()) { running = false; return }
            if (wakeNow) { wakeNow = false; return }
        }
    }
}
