package app.antresol.mobile.reader

import android.graphics.pdf.PdfRenderer
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import app.antresol.core.api.AntresolClient
import app.antresol.core.playback.PendingWrites
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The file of a PDF is closed when the book cannot be opened and when the reader is left while it opens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfDocumentClosedTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun aDamagedFileIsClosed() {
        val file = folder.newFile("book.pdf").apply { writeText("not a PDF") }
        var descriptor: ParcelFileDescriptor? = null
        val failure = runCatching {
            PdfDocument.open(file) {
                descriptor = it
                throw IOException("file not in PDF format or corrupted")
            }
        }
        assertTrue(failure.exceptionOrNull() is IOException)
        assertFalse(descriptor!!.fileDescriptor.valid())
    }

    @Test
    fun aBookLeftWhileItOpensIsClosed() {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when {
                request.path!!.startsWith("/api/progress/") -> MockResponse().setHeader("Content-Type", "application/json").setBody("{}")
                request.path!!.startsWith("/api/books/") ->
                    MockResponse().setHeader("Content-Type", "application/json")
                        .setBody("""{"card":{"id":1,"kind":"book","title":"Book"},"files":[{"id":7,"format":"PDF","size":4}]}""")
                else -> MockResponse().setBody("book")
            }
        }
        server.start()
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val opening = CountDownLatch(1)
        val left = CountDownLatch(1)
        var descriptor: ParcelFileDescriptor? = null
        try {
            val reader = PdfReaderViewModel(
                AntresolClient(server.url("/").toString(), token = "t"), appScope, PendingWrites(), folder.root, 1, false,
                saved = SavedStateHandle(), places = StoredPlaces(ApplicationProvider.getApplicationContext(), "server/1"),
                openPdf = { file ->
                    val opened = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).also { descriptor = it }
                    opening.countDown()
                    left.await(10, TimeUnit.SECONDS)
                    PdfDocument(opened, PdfRenderer(opened), listOf(1f))
                },
            )
            val store = ViewModelStore().apply { put("reader", reader) }
            waitUntil("the book is being opened") { opening.count == 0L }
            store.clear()
            left.countDown()
            waitUntil("the file is closed") { !descriptor!!.fileDescriptor.valid() }
        } finally {
            appScope.cancel()
            server.shutdown()
        }
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out waiting: $what" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }
}
