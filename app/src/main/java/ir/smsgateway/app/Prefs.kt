package ir.smsgateway.app

import android.content.Context

/** Small wrapper around SharedPreferences: server address, agent token, "keep running" flag. */
object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("gw", Context.MODE_PRIVATE)

    fun url(c: Context): String = sp(c).getString("url", "") ?: ""
    fun token(c: Context): String = sp(c).getString("token", "") ?: ""
    fun run(c: Context): Boolean = sp(c).getBoolean("run", true)
    fun setRun(c: Context, v: Boolean) = sp(c).edit().putBoolean("run", v).apply()

    fun save(c: Context, url: String, token: String, agentId: String) =
        sp(c).edit().putString("url", url).putString("token", token).putString("agent", agentId).apply()

    fun clear(c: Context) = sp(c).edit().clear().apply()
}
