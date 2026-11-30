package com.denia.jmreader

import org.junit.Assert.*
import org.junit.Test

class DownloadMetadataTest {
    @Test fun preservesCurrentTitlesAndCategoriesWhileFillingMissingFields() {
        val merged = mergeDownloadMetadata("""{"title":"自定义标题","category":"本地分类"}""",
            """{"albumId":"123","title":"上游标题","category":"旧分类"}""")
        assertEquals("123", merged.getString("albumId"))
        assertEquals("自定义标题", merged.getString("title"))
        assertEquals("本地分类", merged.getString("category"))
    }

    @Test fun acceptsEitherSchemaAndRecoversMalformedOrNullMetadata() {
        val legacy = """{"albumId":"123","title":"旧下载","category":"漫画"}"""
        for (raw in listOf(null, "bad json", "{}", """{"title":null,"category":""}""")) {
            val merged = mergeDownloadMetadata(raw, legacy)
            assertEquals("旧下载", merged.getString("title"))
            assertEquals("漫画", merged.getString("category"))
        }
        assertEquals("保留", mergeDownloadMetadata("""{"title":"保留"}""", "bad").getString("title"))
        assertEquals(0, mergeDownloadMetadata(null, null).length())
    }
}
