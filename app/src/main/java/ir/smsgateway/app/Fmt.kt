package ir.smsgateway.app

import java.util.Calendar

/** Persian digits, Jalali dates and small text helpers. */
object Fmt {
    private const val FA = "۰۱۲۳۴۵۶۷۸۹"
    private const val AR = "٠١٢٣٤٥٦٧٨٩"

    fun fa(s: String): String = buildString { for (ch in s) append(if (ch in '0'..'9') FA[ch - '0'] else ch) }
    fun fa(n: Int): String = fa(n.toString())

    /** Converts Persian/Arabic digits to Latin digits. */
    fun latin(s: String): String = buildString {
        for (ch in s) {
            val i = FA.indexOf(ch)
            val j = AR.indexOf(ch)
            append(if (i >= 0) '0' + i else if (j >= 0) '0' + j else ch)
        }
    }

    /** Wraps a phone number so it is not reordered inside right-to-left text. */
    fun ltr(s: String): String = "\u202A$s\u202C"

    /** Search text for numbers: "0912..." should also match "+98912...". */
    fun numQuery(s: String): String {
        val t = latin(s).trim()
        return if (t.startsWith("0") && t.length > 3 && t.all { it.isDigit() }) t.substring(1) else t.trimStart('+')
    }

    fun g2j(gy: Int, gm: Int, gd: Int): IntArray {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + (365 * gy) + ((gy2 + 3) / 4) - ((gy2 + 99) / 100) + ((gy2 + 399) / 400) + gd + gdm[gm - 1]
        var jy = -1595 + (33 * (days / 12053))
        days %= 12053
        jy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            jy += (days - 1) / 365
            days = (days - 1) % 365
        }
        val jm = if (days < 186) 1 + days / 31 else 7 + (days - 186) / 30
        val jd = 1 + (if (days < 186) days % 31 else (days - 186) % 30)
        return intArrayOf(jy, jm, jd)
    }

    fun j2g(jy: Int, jm: Int, jd: Int): IntArray {
        val jy2 = jy + 1595
        var days = -355668 + (365 * jy2) + ((jy2 / 33) * 8) + (((jy2 % 33) + 3) / 4) + jd +
            (if (jm < 7) (jm - 1) * 31 else ((jm - 7) * 30) + 186)
        var gy = 400 * (days / 146097)
        days %= 146097
        if (days > 36524) {
            days--
            gy += 100 * (days / 36524)
            days %= 36524
            if (days >= 365) days++
        }
        gy += 4 * (days / 1461)
        days %= 1461
        if (days > 365) {
            gy += (days - 1) / 365
            days = (days - 1) % 365
        }
        var gd = days + 1
        val leap = (gy % 4 == 0 && gy % 100 != 0) || gy % 400 == 0
        val sal = intArrayOf(0, 31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        var gm = 0
        while (gm < 13 && gd > sal[gm]) {
            gd -= sal[gm]
            gm++
        }
        return intArrayOf(gy, gm, gd)
    }

    /** "۱۴۰۵/۰۹/۱۶ ۱۴:۳۲" */
    fun jalali(ms: Long): String {
        val c = Calendar.getInstance().apply { timeInMillis = ms }
        val j = g2j(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        return fa(
            "%04d/%02d/%02d %02d:%02d".format(j[0], j[1], j[2], c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
        )
    }

    /** Parses "1405/09/16" (any digits) to the start of that day in milliseconds, or null. */
    fun parseJalali(text: String): Long? {
        val p = latin(text).trim().split('/', '-', '.')
        if (p.size != 3) return null
        val y = p[0].toIntOrNull() ?: return null
        val m = p[1].toIntOrNull() ?: return null
        val d = p[2].toIntOrNull() ?: return null
        if (y < 1300 || y > 1600 || m !in 1..12 || d !in 1..31) return null
        val g = j2g(y, m, d)
        val c = Calendar.getInstance()
        c.clear()
        c.set(g[0], g[1] - 1, g[2], 0, 0, 0)
        return c.timeInMillis
    }

    fun dayStart(): Long {
        val c = Calendar.getInstance()
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }
}
