package com.denia.jmreader

import org.json.JSONObject

/** Read both preference schemas without losing this fork's existing categories or titles. */
fun mergeDownloadMetadata(current: String?, upstream: String?): JSONObject {
    fun parse(raw: String?) = runCatching { JSONObject(raw ?: "{}") }.getOrElse { JSONObject() }
    val result = parse(current)
    val old = parse(upstream)
    old.keys().forEach { key ->
        if (result.isNull(key) || result.optString(key).isBlank()) result.put(key, old.opt(key))
    }
    return result
}
