package ir.smsgateway.app

import android.content.Context
import android.os.BatteryManager
import org.json.JSONArray
import org.json.JSONObject

/** A SIM as the user sees it: detected data merged with the user's own name / number / on-off choice. */
data class SimView(
    val slot: Int, val subId: Int, val carrier: String, val number: String, val label: String,
    val enabled: Boolean, val signal: Int, val state: String
) {
    fun title(): String = label.ifEmpty { "سیم ${slot + 1}" }
}

object Sims {
    fun all(c: Context): List<SimView> = SimReader.read(c).map { s ->
        SimView(
            s.slot, s.subId, s.carrier, Prefs.simNumber(c, s.slot).ifEmpty { s.number },
            Prefs.simName(c, s.slot), Prefs.simEnabled(c, s.slot), s.signal, s.state
        )
    }

    fun find(c: Context, slot: Int): SimView? = all(c).firstOrNull { it.slot == slot }

    /** The "hello" body: only SIMs that are switched on are announced to the server. */
    fun hello(c: Context): JSONObject {
        val sims = JSONArray()
        for (s in all(c)) {
            if (!s.enabled) continue
            sims.put(
                JSONObject().put("slot", s.slot).put("carrier", s.carrier).put("number", s.number)
                    .put("label", s.label).put("signal", s.signal).put("state", s.state)
            )
        }
        val bm = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return JSONObject().put("sims", sims).put("battery", bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY))
    }
}
