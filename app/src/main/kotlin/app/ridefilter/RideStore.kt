package app.ridefilter

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

class RideStore(context: Context) {
    private val prefs = context.getSharedPreferences("rides", Context.MODE_PRIVATE)
    val revision = mutableIntStateOf(0)
    val engine = DispatchEngine().apply {
        words = prefs.getStringSet("words", emptySet()).orEmpty().toSet()
        limit = prefs.getInt("limit",2)
        used = prefs.getInt("used",0)
        day = LocalDate.parse(prefs.getString("day",LocalDate.now().toString()))
        rollover(LocalDate.now())
        val rows = JSONArray(prefs.getString("records","[]"))
        records = List(rows.length()) { i ->
            val row = rows.getJSONArray(i)
            Ride(row.getLong(0),row.getString(1),row.getString(2),Status.valueOf(row.getString(3)))
        }
        val times = JSONObject(prefs.getString("processed",null) ?: "{}")
        times.keys().forEach { processed[it] = times.getLong(it) }
    }

    fun save() = with(engine) {
        val rows = JSONArray()
        records.forEach { rows.put(JSONArray(listOf(it.time,it.plate,it.model,it.status.name))) }
        prefs.edit().putStringSet("words",words).putInt("limit",limit).putInt("used",used)
            .putString("day",day.toString()).putString("records",rows.toString())
            .putString("processed",JSONObject(processed).toString()).apply()
        revision.intValue++
    }

    companion object {
        private var shared: RideStore? = null
        fun get(context: Context) = shared ?: RideStore(context.applicationContext).also { shared = it }
    }
}
