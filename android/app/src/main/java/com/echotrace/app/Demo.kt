package com.echotrace.app

/** Demo scenarios for judges (and for emulators, which have no eSIM). All readings here are SIMULATED. */
object Demo {
    val ids = listOf("roam", "qr", "xfer", "lock", "unsup", "prov")

    fun label(id: String): Int = when (id) {
        "roam" -> R.string.demo_roam
        "qr" -> R.string.demo_qr
        "xfer" -> R.string.demo_xfer
        "lock" -> R.string.demo_lock
        "unsup" -> R.string.demo_unsup
        else -> R.string.demo_prov
    }

    fun snapshot(id: String, ch: Channel, fixed: Boolean): DeviceSnapshot {
        val oldLine = SubInfo(1, "Line 1", false, 0, roamingNow = false, dataRoamingOn = false,
            operatorName = if (ch == Channel.SMS) "Partner Network" else "")
        val esimOk = SubInfo(2, "eSIM", true, 1, roamingNow = false, dataRoamingOn = true, operatorName = "Home Network")
        val base = DeviceSnapshot(
            model = "Google Pixel 8", os = "Android 14", esimSupported = true, airplane = false,
            simLocked = false, subs = listOf(oldLine, esimOk), defaultDataSubId = 2, mobileDataOn = true,
            channel = ch, permission = true, simulated = true
        )
        if (fixed) return base
        return when (id) {
            "roam" -> base.copy(
                model = "Samsung Galaxy S23",
                subs = listOf(oldLine, esimOk.copy(roamingNow = true, dataRoamingOn = false, operatorName = "Partner Network")),
                defaultDataSubId = 1
            )
            "qr", "xfer" -> base.copy(subs = listOf(oldLine), defaultDataSubId = 1)
            "lock" -> base.copy(model = "Samsung Galaxy S21 (imported)", simLocked = true, subs = listOf(oldLine))
            "unsup" -> base.copy(model = "Samsung Galaxy A14", esimSupported = false, subs = listOf(oldLine))
            else -> base.copy(subs = listOf(oldLine, esimOk.copy(operatorName = "")))
        }
    }
}
