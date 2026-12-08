package com.echotrace.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Report(val code: String, val cause: String, val status: String, val time: Long)

/** Reports saved on the phone; pending ones are "sent" as soon as a connection appears. */
class ReportQueue(c: Context) {
    private val p = c.getSharedPreferences("reports", Context.MODE_PRIVATE)

    fun all(): List<Report> {
        val a = try { JSONArray(p.getString("list", "[]")) } catch (e: Exception) { JSONArray() }
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Report(o.getString("code"), o.getString("cause"), o.getString("status"), o.getLong("time"))
        }
    }

    fun add(r: Report) = save(listOf(r) + all())

    /** Marks pending reports as sent (simulated upload). Returns how many were sent. */
    fun flush(): Int {
        val l = all()
        val n = l.count { it.status == PENDING }
        if (n > 0) save(l.map { if (it.status == PENDING) it.copy(status = SENT) else it })
        return n
    }

    private fun save(l: List<Report>) {
        val a = JSONArray()
        l.take(50).forEach {
            a.put(JSONObject().put("code", it.code).put("cause", it.cause).put("status", it.status).put("time", it.time))
        }
        p.edit().putString("list", a.toString()).apply()
    }

    companion object {
        const val PENDING = "pending"
        const val SENT = "sent"
        const val SOLVED = "solved"
        const val TECH = "tech"
        const val ALT = "alt"
    }
}
