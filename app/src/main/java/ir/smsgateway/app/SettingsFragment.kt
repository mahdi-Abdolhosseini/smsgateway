package ir.smsgateway.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment

/** Settings: server connection, which SIMs are shared with the server, appearance, permissions, history. */
class SettingsFragment : Fragment(R.layout.fragment_settings) {
    private val ui = Handler(Looper.getMainLooper())
    private var simSignature = ""
    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updateStatus() }
    private val tick = object : Runnable {
        override fun run() {
            updateStatus()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onViewCreated(v: View, savedInstanceState: Bundle?) {
        val ctx = requireContext()
        val etUrl = v.findViewById<EditText>(R.id.etUrl)
        val etCode = v.findViewById<EditText>(R.id.etCode)
        etUrl.setText(Prefs.url(ctx))

        v.findViewById<Button>(R.id.btnSaveUrl).setOnClickListener {
            val u = Pairing.normalize(etUrl.text.toString())
            Prefs.setUrl(ctx, u)
            etUrl.setText(u)
            GatewayService.requestHello()
            UiUtil.toast(ctx, if (u.isEmpty()) "آدرس پاک شد" else "آدرس ذخیره شد")
            updateStatus()
        }
        v.findViewById<Button>(R.id.btnPair).setOnClickListener {
            val u = Pairing.normalize(etUrl.text.toString())
            val code = Fmt.latin(etCode.text.toString()).trim()
            if (u.isEmpty()) { UiUtil.toast(ctx, "اول آدرس سرور را وارد کنید"); return@setOnClickListener }
            if (code.length != 6) { UiUtil.toast(ctx, "کد جفت‌سازی باید ۶ رقم باشد"); return@setOnClickListener }
            Prefs.setUrl(ctx, u)
            Pairing.pair(ctx, code) { ok, msg ->
                UiUtil.toast(ctx, msg)
                if (ok) etCode.setText("")
                updateStatus()
            }
        }
        v.findViewById<Button>(R.id.btnTest).setOnClickListener {
            if (!Prefs.paired(ctx)) { UiUtil.toast(ctx, "اول آدرس را ذخیره و جفت‌سازی کنید"); return@setOnClickListener }
            Pairing.test(ctx) { _, msg -> UiUtil.toast(ctx, msg) }
        }
        v.findViewById<Button>(R.id.btnUnpair).setOnClickListener {
            val d = AlertDialog.Builder(ctx)
                .setTitle("لغو جفت‌سازی")
                .setMessage("اتصال این گوشی به سرور قطع می‌شود. ادامه می‌دهید؟")
                .setPositiveButton("لغو جفت‌سازی") { _, _ ->
                    Prefs.setRun(ctx, false)
                    GatewayService.stop(ctx)
                    Prefs.clearPairing(ctx)
                    updateStatus()
                }
                .setNegativeButton("انصراف", null).show()
            UiUtil.rtl(d)
        }
        v.findViewById<SwitchCompat>(R.id.swAuto).apply {
            isChecked = Prefs.autoStart(ctx)
            setOnCheckedChangeListener { _, b -> Prefs.setAutoStart(ctx, b) }
        }

        // appearance
        val rgTheme = v.findViewById<RadioGroup>(R.id.rgTheme)
        rgTheme.check(listOf(R.id.rbThemeSys, R.id.rbThemeLight, R.id.rbThemeDark)[Prefs.themeMode(ctx).coerceIn(0, 2)])
        rgTheme.setOnCheckedChangeListener { _, id ->
            Prefs.setThemeMode(ctx, when (id) { R.id.rbThemeLight -> 1; R.id.rbThemeDark -> 2; else -> 0 })
            App.applyTheme(ctx)
        }
        val rgFont = v.findViewById<RadioGroup>(R.id.rgFont)
        rgFont.check(listOf(R.id.rbFontS, R.id.rbFontM, R.id.rbFontL)[Prefs.fontScale(ctx).coerceIn(0, 2)])
        rgFont.setOnCheckedChangeListener { _, id ->
            Prefs.setFontScale(ctx, when (id) { R.id.rbFontS -> 0; R.id.rbFontL -> 2; else -> 1 })
            activity?.recreate()
        }

        // permissions
        v.findViewById<Button>(R.id.btnPerms).setOnClickListener {
            val m = Perms.missing(ctx)
            if (m.isEmpty()) UiUtil.toast(ctx, "همه مجوزها داده شده است") else permLauncher.launch(m.toTypedArray())
        }
        v.findViewById<Button>(R.id.btnBattery).setOnClickListener {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
        }
        v.findViewById<Button>(R.id.btnAppInfo).setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        }

        // USSD fallback
        v.findViewById<SwitchCompat>(R.id.swUssdFb).apply {
            isChecked = Prefs.ussdFallback(ctx)
            setOnCheckedChangeListener { _, b -> Prefs.setUssdFallback(ctx, b) }
        }
        val rgUssd = v.findViewById<RadioGroup>(R.id.rgUssd)
        rgUssd.check(listOf(R.id.rbU0, R.id.rbU1, R.id.rbU2)[Prefs.ussdMode(ctx).coerceIn(0, 2)])
        rgUssd.setOnCheckedChangeListener { _, id ->
            Prefs.setUssdMode(ctx, when (id) { R.id.rbU1 -> 1; R.id.rbU2 -> 2; else -> 0 })
            for (slot in 0..3) Prefs.setUssdApiBad(ctx, slot, false)      // forget what was learned
        }
        v.findViewById<Button>(R.id.btnAcc).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        // history
        val rgKeep = v.findViewById<RadioGroup>(R.id.rgKeep)
        rgKeep.check(when (Prefs.retention(ctx)) { 30 -> R.id.rbK30; 365 -> R.id.rbK365; 0 -> R.id.rbK0; else -> R.id.rbK90 })
        rgKeep.setOnCheckedChangeListener { _, id ->
            Prefs.setRetention(ctx, when (id) { R.id.rbK30 -> 30; R.id.rbK365 -> 365; R.id.rbK0 -> 0; else -> 90 })
        }
        v.findViewById<Button>(R.id.btnClear).setOnClickListener {
            val d = AlertDialog.Builder(ctx)
                .setTitle("پاک کردن تاریخچه")
                .setMessage("همه پیام‌های ارسال‌شده و دریافت‌شده از روی گوشی پاک می‌شود (پیام‌های هنوز ارسال‌نشده به سرور حفظ می‌شوند). ادامه می‌دهید؟")
                .setPositiveButton("پاک کن") { _, _ -> Db.get(ctx).clearHistory(); UiUtil.toast(ctx, "تاریخچه پاک شد") }
                .setNegativeButton("انصراف", null).show()
            UiUtil.rtl(d)
        }
        val ver = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (e: Exception) { "" }
        v.findViewById<TextView>(R.id.tvAbout).text = "دروازه پیامک · نسخه " + Fmt.fa(ver ?: "")

        buildSims(v)
        updateStatus()
    }

    override fun onResume() {
        super.onResume()
        view?.let { buildSims(it) }
        ui.post(tick)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
    }

    private fun updateStatus() {
        val v = view ?: return
        val ctx = context ?: return
        val (cs, cc) = UiUtil.connState(ctx)
        UiUtil.tint(v.findViewById(R.id.dotSetConn), cc)
        v.findViewById<TextView>(R.id.tvSetConn).apply { text = "اتصال: $cs"; setTextColor(cc) }
        val (ps, pc) = UiUtil.pairState(ctx)
        UiUtil.tint(v.findViewById(R.id.dotSetPair), pc)
        v.findViewById<TextView>(R.id.tvSetPair).apply { text = ps; setTextColor(pc) }

        v.findViewById<TextView>(R.id.tvUssd).text =
            if (UssdAccessibilityService.enabled(ctx)) "سرویس دسترسی‌پذیری: روشن ✓" else "سرویس دسترسی‌پذیری: خاموش (برای USSD جایگزین لازم است)"

        val miss = Perms.missing(ctx).map { Perms.title(it) }.distinct()
        val battery = if (Perms.batteryOk(ctx)) "بهینه‌سازی باتری: خاموش ✓" else "بهینه‌سازی باتری روشن است؛ ممکن است سیستم سرویس را ببندد"
        v.findViewById<TextView>(R.id.tvPerm).text =
            (if (miss.isEmpty()) "مجوزها: کامل ✓" else "مجوزهای ناقص: " + miss.joinToString("، ")) + "\n" + battery
    }

    /** One card per detected SIM: on/off for the server, display name and number. Rebuilt only when the SIM list changes. */
    private fun buildSims(root: View) {
        val ctx = requireContext()
        val sims = Sims.all(ctx)
        val sig = sims.joinToString("|") { "${it.slot}:${it.carrier}:${it.state}" }
        if (sig == simSignature) return
        simSignature = sig
        val box = root.findViewById<LinearLayout>(R.id.simSettings)
        box.removeAllViews()
        root.findViewById<View>(R.id.tvNoSim2).visibility = if (sims.isEmpty()) View.VISIBLE else View.GONE
        val inf = LayoutInflater.from(ctx)
        for (s in sims) {
            val item = inf.inflate(R.layout.item_sim_setting, box, false)
            val slot = s.slot
            item.findViewById<SwitchCompat>(R.id.swSim).apply {
                text = "سیم ${slot + 1} · " + s.carrier.ifEmpty { "اپراتور نامشخص" }
                isChecked = Prefs.simEnabled(ctx, slot)
                setOnCheckedChangeListener { _, b ->
                    Prefs.setSimEnabled(ctx, slot, b)
                    GatewayService.requestHello()
                }
            }
            val detected = SimReader.read(ctx).firstOrNull { it.slot == slot }?.number ?: ""
            item.findViewById<TextView>(R.id.tvSimHead).text =
                if (detected.isNotEmpty()) "شماره شناسایی‌شده: " + Fmt.ltr(detected) else "اندروید شماره این سیم‌کارت را نداد؛ در صورت نیاز پایین وارد کنید"
            item.findViewById<EditText>(R.id.etSimName).apply {
                setText(Prefs.simName(ctx, slot))
                onChanged { Prefs.setSimName(ctx, slot, it.trim()); GatewayService.requestHello() }
            }
            item.findViewById<EditText>(R.id.etSimNumber).apply {
                setText(Prefs.simNumber(ctx, slot))
                onChanged { Prefs.setSimNumber(ctx, slot, Fmt.latin(it).trim()); GatewayService.requestHello() }
            }
            box.addView(item)
        }
    }
}
