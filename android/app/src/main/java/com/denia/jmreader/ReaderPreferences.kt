package com.denia.jmreader

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

object ReaderPreferences {
    private var prefs: SharedPreferences? = null
    var options by mutableStateOf(ReaderOptions())
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.getSharedPreferences("jm.reader", Context.MODE_PRIVATE)
        prefs = p
        options = ReaderOptions(
            mode = ComicReadingMode.restore(p.getString("mode", null), Settings.readerMode, Settings.readerRtl),
            tapToTurn = p.getBoolean("tapToTurn", true), reverseTap = p.getBoolean("reverseTap", false),
            animation = p.getBoolean("animation", true), doubleTapZoom = p.getBoolean("doubleTapZoom", true),
            longPressZoom = p.getBoolean("longPressZoom", true), volumeKeys = p.getBoolean("volumeKeys", false),
            keepScreenOn = p.getBoolean("keepScreenOn", true), showInfo = p.getBoolean("showInfo", false),
            background = p.getString("background", "theme") ?: "theme", imageFit = p.getString("imageFit", "fit") ?: "fit",
            imageGap = p.getInt("imageGap", 0).coerceIn(0, 20),
            pagesPortrait = p.getInt("pagesPortrait", 1).coerceIn(1, 3),
            pagesLandscape = p.getInt("pagesLandscape", 2).coerceIn(1, 3),
            firstPageAlone = p.getBoolean("firstPageAlone", true), preload = p.getInt("preload", 3).coerceIn(0, 6),
            autoSeconds = p.getInt("autoSeconds", 5).coerceIn(1, 20),
            brightness = p.getFloat("brightness", -1f).let { if (it < 0) -1f else it.coerceIn(.02f, 1f) },
        )
    }

    fun update(value: ReaderOptions) {
        options = value
        prefs?.edit()?.putString("mode", value.mode.key)
            ?.putBoolean("tapToTurn", value.tapToTurn)?.putBoolean("reverseTap", value.reverseTap)
            ?.putBoolean("animation", value.animation)?.putBoolean("doubleTapZoom", value.doubleTapZoom)
            ?.putBoolean("longPressZoom", value.longPressZoom)?.putBoolean("volumeKeys", value.volumeKeys)
            ?.putBoolean("keepScreenOn", value.keepScreenOn)?.putBoolean("showInfo", value.showInfo)
            ?.putString("background", value.background)?.putString("imageFit", value.imageFit)
            ?.putInt("imageGap", value.imageGap)?.putInt("pagesPortrait", value.pagesPortrait)
            ?.putInt("pagesLandscape", value.pagesLandscape)?.putBoolean("firstPageAlone", value.firstPageAlone)
            ?.putInt("preload", value.preload)?.putInt("autoSeconds", value.autoSeconds)
            ?.putFloat("brightness", value.brightness)?.apply()
    }
}
