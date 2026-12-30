package app.antresol.mobile.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/** The checked-in reader page is what `scripts/build-reader.sh` made, with its licences. */
class BookReaderAssetsTest {
    private val reader = File("src/main/assets/reader")

    @Test
    fun nothingWasChangedOrAddedByHand() {
        val listed = File(reader, "SHA256SUMS").readLines().associate { line -> line.substringAfter("  ") to line.substringBefore("  ") }
        val present = reader.walkTopDown().filter { it.isFile && it.name != "SHA256SUMS" }.map { it.relativeTo(reader).invariantSeparatorsPath }.toSet()
        assertEquals(listed.keys, present)
        for ((path, sum) in listed) assertEquals(path, sum, sha256(File(reader, path)))
    }

    @Test
    fun theLicencesAndTheSourceCommitShipWithIt() {
        val notice = File(reader, "NOTICE.txt").readText()
        val commit = File("../scripts/build-reader.sh").readLines().first { it.startsWith("COMMIT=") }.removePrefix("COMMIT=")
        assertTrue("built from another commit than the script pins", "commit $commit" in notice)
        for (licence in listOf("MPL-2.0", "foliate-js", "zip.js", "fflate")) {
            assertTrue(licence, File(reader, "licenses/$licence.txt").length() > 500)
        }
        assertTrue(File(reader, "licenses/MPL-2.0.txt").readText().startsWith("Mozilla Public License Version 2.0"))
    }

    /**
     * A tap turned the page and the end of the same touch slid it back, wherever a page is a fraction of a pixel wide
     * (most Android screens). The server repository's paginator leaves alone what the tap itself started: a page built
     * from an older commit would not.
     */
    @Test
    fun theEndOfATapDoesNotUndoItsPageTurn() {
        val paginator = File(reader, "assets").listFiles()!!.single { it.name.startsWith("paginator-") }.readText()
        val touchEnd = paginator.substringAfter("#onTouchEnd() {").substringBefore("#getRectMapper() {")
        assertTrue("the end of a touch must give way to a turn", "navigations === this.#navigations" in touchEnd)
    }

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
}
