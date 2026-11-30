package com.denia.jmreader

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.os.Bundle
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject

/** Exercises the production detail, reader and history UI with generated pages and isolated prefs. */
class ReadingPreviewActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val isolated = object : ContextWrapper(this) {
            override fun getSharedPreferences(name: String, mode: Int) =
                super.getSharedPreferences("reading-fixture.$name", mode)
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(super.getFilesDir(), "reading-fixture").apply { mkdirs() }
        }
        Settings.init(isolated)
        ReaderPreferences.init(isolated)
        ReadingStats.init(isolated)
        BlockTags.init(isolated)
        ReadHistory.init(isolated)
        BrowseHistory.init(isolated)
        LocalBooks.init(isolated)
        intent.getStringExtra("readerMode")?.let { key ->
            ReaderPreferences.update(ReaderPreferences.options.copy(mode = ComicReadingMode.restore(key),
                pagesPortrait = intent.getIntExtra("spread", 1), volumeKeys = intent.getBooleanExtra("volume", false)))
        }
        val source = FixtureComicReaderSource(intent.getBooleanExtra("failFirst", false))
        val localSource = LocalComicReaderSource(createFixtureLocalBook())
        setContent {
            val router = remember { Router() }
            LaunchedEffect(Unit) {
                if (intent.getBooleanExtra("direct", false)) {
                    val id = if (intent.getBooleanExtra("local", false)) "local-fixture" else "fixture-a-1"
                    router.push(ReaderDest(id, "离线阅读验证 A", if (id == "local-fixture") id else "fixture-a",
                        intent.getIntExtra("page", -1).takeIf { it >= 0 }))
                }
            }
            val account = remember { AccountStore(isolated) }
            val library = remember { LibraryStore(isolated) }
            BackHandler(router.stack.isNotEmpty()) { router.pop() }
            JmTheme {
                val backdrop = rememberGlassBackdrop()
                CompositionLocalProvider(LocalGlassBackdrop provides backdrop) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.fillMaxSize().glassBackdrop(backdrop)) { GlassWallpaper() }
                        Box(Modifier.fillMaxSize().then(if (router.stack.lastOrNull() is ReaderDest) Modifier else Modifier.systemBarsPadding())) {
                            when (val dest = router.stack.lastOrNull()) {
                                is DetailDest -> DetailScreen(dest, router, account, library, source::album)
                                is ReaderDest -> ReaderScreen(dest, router, if (dest.chapterId == "local-fixture") localSource else source)
                                BrowseHistoryDest -> BrowseHistoryScreen(router)
                                else -> Column(Modifier.fillMaxSize().padding(20.dp)) {
                                    Text("漫画续读离线验证（独立测试记录）")
                                    GlassButton(onClick = { router.push(DetailDest("fixture-a")) }) { Text("漫画 A 详情") }
                                    GlassButton(onClick = { router.push(DetailDest("fixture-b")) }) { Text("漫画 B 详情") }
                                    GlassButton(onClick = { router.push(BrowseHistoryDest) }) { Text("本地浏览历史") }
                                    GlassButton(onClick = { router.push(ReaderDest("local-fixture", "本地漫画验证", "local-fixture")) }) { Text("本地漫画阅读") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun createFixtureLocalBook(): LocalBook {
    val book = LocalBook("reader-fixture", "本地漫画验证", LocalKind.COMIC, "reader-fixture", "generated", 8, 0,
        (1..8).map { "$it.png" }, null, emptyList(), 0)
    val folder = LocalBooks.dirOf(book).apply { mkdirs() }
    book.pageFiles.forEach { name ->
        val file = File(folder, name)
        if (!file.exists()) {
            val bitmap = Bitmap.createBitmap(600, 1500, Bitmap.Config.RGB_565)
            val canvas = Canvas(bitmap)
            canvas.drawColor(AndroidColor.rgb(225, 244, 231))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.DKGRAY; textSize = 38f }
            canvas.drawText("Local comic - Page ${name.substringBefore('.')}", 30f, 100f, paint)
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
    return book
}

private class FixtureComicReaderSource(private val failFirst: Boolean = false) : ComicReaderSource {
    private var failed = false
    override val cacheNamespace get() = "fixture:$failFirst"
    suspend fun album(id: String) = JSONObject().put("name", "续读验证漫画 ${id.takeLast(1).uppercase()}")
        .put("author", JSONArray().put("离线测试作者")).put("series", series(id))
    private fun series(album: String) = JSONArray().apply {
        (1..2).forEach { put(JSONObject().put("id", "$album-$it").put("name", "第 $it 话").put("sort", it)) }
    }
    override suspend fun chapter(id: String): JSONObject = JSONObject().put("name", "第 ${id.takeLast(1)} 话")
        .put("series", series(id.substringBeforeLast('-'))).put("images", JSONArray().apply {
            (1..8).forEach { put("$it.png") }
        })
    override suspend fun page(chapterId: String, file: String): Bitmap {
        if (failFirst && !failed && file == "1.png") { failed = true; error("模拟单页失败") }
        val bitmap = Bitmap.createBitmap(600, 1500, Bitmap.Config.RGB_565)
        val canvas = Canvas(bitmap)
        canvas.drawColor(AndroidColor.rgb(234, 241, 247))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.DKGRAY; textSize = 38f }
        canvas.drawText("Chapter ${chapterId.takeLast(1)} - Page ${file.substringBefore('.')}", 30f, 70f, paint)
        paint.textSize = 25f
        (1..14).forEach { row ->
            canvas.drawText("Reading position marker $row", 30f, row * 95f + 50f, paint)
        }
        return bitmap
    }
}
