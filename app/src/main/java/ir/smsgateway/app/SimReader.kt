package ir.smsgateway.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

data class Sim(
    val slot: Int,          // 0-based physical slot, this is the "slot" the server uses
    val subId: Int,
    val carrier: String,
    val number: String,
    val signal: Int,        // 0..4
    val state: String       // READY / NOT_READY
)

object SimReader {
    private fun has(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun read(c: Context): List<Sim> {
        if (!has(c, Manifest.permission.READ_PHONE_STATE)) return emptyList()
        return try {
            val sm = c.getSystemService(SubscriptionManager::class.java) ?: return emptyList()
            val tm = c.getSystemService(TelephonyManager::class.java) ?: return emptyList()
            val list = sm.activeSubscriptionInfoList ?: return emptyList()
            list.map { i ->
                val t = if (Build.VERSION.SDK_INT >= 24) tm.createForSubscriptionId(i.subscriptionId) else tm
                val signal = if (Build.VERSION.SDK_INT >= 28) (t.signalStrength?.level ?: 0) else 3
                val ready = t.simState == TelephonyManager.SIM_STATE_READY
                Sim(i.simSlotIndex, i.subscriptionId, i.carrierName?.toString() ?: "", number(c, sm, i), signal,
                    if (ready) "READY" else "NOT_READY")
            }.sortedBy { it.slot }
        } catch (e: Exception) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun number(c: Context, sm: SubscriptionManager, i: SubscriptionInfo): String {
        return try {
            if (Build.VERSION.SDK_INT >= 33 && has(c, Manifest.permission.READ_PHONE_NUMBERS))
                sm.getPhoneNumber(i.subscriptionId)
            else i.number ?: ""
        } catch (e: Exception) {
            ""
        }
    }
}
