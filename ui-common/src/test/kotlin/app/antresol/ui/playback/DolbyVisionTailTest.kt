package app.antresol.ui.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.nio.ByteBuffer

/** The HEVC decoder gets a Dolby Vision file's base layer alone. */
class DolbyVisionTailTest {
    private fun nal(type: Int, size: Int, longCode: Boolean = true): ByteArray =
        (if (longCode) byteArrayOf(0, 0, 0, 1) else byteArrayOf(0, 0, 1)) + byteArrayOf((type shl 1).toByte(), 1) + ByteArray(size) { 0x55 }

    private fun cut(unit: ByteArray): ByteArray {
        val b = ByteBuffer.allocateDirect(unit.size + 64)
        b.put(unit).flip()
        cutDolbyVisionTail(b)
        return ByteArray(b.remaining()).also { b.get(it) }
    }

    @Test
    fun theRpuAtTheEndGoes() {
        val frame = nal(35, 1) + nal(39, 20) + nal(1, 50_000)
        assertArrayEquals(frame, cut(frame + nal(62, 226)))
        assertArrayEquals(frame, cut(frame + nal(62, 226, longCode = false)))
        assertArrayEquals(frame, cut(frame + nal(63, 900) + nal(62, 226)))
        assertArrayEquals(frame, cut(frame + nal(62, 0)))
    }

    @Test
    fun otherUnitsStayAsTheyAre() {
        for (u in listOf(nal(1, 50_000), nal(1, 3), nal(35, 1) + nal(0, 200) + nal(40, 12), nal(62, 30), ByteArray(0), byteArrayOf(0, 0, 1))) {
            assertArrayEquals(u, cut(u))
        }
    }
}
