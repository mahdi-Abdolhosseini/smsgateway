package ir.smsgateway.app

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

/** "Sent" and "Inbox" screens: infinite-scroll list with search, filter and sort. */
class MessagesFragment : Fragment(R.layout.fragment_messages) {
    companion object {
        private const val PAGE = 30
        fun newInstance(kind: String) = MessagesFragment().apply { arguments = Bundle().apply { putString("kind", kind) } }
    }

    private val kind: String get() = arguments?.getString("kind") ?: "sent"
    private val table: String get() = if (kind == "sent") "sent" else "recv"

    private lateinit var adapter: MessageAdapter
    private lateinit var list: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var tvInfo: TextView
    private lateinit var progress: ProgressBar
    private var filter = Filter()
    private var loading = false
    private var end = false
    private var gen = 0
    private var lastChanges = -1L
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private var pendingSearch: Runnable? = null

    private val tick = object : Runnable {
        override fun run() {
            if (Db.changes != lastChanges) {
                lastChanges = Db.changes
                val lm = list.layoutManager as LinearLayoutManager
                if (lm.findFirstVisibleItemPosition() <= 0) reload()
            }
            ui.postDelayed(this, 2500)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = MessageAdapter(kind)
        list = view.findViewById(R.id.list)
        tvEmpty = view.findViewById(R.id.tvEmpty)
        tvInfo = view.findViewById(R.id.tvFilterInfo)
        progress = view.findViewById(R.id.progress)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = adapter
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as LinearLayoutManager
                if (dy > 0 && lm.findLastVisibleItemPosition() >= adapter.itemCount - 6) loadMore()
            }
        })

        val et = view.findViewById<EditText>(R.id.etSearch)
        et.onChanged { text ->
            pendingSearch?.let { ui.removeCallbacks(it) }
            val r = Runnable { filter = filter.copy(text = text); reload() }
            pendingSearch = r
            ui.postDelayed(r, 350)
        }
        view.findViewById<Button>(R.id.btnFilter).setOnClickListener {
            FilterSheet.show(requireContext(), kind, filter) { f -> filter = f; reload() }
        }
        reload()
    }

    override fun onResume() {
        super.onResume()
        if (Db.changes != lastChanges) reload()
        ui.postDelayed(tick, 2500)
    }

    override fun onPause() {
        super.onPause()
        ui.removeCallbacks(tick)
    }

    override fun onDestroyView() {
        pendingSearch?.let { ui.removeCallbacks(it) }
        gen++
        super.onDestroyView()
    }

    private fun describeFilter(): String {
        val p = ArrayList<String>()
        if (filter.user.isNotBlank()) p.add("کاربر: ${filter.user}")
        if (filter.peer.isNotBlank()) p.add("شماره: ${filter.peer}")
        if (filter.sim.isNotBlank()) p.add("سیم‌کارت: ${filter.sim}")
        if (filter.status.isNotBlank()) p.add("وضعیت")
        if (filter.fromTs > 0 || filter.toTs > 0) p.add("بازه تاریخ")
        val sortName = mapOf("date" to "تاریخ", "user" to "کاربر", "peer" to "شماره", "sim" to "سیم‌کارت", "status" to "وضعیت")[filter.sort]
        if (filter.sort != "date" || filter.asc) p.add("مرتب‌سازی: $sortName ${if (filter.asc) "↑" else "↓"}")
        return p.joinToString(" · ")
    }

    private fun reload() {
        if (!isAdded) return
        gen++
        loading = false
        end = false
        lastChanges = Db.changes
        adapter.items.clear()
        adapter.notifyDataSetChanged()
        val info = describeFilter()
        tvInfo.visibility = if (info.isEmpty()) View.GONE else View.VISIBLE
        tvInfo.text = info
        loadMore()
    }

    private fun loadMore() {
        if (loading || end || !isAdded) return
        loading = true
        progress.visibility = View.VISIBLE
        val g = gen
        val offset = adapter.items.size
        val f = filter.copy()
        val db = Db.get(requireContext())
        io.execute {
            val rows = db.query(table, f, offset, PAGE)
            ui.post {
                if (!isAdded || g != gen) return@post
                loading = false
                progress.visibility = View.GONE
                if (rows.size < PAGE) end = true
                val start = adapter.items.size
                adapter.items.addAll(rows)
                adapter.notifyItemRangeInserted(start, rows.size)
                tvEmpty.visibility = if (adapter.items.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }
}
