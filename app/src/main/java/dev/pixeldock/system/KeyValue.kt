package dev.pixeldock.system

import android.content.SharedPreferences

/** Tiny persistence seam so stores are testable on the JVM without Android. */
interface KeyValue {
    fun getLong(key: String): Long?
    fun putLong(key: String, value: Long?)
    fun getString(key: String): String?
    fun putString(key: String, value: String?)
}

class PrefsKeyValue(private val prefs: SharedPreferences) : KeyValue {
    override fun getLong(key: String) = if (prefs.contains(key)) prefs.getLong(key, 0) else null
    override fun putLong(key: String, value: Long?) {
        prefs.edit().apply { if (value == null) remove(key) else putLong(key, value) }.apply()
    }
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}

class MemoryKeyValue : KeyValue {
    private val map = HashMap<String, Any>()
    override fun getLong(key: String) = map[key] as? Long
    override fun putLong(key: String, value: Long?) { if (value == null) map.remove(key) else map[key] = value }
    override fun getString(key: String) = map[key] as? String
    override fun putString(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
}
