package com.denia.jmreader

import kotlin.math.roundToInt

/** Native reader modes corresponding to Venera's gallery and continuous directions. */
enum class ComicReadingMode(val key: String, val label: String, val continuous: Boolean, val vertical: Boolean, val reversed: Boolean = false) {
    GalleryLtr("galleryLeftToRight", "横向翻页 · 从左到右", false, false),
    GalleryRtl("galleryRightToLeft", "横向翻页 · 从右到左", false, false, true),
    GalleryVertical("galleryTopToBottom", "纵向翻页", false, true),
    ContinuousVertical("continuousTopToBottom", "连续滚动 · 从上到下", true, true),
    ContinuousLtr("continuousLeftToRight", "连续滚动 · 从左到右", true, false),
    ContinuousRtl("continuousRightToLeft", "连续滚动 · 从右到左", true, false, true);

    companion object {
        fun restore(key: String?, legacyMode: String = "scroll", legacyRtl: Boolean = false) =
            entries.firstOrNull { it.key == key } ?: if (legacyMode == "page") {
                if (legacyRtl) GalleryRtl else GalleryLtr
            } else ContinuousVertical
    }
}

data class ReaderOptions(
    val mode: ComicReadingMode = ComicReadingMode.ContinuousVertical,
    val tapToTurn: Boolean = true,
    val reverseTap: Boolean = false,
    val animation: Boolean = true,
    val doubleTapZoom: Boolean = true,
    val longPressZoom: Boolean = true,
    val volumeKeys: Boolean = false,
    val keepScreenOn: Boolean = true,
    val showInfo: Boolean = false,
    val background: String = "theme",
    val imageFit: String = "fit",
    val imageGap: Int = 0,
    val pagesPortrait: Int = 1,
    val pagesLandscape: Int = 2,
    val firstPageAlone: Boolean = true,
    val preload: Int = 3,
    val autoSeconds: Int = 5,
    val brightness: Float = -1f,
) {
    fun pagesPerScreen(landscape: Boolean) = if (mode.continuous) 1 else
        (if (landscape) pagesLandscape else pagesPortrait).coerceIn(1, 3)
}

/** Ranges always refer to original image indexes, so spreads never rewrite saved progress. */
fun readerSpreads(imageCount: Int, perScreen: Int, firstAlone: Boolean): List<IntRange> {
    if (imageCount <= 0) return emptyList()
    val count = perScreen.coerceIn(1, 3)
    val result = mutableListOf<IntRange>()
    var start = 0
    if (firstAlone && count > 1) { result += 0..0; start = 1 }
    while (start < imageCount) {
        result += start..minOf(imageCount - 1, start + count - 1)
        start += count
    }
    return result
}

fun spreadForImage(spreads: List<IntRange>, image: Int): Int =
    spreads.indexOfFirst { image in it }.takeIf { it >= 0 } ?: if (image < 0) 0 else maxOf(0, spreads.lastIndex)

/** Nearest original page, including the final page when the thumb is near the track endpoint. */
fun readerSliderImage(value: Float, imageCount: Int): Int =
    (if (value.isFinite()) value.roundToInt() else 0).coerceIn(0, maxOf(0, imageCount - 1))

/** 0 toggles controls; -1/1 navigates. Only the gesture recognizer calls this after a real tap. */
fun readerTapAction(x: Float, y: Float, options: ReaderOptions): Int {
    if (!options.tapToTurn) return 0
    val coordinate = if (options.mode.vertical) y else x
    val action = when { coordinate < .3f -> -1; coordinate > .7f -> 1; else -> 0 }
    return action * (if (options.mode.reversed) -1 else 1) * (if (options.reverseTap) -1 else 1)
}
