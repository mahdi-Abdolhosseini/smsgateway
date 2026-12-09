package ir.smsgateway.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/** Card list for both "sent" (kind = "sent") and "received" (kind = "recv") messages. */
class MessageAdapter(private val kind: String) : RecyclerView.Adapter<MessageAdapter.VH>() {
    val items = ArrayList<Msg>()

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val user: TextView = v.findViewById(R.id.tvUser)
        val status: TextView = v.findViewById(R.id.tvStatus)
        val peer: TextView = v.findViewById(R.id.tvPeer)
        val sim: TextView = v.findViewById(R.id.tvSim)
        val body: TextView = v.findViewById(R.id.tvBody)
        val error: TextView = v.findViewById(R.id.tvError)
        val date: TextView = v.findViewById(R.id.tvDate)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_message, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: VH, position: Int) {
        val m = items[position]
        val c = h.itemView.context
        val sent = kind == "sent"
        h.user.text = (if (sent) "کاربر فرستنده: " else "کاربر صاحب صندوق: ") + m.user.ifEmpty { "—" }
        h.peer.text = (if (sent) "به: " else "از: ") + Fmt.ltr(m.peer.ifEmpty { "ناشناس" })
        val simName = m.simLabel.ifEmpty { "سیم ${m.simSlot + 1}" }
        h.sim.text = "سیم‌کارت " + (if (sent) "فرستنده: " else "گیرنده: ") + simName +
            (if (m.simNumber.isNotEmpty()) " · " + Fmt.ltr(m.simNumber) else "")
        h.body.text = m.text
        h.date.text = Fmt.jalali(m.ts)

        val (label, colorRes) = when (m.status) {
            "sent" -> "ارسال شد" to R.color.green
            "failed" -> "ناموفق" to R.color.red
            "sending" -> "در حال ارسال" to R.color.orange
            "uploaded" -> "تحویل به سرور" to R.color.green
            "pending" -> "در صف ارسال به سرور" to R.color.orange
            else -> m.status to R.color.gray
        }
        h.status.text = label
        UiUtil.tint(h.status, UiUtil.color(c, colorRes))
        h.error.visibility = if (m.error.isEmpty()) View.GONE else View.VISIBLE
        h.error.text = m.error

        h.itemView.setOnLongClickListener {
            val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("sms", m.text))
            UiUtil.toast(c, "متن پیام کپی شد")
            true
        }
    }
}
