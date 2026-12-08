package com.echotrace.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.telephony.euicc.EuiccManager
import androidx.core.content.ContextCompat

/**
 * Real device readings through public Android APIs.
 * Needs READ_PHONE_STATE for line details; everything is wrapped so a missing
 * permission or an OEM quirk never crashes the app.
 */
object Probe {

    fun hasPhonePermission(c: Context): Boolean =
        ContextCompat.checkSelfPermission(c, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun read(c: Context): DeviceSnapshot {
        val pm = c.packageManager
        val tm = c.getSystemService(TelephonyManager::class.java)
        val sm = c.getSystemService(SubscriptionManager::class.java)
        val perm = hasPhonePermission(c)

        val euicc = c.getSystemService(EuiccManager::class.java)
        val esimSupported = pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_EUICC) &&
            safe(false) { euicc?.isEnabled == true }

        val airplane = Settings.Global.getInt(c.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1

        val slots = if (tm == null) 0 else modemCount(tm)
        val locked = tm != null && (0 until slots).any { slot ->
            safe(false) { tm.getSimState(slot) == TelephonyManager.SIM_STATE_NETWORK_LOCKED }
        }

        val subs: List<SubInfo> = if (perm && sm != null && tm != null) {
            safe(emptyList()) {
                (sm.activeSubscriptionInfoList ?: emptyList()).map { info ->
                    val t = tm.createForSubscriptionId(info.subscriptionId)
                    SubInfo(
                        id = info.subscriptionId,
                        name = (info.displayName ?: info.carrierName ?: "SIM").toString(),
                        embedded = info.isEmbedded,
                        slot = info.simSlotIndex,
                        roamingNow = safe(false) { t.isNetworkRoaming },
                        dataRoamingOn = dataRoaming(c, t),
                        operatorName = safe("") { t.networkOperatorName ?: "" }
                    )
                }
            }
        } else emptyList()

        val dataSub = SubscriptionManager.getDefaultDataSubscriptionId()
        val dataOn = tm != null && safe(true) { tm.isDataEnabled }

        return DeviceSnapshot(
            model = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
            os = "Android ${Build.VERSION.RELEASE}",
            esimSupported = esimSupported,
            airplane = airplane,
            simLocked = locked,
            subs = subs,
            defaultDataSubId = dataSub,
            mobileDataOn = dataOn,
            channel = channel(c, subs),
            permission = perm,
            simulated = false
        )
    }

    /** ONLINE if a validated internet connection exists, SMS if any line is registered, otherwise NONE. */
    fun channel(c: Context, subs: List<SubInfo>): Channel {
        val cm = c.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
        if (caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) return Channel.ONLINE
        if (subs.any { it.operatorName.isNotBlank() }) return Channel.SMS
        return Channel.NONE
    }

    @SuppressLint("MissingPermission")
    private fun dataRoaming(c: Context, t: TelephonyManager): Boolean {
        val global = Settings.Global.getInt(c.contentResolver, Settings.Global.DATA_ROAMING, 0) == 1
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) safe(global) { t.isDataRoamingEnabled } else global
    }

    @Suppress("DEPRECATION")
    private fun modemCount(tm: TelephonyManager): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tm.activeModemCount else tm.phoneCount

    private inline fun <T> safe(def: T, f: () -> T): T = try { f() } catch (e: Exception) { def }
}
