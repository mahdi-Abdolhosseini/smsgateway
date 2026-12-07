package ir.smsgateway.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONObject

class MainActivity : AppCompatActivity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var tvStatus: TextView
    private lateinit var tvInfo: TextView
    private lateinit var groupPair: View
    private lateinit var groupPaired: View
    private lateinit var etServer: EditText
    private lateinit var etCode: EditText
    private lateinit var btnToggle: Button

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }
    private val ticker = object : Runnable {
        override fun run() { refresh(); ui.postDelayed(this, 2000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        tvStatus = findViewById(R.id.tvStatus)
        tvInfo = findViewById(R.id.tvInfo)
        groupPair = findViewById(R.id.groupPair)
        groupPaired = findViewById(R.id.groupPaired)
        etServer = findViewById(R.id.etServer)
        etCode = findViewById(R.id.etCode)
        btnToggle = findViewById(R.id.btnToggle)

        findViewById<Button>(R.id.btnPair).setOnClickListener { pair() }
        findViewById<Button>(R.id.btnPerms).setOnClickListener { askPermissions() }
        findViewById<Button>(R.id.btnBattery).setOnClickListener {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btnAppInfo).setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        btnToggle.setOnClickListener {
            if (Prefs.run(this)) { Prefs.setRun(this, false); GatewayService.stop(this) }
            else { Prefs.setRun(this, true); GatewayService.start(this) }
            refresh()
        }
        findViewById<Button>(R.id.btnUnpair).setOnClickListener {
            GatewayService.stop(this); Prefs.clear(this); refresh()
        }

        askPermissions()
        if (Prefs.token(this).isNotEmpty() && Prefs.run(this)) GatewayService.start(this)
    }

    override fun onResume() { super.onResume(); ui.post(ticker) }
    override fun onPause() { super.onPause(); ui.removeCallbacks(ticker) }

    private fun needed(): List<String> {
        val l = mutableListOf(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE)
        if (Build.VERSION.SDK_INT >= 26) l.add(Manifest.permission.READ_PHONE_NUMBERS)
        if (Build.VERSION.SDK_INT >= 33) l.add(Manifest.permission.POST_NOTIFICATIONS)
        return l
    }

    private fun missing() = needed().filter {
        ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
    }

    private fun askPermissions() {
        val m = missing()
        if (m.isNotEmpty()) permLauncher.launch(m.toTypedArray())
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun normalize(s: String): String {
        var u = s.trim().trimEnd('/')
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        return u
    }

    private fun pair() {
        val server = normalize(etServer.text.toString())
        val code = etCode.text.toString().trim()
        if (server.isEmpty() || code.length != 6) { toast("آدرس و کد ۶ رقمی را وارد کنید"); return }
        Thread {
            try {
                val body = JSONObject().put("code", code).put("name", "${Build.MANUFACTURER} ${Build.MODEL}")
                val r = Http.post("$server/api/agent/app/pair", body, null)
                Prefs.save(this, server, r.getString("token"), r.getString("agent_id"))
                Prefs.setRun(this, true)
                GatewayService.start(this)
                ui.post { refresh(); toast("جفت‌سازی انجام شد") }
            } catch (e: HttpError) {
                ui.post { toast(if (e.message.isNullOrEmpty()) "خطا (${e.code})" else e.message!!) }
            } catch (e: Exception) {
                ui.post { toast("اتصال به کامپیوتر برقرار نشد؛ آدرس و شبکه (Wi‑Fi یکسان) را بررسی کنید") }
            }
        }.start()
    }

    private fun refresh() {
        val paired = Prefs.token(this).isNotEmpty()
        groupPair.visibility = if (paired) View.GONE else View.VISIBLE
        groupPaired.visibility = if (paired) View.VISIBLE else View.GONE
        btnToggle.text = if (Prefs.run(this)) "توقف سرویس" else "شروع سرویس"
        tvStatus.text = if (paired) "وضعیت: ${GatewayService.status}" else "وضعیت: جفت‌سازی نشده"

        val sb = StringBuilder()
        val miss = missing()
        if (miss.isNotEmpty()) sb.append("مجوزهای ناقص: ").append(miss.joinToString { it.substringAfterLast('.') }).append("\n\n")
        val sims = SimReader.read(this)
        if (sims.isEmpty()) sb.append("سیم‌کارتی خوانده نشد (مجوز یا سیم‌کارت را بررسی کنید).")
        else sims.forEach {
            sb.append("سیم ${it.slot + 1}: ${it.carrier.ifEmpty { "—" }} · ${it.number.ifEmpty { "شماره نامشخص" }} · آنتن ${it.signal} از ۴\n")
        }
        if (paired) sb.append("\n\nسرور: ").append(Prefs.url(this))
        tvInfo.text = sb.toString()
    }
}
