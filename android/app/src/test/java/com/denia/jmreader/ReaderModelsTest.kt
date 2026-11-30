package com.denia.jmreader

import org.junit.Assert.*
import org.junit.Test

class ReaderModelsTest {
    @Test fun upgradesLegacyDirectionAndRestoresEveryMode() {
        assertEquals(ComicReadingMode.ContinuousVertical, ComicReadingMode.restore(null))
        assertEquals(ComicReadingMode.GalleryLtr, ComicReadingMode.restore(null, "page"))
        assertEquals(ComicReadingMode.GalleryRtl, ComicReadingMode.restore(null, "page", true))
        ComicReadingMode.entries.forEach { assertEquals(it, ComicReadingMode.restore(it.key)) }
    }

    @Test fun everyOriginalImageBelongsToExactlyOneSpread() {
        for (count in 0..25) for (perScreen in 1..3) for (cover in listOf(false, true)) {
            val spreads = readerSpreads(count, perScreen, cover)
            assertEquals((0 until count).toList(), spreads.flatMap { it.toList() })
            spreads.forEach { assertTrue(it.count() <= perScreen) }
            if (cover && count > 0 && perScreen > 1) assertEquals(0..0, spreads.first())
            (0 until count).forEach { assertTrue(it in spreads[spreadForImage(spreads, it)]) }
        }
    }

    @Test fun sliderUsesOriginalImageEvenForIncompleteLastSpread() {
        val spreads = readerSpreads(8, 3, true)
        assertEquals(listOf(0..0, 1..3, 4..6, 7..7), spreads)
        assertEquals(0, spreadForImage(spreads, -10))
        assertEquals(2, spreadForImage(spreads, 5))
        assertEquals(3, spreadForImage(spreads, 99))
        assertEquals(0, spreadForImage(emptyList(), 0))
        assertEquals(7, readerSliderImage(6.99f, 8))
        assertEquals(4, readerSliderImage(3.6f, 8))
        assertEquals(0, readerSliderImage(-10f, 8))
        assertEquals(0, readerSliderImage(Float.NaN, 0))
    }

    @Test fun allDirectionsKeepCentralTapAndReverseOnlyPageEdges() {
        ComicReadingMode.entries.forEach { mode ->
            val o = ReaderOptions(mode = mode)
            val sign = if (mode.reversed) -1 else 1
            assertEquals(0, readerTapAction(.5f, .5f, o))
            assertEquals(-sign, readerTapAction(.1f, .1f, o))
            assertEquals(sign, readerTapAction(.9f, .9f, o))
            assertEquals(-sign, readerTapAction(.9f, .9f, o.copy(reverseTap = true)))
            assertEquals(0, readerTapAction(.1f, .1f, o.copy(tapToTurn = false)))
            assertEquals(if (mode.vertical) 0 else sign, readerTapAction(.9f, .5f, o))
        }
    }

    @Test fun continuousModesNeverGroupImagesButGalleryHonorsOrientation() {
        ComicReadingMode.entries.forEach { mode ->
            val o = ReaderOptions(mode = mode, pagesPortrait = 2, pagesLandscape = 3)
            assertEquals(if (mode.continuous) 1 else 2, o.pagesPerScreen(false))
            assertEquals(if (mode.continuous) 1 else 3, o.pagesPerScreen(true))
        }
    }
}
