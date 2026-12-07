package ir.smsgateway.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Incoming SMS are stored in a small persistent queue first, then uploaded to the computer.
 * Nothing is lost if the computer is unreachable: the queue is retried by the service loop.
 */
object Inbox {
    private const val KEY = "inbox_queue"
    private fun sp(c: Context) = c.getSharedPreferences("gw", Context.MODE_PRIVATE)

    @Synchronized
    fun add(c: Context, slot: Int, from: String, text: String, timeSec: Long) {
        val arr = JSONArray(sp(c).getString(KEY, "[]"))
        arr.put(
            JSONObject().put("slot", slot).put("from", from).put("text", text).put("time", timeSec)
                .put("uid", "${timeSec}_${System.nanoTime()}")
        )
        // keep at most 500 queued messages
        val keep = JSONArray()
        for (i in maxOf(0, arr.length() - 500) until arr.length()) keep.put(arr.get(i))
        sp(c).edit().putString(KEY, keep.toString()).apply()
    }

    @Synchronized
    fun pending(c: Context): JSONArray = JSONArray(sp(c).getString(KEY, "[]"))

    @Synchronized
    private fun removeFirst(c: Context, n: Int) {
        val arr = pending(c)
        val keep = JSONArray()
        for (i in n until arr.length()) keep.put(arr.get(i))
        sp(c).edit().putString(KEY, keep.toString()).apply()
    }

    /** Uploads queued messages; returns true if the queue is empty afterwards. */
    fun flush(c: Context): Boolean {
        val base = Prefs.url(c)
        val token = Prefs.token(c)
        if (base.isEmpty() || token.isEmpty()) return false
        val arr = pending(c)
        if (arr.length() == 0) return true
        return try {
            Http.post("$base/api/agent/app/inbox", JSONObject().put("messages", arr), token)
            removeFirst(c, arr.length())
            true
        } catch (e: Exception) {
            false
        }
    }
}
