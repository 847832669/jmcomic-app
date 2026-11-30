package com.denia.jmreader

import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

/** Bounded decoded-image cache shared with sequential chapter preloading. */
object ReaderCache {
    private val limit = (Runtime.getRuntime().maxMemory() / 8).coerceIn(24L shl 20, 96L shl 20).toInt()
    private val map = object : android.util.LruCache<String, Bitmap>(limit) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    fun get(chapterId: String, file: String): Bitmap? = map.get("$chapterId/$file")
    fun put(chapterId: String, file: String, bmp: Bitmap) { map.put("$chapterId/$file", bmp) }
}

@Composable
fun ReaderScreen(dest: ReaderDest, router: Router, source: ComicReaderSource = OnlineComicReaderSource) {
    val context = LocalContext.current
    ReaderPreferences.init(context)
    var chapter by remember(dest.chapterId) { mutableStateOf<JSONObject?>(null) }
    var error by remember(dest.chapterId) { mutableStateOf<String?>(null) }
    var retry by remember(dest.chapterId) { mutableIntStateOf(0) }
    var start by remember(dest.chapterId) { mutableStateOf(ComicPosition(0)) }
    var chrome by remember(dest.albumId) { mutableStateOf(true) }
    var options by remember { mutableStateOf(ReaderPreferences.options) }
    var showOptions by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    val activity = context as? android.app.Activity
    BackHandler(enabled = !chrome) { chrome = true }
    DisposableEffect(activity, chrome, options.keepScreenOn, options.brightness) {
        val window = activity?.window
        val controller = window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (chrome) controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        else controller?.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        val originalBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window?.attributes = window.attributes.apply {
            screenBrightness = options.brightness.takeIf { it >= 0f } ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        if (options.keepScreenOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            controller?.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            window?.attributes = window.attributes.apply { screenBrightness = originalBrightness }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(dest.chapterId, retry) {
        error = null
        try {
            val ch = source.chapter(dest.chapterId)
            val images = ch.optJSONArray("images")
            start = source.startPosition(dest, images?.length() ?: 0)
            if (options.mode.continuous && start.offset > 0 && images != null && images.length() > start.page) {
                readerBitmap(source, dest.chapterId, images.optString(start.page))
            }
            chapter = ch
            source.onOpened(dest)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.message ?: "加载失败"; chrome = true }
    }
    LaunchedEffect(chapter, dest.chapterId, options.preload) {
        val current = chapter ?: return@LaunchedEffect
        val series = parseSeries(current, dest.chapterId)
        val index = series.indexOfFirst { it.first == dest.chapterId }
        val next = if (index >= 0 && options.preload > 0) series.getOrNull(index + 1)?.first else null
        if (next == null) return@LaunchedEffect
        try {
            val nextChapter = source.chapter(next)
            val images = nextChapter.optJSONArray("images") ?: return@LaunchedEffect
            for (i in 0 until minOf(images.length(), options.preload)) {
                readerBitmap(source, next, images.optString(i))
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { }
    }
    LaunchedEffect(chapter, source.trackReadingStats) {
        if (chapter == null || !source.trackReadingStats) return@LaunchedEffect
        while (true) { delay(10_000); ReadingStats.addSeconds(10) }
    }
    Column(Modifier.fillMaxSize()) {
        val loaded = chapter
        if (loaded == null) {
            if (chrome || error != null) TopBar(title = dest.albumTitle) { router.pop() }
            if (error != null) ErrorText(error!!) { retry++ } else LoadingBox()
        } else key(dest.albumId, dest.chapterId) {
            ComicReaderContent(dest, router, loaded, start, source, chrome, { chrome = it },
                options, { showOptions = true },
                { showChapters = true })
        }
    }
    if (showOptions) ReaderSettingsDialog(options, onDismiss = { showOptions = false }) { value ->
        options = value
        ReaderPreferences.update(value)
    }
    if (showChapters) chapter?.let { ch ->
        ReaderChapterSheet(dest, ch, router, onDismiss = { showChapters = false })
    }
}

interface ComicReaderSource {
    val cacheNamespace: String get() = javaClass.name
    val trackReadingStats: Boolean get() = true
    suspend fun chapter(id: String): JSONObject
    suspend fun page(chapterId: String, file: String): Bitmap
    fun startPosition(dest: ReaderDest, count: Int) = readingStart(
        ReadHistory.chapter(dest.albumId.ifEmpty { dest.chapterId }, dest.chapterId), dest.startPage, dest.startOffset, count)
    fun onOpened(dest: ReaderDest) {
        BrowseHistory.visit(dest.albumId.ifEmpty { dest.chapterId }, dest.albumTitle, "")
        ReadingStats.recordChapter(dest.albumId.ifEmpty { dest.chapterId }, dest.chapterId)
    }
    fun savePosition(dest: ReaderDest, position: ComicPosition, title: String, count: Int) {
        ReadHistory.record(dest.albumId.ifEmpty { dest.chapterId }, dest.albumTitle, dest.chapterId,
            position.page, position.offset, title, count)
    }
}

object OnlineComicReaderSource : ComicReaderSource {
    override suspend fun chapter(id: String) = JmApi.chapter(id)
    override suspend fun page(chapterId: String, file: String): Bitmap = withContext(Dispatchers.IO) {
        Descramble.decode(JmApi.fetchPhoto(chapterId, file), chapterId, file)
    }
}

// Striped locks coalesce duplicate visible/preload requests without an unbounded job map.
private val readerDecodeLocks = Array(16) { Mutex() }
private val readerDecodeSlots = Semaphore(3)
private suspend fun readerBitmap(source: ComicReaderSource, chapterId: String, file: String): Bitmap {
    val namespace = "${source.cacheNamespace}/$chapterId"
    val lock = readerDecodeLocks[("$namespace/$file".hashCode() and Int.MAX_VALUE) % readerDecodeLocks.size]
    return lock.withLock {
        ReaderCache.get(namespace, file) ?: readerDecodeSlots.withPermit { source.page(chapterId, file) }.also {
            ReaderCache.put(namespace, file, it)
        }
    }
}

@Composable
private fun readingBackground(options: ReaderOptions): Color = when (options.background) {
    "black" -> Color.Black
    "white" -> Color.White
    "gray" -> Color(0xFF888888)
    else -> MaterialTheme.colorScheme.background
}

@OptIn(FlowPreview::class)
@Composable
private fun ComicReaderContent(dest: ReaderDest, router: Router, chapter: JSONObject,
    start: ComicPosition, source: ComicReaderSource, chrome: Boolean, onChromeChange: (Boolean) -> Unit,
    options: ReaderOptions,
    openSettings: () -> Unit, openChapters: () -> Unit) {
    val imagesArray = chapter.optJSONArray("images")
    val files = remember(chapter) { (0 until (imagesArray?.length() ?: 0)).map { imagesArray!!.optString(it) } }
    val series = remember(chapter) { parseSeries(chapter, dest.chapterId) }
    val curIdx = series.indexOfFirst { it.first == dest.chapterId }
    var position by remember(dest.chapterId) { mutableStateOf(start) }
    var positionMode by remember(dest.chapterId) { mutableStateOf(options.mode) }
    var jump by remember { mutableStateOf<ReaderJump?>(null) }
    var autoPlay by remember { mutableStateOf(false) }
    var jumpSequence by remember { mutableIntStateOf(0) }
    var openingChapter by remember(dest.chapterId) { mutableStateOf(false) }
    val zoom = remember(dest.chapterId) { ReaderZoomState() }
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val spreads = remember(files.size, options.mode, options.pagesPortrait, options.pagesLandscape, options.firstPageAlone, landscape) {
        readerSpreads(files.size, options.pagesPerScreen(landscape), options.firstPageAlone)
    }
    val currentSpread = spreadForImage(spreads, position.page)
    LaunchedEffect(options.mode, spreads, landscape) { zoom.reset() }
    val jumpTo: (Int, Boolean) -> Unit = { page, animate ->
        autoPlay = false
        zoom.reset()
        jump = ReaderJump(++jumpSequence, page.coerceIn(0, maxOf(0, files.lastIndex)), animate)
    }
    val savePosition by rememberUpdatedState {
        if (files.isNotEmpty()) {
            source.savePosition(dest, position.copy(page = position.page.coerceIn(0, files.lastIndex)),
                series.getOrNull(curIdx)?.second.orEmpty(), files.size)
        }
    }
    val openChapter: (Int) -> Unit = { index ->
        val target = series.getOrNull(index)
        if (!openingChapter && target != null && index != curIdx) {
            savePosition()
            openingChapter = true
            router.pop()
            router.push(ReaderDest(target.first, dest.albumTitle, dest.albumId, 0, 0))
        }
    }
    val turnPage: (Int) -> Unit = { direction ->
        zoom.reset()
        if (options.mode.continuous) {
            // A screen-height step keeps long webtoon pages readable.
            jump = ReaderJump(++jumpSequence, position.page, options.animation, direction)
        } else {
            val next = currentSpread + direction
            if (next in spreads.indices) jumpTo(spreads[next].first, options.animation)
            else if (direction > 0 && curIdx >= 0) openChapter(curIdx + 1)
            else if (direction < 0 && curIdx > 0) openChapter(curIdx - 1)
        }
    }
    var scrolling by remember { mutableStateOf(false) }
    val tapHandler = rememberReaderGestures(zoom, options, { scrolling }, { point, size ->
        val action = readerTapAction(point.x / maxOf(1, size.width), point.y / maxOf(1, size.height), options)
        if (action == 0) onChromeChange(!chrome) else turnPage(action)
    }, { autoPlay = false })
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, dest.chapterId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) savePosition()
        }
        lifecycle.addObserver(observer)
        onDispose { savePosition(); lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(dest.chapterId) {
        snapshotFlow { position }.distinctUntilChanged().debounce(250).collect { savePosition() }
    }
    LaunchedEffect(position.page, source.trackReadingStats) {
        if (source.trackReadingStats && files.isNotEmpty()) ReadingStats.recordPage(dest.chapterId, position.page, files.size)
    }
    LaunchedEffect(position.page, options.preload) {
        for (index in (position.page + 1)..minOf(files.lastIndex, position.page + options.preload)) {
            try { readerBitmap(source, dest.chapterId, files[index]) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { }
        }
    }
    LaunchedEffect(autoPlay, currentSpread, options.autoSeconds, options.mode) {
        if (autoPlay && !options.mode.continuous) {
            delay(options.autoSeconds * 1000L)
            val next = currentSpread + 1
            if (next in spreads.indices) jump = ReaderJump(++jumpSequence, spreads[next].first, options.animation)
            else { autoPlay = false; if (curIdx >= 0) openChapter(curIdx + 1) }
        }
    }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Box(Modifier.fillMaxSize().background(readingBackground(options))
        .focusRequester(focusRequester).onPreviewKeyEvent { event ->
            if (!options.volumeKeys || (event.key != Key.VolumeUp && event.key != Key.VolumeDown)) false
            else { if (event.type == KeyEventType.KeyDown) turnPage(if (event.key == Key.VolumeUp) -1 else 1); true }
        }.focusable()) {
        if (files.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("本章节没有可阅读的图片", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else key(options.mode, spreads, landscape) {
            ReaderViewport(dest.chapterId, files, spreads,
                if (positionMode == options.mode) position else position.copy(offset = 0),
                source, options, zoom, tapHandler,
                jump, chrome, onPosition = { position = it; positionMode = options.mode }, onScrolling = { scrolling = it },
                onNext = { if (curIdx >= 0) openChapter(curIdx + 1) })
        }
        if (options.showInfo && !chrome) ReaderInfo(position.page + 1, files.size)
        if (chrome) ReaderToolbar(dest, chapter, position.page + 1, files.size, series, curIdx,
            options, autoPlay, onBack = { savePosition(); router.pop() },
            onSettings = openSettings, onChapters = openChapters, onToggleAuto = { autoPlay = !autoPlay },
            onTurn = turnPage, onJump = { jumpTo(it, false) }, onChapter = openChapter)
    }
}

data class ReaderJump(val sequence: Int, val image: Int, val animate: Boolean, val screenStep: Int = 0)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReaderViewport(chapterId: String, files: List<String>, spreads: List<IntRange>, initial: ComicPosition,
    source: ComicReaderSource, options: ReaderOptions, zoom: ReaderZoomState, gestures: Modifier,
    jump: ReaderJump?, chrome: Boolean, onPosition: (ComicPosition) -> Unit, onScrolling: (Boolean) -> Unit,
    onNext: () -> Unit) {
    val listState = rememberLazyListState(initial.page, if (options.mode.continuous) initial.offset else 0)
    val pager = rememberPagerState(initialPage = spreadForImage(spreads, initial.page), pageCount = { spreads.size })
    val positionChanged by rememberUpdatedState(onPosition)
    val scrollChanged by rememberUpdatedState(onScrolling)
    val nextChapter by rememberUpdatedState(onNext)
    val currentChrome by rememberUpdatedState(chrome)
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    var gestureDistance by remember { mutableFloatStateOf(0f) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var lastJump by remember { mutableIntStateOf(jump?.sequence ?: -1) }
    val endScroll = remember {
        object : NestedScrollConnection {
            private var distance = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val delta = if (options.mode.vertical) available.y else available.x * (if (options.mode.reversed) -1 else 1)
                val atEnd = if (options.mode.continuous) !listState.canScrollForward else !pager.canScrollForward
                if (currentChrome || zoom.scale > 1.01f || !atEnd || source != NestedScrollSource.UserInput) distance = 0f
                else if (delta < 0) { distance -= delta; if (distance >= threshold) { distance = 0f; nextChapter() } }
                else if (delta > 0) distance = 0f
                return Offset.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                distance = 0f
                return Velocity.Zero
            }
        }
    }
    LaunchedEffect(Unit) {
        var lastPage = initial.page
        snapshotFlow {
            if (options.mode.continuous) ComicPosition(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
            else ComicPosition(spreads.getOrNull(pager.currentPage)?.first ?: 0)
        }.distinctUntilChanged().collect { position ->
            positionChanged(position)
            if (position.page != lastPage) { lastPage = position.page; zoom.reset() }
        }
    }
    LaunchedEffect(Unit) {
        snapshotFlow { if (options.mode.continuous) listState.isScrollInProgress else pager.isScrollInProgress }
            .collect { scrollChanged(it) }
    }
    LaunchedEffect(jump?.sequence) {
        val requested = jump ?: return@LaunchedEffect
        if (requested.sequence == lastJump) return@LaunchedEffect
        lastJump = requested.sequence
        if (options.mode.continuous) {
            if (requested.screenStep != 0) {
                val amount = (if (options.mode.vertical) viewport.height else viewport.width) * .85f * requested.screenStep
                if (requested.screenStep > 0 && !listState.canScrollForward && !currentChrome) nextChapter()
                else if (requested.animate) listState.animateScrollBy(amount) else listState.scrollBy(amount)
            } else if (requested.animate) listState.animateScrollToItem(requested.image)
            else listState.scrollToItem(requested.image)
        } else {
            val page = spreadForImage(spreads, requested.image)
            if (requested.animate) pager.animateScrollToPage(page) else pager.scrollToPage(page)
        }
    }
    val swipeNext = if (options.mode.continuous || options.mode.vertical || chrome || pager.currentPage != spreads.lastIndex) Modifier
        else Modifier.pointerInput(chapterId, pager.currentPage, chrome, zoom.scale) {
            detectVerticalDragGestures(onDragStart = { gestureDistance = 0f }, onDragEnd = { gestureDistance = 0f },
                onDragCancel = { gestureDistance = 0f }) { change, amount ->
                if (zoom.scale <= 1.01f && amount < 0) {
                    gestureDistance -= amount
                    if (gestureDistance >= threshold) { gestureDistance = 0f; nextChapter() }
                } else gestureDistance = 0f
            }
        }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { viewport = it; zoom.size = it }
        .then(gestures).then(swipeNext).nestedScroll(endScroll)) {
        val layer = Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom.scale; scaleY = zoom.scale; translationX = zoom.pan.x; translationY = zoom.pan.y
        }
        when {
            options.mode.continuous && options.mode.vertical -> LazyColumn(state = listState,
                userScrollEnabled = zoom.scale <= 1.01f, modifier = layer) {
                itemsIndexed(files, key = { index, file -> "$index-$file" }) { _, file ->
                    ReaderImage(chapterId, file, source, options, null,
                        Modifier.fillMaxWidth().padding(bottom = options.imageGap.dp), continuousVertical = true)
                }
            }
            options.mode.continuous -> LazyRow(state = listState, reverseLayout = options.mode.reversed,
                userScrollEnabled = zoom.scale <= 1.01f, modifier = layer) {
                itemsIndexed(files, key = { index, file -> "$index-$file" }) { _, file ->
                    ReaderImage(chapterId, file, source, options, null,
                        Modifier.fillParentMaxHeight().padding(end = options.imageGap.dp), continuousHorizontal = true)
                }
            }
            options.mode.vertical -> VerticalPager(state = pager, userScrollEnabled = zoom.scale <= 1.01f, modifier = layer) { index ->
                ReaderSpread(chapterId, files, spreads.getOrNull(index), source, options, null)
            }
            else -> HorizontalPager(state = pager, reverseLayout = options.mode.reversed,
                userScrollEnabled = zoom.scale <= 1.01f, modifier = layer) { index ->
                ReaderSpread(chapterId, files, spreads.getOrNull(index), source, options, null)
            }
        }
    }
}
@Composable
private fun ReaderSpread(chapterId: String, files: List<String>, range: IntRange?, source: ComicReaderSource,
                         options: ReaderOptions, zoom: ReaderZoomState?) {
    if (range == null) return
    Row(Modifier.fillMaxSize().background(readingBackground(options)), verticalAlignment = Alignment.CenterVertically) {
        (if (options.mode.reversed) range.reversed() else range.toList()).forEach { image ->
            ReaderImage(chapterId, files[image], source, options, zoom,
                Modifier.weight(1f).fillMaxHeight().padding(horizontal = options.imageGap.dp))
        }
    }
}

@Composable
private fun ReaderImage(chapterId: String, file: String, source: ComicReaderSource,
                        options: ReaderOptions, zoom: ReaderZoomState?, modifier: Modifier = Modifier,
                        continuousVertical: Boolean = false, continuousHorizontal: Boolean = false) {
    var bmp by remember(source.cacheNamespace, chapterId, file) { mutableStateOf<Bitmap?>(ReaderCache.get("${source.cacheNamespace}/$chapterId", file)) }
    var failed by remember(chapterId, file) { mutableStateOf(false) }
    var retry by remember(chapterId, file) { mutableIntStateOf(0) }
    LaunchedEffect(chapterId, file, retry) {
        if (bmp != null) return@LaunchedEffect
        failed = false
        try { bmp = readerBitmap(source, chapterId, file) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val ratio = bmp?.let { it.width.toFloat() / it.height } ?: .6f
    val sized = when {
        continuousVertical -> modifier.aspectRatio(ratio)
        continuousHorizontal -> modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true)
        else -> modifier
    }
    Box(sized.background(readingBackground(options)), contentAlignment = Alignment.Center) {
        val bitmap = bmp
        if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = null,
            contentScale = when (options.imageFit) { "fill" -> ContentScale.Crop; "width" -> ContentScale.FillWidth; else -> ContentScale.Fit },
            modifier = Modifier.fillMaxSize().then(if (zoom == null) Modifier else Modifier.graphicsLayer {
                transformOrigin = TransformOrigin.Center
                scaleX = zoom.scale; scaleY = zoom.scale
                translationX = zoom.pan.x; translationY = zoom.pan.y
            }))
        else if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("这一页加载失败", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
            TextButton(onClick = { retry++ }) { Text("重试图片") }
        }
        else CircularProgressIndicator(color = Pink)
    }
}

@Composable
private fun ReaderToolbar(dest: ReaderDest, chapter: JSONObject, page: Int, imageCount: Int,
    series: List<Pair<String, String>>, curIdx: Int,
    options: ReaderOptions, autoPlay: Boolean, onBack: () -> Unit,
    onSettings: () -> Unit, onChapters: () -> Unit, onToggleAuto: () -> Unit,
    onTurn: (Int) -> Unit, onJump: (Int) -> Unit, onChapter: (Int) -> Unit) {
    var seeking by remember { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "返回") }
                Column(Modifier.weight(1f)) {
                    Text(dest.albumTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(chapter.optString("name").ifEmpty { dest.albumTitle }, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onChapters) { Icon(Icons.Default.List, "目录") }
                IconButton(onClick = onSettings) { Icon(Icons.Default.Tune, "阅读设置") }
            }
        }
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 6.dp) {
            Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (curIdx >= 0) "第 ${curIdx + 1} 话" else "本章", fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text("${(seeking?.let { readerSliderImage(it, imageCount) + 1 } ?: page).coerceAtMost(maxOf(1, imageCount))} / $imageCount", fontSize = 13.sp)
                }
                Slider(value = seeking ?: (page - 1).coerceIn(0, maxOf(0, imageCount - 1)).toFloat(),
                    onValueChange = { seeking = it }, onValueChangeFinished = { seeking?.let { onJump(readerSliderImage(it, imageCount)) }; seeking = null },
                    valueRange = 0f..maxOf(1, imageCount - 1).toFloat(), enabled = imageCount > 1,
                    modifier = Modifier.fillMaxWidth().height(28.dp))
                Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { onChapter(curIdx - 1) }, enabled = curIdx > 0) { Text("上一章", fontSize = 12.sp) }
                    IconButton(onClick = { onTurn(-1) }) { Icon(Icons.Default.ChevronLeft, "上一页") }
                    IconButton(onClick = onToggleAuto, enabled = !options.mode.continuous) {
                        Icon(if (autoPlay) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (autoPlay) "停止自动翻页" else "自动翻页")
                    }
                    IconButton(onClick = { onTurn(1) }) { Icon(Icons.Default.ChevronRight, "下一页") }
                    TextButton(onClick = { onChapter(curIdx + 1) }, enabled = curIdx >= 0 && curIdx < series.lastIndex) { Text("下一章", fontSize = 12.sp) }
                }
                Row(Modifier.fillMaxWidth().height(32.dp), horizontalArrangement = Arrangement.Center) {
                    TextButton(onClick = onSettings, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
                        Text(options.mode.label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.ReaderInfo(page: Int, count: Int) {
    val context = LocalContext.current
    var info by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            val battery = context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
            val level = battery?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = battery?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            info = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date()) +
                if (level >= 0 && scale > 0) " · ${level * 100 / scale}%" else ""
            delay(30_000)
        }
    }
    Text("$info  ·  $page / $count", fontSize = 11.sp, color = Color.White,
        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).background(Color.Black.copy(alpha = .45f), MaterialTheme.shapes.small).padding(5.dp))
}

@OptIn(ExperimentalMaterial3Api::class)@Composable
private fun ReaderChapterSheet(dest: ReaderDest, chapter: JSONObject, router: Router, onDismiss: () -> Unit) {
    val series = remember(chapter, dest.chapterId) { parseSeries(chapter, dest.chapterId) }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().heightIn(max = 560.dp).padding(horizontal = 16.dp)) {
            Text("目录", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 10.dp))
            LazyColumn {
                itemsIndexed(series) { index, item ->
                    TextButton(onClick = {
                        if (item.first != dest.chapterId) {
                            router.pop(); router.push(ReaderDest(item.first, dest.albumTitle, dest.albumId))
                        }
                        onDismiss()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(item.second, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (index == series.indexOfFirst { it.first == dest.chapterId }) Pink else MaterialTheme.colorScheme.onSurface)
                        if (index == series.indexOfFirst { it.first == dest.chapterId }) Icon(Icons.Default.PlayArrow, null, tint = Pink)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderSettingsDialog(options: ReaderOptions, onDismiss: () -> Unit, onUpdate: (ReaderOptions) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.94f).heightIn(max = 740.dp), shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("阅读设置", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "关闭") }
                }
                Text("阅读方向", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Column(Modifier.weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                    ComicReadingMode.entries.forEach { mode ->
                        Row(Modifier.fillMaxWidth().selectable(selected = options.mode == mode, role = Role.RadioButton,
                            onClick = { onUpdate(options.copy(mode = mode)) }), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = options.mode == mode, onClick = null)
                            Text(mode.label, modifier = Modifier.weight(1f), fontSize = 14.sp)
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 6.dp))
                    ReaderToggle("轻触翻页", options.tapToTurn) { onUpdate(options.copy(tapToTurn = it)) }
                    ReaderToggle("反转轻触方向", options.reverseTap) { onUpdate(options.copy(reverseTap = it)) }
                    ReaderToggle("翻页动画", options.animation) { onUpdate(options.copy(animation = it)) }
                    ReaderToggle("双击缩放", options.doubleTapZoom) { onUpdate(options.copy(doubleTapZoom = it)) }
                    ReaderToggle("长按临时放大", options.longPressZoom) { onUpdate(options.copy(longPressZoom = it)) }
                    ReaderToggle("音量键翻页", options.volumeKeys) { onUpdate(options.copy(volumeKeys = it)) }
                    ReaderToggle("阅读时保持屏幕常亮", options.keepScreenOn) { onUpdate(options.copy(keepScreenOn = it)) }
                    ReaderToggle("显示阅读信息", options.showInfo) { onUpdate(options.copy(showInfo = it)) }
                    ReaderToggle("封面单独占一页", options.firstPageAlone) { onUpdate(options.copy(firstPageAlone = it)) }
                    Text("图片背景", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("theme" to "主题", "black" to "黑色", "white" to "白色", "gray" to "灰色").forEach { (key, label) ->
                            FilterChip(options.background == key, onClick = { onUpdate(options.copy(background = key)) }, label = { Text(label) })
                        }
                    }
                    Text("图片显示", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("fit" to "完整显示", "width" to "填满宽度", "fill" to "裁切填充").forEach { (key, label) ->
                            FilterChip(options.imageFit == key, onClick = { onUpdate(options.copy(imageFit = key)) }, label = { Text(label) })
                        }
                    }
                    Text("单次翻页图片数：竖屏 ${options.pagesPortrait} · 横屏 ${options.pagesLandscape}", fontSize = 13.sp)
                    Slider(value = options.pagesPortrait.toFloat(), onValueChange = { onUpdate(options.copy(pagesPortrait = it.toInt().coerceAtLeast(1))) }, valueRange = 1f..3f, steps = 1)
                    Slider(value = options.pagesLandscape.toFloat(), onValueChange = { onUpdate(options.copy(pagesLandscape = it.toInt().coerceAtLeast(1))) }, valueRange = 1f..3f, steps = 1)
                    Text("图片间距：${options.imageGap} dp", fontSize = 13.sp)
                    Slider(value = options.imageGap.toFloat(), onValueChange = { onUpdate(options.copy(imageGap = it.toInt())) }, valueRange = 0f..20f, steps = 19)
                    Text("预加载：${options.preload} 页", fontSize = 13.sp)
                    Slider(value = options.preload.toFloat(), onValueChange = { onUpdate(options.copy(preload = it.toInt())) }, valueRange = 0f..6f, steps = 5)
                    Text("自动翻页间隔：${options.autoSeconds} 秒", fontSize = 13.sp)
                    Slider(value = options.autoSeconds.toFloat(), onValueChange = { onUpdate(options.copy(autoSeconds = it.toInt().coerceAtLeast(1))) }, valueRange = 1f..20f, steps = 18)
                    Text("屏幕亮度", fontSize = 13.sp)
                    Slider(value = (options.brightness.takeIf { it >= 0 } ?: .5f), onValueChange = { onUpdate(options.copy(brightness = it)) }, valueRange = .02f..1f)
                    TextButton(onClick = { onUpdate(options.copy(brightness = -1f)) }) {
                        Text(if (options.brightness < 0) "亮度已跟随系统" else "恢复系统亮度")
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("完成") }
            }
        }
    }
}

@Composable
private fun ReaderToggle(label: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().height(45.dp).toggleable(checked, role = Role.Switch, onValueChange = onChecked), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
        Switch(checked, onCheckedChange = null)
    }
}
