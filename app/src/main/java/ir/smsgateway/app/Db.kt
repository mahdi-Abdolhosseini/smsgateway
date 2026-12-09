package ir.smsgateway.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** One row of the "sent" or "received" list. [peer] is the recipient (sent) or the sender (received). */
class Msg(
    val id: Long, val user: String, val peer: String, val simSlot: Int, val simNumber: String,
    val simLabel: String, val text: String, val ts: Long, val status: String, val error: String
)

class RecvRow(val id: Long, val uid: String, val from: String, val slot: Int, val text: String, val ts: Long)

data class Filter(
    var text: String = "", var user: String = "", var peer: String = "", var sim: String = "",
    var status: String = "", var fromTs: Long = 0, var toTs: Long = 0,
    var sort: String = "date", var asc: Boolean = false
) {
    fun active(): Boolean = user.isNotBlank() || peer.isNotBlank() || sim.isNotBlank() || status.isNotBlank() ||
        fromTs > 0 || toTs > 0 || sort != "date" || asc
}

class Counts(val sent: Int, val sentToday: Int, val failed: Int, val recv: Int, val recvToday: Int, val pending: Int)

/**
 * Local history. Table "sent": status sending / sent / failed. Table "recv": status pending (not yet uploaded
 * to the server) / uploaded. "user" is the server-side user name (sender of an outgoing message, owner of an
 * incoming one).
 */
class Db private constructor(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "messages.db", null, 1) {

    companion object {
        @Volatile private var inst: Db? = null
        /** Bumped on every change so open lists know they should refresh. */
        @Volatile var changes: Long = 0

        fun get(c: Context): Db = inst ?: synchronized(this) { inst ?: Db(c).also { inst = it } }
    }

    override fun onCreate(db: SQLiteDatabase) {
        for (t in arrayOf("sent", "recv")) {
            db.execSQL(
                "CREATE TABLE $t(id INTEGER PRIMARY KEY AUTOINCREMENT, k TEXT UNIQUE, user TEXT, peer TEXT, " +
                    "sim_slot INTEGER, sim_number TEXT, sim_label TEXT, body TEXT, ts INTEGER, status TEXT, error TEXT)"
            )
            db.execSQL("CREATE INDEX ix_${t}_ts ON $t(ts)")
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun insert(
        table: String, key: String, user: String, peer: String, slot: Int, simNumber: String,
        simLabel: String, body: String, ts: Long, status: String
    ): Long {
        val v = ContentValues()
        v.put("k", key); v.put("user", user); v.put("peer", peer); v.put("sim_slot", slot)
        v.put("sim_number", simNumber); v.put("sim_label", simLabel); v.put("body", body)
        v.put("ts", ts); v.put("status", status); v.put("error", "")
        val id = writableDatabase.insertWithOnConflict(table, null, v, SQLiteDatabase.CONFLICT_IGNORE)
        changes++
        return id
    }

    fun updateSent(jobId: String, status: String, error: String) {
        val v = ContentValues()
        v.put("status", status); v.put("error", error)
        writableDatabase.update("sent", v, "k=?", arrayOf(jobId))
        changes++
    }

    fun pendingRecv(limit: Int): List<RecvRow> {
        val out = ArrayList<RecvRow>()
        val c = readableDatabase.rawQuery(
            "SELECT id,k,peer,sim_slot,body,ts FROM recv WHERE status='pending' ORDER BY id LIMIT $limit", null
        )
        try {
            while (c.moveToNext()) out.add(RecvRow(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3), c.getString(4), c.getLong(5)))
        } finally {
            c.close()
        }
        return out
    }

    fun markUploaded(ids: List<Long>, owners: List<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (i in ids.indices) {
                val v = ContentValues()
                v.put("status", "uploaded")
                v.put("user", owners.getOrElse(i) { "" })
                db.update("recv", v, "id=?", arrayOf(ids[i].toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        changes++
    }

    private fun where(f: Filter): Pair<String, List<String>> {
        val w = ArrayList<String>()
        val a = ArrayList<String>()
        if (f.text.isNotBlank()) {
            val q = "%" + Fmt.numQuery(f.text) + "%"
            w.add("(peer LIKE ? OR body LIKE ? OR sim_number LIKE ? OR user LIKE ?)")
            a.add(q); a.add("%" + Fmt.latin(f.text).trim() + "%"); a.add(q); a.add("%" + f.text.trim() + "%")
        }
        if (f.user.isNotBlank()) { w.add("user LIKE ?"); a.add("%" + f.user.trim() + "%") }
        if (f.peer.isNotBlank()) { w.add("peer LIKE ?"); a.add("%" + Fmt.numQuery(f.peer) + "%") }
        if (f.sim.isNotBlank()) {
            w.add("(sim_number LIKE ? OR sim_label LIKE ?)")
            a.add("%" + Fmt.numQuery(f.sim) + "%"); a.add("%" + f.sim.trim() + "%")
        }
        if (f.status.isNotBlank()) { w.add("status=?"); a.add(f.status) }
        if (f.fromTs > 0) { w.add("ts>=?"); a.add(f.fromTs.toString()) }
        if (f.toTs > 0) { w.add("ts<?"); a.add((f.toTs + 86_400_000L).toString()) }
        return (if (w.isEmpty()) "" else "WHERE " + w.joinToString(" AND ")) to a
    }

    fun query(table: String, f: Filter, offset: Int, limit: Int): List<Msg> {
        val (w, a) = where(f)
        val col = when (f.sort) {
            "user" -> "user COLLATE NOCASE"
            "peer" -> "peer"
            "sim" -> "sim_number"
            "status" -> "status"
            else -> "ts"
        }
        val sql = "SELECT id,user,peer,sim_slot,sim_number,sim_label,body,ts,status,error FROM $table $w " +
            "ORDER BY $col ${if (f.asc) "ASC" else "DESC"}, id DESC LIMIT $limit OFFSET $offset"
        val out = ArrayList<Msg>()
        val c = readableDatabase.rawQuery(sql, a.toTypedArray())
        try {
            while (c.moveToNext()) {
                out.add(
                    Msg(
                        c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getInt(3), c.getString(4) ?: "",
                        c.getString(5) ?: "", c.getString(6) ?: "", c.getLong(7), c.getString(8) ?: "", c.getString(9) ?: ""
                    )
                )
            }
        } finally {
            c.close()
        }
        return out
    }

    private fun scalar(sql: String, vararg args: String): Int {
        val c = readableDatabase.rawQuery(sql, args)
        try {
            return if (c.moveToFirst()) c.getInt(0) else 0
        } finally {
            c.close()
        }
    }

    fun counts(): Counts {
        val t0 = Fmt.dayStart().toString()
        return Counts(
            scalar("SELECT COUNT(*) FROM sent"),
            scalar("SELECT COUNT(*) FROM sent WHERE ts>=?", t0),
            scalar("SELECT COUNT(*) FROM sent WHERE status='failed'"),
            scalar("SELECT COUNT(*) FROM recv"),
            scalar("SELECT COUNT(*) FROM recv WHERE ts>=?", t0),
            scalar("SELECT COUNT(*) FROM recv WHERE status='pending'")
        )
    }

    fun simCount(table: String, slot: Int): Int = scalar("SELECT COUNT(*) FROM $table WHERE sim_slot=?", slot.toString())

    /** Deletes history older than [days] days (never deletes messages not yet uploaded). */
    fun prune(days: Int) {
        if (days <= 0) return
        val limit = (System.currentTimeMillis() - days * 86_400_000L).toString()
        writableDatabase.delete("sent", "ts<?", arrayOf(limit))
        writableDatabase.delete("recv", "ts<? AND status!='pending'", arrayOf(limit))
        changes++
    }

    fun clearHistory() {
        writableDatabase.delete("sent", null, null)
        writableDatabase.delete("recv", "status!='pending'", null)
        changes++
    }
}
