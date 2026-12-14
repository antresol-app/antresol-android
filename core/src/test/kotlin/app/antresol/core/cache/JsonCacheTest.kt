package app.antresol.core.cache

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JsonCacheTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Every file write or read is a second later than the one before: the order survives a filesystem's coarse clock. */
    private var now = 1_700_000_000_000L
    private val clock = { now += 1000; now }

    private fun cache(maxBytes: Long = JsonCache.DEFAULT_MAX_BYTES, dir: File = folder.root) = JsonCache(dir, maxBytes, clock = clock)

    /** A body that makes an entry of about [size] bytes on disk (the key line is short). */
    private fun body(size: Int, fill: Char = 'x') = fill.toString().repeat(size)

    @Test
    fun aMissIsNull() = runTest {
        assertNull(cache().read("srv/1", "api/home #en"))
    }

    @Test
    fun whatIsWrittenIsReadBack() = runTest {
        val cache = cache()
        cache.write("srv/1", "api/home #en", """{"shelves":[]}""")
        assertEquals("""{"shelves":[]}""", cache.read("srv/1", "api/home #en"))
    }

    @Test
    fun aNewerAnswerReplacesTheOldOneAndTheSizeCountsItOnce() = runTest {
        val cache = cache()
        cache.write("srv/1", "api/home #en", body(100))
        cache.write("srv/1", "api/home #en", body(50, 'y'))
        assertEquals(body(50, 'y'), cache.read("srv/1", "api/home #en"))
        assertEquals("api/home #en\n".length + 50L, cache.sizeBytes())
    }

    @Test
    fun theLeastRecentlyUsedGoesFirstAndTheBoundHolds() = runTest {
        val cache = cache(maxBytes = 450)
        cache.write("srv/1", "a", body(100))
        cache.write("srv/1", "b", body(100))
        cache.write("srv/1", "c", body(100))
        // «a» is read again: «b» is now the oldest.
        assertEquals(body(100), cache.read("srv/1", "a"))
        cache.write("srv/1", "d", body(100))
        cache.write("srv/1", "e", body(100))
        assertNull(cache.read("srv/1", "b"))
        assertEquals(body(100), cache.read("srv/1", "a"))
        assertEquals(body(100), cache.read("srv/1", "e"))
        assertTrue(cache.sizeBytes() <= 450)
        assertTrue(diskBytes() <= 450)
    }

    @Test
    fun anAnswerOverAQuarterOfTheBoundIsNotKept() = runTest {
        val cache = cache(maxBytes = 400)
        cache.write("srv/1", "small", body(50))
        cache.write("srv/1", "big", body(150))
        assertNull(cache.read("srv/1", "big"))
        assertEquals(body(50), cache.read("srv/1", "small"))
    }

    @Test
    fun oneProfileNeverReadsAnother() = runTest {
        val cache = cache()
        cache.write("srv/1", "api/home #en", "admin's")
        assertNull(cache.read("srv/2", "api/home #en"))
        assertNull(cache.read("other/1", "api/home #en"))
        cache.write("srv/2", "api/home #en", "kid's")
        assertEquals("admin's", cache.read("srv/1", "api/home #en"))
        assertEquals("kid's", cache.read("srv/2", "api/home #en"))
    }

    @Test
    fun removeForgetsOnlyTheMatchingKeysOfThatOwner() = runTest {
        val cache = cache()
        cache.write("srv/1", "api/home #en", "1")
        cache.write("srv/1", "api/music/home #en", "2")
        cache.write("srv/2", "api/home #en", "3")
        cache.remove("srv/1") { it.startsWith("api/home") }
        assertNull(cache.read("srv/1", "api/home #en"))
        assertEquals("2", cache.read("srv/1", "api/music/home #en"))
        assertEquals("3", cache.read("srv/2", "api/home #en"))
    }

    @Test
    fun removeOwnerWipesOneProfileAndClearWipesAll() = runTest {
        val cache = cache()
        cache.write("srv/1", "api/home #en", "1")
        cache.write("srv/1", "api/items/5 #en", "2")
        cache.write("srv/2", "api/home #en", "3")
        cache.removeOwner("srv/1")
        assertNull(cache.read("srv/1", "api/home #en"))
        assertNull(cache.read("srv/1", "api/items/5 #en"))
        assertEquals("3", cache.read("srv/2", "api/home #en"))
        assertEquals("api/home #en\n".length + 1L, cache.sizeBytes())
        cache.clear()
        assertNull(cache.read("srv/2", "api/home #en"))
        assertEquals(0L, cache.sizeBytes())
        assertEquals(0L, diskBytes())
    }

    @Test
    fun aRestartReadsWhatWasKeptInItsOrderAndDropsLeftovers() = runTest {
        val first = cache(maxBytes = 450)
        first.write("srv/1", "a", body(100))
        first.write("srv/1", "b", body(100))
        first.write("srv/1", "c", body(100))
        first.read("srv/1", "a")
        // A write a crash cut off.
        val leftover = File(folder.root.listFiles()!!.single { it.isDirectory }, ".tmp-crashed").apply { writeText("half") }

        val again = cache(maxBytes = 450)
        assertEquals("srv/1's three answers", 3 * ("a\n".length + 100L), again.sizeBytes())
        assertFalse(leftover.exists())
        again.write("srv/1", "d", body(100))
        again.write("srv/1", "e", body(100))
        // «b» was the least recently used before the restart too.
        assertNull(again.read("srv/1", "b"))
        assertEquals(body(100), again.read("srv/1", "a"))
        assertEquals(body(100), again.read("srv/1", "c"))
    }

    @Test
    fun noTemporaryFileStaysAfterAWrite() = runTest {
        val cache = cache()
        repeat(5) { cache.write("srv/1", "k$it", body(20)) }
        val names = folder.root.walkTopDown().filter { it.isFile }.map { it.name }.toList()
        assertEquals(5, names.size)
        assertTrue(names.all { it.endsWith(".json") })
    }

    private fun diskBytes(): Long = folder.root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
