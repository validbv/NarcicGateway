package dev.valid7996.narcicgeteway.desktop.runtime

import dev.valid7996.narcicgeteway.platform.KeyValueStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class DesktopKeyValueStore(private val file: File) : KeyValueStore {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = false }
    private val map = ConcurrentHashMap<String, String>()
    private val writeLock = Any()

    init {
        load()
    }

    private fun load() {
        if (!file.exists()) return
        runCatching {
            val root = json.parseToJsonElement(file.readText()).jsonObject
            root.forEach { (k, v) ->
                (v as? JsonPrimitive)?.contentOrNull?.let { map[k] = it }
            }
        }
    }

    private fun flush() {
        synchronized(writeLock) {
            file.parentFile?.mkdirs()
            val obj = buildJsonObject {
                map.entries.sortedBy { it.key }.forEach { (k, v) ->
                    put(k, JsonPrimitive(v))
                }
            }
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(obj.toString())
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
    }

    override fun getString(key: String): String? = map[key]

    override fun putString(key: String, value: String?) {
        if (value == null) map.remove(key) else map[key] = value
        flush()
    }

    override fun getInt(key: String, default: Int): Int = map[key]?.toIntOrNull() ?: default

    override fun putInt(key: String, value: Int) {
        map[key] = value.toString()
        flush()
    }

    override fun getBoolean(key: String, default: Boolean): Boolean =
        when (map[key]?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> default
        }

    override fun putBoolean(key: String, value: Boolean) {
        map[key] = value.toString()
        flush()
    }

    override fun remove(key: String) {
        map.remove(key)
        flush()
    }
}
