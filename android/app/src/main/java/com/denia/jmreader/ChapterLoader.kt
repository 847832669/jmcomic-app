package com.denia.jmreader

import kotlinx.coroutines.CancellationException
import org.json.JSONObject

/** Some API edges return code=200 with an empty image list for a readable chapter. */
internal suspend fun loadReadableChapter(
    hosts: List<String>,
    fetch: suspend (String) -> JSONObject,
): Pair<String, JSONObject> {
    var lastFailure: Exception? = null
    for (host in hosts.distinct()) {
        try {
            val chapter = fetch(host)
            val images = chapter.optJSONArray("images")
            if (images != null && images.length() > 0 &&
                (0 until images.length()).all { images.opt(it) is String && images.getString(it).isNotBlank() }) {
                return host to chapter
            }
            lastFailure = IllegalStateException("章节图片列表暂不可用，请重试或切换线路")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastFailure = e
        }
    }
    throw lastFailure ?: IllegalStateException("没有可用的漫画线路，请刷新线路后重试")
}
