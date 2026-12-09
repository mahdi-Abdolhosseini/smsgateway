package ir.smsgateway.app

import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import java.util.concurrent.Executors

/** Home screen: connection button and state, counters, phone info and SIM cards. */
class DashboardFragment : Fragment(R.layout.fragment_dashboard) {
    private val ui = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var simSignature = ""
    private val tick = object : Runnable {
        override fun run() {
            refresh()
            ui.postDelayed(this, 1500)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        view.findViewById<MaterialButton>(R.id.btnConnect).setOnClickListener { onConnect() }
    }

    override fun onResume() {
        super.onResume()
        simSignature = ""
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
    }

    private fun onConnect() {
        val ctx = requireContext()
        if (Prefs.url(ctx).isEmpty()) {
            UiUtil.toast(ctx, "آدرس سرور تنظیم نشده است؛ به تنظیمات اتصال بروید")
            (activity as? MainActivity)?.openSettings()
            return
        }
        if (!Prefs.paired(ctx)) {
            askCode()
            return
        }
        if (GatewayService.state != GatewayService.State.STOPPED) {
            Prefs.setRun(ctx, false)
            GatewayService.stop(ctx)
        } else {
            Prefs.setRun(ctx, true)
            GatewayService.start(ctx)
        }
        refresh()
    }

    private fun askCode() {
        val ctx = requireContext()
        val et = EditText(ctx)
        et.inputType = InputType.TYPE_CLASS_NUMBER
        et.hint = "کد ۶ رقمی"
        et.layoutDirection = View.LAYOUT_DIRECTION_LTR
        val dialog = AlertDialog.Builder(ctx)
            .setTitle("جفت‌سازی با سرور")
            .setMessage("کد را از پنل بگیرید: دستگاه‌ها ← افزودن گوشی اندروید ← ساخت کد جفت‌سازی")
            .setView(et)
            .setPositiveButton("اتصال") { _, _ ->
                val code = Fmt.latin(et.text.toString()).trim()
                if (code.length != 6) {
                    UiUtil.toast(ctx, "کد باید ۶ رقم باشد")
                } else {
                    Pairing.pair(ctx, code) { _, msg -> UiUtil.toast(ctx, msg); refresh() }
                }
            }
            .setNegativeButton("انصراف", null)
            .show()
        UiUtil.rtl(dialog)
    }

    private fun refresh() {
        val v = view ?: return
        val ctx = context ?: return

        val (cs, cc) = UiUtil.connState(ctx)
        UiUtil.tint(v.findViewById(R.id.dotConn), cc)
        v.findViewById<TextView>(R.id.tvConnState).apply { text = cs; setTextColor(cc) }
        val last = if (GatewayService.lastOk > 0) "\nآخرین ارتباط موفق: " + Fmt.jalali(GatewayService.lastOk) else ""
        v.findViewById<TextView>(R.id.tvConnDetail).text =
            "سرور: " + Fmt.ltr(Prefs.url(ctx).ifEmpty { "—" }) + last
        val (ps, pc) = UiUtil.pairState(ctx)
        UiUtil.tint(v.findViewById(R.id.dotPair), pc)
        v.findViewById<TextView>(R.id.tvPairState).apply { text = ps; setTextColor(pc) }
        v.findViewById<MaterialButton>(R.id.btnConnect).text =
            if (Prefs.paired(ctx) && GatewayService.state != GatewayService.State.STOPPED) "قطع اتصال" else "اتصال"

        // phone
        val bat = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val plugged = (bat?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val appVer = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (e: Exception) { "" }
        v.findViewById<TextView>(R.id.tvModel).text = "مدل: ${Build.MANUFACTURER} ${Build.MODEL}"
        v.findViewById<TextView>(R.id.tvAndroid).text = "اندروید ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        v.findViewById<TextView>(R.id.tvBattery).text =
            "باتری: " + (if (pct >= 0) Fmt.fa("$pct٪") else "—") + (if (plugged) " (در حال شارژ)" else "")
        v.findViewById<TextView>(R.id.tvApp).text = "نسخه برنامه: " + Fmt.fa(appVer ?: "")
        v.findViewById<TextView>(R.id.tvLast).text =
            if (Perms.missing(ctx).isEmpty()) "مجوزها: کامل ✓" else "مجوزها: ناقص (تنظیمات ← مجوزها)"

        // counters + SIMs (database work off the main thread)
        val sims = Sims.all(ctx)
        val db = Db.get(ctx)
        io.execute {
            val c = db.counts()
            val perSim = sims.map { db.simCount("sent", it.slot) to db.simCount("recv", it.slot) }
            ui.post {
                val root = view ?: return@post
                root.findViewById<TextView>(R.id.tvSent).text = Fmt.fa(c.sent)
                root.findViewById<TextView>(R.id.tvSentToday).text = "امروز: " + Fmt.fa(c.sentToday)
                root.findViewById<TextView>(R.id.tvRecv).text = Fmt.fa(c.recv)
                root.findViewById<TextView>(R.id.tvRecvToday).text = "امروز: " + Fmt.fa(c.recvToday)
                root.findViewById<TextView>(R.id.tvExtra).text =
                    "ناموفق: " + Fmt.fa(c.failed) + "     |     در صف ارسال به سرور: " + Fmt.fa(c.pending)
                renderSims(root, sims, perSim)
            }
        }
    }

    private fun renderSims(root: View, sims: List<SimView>, counts: List<Pair<Int, Int>>) {
        val sig = sims.indices.joinToString("|") { i ->
            val s = sims[i]
            "${s.slot}:${s.title()}:${s.number}:${s.carrier}:${s.enabled}:${s.signal}:${counts[i].first}:${counts[i].second}"
        }
        if (sig == simSignature) return
        simSignature = sig
        val box = root.findViewById<LinearLayout>(R.id.simContainer)
        box.removeAllViews()
        root.findViewById<View>(R.id.tvNoSim).visibility = if (sims.isEmpty()) View.VISIBLE else View.GONE
        val inf = LayoutInflater.from(root.context)
        for (i in sims.indices) {
            val s = sims[i]
            val item = inf.inflate(R.layout.item_sim, box, false)
            item.findViewById<TextView>(R.id.tvSimTitle).text = s.title()
            item.findViewById<TextView>(R.id.tvSimChip).apply {
                text = if (s.enabled) "فعال برای سرور" else "غیرفعال"
                UiUtil.tint(this, UiUtil.color(root.context, if (s.enabled) R.color.green else R.color.gray))
            }
            item.findViewById<TextView>(R.id.tvSimInfo).text =
                (s.carrier.ifEmpty { "اپراتور نامشخص" }) + " · " +
                    (if (s.number.isNotEmpty()) Fmt.ltr(s.number) else "شماره ثبت نشده") +
                    " · آنتن " + Fmt.fa(s.signal) + " از ۴"
            item.findViewById<TextView>(R.id.tvSimCounts).text =
                "ارسال‌شده: " + Fmt.fa(counts[i].first) + "     |     دریافت‌شده: " + Fmt.fa(counts[i].second)
            box.addView(item)
        }
    }
}
