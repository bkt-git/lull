package app.lull.android

import org.json.JSONObject
import java.time.LocalDate

/** What happened on each day. Stays on the phone. */
data class Day(val seconds: Map<String, Int> = emptyMap(), val removed: Map<String, Int> = emptyMap(), val extraMinutes: Int = 0) {
    val totalSeconds get() = seconds.values.sum()
}

data class Ledger(private val days: Map<String, Day> = emptyMap()) {
    operator fun get(date: LocalDate) = days["$date"] ?: Day()

    fun with(date: LocalDate, change: (Day) -> Day) = Ledger(days + ("$date" to change(get(date))))

    /** The last seven days, oldest first. */
    fun week(today: LocalDate) = (6L downTo 0L).map { today.minusDays(it) }.map { it to get(it) }

    fun toJson(): String {
        val json = JSONObject()
        for ((date, day) in days) {
            json.put(date, JSONObject().put("seconds", JSONObject(day.seconds)).put("removed", JSONObject(day.removed)).put("extraMinutes", day.extraMinutes))
        }
        return json.toString()
    }

    companion object {
        /** Days older than `oldest` are forgotten. */
        fun fromJson(text: String, oldest: LocalDate): Ledger {
            val json = JSONObject(text)
            fun numbers(day: JSONObject, name: String) = day.optJSONObject(name)?.let { all -> all.keys().asSequence().associateWith { all.getInt(it) } } ?: emptyMap()
            return Ledger(json.keys().asSequence().filter { it >= "$oldest" }.associateWith { date ->
                val day = json.getJSONObject(date)
                Day(numbers(day, "seconds"), numbers(day, "removed"), day.optInt("extraMinutes"))
            })
        }
    }
}
