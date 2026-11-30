package com.denia.jmreader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Local comic files share the reader while keeping their progress out of online history. */
class LocalComicReaderSource(private val book: LocalBook) : ComicReaderSource {
    override val cacheNamespace get() = "local:${book.id}"
    override val trackReadingStats get() = false
    override suspend fun chapter(id: String) = JSONObject().put("name", book.title)
        .put("images", JSONArray(book.pageFiles))
        .put("series", JSONArray().put(JSONObject().put("id", id).put("name", book.title)))

    override suspend fun page(chapterId: String, file: String): Bitmap = withContext(Dispatchers.IO) {
        BitmapFactory.decodeFile(File(LocalBooks.dirOf(book), file).absolutePath)
            ?: error("无法解码本地图片")
    }

    override fun startPosition(dest: ReaderDest, count: Int): ComicPosition {
        val saved = LocalBooks.comicPositionOf(book.id)
        val requested = dest.startPage ?: saved.page
        val page = requested.coerceIn(0, maxOf(0, count - 1))
        val offset = if (page != requested || count <= 0) 0
            else (dest.startOffset ?: if (dest.startPage == null) saved.offset else 0).coerceAtLeast(0)
        return ComicPosition(page, offset)
    }
    override fun onOpened(dest: ReaderDest) = Unit
    override fun savePosition(dest: ReaderDest, position: ComicPosition, title: String, count: Int) {
        LocalBooks.recordComicPosition(book.id, position)
    }
}
