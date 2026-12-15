package ir.smsgateway.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Reads the USSD dialog shown by the phone app. It only looks at phone/dialer windows and only while the
 * gateway is waiting for a USSD answer.
 */
class UssdAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile var instance: UssdAccessibilityService? = null

        private val LABELS = setOf(
            "ok", "okay", "cancel", "dismiss", "close", "send", "yes", "no",
            "تایید", "تأیید", "لغو", "ارسال", "باشه", "بستن", "بله", "خیر"
        )
        private val SEND_LABELS = setOf("send", "ok", "okay", "ارسال", "تایید", "تأیید", "باشه")

        fun enabled(c: Context): Boolean {
            val s = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val name = UssdAccessibilityService::class.java.name
            return s.contains("${c.packageName}/$name") || s.contains("${c.packageName}/.${name.substringAfterLast('.')}")
        }
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    private fun walk(n: AccessibilityNodeInfo?, f: (AccessibilityNodeInfo) -> Unit) {
        if (n == null) return
        f(n)
        for (i in 0 until n.childCount) walk(n.getChild(i), f)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val w = UssdBridge.waiting ?: return
        if (w.latch.count == 0L) return
        val pkg = event?.packageName?.toString()?.lowercase() ?: return
        if (!(pkg.contains("phone") || pkg.contains("dialer") || pkg.contains("telecom") || pkg.contains("incallui"))) return
        val root = rootInActiveWindow ?: return

        val texts = ArrayList<String>()
        val buttons = ArrayList<AccessibilityNodeInfo>()
        var hasInput = false
        var message = ""
        walk(root) { n ->
            val cls = n.className?.toString() ?: ""
            val t = n.text?.toString()?.trim() ?: ""
            if (cls.contains("EditText")) {
                hasInput = true
            } else if (cls.contains("Button")) {
                if (t.isNotEmpty()) buttons.add(n)
            } else if (t.isNotEmpty() && cls.contains("TextView")) {
                texts.add(t)
                if ((n.viewIdResourceName ?: "").endsWith("/message")) message = t
            }
        }
        if (message.isEmpty()) message = texts.maxByOrNull { it.length } ?: ""
        val known = buttons.filter { LABELS.contains(it.text.toString().trim().lowercase()) }
        if (message.isEmpty() || known.isEmpty()) return   // not a USSD dialog (yet)

        w.text = message
        UssdBridge.sessionOpen = hasInput
        w.latch.countDown()
        if (!hasInput) known.firstOrNull()?.performAction(AccessibilityNodeInfo.ACTION_CLICK)   // close the dialog
    }

    /** Types [text] into the open USSD menu dialog and presses "Send". */
    fun replyToDialog(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        var input: AccessibilityNodeInfo? = null
        var send: AccessibilityNodeInfo? = null
        walk(root) { n ->
            val cls = n.className?.toString() ?: ""
            if (cls.contains("EditText")) {
                input = n
            } else if (cls.contains("Button") && SEND_LABELS.contains(n.text?.toString()?.trim()?.lowercase() ?: "")) {
                send = n
            }
        }
        val e = input ?: return false
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        e.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        return send?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
    }
}
