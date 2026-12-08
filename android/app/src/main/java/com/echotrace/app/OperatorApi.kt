package com.echotrace.app

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * SIMULATED operator back end (eSIM profile status, re-issue, release).
 * In a real deployment this calls the operator's eSIM management / BSS APIs.
 */
class OperatorApi {

    fun lookup(c: Context, cause: Cause): List<String> = when (cause) {
        Cause.QR_USED -> listOf(c.getString(R.string.op_qr_used))
        Cause.TRANSFER_PENDING -> listOf(c.getString(R.string.op_transfer))
        Cause.PROVISIONING -> listOf(c.getString(R.string.op_prov), c.getString(R.string.op_outage))
        else -> emptyList()
    }

    /** Pretends to re-issue / release the profile. Provisioning faults cannot be self-fixed. */
    fun fix(cause: Cause, done: (Boolean) -> Unit) {
        Handler(Looper.getMainLooper()).postDelayed({ done(cause != Cause.PROVISIONING) }, 1200)
    }
}
