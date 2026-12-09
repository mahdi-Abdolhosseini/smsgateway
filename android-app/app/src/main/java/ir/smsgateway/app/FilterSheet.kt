package ir.smsgateway.app

import android.content.Context
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.RadioButton
import android.widget.Spinner
import com.google.android.material.bottomsheet.BottomSheetDialog

/** Bottom sheet for filtering and sorting a message list. */
object FilterSheet {
    private val sortLabels = listOf("تاریخ", "نام کاربر", "شماره گیرنده / فرستنده", "شماره سیم‌کارت", "وضعیت")
    private val sortKeys = listOf("date", "user", "peer", "sim", "status")

    fun show(ctx: Context, kind: String, current: Filter, onApply: (Filter) -> Unit) {
        val d = BottomSheetDialog(ctx)
        val v = LayoutInflater.from(ctx).inflate(R.layout.sheet_filter, null)

        val statusLabels = if (kind == "sent") listOf("همه", "در حال ارسال", "ارسال شد", "ناموفق")
        else listOf("همه", "در صف ارسال به سرور", "تحویل به سرور")
        val statusKeys = if (kind == "sent") listOf("", "sending", "sent", "failed") else listOf("", "pending", "uploaded")

        val fUser = v.findViewById<EditText>(R.id.fUser)
        val fPeer = v.findViewById<EditText>(R.id.fPeer)
        val fSim = v.findViewById<EditText>(R.id.fSim)
        val fFrom = v.findViewById<EditText>(R.id.fFrom)
        val fTo = v.findViewById<EditText>(R.id.fTo)
        val fStatus = v.findViewById<Spinner>(R.id.fStatus)
        val fSort = v.findViewById<Spinner>(R.id.fSort)
        val rbAsc = v.findViewById<RadioButton>(R.id.rbAsc)
        val rbDesc = v.findViewById<RadioButton>(R.id.rbDesc)

        fStatus.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, statusLabels)
        fSort.adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, sortLabels)

        fUser.setText(current.user)
        fPeer.setText(current.peer)
        fSim.setText(current.sim)
        if (current.fromTs > 0) fFrom.setText(Fmt.jalali(current.fromTs).substringBefore(' '))
        if (current.toTs > 0) fTo.setText(Fmt.jalali(current.toTs).substringBefore(' '))
        fStatus.setSelection(statusKeys.indexOf(current.status).coerceAtLeast(0))
        fSort.setSelection(sortKeys.indexOf(current.sort).coerceAtLeast(0))
        if (current.asc) rbAsc.isChecked = true else rbDesc.isChecked = true

        v.findViewById<Button>(R.id.btnApply).setOnClickListener {
            val from = fFrom.text.toString().trim()
            val to = fTo.text.toString().trim()
            val fromTs = if (from.isEmpty()) 0L else Fmt.parseJalali(from)
            val toTs = if (to.isEmpty()) 0L else Fmt.parseJalali(to)
            if (fromTs == null || toTs == null) {
                UiUtil.toast(ctx, "تاریخ را به شکل 1405/09/16 وارد کنید")
                return@setOnClickListener
            }
            onApply(
                Filter(
                    text = current.text, user = fUser.text.toString(), peer = fPeer.text.toString(), sim = fSim.text.toString(),
                    status = statusKeys[fStatus.selectedItemPosition], fromTs = fromTs, toTs = toTs,
                    sort = sortKeys[fSort.selectedItemPosition], asc = rbAsc.isChecked
                )
            )
            d.dismiss()
        }
        v.findViewById<Button>(R.id.btnClear).setOnClickListener {
            onApply(Filter(text = current.text))
            d.dismiss()
        }
        d.setContentView(v)
        d.show()
    }
}
