package com.denia.jmreader

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Adapted from upstream v2.33 OwnCommentStore, using this fork's comment model and account isolation. */
object OwnCommentStore {
    private fun prefs(context: Context) = context.getSharedPreferences("jm.owncomments", Context.MODE_PRIVATE)
    private fun key(album: String, username: String) = "ownComments.v2.${username.length}:$username:$album"
    fun load(context: Context, album: String, username: String): List<JmComment> {
        val rows = runCatching { JSONArray(prefs(context).getString(key(album, username), "[]")) }
            .getOrElse { return emptyList() }
        return (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            JmComment(row.optString("cid"), row.optString("name"), row.optString("content"),
                row.optString("addtime"), "")
        }
    }
    fun add(context: Context, album: String, username: String, comment: JmComment) {
        val rows = JSONArray()
        (listOf(comment) + load(context, album, username)).distinctBy { it.stableKey }.take(20).forEach {
            rows.put(JSONObject().put("cid", it.id).put("name", it.username).put("content", it.html).put("addtime", it.time))
        }
        prefs(context).edit().putString(key(album, username), rows.toString()).apply()
    }
}
