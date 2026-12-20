package app.lenslift

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** A camera Lenslift has connected to, so it can rejoin its Wi-Fi with one tap. */
data class SavedCamera(val ssid: String, val password: String, val model: String = "", val lastUsed: Long = 0) {
    /** "α6600" for an ILCE-6600; otherwise the model or the SSID's name part. */
    val label: String
        get() {
            val m = model.ifEmpty { ssid.substringAfter(':', "") }
            return when {
                m.startsWith("ILCE-") -> "α" + m.removePrefix("ILCE-")
                m.isNotEmpty() -> m
                else -> ssid.removePrefix("DIRECT-")
            }
        }
}

/**
 * The cameras whose Wi-Fi this phone has joined, newest first. Kept in their own
 * preferences file, which backup rules exclude: it holds Wi-Fi passwords.
 */
class SavedCameras(context: Context) {
    private val sp = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private val _list = MutableStateFlow(load())
    val list: StateFlow<List<SavedCamera>> = _list.asStateFlow()

    @Synchronized
    fun remember(c: SavedCamera) {
        val old = _list.value.firstOrNull { it.ssid == c.ssid }
        val merged = c.copy(model = c.model.ifEmpty { old?.model ?: "" })
        store(listOf(merged) + _list.value.filter { it.ssid != c.ssid }.take(MAX - 1))
    }

    @Synchronized
    fun forget(ssid: String) = store(_list.value.filter { it.ssid != ssid })

    private fun store(list: List<SavedCamera>) {
        _list.value = list
        val arr = JSONArray()
        for (c in list) {
            arr.put(JSONObject().put("ssid", c.ssid).put("password", c.password).put("model", c.model).put("lastUsed", c.lastUsed))
        }
        sp.edit().putString(KEY, arr.toString()).apply()
    }

    private fun load(): List<SavedCamera> = runCatching {
        val arr = JSONArray(sp.getString(KEY, "[]"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            SavedCamera(o.getString("ssid"), o.optString("password"), o.optString("model"), o.optLong("lastUsed"))
        }
    }.getOrDefault(emptyList())

    companion object {
        const val FILE = "cameras"
        private const val KEY = "list"
        private const val MAX = 8
    }
}
