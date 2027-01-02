package dev.adaptivewake

import org.json.JSONArray
import org.json.JSONObject

const val SYNC_PATH = "/adaptivewake/alarm/v1"
const val STATE_PATH = "/adaptivewake/summary/v1"
const val MAX_ALARMS = 16
const val HISTORY = 30

fun Rule.json(): JSONObject = JSONObject().put("id", id).put("hour",hour).put("minute",minute)
    .put("days",days).put("window",window).put("enabled",enabled).put("label",label)
    .put("snooze",snooze).put("mode",mode)
fun JSONObject.rule() = Rule(getString("id"),getInt("hour"),getInt("minute"),getInt("days"),
    getInt("window"),getBoolean("enabled"),getString("label"),getInt("snooze"),getString("mode"))
private fun Episode.json() = JSONObject().put("step",step.name).put("first",first)
    .put("firstDismiss",firstDismiss).put("rings",rings).put("snoozes",snoozes)
    .put("dismissals",dismissals).put("early",early).put("since",since).put("due",due)
private fun JSONObject.session() = Episode(Step.valueOf(getString("step")),getLong("first"),
    getLong("firstDismiss"),getInt("rings"),getInt("snoozes"),getInt("dismissals"),
    getBoolean("early"),getLong("since"),getLong("due"))
private fun Entry.json() = JSONObject().put("rule",rule.json()).put("at",at)
    .put("token",token).put("session",session.json())
private fun JSONObject.entry() = Entry(getJSONObject("rule").rule(),getLong("at"),
    getString("token"),getJSONObject("session").session())
private fun Morning.json() = JSONObject().put("label",label).put("scheduled",scheduled)
    .put("ended",ended).put("result",result).put("session",session.json()).put("zone",zone)
private fun JSONObject.morning() = Morning(getString("label"),getLong("scheduled"),getLong("ended"),
    getString("result"),getJSONObject("session").session(),getString("zone"))
private fun <T> JSONArray.items(read: (JSONObject) -> T) = List(length()) { read(getJSONObject(it)) }

data class Book(val alarms: List<Entry> = emptyList(), val mornings: List<Morning> = emptyList(),
                val revision: Long = 0) {
    val next get() = alarms.filter { it.rule.enabled }.minWithOrNull(
        compareBy<Entry> { if (it.session.step == Step.RINGING) 0 else if (it.active) 1 else 2 }.thenBy { it.due })
    fun replace(old: Entry?, fresh: Entry?) = copy(alarms = alarms.filterNot { it == old } + listOfNotNull(fresh))
    fun json(): JSONObject = JSONObject().put("revision",revision)
        .put("alarms",JSONArray(alarms.map { it.json() })).put("history",JSONArray(mornings.map { it.json() }))
}

fun JSONObject.book() = Book(getJSONArray("alarms").items { it.entry() },
    getJSONArray("history").items { it.morning() }, getLong("revision"))
