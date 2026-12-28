package eu.kanade.tachiyomi.ui.reader.viewer

import okio.Buffer
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class ReaderTransformCacheTest {

    @Test
    fun `put and get return exact bytes as independent readable sources`() {
        val cache = ReaderTransformCache(maxBytes = 1024, maxEntryBytes = 512)
        val payload = ByteArray(128) { it.toByte() }
        val key = ReaderTransformCache.buildKey(10L, 3, false, "splitHalf:LEFT")

        val returned = cache.put(key, Buffer().write(payload), cache.generation)
        assertArrayEquals(payload, returned.readByteArray())

        val hit1 = cache.get(key)
        val hit2 = cache.get(key)
        assertNotNull(hit1)
        assertNotNull(hit2)
        assertArrayEquals(payload, hit1!!.readByteArray())
        assertArrayEquals(payload, hit2!!.readByteArray())
        assertEquals(128, cache.sizeBytes)
        assertEquals(1, cache.entryCount)
    }

    @Test
    fun `evicts least recently used entry when maxBytes is exceeded`() {
        val cache = ReaderTransformCache(maxBytes = 250, maxEntryBytes = 150)
        val a = ByteArray(100) { 1 }
        val b = ByteArray(100) { 2 }
        val c = ByteArray(100) { 3 }

        cache.put("a", Buffer().write(a), cache.generation)
        cache.put("b", Buffer().write(b), cache.generation)
        // Touch "a" so "b" becomes least recently used
        assertNotNull(cache.get("a"))

        cache.put("c", Buffer().write(c), cache.generation)

        assertNotNull(cache.get("a"))
        assertNull(cache.get("b"))
        assertNotNull(cache.get("c"))
        assertEquals(200, cache.sizeBytes)
        assertEquals(2, cache.entryCount)
    }

    @Test
    fun `replacing existing key updates byte count accurately`() {
        val cache = ReaderTransformCache(maxBytes = 300, maxEntryBytes = 250)
        cache.put("k", Buffer().write(ByteArray(100) { 1 }), cache.generation)
        assertEquals(100, cache.sizeBytes)

        val updated = ByteArray(160) { 2 }
        cache.put("k", Buffer().write(updated), cache.generation)
        assertEquals(160, cache.sizeBytes)
        assertEquals(1, cache.entryCount)
        assertArrayEquals(updated, cache.get("k")!!.readByteArray())
    }

    @Test
    fun `skips caching entries larger than maxEntryBytes without evicting existing entries`() {
        val cache = ReaderTransformCache(maxBytes = 200, maxEntryBytes = 100)
        val small = ByteArray(80) { 7 }
        val oversized = ByteArray(150) { 9 }

        cache.put("small", Buffer().write(small), cache.generation)
        val returnedOversized = cache.put("oversized", Buffer().write(oversized), cache.generation)

        assertArrayEquals(oversized, returnedOversized.readByteArray())
        assertNull(cache.get("oversized"))
        assertNotNull(cache.get("small"))
        assertEquals(80, cache.sizeBytes)
    }

    @Test
    fun `clear resets sizeBytes and entryCount`() {
        val cache = ReaderTransformCache(maxBytes = 512, maxEntryBytes = 256)
        cache.put("k1", Buffer().write(ByteArray(64) { 1 }), cache.generation)
        cache.put("k2", Buffer().write(ByteArray(64) { 2 }), cache.generation)
        assertEquals(128, cache.sizeBytes)
        assertEquals(2, cache.entryCount)

        cache.clear()
        assertEquals(0, cache.sizeBytes)
        assertEquals(0, cache.entryCount)
        assertNull(cache.get("k1"))
    }

    @Test
    fun `buildKey differentiates chapter, page, insertPage, and transformTag`() {
        val k1 = ReaderTransformCache.buildKey(1L, 0, false, "rotate:90.0")
        val k2 = ReaderTransformCache.buildKey(2L, 0, false, "rotate:90.0")
        val k3 = ReaderTransformCache.buildKey(1L, 1, false, "rotate:90.0")
        val k4 = ReaderTransformCache.buildKey(1L, 0, true, "rotate:90.0")
        val k5 = ReaderTransformCache.buildKey(1L, 0, false, "splitHalf:LEFT")

        assertNotEquals(k1, k2)
        assertNotEquals(k1, k3)
        assertNotEquals(k1, k4)
        assertNotEquals(k1, k5)
    }

    @Test
    fun `invalidatePage removes only entries for matching chapter and pageIndex`() {
        val cache = ReaderTransformCache(maxBytes = 1024, maxEntryBytes = 512)
        val kTargetMain = ReaderTransformCache.buildKey(1L, 2, false, "splitHalf:RIGHT")
        val kTargetInsert = ReaderTransformCache.buildKey(1L, 2, true, "splitHalf:LEFT")
        val kOtherPage = ReaderTransformCache.buildKey(1L, 20, false, "splitHalf:RIGHT")
        val kOtherChapter = ReaderTransformCache.buildKey(2L, 2, false, "splitHalf:RIGHT")

        cache.put(kTargetMain, Buffer().write(ByteArray(100) { 1 }), cache.generation)
        cache.put(kTargetInsert, Buffer().write(ByteArray(100) { 2 }), cache.generation)
        cache.put(kOtherPage, Buffer().write(ByteArray(100) { 3 }), cache.generation)
        cache.put(kOtherChapter, Buffer().write(ByteArray(100) { 4 }), cache.generation)
        assertEquals(400, cache.sizeBytes)

        cache.invalidatePage(1L, 2)

        assertNull(cache.get(kTargetMain))
        assertNull(cache.get(kTargetInsert))
        assertNotNull(cache.get(kOtherPage))
        assertNotNull(cache.get(kOtherChapter))
        assertEquals(200, cache.sizeBytes)
        assertEquals(2, cache.entryCount)
    }

    @Test
    fun `late completion cannot overwrite a retry or repopulate a cleared cache`() {
        val cache = ReaderTransformCache()
        val key = ReaderTransformCache.buildKey(7L, 5, false, "rotate:90")
        val old = cache.generation
        cache.invalidatePage(7L, 5)
        val retry = cache.generation
        cache.put(key, Buffer().writeUtf8("fresh"), retry)
        cache.put(key, Buffer().writeUtf8("old"), old)
        assertEquals("fresh", cache.get(key)!!.readUtf8())
        assertEquals(5, cache.sizeBytes)

        cache.clear()
        cache.put(key, Buffer().writeUtf8("late"), retry)
        assertNull(cache.get(key))
        assertEquals(0, cache.sizeBytes)
    }

    @Test
    fun `oversized transform passes through without being copied or consumed`() {
        val cache = ReaderTransformCache(maxBytes = 8, maxEntryBytes = 4)
        val output = Buffer().writeUtf8("large")
        assertSame(output, cache.put("large", output, cache.generation))
        assertEquals("large", output.readUtf8())
        assertEquals(0, cache.entryCount)
    }
}
