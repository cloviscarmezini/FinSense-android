package br.com.finsense.android.models

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID

object JsonUtils {
    private val localDateTimePatterns = listOf(
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"),
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    )

    fun formatIsoUtc(millis: Long): String = Instant.ofEpochMilli(millis).toString()

    fun parseFlexibleDateMillis(raw: Any?): Long? {
        if (raw == null || raw == JSONObject.NULL) return null
        when (raw) {
            is Number -> {
                val d = raw.toDouble()
                return if (d > 1e11) d.toLong() else (d * 1000.0).toLong()
            }
            is String -> {
                val s = raw.trim()
                if (s.isEmpty()) return null
                s.toDoubleOrNull()?.let { num ->
                    return if (num > 1e11) num.toLong() else (num * 1000.0).toLong()
                }
                runCatching { return Instant.parse(s).toEpochMilli() }
                runCatching { return OffsetDateTime.parse(s).toInstant().toEpochMilli() }
                for (fmt in localDateTimePatterns) {
                    runCatching {
                        return LocalDateTime.parse(s, fmt).toInstant(ZoneOffset.UTC).toEpochMilli()
                    }
                }
                runCatching {
                    return LocalDate.parse(s).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                }
                return null
            }
            else -> return null
        }
    }

    fun JSONObject.optStringDual(camel: String, snake: String): String? {
        if (has(camel) && !isNull(camel)) {
            val v = opt(camel)
            if (v != null && v != JSONObject.NULL) return v.toString()
        }
        if (has(snake) && !isNull(snake)) {
            val v = opt(snake)
            if (v != null && v != JSONObject.NULL) return v.toString()
        }
        return null
    }

    fun JSONObject.optUuidDual(camel: String, snake: String): UUID? {
        val s = optStringDual(camel, snake) ?: return null
        return runCatching { UUID.fromString(s) }.getOrNull()
    }

    fun JSONObject.optDoubleDual(camel: String, snake: String): Double? {
        if (has(camel) && !isNull(camel)) {
            val v = opt(camel)
            when (v) {
                is Number -> return v.toDouble()
                is String -> v.toDoubleOrNull()?.let { return it }
            }
        }
        if (has(snake) && !isNull(snake)) {
            val v = opt(snake)
            when (v) {
                is Number -> return v.toDouble()
                is String -> v.toDoubleOrNull()?.let { return it }
            }
        }
        return null
    }

    fun JSONObject.optBigDecimalDual(camel: String, snake: String): BigDecimal? {
        if (has(camel) && !isNull(camel)) {
            val v = opt(camel)
            when (v) {
                is BigDecimal -> return v
                is Number -> return BigDecimal.valueOf(v.toDouble())
                is String -> v.toBigDecimalOrNull()?.let { return it }
            }
        }
        if (has(snake) && !isNull(snake)) {
            val v = opt(snake)
            when (v) {
                is BigDecimal -> return v
                is Number -> return BigDecimal.valueOf(v.toDouble())
                is String -> v.toBigDecimalOrNull()?.let { return it }
            }
        }
        return null
    }

    fun JSONObject.optIntDual(camel: String, snake: String): Int? {
        if (has(camel) && !isNull(camel)) {
            val v = opt(camel)
            when (v) {
                is Number -> return v.toInt()
                is String -> v.toIntOrNull()?.let { return it }
            }
        }
        if (has(snake) && !isNull(snake)) {
            val v = opt(snake)
            when (v) {
                is Number -> return v.toInt()
                is String -> v.toIntOrNull()?.let { return it }
            }
        }
        return null
    }

    fun JSONObject.optBoolDual(camel: String, snake: String): Boolean? {
        if (has(camel) && !isNull(camel)) {
            val v = opt(camel)
            if (v is Boolean) return v
            if (v is Number) return v.toInt() != 0
            if (v is String) return v.equals("true", ignoreCase = true) || v == "1"
        }
        if (has(snake) && !isNull(snake)) {
            val v = opt(snake)
            if (v is Boolean) return v
            if (v is Number) return v.toInt() != 0
            if (v is String) return v.equals("true", ignoreCase = true) || v == "1"
        }
        return null
    }

    fun JSONObject.optDateMillisDual(camel: String, snake: String): Long? {
        if (has(camel) && !isNull(camel)) {
            parseFlexibleDateMillis(opt(camel))?.let { return it }
        }
        if (has(snake) && !isNull(snake)) {
            parseFlexibleDateMillis(opt(snake))?.let { return it }
        }
        return null
    }

    fun JSONObject.optStringListDual(camel: String, snake: String): List<String>? {
        val arr = optJSONArray(camel) ?: optJSONArray(snake) ?: return null
        return buildList {
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "")
                if (v.isNotEmpty() || !arr.isNull(i)) add(v)
            }
        }
    }

    fun JSONObject.optIntDoubleMapDual(camel: String, snake: String): Map<Int, Double>? {
        val obj = optJSONObject(camel) ?: optJSONObject(snake) ?: return null
        val map = mutableMapOf<Int, Double>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val intKey = k.toIntOrNull() ?: continue
            val valDouble = when (val raw = obj.opt(k)) {
                is Number -> raw.toDouble()
                is String -> raw.toDoubleOrNull()
                else -> null
            } ?: continue
            map[intKey] = valDouble
        }
        return map
    }

    fun JSONObject.optIntSetDual(camel: String, snake: String): Set<Int>? {
        val arr = optJSONArray(camel) ?: optJSONArray(snake) ?: return null
        val set = mutableSetOf<Int>()
        for (i in 0 until arr.length()) {
            when (val raw = arr.opt(i)) {
                is Number -> set.add(raw.toInt())
                is String -> raw.toIntOrNull()?.let { set.add(it) }
            }
        }
        return set
    }

    fun JSONObject.putIfNotNull(key: String, value: Any?): JSONObject {
        if (value != null) put(key, value)
        return this
    }

    fun camelToSnake(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length + 4)
        for (i in input.indices) {
            val c = input[i]
            if (c.isUpperCase()) {
                val prevLowerOrDigit = i > 0 && (input[i - 1].isLowerCase() || input[i - 1].isDigit())
                val nextLower = i + 1 < input.length && input[i + 1].isLowerCase()
                if (i > 0 && (prevLowerOrDigit || nextLower)) {
                    sb.append('_')
                }
                sb.append(c.lowercaseChar())
            } else {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    /** Converts camelCase keys recursively to snake_case for BackendAPIClient sync push payloads, preserving map-of-int keys. */
    fun toSnakeCaseJson(value: Any?): Any? = when (value) {
        is JSONObject -> {
            val out = JSONObject()
            val keys = value.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val newKey = if (k.all { it.isDigit() }) k else camelToSnake(k)
                out.put(newKey, toSnakeCaseJson(value.get(k)))
            }
            out
        }
        is JSONArray -> {
            val out = JSONArray()
            for (i in 0 until value.length()) {
                out.put(toSnakeCaseJson(value.get(i)))
            }
            out
        }
        else -> value
    }
}
