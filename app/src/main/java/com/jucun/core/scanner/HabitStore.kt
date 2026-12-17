package com.jucun.core.scanner

import android.content.Context
import org.json.JSONArray
import android.util.Base64
import java.nio.ByteBuffer

private fun encodeVector(values: FloatArray): String {
    val bytes = ByteBuffer.allocate(values.size * 4)
    values.forEach { bytes.putFloat(it) }
    return Base64.encodeToString(bytes.array(), Base64.NO_WRAP)
}

private fun decodeVector(text: String): FloatArray? = runCatching {
    if (text.length !in 1..3000) return null
    val bytes = ByteBuffer.wrap(Base64.decode(text, Base64.NO_WRAP))
    if (bytes.limit() !in listOf(384*4,512*4)) return null
    FloatArray(bytes.limit()/4) { bytes.float }
}.getOrNull()

internal class HabitStore(context: Context) {
    private val prefs = context.getSharedPreferences("local_category_habits",0)
    var enabled: Boolean
        get() = prefs.getBoolean("enabled",false)
        set(value) { prefs.edit().putBoolean("enabled",value).apply() }

    fun read(): List<Habit> = runCatching {
        val array = JSONArray(prefs.getString("examples","[]"))
        List(array.length()) { i ->
            val row = array.getJSONArray(i)
            Habit(row.getString(0),row.getString(1),row.getString(2) to row.getString(3),decodeVector(row.optString(4,"")))
        }
    }.getOrDefault(emptyList())

    fun save(items: List<Habit>) {
        val array = JSONArray()
        items.forEach { array.put(JSONArray(listOf(it.id,it.name,it.label.first,it.label.second,it.vector?.let(::encodeVector).orEmpty()))) }
        prefs.edit().putString("examples",array.toString()).apply()
    }
}

internal fun habitId(uri: String): String = android.util.Base64.encodeToString(
    java.security.MessageDigest.getInstance("SHA-256").digest(identity(uri).toByteArray()),
    android.util.Base64.NO_WRAP)
