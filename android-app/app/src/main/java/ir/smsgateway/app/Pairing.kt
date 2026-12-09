package ir.smsgateway.app

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

object Pairing {
    /** "192.168.1.10:8000" -> "http://192.168.1.10:8000" */
    fun normalize(s: String): String {
        var u = Fmt.latin(s).trim().trimEnd('/')
        if (u.isEmpty()) return ""
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        return u
    }

    /** Pairs with the server address saved in Prefs. [onResult] is called on the main thread. */
    fun pair(ctx: Context, code: String, onResult: (Boolean, String) -> Unit) {
        val app = ctx.applicationContext
        val ui = Handler(Looper.getMainLooper())
        Thread {
            try {
                val body = JSONObject().put("code", Fmt.latin(code).trim()).put("name", "${Build.MANUFACTURER} ${Build.MODEL}")
                val r = Http.post(Prefs.url(app) + "/api/agent/app/pair", body, null)
                Prefs.savePairing(app, r.getString("token"), r.getString("agent_id"))
                Prefs.setRun(app, true)
                ui.post {
                    GatewayService.start(app)
                    onResult(true, "جفت‌سازی انجام شد")
                }
            } catch (e: HttpError) {
                ui.post { onResult(false, if (e.message.isNullOrEmpty()) "خطا (${e.code})" else e.message!!) }
            } catch (e: Exception) {
                ui.post { onResult(false, "اتصال به سرور برقرار نشد؛ آدرس و شبکه (Wi‑Fi یکسان) را بررسی کنید") }
            }
        }.start()
    }

    /** Sends one "hello" to check the address and pairing. [onResult] runs on the main thread. */
    fun test(ctx: Context, onResult: (Boolean, String) -> Unit) {
        val app = ctx.applicationContext
        val ui = Handler(Looper.getMainLooper())
        Thread {
            try {
                Http.post(Prefs.url(app) + "/api/agent/app/hello", Sims.hello(app), Prefs.token(app))
                ui.post { onResult(true, "ارتباط با سرور برقرار است") }
            } catch (e: HttpError) {
                ui.post { onResult(false, if (e.code == 401) "سرور این گوشی را نمی‌شناسد؛ دوباره جفت‌سازی کنید" else "خطای سرور (${e.code})") }
            } catch (e: Exception) {
                ui.post { onResult(false, "سرور در دسترس نیست؛ آدرس و شبکه را بررسی کنید") }
            }
        }.start()
    }
}
