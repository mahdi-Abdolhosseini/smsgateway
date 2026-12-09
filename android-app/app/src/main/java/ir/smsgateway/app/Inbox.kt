package ir.smsgateway.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Uploads received messages that are still "pending" in the local database to the server. */
object Inbox {
    private val lock = Any()

    /** Returns true if nothing is left to upload. */
    fun flush(c: Context): Boolean {
        return synchronized(lock) { doFlush(c) }
    }

    private fun doFlush(c: Context): Boolean {
        val base = Prefs.url(c)
        val token = Prefs.token(c)
        if (base.isEmpty() || token.isEmpty()) return false
        val db = Db.get(c)
        val rows = db.pendingRecv(100)
        if (rows.isEmpty()) return true
        val arr = JSONArray()
        for (r in rows) {
            arr.put(JSONObject().put("slot", r.slot).put("from", r.from).put("text", r.text).put("time", r.ts / 1000).put("uid", r.uid))
        }
        return try {
            val res = Http.post("$base/api/agent/app/inbox", JSONObject().put("messages", arr), token)
            val owners = ArrayList<String>()
            val o = res.optJSONArray("owners")
            for (i in rows.indices) owners.add(o?.optString(i, "") ?: "")
            db.markUploaded(rows.map { it.id }, owners)
            rows.size < 100
        } catch (e: Exception) {
            false
        }
    }
}
