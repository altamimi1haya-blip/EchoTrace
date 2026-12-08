package com.echotrace.app

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import kotlin.random.Random

/**
 * EchoTrace — guided eSIM self-diagnosis.
 * UI is built in code (no XML layouts) so the whole flow lives in one readable file.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var scroll: ScrollView
    private lateinit var root: LinearLayout
    private lateinit var prefs: SharedPreferences
    private lateinit var queue: ReportQueue
    private lateinit var engine: Engine
    private val op = OperatorApi()
    private val ui = Handler(Looper.getMainLooper())

    private val answers = mutableMapOf<Question, Boolean>()
    private var run = 0
    private var code = ""
    private var t0 = 0L
    private var snap: DeviceSnapshot? = null
    private var last: Diagnosis? = null
    private var demoFixed = false
    private var onHome = true
    private var afterPerm: () -> Unit = {}
    private var netCb: ConnectivityManager.NetworkCallback? = null

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) toast(getString(R.string.perm_denied))
        afterPerm()
    }

    private val demo get() = prefs.getBoolean("demo", false)
    private val demoCase get() = prefs.getString("case", "roam") ?: "roam"
    private val demoChannel
        get() = try {
            Channel.valueOf(prefs.getString("channel", Channel.ONLINE.name) ?: Channel.ONLINE.name)
        } catch (e: Exception) {
            Channel.ONLINE
        }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("echotrace", MODE_PRIVATE)
        queue = ReportQueue(this)
        engine = Engine(this, op)

        scroll = ScrollView(this).apply { isFillViewport = true; setBackgroundColor(col(R.color.bg)) }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(36))
        }
        scroll.addView(root)
        setContentView(scroll)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (onHome) finish() else showHome()
            }
        })
        showHome()
    }

    override fun onStart() {
        super.onStart()
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) ui.post { flush() }
            }
        }
        try {
            cm.registerDefaultNetworkCallback(cb)
            netCb = cb
        } catch (e: Exception) {
            netCb = null
        }
    }

    override fun onStop() {
        netCb?.let { cb ->
            try { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } catch (e: Exception) { }
        }
        netCb = null
        super.onStop()
    }

    private fun readSnapshot(): DeviceSnapshot =
        if (demo) Demo.snapshot(demoCase, demoChannel, demoFixed) else Probe.read(this)

    private fun flush() {
        if (demo && demoChannel == Channel.NONE) return
        val n = queue.flush()
        if (n > 0) toast(getString(R.string.toast_sent, n))
    }

    // ---------------------------------------------------------------- screens

    private fun showHome(): Unit = screen {
        onHome = true
        answers.clear()
        val sn = readSnapshot()
        brand()
        label(getString(R.string.home_device, sn.model, sn.os), 13f, color = R.color.mute)
        if (demo) {
            label(
                getString(R.string.demo_banner, getString(Demo.label(demoCase)), getString(engine.channelName(demoChannel))),
                13f, true, R.color.accent
            )
        }
        h1(getString(R.string.home_title))
        label(getString(R.string.home_body), color = R.color.mute)
        button(getString(R.string.btn_not_working)) { showConsent() }
        button(getString(R.string.btn_pre_travel), false) { showPreTravel() }
        button(getString(R.string.btn_cases), false) { showCases() }
        spacer(18)
        button(getString(if (demo) R.string.demo_on else R.string.demo_off), false) { toggleDemo() }
        if (demo) button(getString(R.string.demo_change), false) { pickDemo() }
        button(getString(R.string.lang_switch), false) { toggleLang() }
        label(getString(R.string.sim_note), 12f, color = R.color.mute, top = 14)
    }

    private fun showConsent(): Unit = screen {
        h1(getString(R.string.consent_title))
        label(getString(R.string.consent_body))
        listOf(R.string.consent_1, R.string.consent_2, R.string.consent_3, R.string.consent_4).forEach {
            label("✓  " + getString(it), 15f)
        }
        label(getString(R.string.consent_privacy), 13f, color = R.color.mute, top = 6)
        button(getString(R.string.btn_agree)) { withPermission { startScan() } }
        button(getString(R.string.btn_back), false) { showHome() }
    }

    private fun withPermission(then: () -> Unit) {
        if (demo || Probe.hasPhonePermission(this)) then()
        else {
            afterPerm = then
            permLauncher.launch(Manifest.permission.READ_PHONE_STATE)
        }
    }

    private fun startScan() {
        answers.clear()
        t0 = System.currentTimeMillis()
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        code = "ET-" + (1..4).map { chars[Random.nextInt(chars.length)] }.joinToString("")
        val sn = readSnapshot()
        snap = sn
        val step = engine.decide(sn, answers)
        val ev = when (step) {
            is Step.Ask -> step.evidence
            is Step.Done -> step.diagnosis.evidence
        }
        screen {
            tag(getString(when (sn.channel) {
                Channel.ONLINE -> R.string.scan_tag_online
                Channel.SMS -> R.string.scan_tag_sms
                Channel.NONE -> R.string.scan_tag_none
            }))
            h1(getString(R.string.scan_title))
        }
        val r = run
        ev.forEachIndexed { i, e -> ui.postDelayed({ if (r == run) evidenceRow(root, e) }, 380L * (i + 1)) }
        ui.postDelayed({ if (r == run) next(step) }, 380L * (ev.size + 1) + 500)
    }

    private fun next(step: Step) {
        when (step) {
            is Step.Ask -> showQuestion(step.question)
            is Step.Done -> showResult(step.diagnosis)
        }
    }

    private fun showQuestion(q: Question): Unit = screen {
        tag(getString(R.string.q_title))
        h1(getString(engine.questionText(q)))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(row)
        button(getString(R.string.yes), false, row, weighted = true) { answer(q, true) }
        button(getString(R.string.no), false, row, weighted = true) { answer(q, false) }
        label(getString(R.string.q_hint), 13f, color = R.color.mute, top = 14)
    }

    private fun answer(q: Question, v: Boolean) {
        answers[q] = v
        val sn = snap ?: readSnapshot()
        next(engine.decide(sn, answers))
    }

    private fun showResult(d: Diagnosis): Unit = screen {
        last = d
        val offline = d.cause.side == Side.OPERATOR && d.channel == Channel.NONE
        tag(getString(if (offline) R.string.res_tag_offline else R.string.res_tag))
        label(getString(causeTitle(d.cause)), 22f, true)
        label(getString(R.string.conf_label, d.confidence), 13f, color = R.color.mute)
        bar(d.confidence)
        label(getString(plain(d.cause)))
        if (d.also.isNotEmpty()) {
            label(getString(R.string.also_title) + ": " + d.also.joinToString(" · ") { getString(causeTitle(it)) }, 14f, true, R.color.accent)
        }

        card {
            label(getString(R.string.evidence_title), 14f, true, parent = it)
            d.evidence.forEach { e -> evidenceRow(it, e) }
        }

        val stepLists = (listOf(d.cause) + d.also).mapNotNull { stepsOf(it) }
        if (stepLists.isNotEmpty()) {
            label(getString(R.string.steps_title), 16f, true, top = 10)
            var n = 1
            stepLists.forEach { arr ->
                resources.getStringArray(arr).forEach { s -> label("${n++}.  $s", 15f) }
            }
        }
        actions(d)
        button(getString(R.string.btn_home), false) { showHome() }
    }

    private fun actions(d: Diagnosis) {
        when (d.cause) {
            Cause.NO_PERMISSION -> {
                button(getString(R.string.btn_grant)) { withPermission { startScan() } }
                button(getString(R.string.btn_open_settings), false) {
                    openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                }
            }
            Cause.AIRPLANE -> settingsAndCheck(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            Cause.WRONG_DATA_LINE, Cause.NOT_INSTALLED -> settingsAndCheck(Settings.ACTION_WIRELESS_SETTINGS)
            Cause.DATA_OFF -> settingsAndCheck(Settings.ACTION_DATA_USAGE_SETTINGS)
            Cause.ROAMING_OFF -> settingsAndCheck(Settings.ACTION_DATA_ROAMING_SETTINGS)
            Cause.RESTART_NEEDED -> button(getString(R.string.btn_check_again)) { verify() }
            Cause.UNSUPPORTED, Cause.CARRIER_LOCK -> button(getString(R.string.btn_request_alt)) { handoff(d, ReportQueue.ALT) }
            Cause.ALL_GOOD -> Unit
            Cause.QR_USED, Cause.TRANSFER_PENDING, Cause.PROVISIONING -> when (d.channel) {
                Channel.ONLINE ->
                    if (d.cause == Cause.PROVISIONING) button(getString(R.string.btn_send_tech)) { handoff(d, ReportQueue.TECH) }
                    else button(getString(R.string.btn_fix_now)) { operatorFix(d) }
                Channel.SMS -> button(getString(R.string.btn_send_sms)) { sendSms(d) }
                Channel.NONE -> {
                    label(getString(R.string.offline_body), top = 8)
                    codeBox()
                    label(getString(R.string.offline_alt), 14f)
                    button(getString(R.string.btn_save_queue)) { handoff(d, ReportQueue.PENDING) }
                }
            }
        }
    }

    private fun settingsAndCheck(action: String) {
        button(getString(R.string.btn_open_settings)) { openSettings(action) }
        button(getString(R.string.btn_check_again), false) { verify() }
    }

    private fun operatorFix(d: Diagnosis) {
        screen {
            tag(getString(R.string.src_sim))
            h1(getString(R.string.fixing))
        }
        val r = run
        op.fix(d.cause) { ok ->
            if (r != run) return@fix
            if (!ok) handoff(d, ReportQueue.TECH)
            else screen {
                h1(getString(R.string.fix_done_title))
                label(getString(R.string.fix_done_body))
                button(getString(R.string.btn_check_again)) { verify() }
            }
        }
    }

    private fun sendSms(d: Diagnosis) {
        val body = getString(R.string.sms_body, code, d.cause.name)
        try {
            startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Config.OPERATOR_SMS_NUMBER)).putExtra("sms_body", body))
        } catch (e: Exception) {
            toast(body)
        }
        screen {
            tag(getString(R.string.ch_sms))
            h1(getString(R.string.btn_send_sms))
            codeBox()
            if (d.cause == Cause.PROVISIONING) {
                button(getString(R.string.btn_send_tech)) { handoff(d, ReportQueue.TECH) }
            } else {
                label(getString(R.string.sms_note))
                button(getString(R.string.btn_check_again)) { verify() }
            }
            button(getString(R.string.btn_home), false) { showHome() }
        }
    }

    /** Re-reads the phone. In demo mode, assumes the customer applied the fix. */
    private fun verify() {
        if (demo) demoFixed = true
        val sn = readSnapshot()
        snap = sn
        val step = engine.decide(sn, emptyMap())
        if (step is Step.Done && step.diagnosis.cause == Cause.ALL_GOOD) {
            showSuccess()
        } else {
            toast(getString(R.string.verify_fail))
            next(step)
        }
    }

    private fun showSuccess(): Unit = screen {
        val secs = ((System.currentTimeMillis() - t0) / 1000).toInt().coerceAtLeast(1)
        last?.let { queue.add(Report(code, getString(causeTitle(it.cause)), ReportQueue.SOLVED, System.currentTimeMillis())) }
        bigMark("✓", R.color.ok)
        h1(getString(R.string.success_title), center = true)
        label(getString(R.string.success_body, secs), color = R.color.mute).textAlignment = View.TEXT_ALIGNMENT_CENTER
        button(getString(R.string.btn_new_case)) { showHome() }
    }

    private fun handoff(d: Diagnosis, status: String) {
        queue.add(Report(code, getString(causeTitle(d.cause)), status, System.currentTimeMillis()))
        val (title, body) = when (status) {
            ReportQueue.PENDING -> R.string.hand_pending_title to R.string.hand_pending_body
            ReportQueue.ALT -> R.string.hand_alt_title to R.string.hand_alt_body
            else -> R.string.hand_tech_title to R.string.hand_tech_body
        }
        screen {
            bigMark("↗", R.color.ink)
            h1(getString(title), center = true)
            label(getString(body), color = R.color.mute).textAlignment = View.TEXT_ALIGNMENT_CENTER
            codeBox()
            button(getString(R.string.btn_cases), false) { showCases() }
            button(getString(R.string.btn_home), false) { showHome() }
        }
    }

    private fun showCases(): Unit = screen {
        h1(getString(R.string.cases_title))
        val all = queue.all()
        if (all.isEmpty()) label(getString(R.string.cases_empty), color = R.color.mute)
        all.forEach { r ->
            card {
                label(r.code, 16f, true, parent = it)
                label(r.cause, 14f, parent = it)
                label(getString(statusName(r.status)), 13f, true,
                    if (r.status == ReportQueue.SOLVED || r.status == ReportQueue.SENT) R.color.ok else R.color.accent, parent = it)
            }
        }
        button(getString(R.string.btn_home), false) { showHome() }
    }

    private fun showPreTravel() {
        if (!demo && !Probe.hasPhonePermission(this)) {
            afterPerm = { preTravelNow() }
            permLauncher.launch(Manifest.permission.READ_PHONE_STATE)
            return
        }
        preTravelNow()
    }

    private fun preTravelNow() {
        val sn = readSnapshot()
        val src = if (sn.simulated) Source.SIMULATED else Source.REAL
        val installed = sn.subs.any { it.embedded }
        val ev = listOf(
            Evidence(getString(if (sn.esimSupported) R.string.pre_ok_esim else R.string.ev_esim_unsupported), sn.esimSupported, src),
            Evidence(getString(if (!sn.simLocked) R.string.pre_ok_lock else R.string.ev_lock_yes), !sn.simLocked, src),
            Evidence(getString(if (installed) R.string.pre_ok_installed else R.string.pre_bad_installed), installed, src),
            Evidence(getString(R.string.pre_offline), true, Source.REAL)
        )
        val ready = sn.esimSupported && !sn.simLocked && installed
        screen {
            onHome = false
            tag(getString(R.string.btn_pre_travel))
            h1(getString(R.string.pre_title))
            label(getString(R.string.pre_body), color = R.color.mute)
        }
        val r = run
        ev.forEachIndexed { i, e -> ui.postDelayed({ if (r == run) evidenceRow(root, e) }, 400L * (i + 1)) }
        ui.postDelayed({
            if (r != run) return@postDelayed
            label(getString(if (ready) R.string.pre_ready else R.string.pre_not_ready), 20f, true,
                if (ready) R.color.ok else R.color.accent, top = 12)
            if (ready) label(getString(R.string.pre_roam_hint))
            else button(getString(R.string.btn_not_working)) { showConsent() }
            button(getString(R.string.btn_home), false) { showHome() }
        }, 400L * (ev.size + 1))
    }

    // ---------------------------------------------------------------- demo + language

    private fun toggleDemo() {
        val on = !demo
        prefs.edit().putBoolean("demo", on).apply()
        demoFixed = false
        if (on) pickDemo() else showHome()
    }

    private fun pickDemo() {
        val names = Demo.ids.map { getString(Demo.label(it)) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.demo_pick_case)
            .setItems(names) { _, i ->
                prefs.edit().putString("case", Demo.ids[i]).apply()
                pickChannel()
            }
            .setOnCancelListener { showHome() }
            .show()
    }

    private fun pickChannel() {
        val chs = Channel.values()
        AlertDialog.Builder(this)
            .setTitle(R.string.demo_pick_channel)
            .setItems(chs.map { getString(engine.channelName(it)) }.toTypedArray()) { _, i ->
                prefs.edit().putString("channel", chs[i].name).apply()
                demoFixed = false
                flush()
                showHome()
            }
            .setOnCancelListener { showHome() }
            .show()
    }

    private fun toggleLang() {
        val tags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        val cur = if (tags.isNotEmpty()) tags else resources.configuration.locales[0].toLanguageTag()
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (cur.startsWith("ar")) "en" else "ar"))
    }

    // ---------------------------------------------------------------- mappings

    private fun causeTitle(c: Cause): Int = when (c) {
        Cause.NO_PERMISSION -> R.string.cause_no_permission
        Cause.AIRPLANE -> R.string.cause_airplane
        Cause.UNSUPPORTED -> R.string.cause_unsupported
        Cause.CARRIER_LOCK -> R.string.cause_lock
        Cause.NOT_INSTALLED -> R.string.cause_not_installed
        Cause.QR_USED -> R.string.cause_qr_used
        Cause.TRANSFER_PENDING -> R.string.cause_transfer
        Cause.WRONG_DATA_LINE -> R.string.cause_wrong_line
        Cause.DATA_OFF -> R.string.cause_data_off
        Cause.ROAMING_OFF -> R.string.cause_roaming_off
        Cause.RESTART_NEEDED -> R.string.cause_restart
        Cause.PROVISIONING -> R.string.cause_provisioning
        Cause.ALL_GOOD -> R.string.cause_all_good
    }

    private fun plain(c: Cause): Int = when (c) {
        Cause.NO_PERMISSION -> R.string.plain_no_permission
        Cause.AIRPLANE -> R.string.plain_airplane
        Cause.UNSUPPORTED -> R.string.plain_unsupported
        Cause.CARRIER_LOCK -> R.string.plain_lock
        Cause.NOT_INSTALLED -> R.string.plain_not_installed
        Cause.QR_USED -> R.string.plain_qr_used
        Cause.TRANSFER_PENDING -> R.string.plain_transfer
        Cause.WRONG_DATA_LINE, Cause.DATA_OFF, Cause.ROAMING_OFF -> R.string.plain_settings
        Cause.RESTART_NEEDED -> R.string.plain_restart
        Cause.PROVISIONING -> R.string.plain_provisioning
        Cause.ALL_GOOD -> R.string.plain_all_good
    }

    private fun stepsOf(c: Cause): Int? = when (c) {
        Cause.AIRPLANE -> R.array.steps_airplane
        Cause.UNSUPPORTED -> R.array.steps_unsupported
        Cause.CARRIER_LOCK -> R.array.steps_lock
        Cause.NOT_INSTALLED -> R.array.steps_not_installed
        Cause.WRONG_DATA_LINE -> R.array.steps_wrong_line
        Cause.DATA_OFF -> R.array.steps_data_off
        Cause.ROAMING_OFF -> R.array.steps_roaming_off
        Cause.RESTART_NEEDED -> R.array.steps_restart
        else -> null
    }

    private fun statusName(s: String): Int = when (s) {
        ReportQueue.PENDING -> R.string.status_pending
        ReportQueue.SENT -> R.string.status_sent
        ReportQueue.SOLVED -> R.string.status_solved
        ReportQueue.TECH -> R.string.status_tech
        else -> R.string.status_alt
    }

    // ---------------------------------------------------------------- UI kit

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun col(id: Int) = ContextCompat.getColor(this, id)
    private fun round(colorId: Int, r: Int) = GradientDrawable().apply {
        cornerRadius = dp(r).toFloat()
        setColor(col(colorId))
    }

    private fun screen(block: () -> Unit) {
        run++
        onHome = false
        root.removeAllViews()
        block()
        scroll.post { scroll.scrollTo(0, 0) }
    }

    private fun label(
        t: CharSequence, size: Float = 16f, bold: Boolean = false, color: Int = R.color.ink,
        parent: ViewGroup = root, top: Int = 0
    ): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(col(color))
        if (bold) v.setTypeface(v.typeface, Typeface.BOLD)
        v.setLineSpacing(0f, 1.25f)
        v.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        v.setPadding(0, dp(top), 0, dp(6))
        parent.addView(v)
        return v
    }

    private fun h1(t: String, center: Boolean = false) {
        val v = label(t, 26f, true, top = 6)
        if (center) {
            v.textAlignment = View.TEXT_ALIGNMENT_CENTER
            v.gravity = Gravity.CENTER
        }
    }

    private fun brand() {
        val sb = SpannableStringBuilder("Echo")
        val s = sb.length
        sb.append("Trace")
        sb.setSpan(ForegroundColorSpan(col(R.color.accent)), s, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        label(sb, 22f, true)
    }

    private fun tag(t: String) {
        val v = TextView(this)
        v.text = t
        v.textSize = 12f
        v.setTextColor(col(R.color.mute))
        v.setTypeface(v.typeface, Typeface.BOLD)
        v.setPadding(dp(10), dp(3), dp(10), dp(3))
        v.background = GradientDrawable().apply {
            cornerRadius = dp(99).toFloat()
            setStroke(dp(1), col(R.color.line))
        }
        val wrap = LinearLayout(this)
        wrap.addView(v)
        root.addView(wrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(8)
        })
    }

    private fun spacer(h: Int) = root.addView(View(this), LinearLayout.LayoutParams(1, dp(h)))

    private fun button(
        t: String, primary: Boolean = true, parent: ViewGroup = root, weighted: Boolean = false, onClick: () -> Unit
    ): Button {
        val b = Button(this)
        b.text = t
        b.isAllCaps = false
        b.textSize = 16f
        b.setTypeface(b.typeface, Typeface.BOLD)
        b.stateListAnimator = null
        b.minHeight = dp(54)
        b.setTextColor(if (primary) Color.WHITE else col(R.color.ink))
        b.background = GradientDrawable().apply {
            cornerRadius = dp(16).toFloat()
            if (primary) setColor(col(R.color.accent)) else {
                setColor(Color.TRANSPARENT)
                setStroke(dp(1), col(R.color.line))
            }
        }
        b.setOnClickListener { onClick() }
        val lp = if (weighted) LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(4); marginEnd = dp(4); topMargin = dp(10)
        } else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10)
        }
        parent.addView(b, lp)
        return b
    }

    private fun card(block: (LinearLayout) -> Unit) {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(14), dp(12), dp(14), dp(10))
        c.background = round(R.color.soft, 14)
        root.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8); bottomMargin = dp(8)
        })
        block(c)
    }

    private fun bar(pct: Int) {
        val track = LinearLayout(this)
        track.orientation = LinearLayout.HORIZONTAL
        track.background = round(R.color.line, 8)
        val fill = View(this)
        fill.background = round(R.color.accent, 8)
        track.addView(fill, LinearLayout.LayoutParams(0, dp(8), pct.toFloat()))
        track.addView(View(this), LinearLayout.LayoutParams(0, dp(8), (100 - pct).coerceAtLeast(0).toFloat()))
        root.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)).apply { bottomMargin = dp(14) })
    }

    private fun codeBox() {
        val v = TextView(this)
        v.text = code
        v.textSize = 28f
        v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
        v.setTextColor(col(R.color.ink))
        v.gravity = Gravity.CENTER
        v.textDirection = View.TEXT_DIRECTION_LTR
        v.setPadding(dp(8), dp(12), dp(8), dp(12))
        v.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setStroke(dp(2), col(R.color.accent), dp(8).toFloat(), dp(6).toFloat())
        }
        root.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8); bottomMargin = dp(12)
        })
    }

    private fun bigMark(sym: String, colorId: Int) {
        val v = TextView(this)
        v.text = sym
        v.textSize = 40f
        v.gravity = Gravity.CENTER
        v.setTextColor(if (colorId == R.color.ink) col(R.color.inv) else Color.WHITE)
        v.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(col(colorId)) }
        val wrap = LinearLayout(this)
        wrap.gravity = Gravity.CENTER
        wrap.addView(v, LinearLayout.LayoutParams(dp(96), dp(96)))
        root.addView(wrap, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(24); bottomMargin = dp(10)
        })
    }

    private fun evidenceRow(parent: ViewGroup, e: Evidence) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(6), 0, dp(6))
        val sym = TextView(this)
        sym.text = if (e.ok) "✓" else "!"
        sym.setTextColor(Color.WHITE)
        sym.textSize = 12f
        sym.gravity = Gravity.CENTER
        sym.setTypeface(sym.typeface, Typeface.BOLD)
        sym.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(col(if (e.ok) R.color.ok else R.color.accent))
        }
        row.addView(sym, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(10); topMargin = dp(2) })

        val srcName = getString(when (e.source) {
            Source.REAL -> R.string.src_real
            Source.SIMULATED -> R.string.src_sim
            Source.ANSWER -> R.string.src_answer
        })
        val sb = SpannableStringBuilder(e.text).append("\n")
        val start = sb.length
        sb.append(srcName)
        sb.setSpan(RelativeSizeSpan(0.8f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(
            ForegroundColorSpan(col(if (e.source == Source.REAL) R.color.ok else R.color.mute)),
            start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        val body = TextView(this)
        body.text = sb
        body.textSize = 14f
        body.setTextColor(col(R.color.ink))
        body.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        row.addView(body, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        parent.addView(row)
    }

    private fun openSettings(action: String, data: Uri? = null) {
        try {
            startActivity(Intent(action).apply { if (data != null) setData(data) })
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
}
