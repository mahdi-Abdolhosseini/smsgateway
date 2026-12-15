package ir.smsgateway.app

import android.content.Context

/** All user settings: server address, pairing token, appearance, SIM choices. */
object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("gw", Context.MODE_PRIVATE)

    fun url(c: Context): String = sp(c).getString("url", "") ?: ""
    fun setUrl(c: Context, v: String) = sp(c).edit().putString("url", v).apply()

    fun token(c: Context): String = sp(c).getString("token", "") ?: ""
    fun paired(c: Context): Boolean = token(c).isNotEmpty() && url(c).isNotEmpty()
    fun savePairing(c: Context, token: String, agentId: String) =
        sp(c).edit().putString("token", token).putString("agent", agentId).apply()
    fun clearPairing(c: Context) = sp(c).edit().remove("token").remove("agent").apply()

    /** "run" = the user wants the service running (restored after reboot). */
    fun run(c: Context): Boolean = sp(c).getBoolean("run", true)
    fun setRun(c: Context, v: Boolean) = sp(c).edit().putBoolean("run", v).apply()

    fun autoStart(c: Context): Boolean = sp(c).getBoolean("auto", true)
    fun setAutoStart(c: Context, v: Boolean) = sp(c).edit().putBoolean("auto", v).apply()

    /** 0 = follow system, 1 = light, 2 = dark */
    fun themeMode(c: Context): Int = sp(c).getInt("theme", 0)
    fun setThemeMode(c: Context, v: Int) = sp(c).edit().putInt("theme", v).apply()

    /** 0 = small, 1 = normal, 2 = large */
    fun fontScale(c: Context): Int = sp(c).getInt("font", 1)
    fun setFontScale(c: Context, v: Int) = sp(c).edit().putInt("font", v).apply()

    /** history retention in days, 0 = forever */
    fun retention(c: Context): Int = sp(c).getInt("keep", 90)
    fun setRetention(c: Context, v: Int) = sp(c).edit().putInt("keep", v).apply()

    /** use the dialer + accessibility method when the official USSD API refuses */
    fun ussdFallback(c: Context): Boolean = sp(c).getBoolean("ussd_fb", true)
    fun setUssdFallback(c: Context, v: Boolean) = sp(c).edit().putBoolean("ussd_fb", v).apply()

    /** 0 = automatic (official API first, remembers when it fails), 1 = always the dialer method, 2 = official API only */
    fun ussdMode(c: Context): Int = sp(c).getInt("ussd_mode", 0)
    fun setUssdMode(c: Context, v: Int) = sp(c).edit().putInt("ussd_mode", v).apply()
    fun ussdApiBad(c: Context, slot: Int): Boolean = sp(c).getBoolean("ussd_api_bad_$slot", false)
    fun setUssdApiBad(c: Context, slot: Int, v: Boolean) = sp(c).edit().putBoolean("ussd_api_bad_$slot", v).apply()

    fun simEnabled(c: Context, slot: Int): Boolean = sp(c).getBoolean("sim_en_$slot", true)
    fun setSimEnabled(c: Context, slot: Int, v: Boolean) = sp(c).edit().putBoolean("sim_en_$slot", v).apply()
    fun simName(c: Context, slot: Int): String = sp(c).getString("sim_name_$slot", "") ?: ""
    fun setSimName(c: Context, slot: Int, v: String) = sp(c).edit().putString("sim_name_$slot", v).apply()
    fun simNumber(c: Context, slot: Int): String = sp(c).getString("sim_num_$slot", "") ?: ""
    fun setSimNumber(c: Context, slot: Int, v: String) = sp(c).edit().putString("sim_num_$slot", v).apply()
}
