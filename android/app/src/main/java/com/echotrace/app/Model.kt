package com.echotrace.app

/** Which way the app can reach the operator right now. */
enum class Channel { ONLINE, SMS, NONE }

/** Where a piece of evidence came from — shown next to every line so judges see what is real. */
enum class Source { REAL, SIMULATED, ANSWER }

enum class Side { DEVICE, OPERATOR }

enum class Question { SCANNED_BEFORE, TRANSFER, RESTARTED }

enum class Cause(val side: Side) {
    NO_PERMISSION(Side.DEVICE),
    AIRPLANE(Side.DEVICE),
    UNSUPPORTED(Side.DEVICE),
    CARRIER_LOCK(Side.DEVICE),
    NOT_INSTALLED(Side.DEVICE),
    QR_USED(Side.OPERATOR),
    TRANSFER_PENDING(Side.OPERATOR),
    WRONG_DATA_LINE(Side.DEVICE),
    DATA_OFF(Side.DEVICE),
    ROAMING_OFF(Side.DEVICE),
    RESTART_NEEDED(Side.DEVICE),
    PROVISIONING(Side.OPERATOR),
    ALL_GOOD(Side.DEVICE)
}

data class SubInfo(
    val id: Int,
    val name: String,
    val embedded: Boolean,
    val slot: Int,
    val roamingNow: Boolean,
    val dataRoamingOn: Boolean,
    val operatorName: String
)

/** Everything the app read from the phone (or from a demo scenario). */
data class DeviceSnapshot(
    val model: String,
    val os: String,
    val esimSupported: Boolean,
    val airplane: Boolean,
    val simLocked: Boolean,
    val subs: List<SubInfo>,
    val defaultDataSubId: Int,
    val mobileDataOn: Boolean,
    val channel: Channel,
    val permission: Boolean,
    val simulated: Boolean
)

data class Evidence(val text: String, val ok: Boolean, val source: Source)

data class Diagnosis(
    val cause: Cause,
    val confidence: Int,
    val evidence: List<Evidence>,
    val channel: Channel,
    val also: List<Cause> = emptyList()
)

sealed class Step {
    data class Ask(val question: Question, val evidence: List<Evidence>) : Step()
    data class Done(val diagnosis: Diagnosis) : Step()
}
