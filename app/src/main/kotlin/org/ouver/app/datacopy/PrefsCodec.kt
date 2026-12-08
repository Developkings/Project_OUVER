package org.ouver.app.datacopy

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * One preferences file as JSON for the data copy: each key with its type, so a number comes back as
 * the same kind of number. Loading writes through SharedPreferences itself, so the app's own cached
 * copy never disagrees with the file.
 */
internal object PrefsCodec {
    fun encode(values: Map<String, *>): String {
        val out = JSONObject()
        for ((key, value) in values.toSortedMap()) {
            val item = JSONObject()
            when (value) {
                is Boolean -> item.put("t", "b").put("v", value)
                is Int -> item.put("t", "i").put("v", value)
                is Long -> item.put("t", "l").put("v", value)
                is Float -> item.put("t", "f").put("v", value.toDouble())
                is String -> item.put("t", "s").put("v", value)
                is Set<*> -> item.put("t", "ss").put("v", JSONArray(value.map { it.toString() }.sorted()))
                else -> continue
            }
            out.put(key, item)
        }
        return out.toString()
    }

    /** The typed values of [text]; throws [IllegalArgumentException] when it is not such a file. */
    fun decode(text: String): Map<String, Any> = try {
        val obj = JSONObject(text)
        obj.keys().asSequence().associateWith { key ->
            val item = obj.getJSONObject(key)
            when (item.getString("t")) {
                "b" -> item.getBoolean("v")
                "i" -> item.getInt("v")
                "l" -> item.getLong("v")
                "f" -> item.getDouble("v").toFloat()
                "s" -> item.getString("v")
                "ss" -> item.getJSONArray("v").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                else -> throw IllegalArgumentException("unknown type")
            }
        }
    } catch (e: JSONException) {
        throw IllegalArgumentException("not a settings file", e)
    }

    /** Replaces every value of [prefs] with [values] in one commit; false when the write failed. */
    fun replace(prefs: SharedPreferences, values: Map<String, Any>): Boolean {
        val edit = prefs.edit().clear()
        for ((key, value) in values) {
            @Suppress("UNCHECKED_CAST")
            when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is String -> edit.putString(key, value)
                is Set<*> -> edit.putStringSet(key, value as Set<String>)
            }
        }
        return edit.commit()
    }
}
