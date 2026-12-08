package com.echotrace.app

import android.content.Context

/**
 * Explainable rule engine: every conclusion is backed by evidence lines.
 * It asks the customer only what the phone cannot tell us, and never states
 * an operator-side cause as certain when the operator cannot be reached.
 */
class Engine(private val c: Context, private val op: OperatorApi) {

    fun questionText(q: Question): Int = when (q) {
        Question.SCANNED_BEFORE -> R.string.q_scanned
        Question.TRANSFER -> R.string.q_transfer
        Question.RESTARTED -> R.string.q_restarted
    }

    fun channelName(ch: Channel): Int = when (ch) {
        Channel.ONLINE -> R.string.ch_online
        Channel.SMS -> R.string.ch_sms
        Channel.NONE -> R.string.ch_none
    }

    fun decide(sn: DeviceSnapshot, ans: Map<Question, Boolean>): Step {
        val src = if (sn.simulated) Source.SIMULATED else Source.REAL
        val ev = mutableListOf<Evidence>()

        fun add(id: Int, ok: Boolean, vararg a: Any) {
            ev += Evidence(c.getString(id, *a), ok, src)
        }

        fun done(cause: Cause, conf: Int, also: List<Cause> = emptyList()): Step {
            ans.forEach { (q, v) ->
                ev += Evidence(
                    c.getString(R.string.ev_answer, c.getString(questionText(q)), c.getString(if (v) R.string.yes else R.string.no)),
                    true, Source.ANSWER
                )
            }
            return Step.Done(Diagnosis(cause, conf, ev.toList(), sn.channel, also))
        }

        fun opCause(cause: Cause, offlineConf: Int): Step = when (sn.channel) {
            Channel.ONLINE -> {
                op.lookup(c, cause).forEach { ev += Evidence(it, false, Source.SIMULATED) }
                done(cause, 96)
            }
            Channel.SMS -> {
                ev += Evidence(c.getString(R.string.op_sms_pending), true, Source.SIMULATED)
                done(cause, offlineConf + 10)
            }
            Channel.NONE -> {
                ev += Evidence(c.getString(R.string.op_unreachable), false, src)
                done(cause, offlineConf)
            }
        }

        add(R.string.ev_model, true, sn.model, sn.os)
        add(R.string.ev_net, sn.channel == Channel.ONLINE, c.getString(channelName(sn.channel)))

        if (!sn.permission) {
            add(R.string.ev_perm_missing, false)
            return done(Cause.NO_PERMISSION, 100)
        }
        if (sn.airplane) {
            add(R.string.ev_airplane_on, false)
            return done(Cause.AIRPLANE, 98)
        }
        if (!sn.esimSupported) {
            add(R.string.ev_esim_unsupported, false)
            return done(Cause.UNSUPPORTED, 95)
        }
        add(R.string.ev_esim_supported, true)

        if (sn.simLocked) {
            add(R.string.ev_lock_yes, false)
            return done(Cause.CARRIER_LOCK, 92)
        }
        add(R.string.ev_lock_no, true)

        val esim = sn.subs.firstOrNull { it.embedded }
        if (esim == null) {
            add(R.string.ev_esim_none, false)
            val scanned = ans[Question.SCANNED_BEFORE] ?: return Step.Ask(Question.SCANNED_BEFORE, ev.toList())
            if (scanned) return opCause(Cause.QR_USED, 72)
            val transfer = ans[Question.TRANSFER] ?: return Step.Ask(Question.TRANSFER, ev.toList())
            if (transfer) return opCause(Cause.TRANSFER_PENDING, 70)
            return done(Cause.NOT_INSTALLED, 82)
        }
        add(R.string.ev_esim_found, true, esim.name)

        val issues = mutableListOf<Cause>()
        if (sn.defaultDataSubId != esim.id) {
            val other = sn.subs.firstOrNull { it.id == sn.defaultDataSubId }?.name ?: "—"
            add(R.string.ev_data_line_wrong, false, other)
            issues += Cause.WRONG_DATA_LINE
        } else add(R.string.ev_data_line_ok, true)
        if (!sn.mobileDataOn) {
            add(R.string.ev_data_off, false)
            issues += Cause.DATA_OFF
        }
        if (esim.roamingNow && !esim.dataRoamingOn) {
            add(R.string.ev_roam_off, false)
            issues += Cause.ROAMING_OFF
        }
        if (issues.isNotEmpty()) return done(issues.first(), 95, issues.drop(1))

        if (esim.operatorName.isBlank()) {
            add(R.string.ev_not_registered, false)
            val restarted = ans[Question.RESTARTED] ?: return Step.Ask(Question.RESTARTED, ev.toList())
            return if (!restarted) done(Cause.RESTART_NEEDED, 70) else opCause(Cause.PROVISIONING, 66)
        }
        add(R.string.ev_registered, true, esim.operatorName)
        return done(Cause.ALL_GOOD, 92)
    }
}
