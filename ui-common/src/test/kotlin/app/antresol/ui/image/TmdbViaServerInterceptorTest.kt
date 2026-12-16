package app.antresol.ui.image

import android.content.Context
import android.graphics.drawable.ColorDrawable
import androidx.test.core.app.ApplicationProvider
import coil.intercept.Interceptor
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import coil.size.Size
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * A TMDB picture that does not come from TMDB comes from the server's copy, and after that the next TMDB pictures go to
 * the server at once for a while; any other picture is asked for as it is.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TmdbViaServerInterceptorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val base = "https://media.example.com"
    private val poster = "https://image.tmdb.org/t/p/w342/sjvCNO13MKN5C76d2InFQXRaorZ.jpg"
    private val posterCopy = "$base/api/images/art/sjvCNO13MKN5C76d2InFQXRaorZ.jpg"

    /** A chain whose network reaches the URLs [reachable] answers true for, and records what was asked. */
    private class FakeChain(override val request: ImageRequest, val reachable: (String) -> Boolean) : Interceptor.Chain {
        val asked = mutableListOf<String>()
        override val size: Size = Size.ORIGINAL
        override fun withSize(size: Size): Interceptor.Chain = this
        override fun withRequest(request: ImageRequest): Interceptor.Chain = FakeChain(request, reachable)
        override suspend fun proceed(request: ImageRequest): ImageResult {
            val url = request.data as String
            asked += url
            return if (reachable(url)) SuccessResult(ColorDrawable(0), request, coil.decode.DataSource.NETWORK)
            else ErrorResult(null, request, IOException("unreachable: $url"))
        }
    }

    private fun chain(url: String, reachable: (String) -> Boolean) = FakeChain(ImageRequest.Builder(context).data(url).build(), reachable)

    @Test
    fun aTmdbPictureThatFailsComesFromTheServerAndTheNextGoesThereAtOnce() = runTest {
        var clock = 1_000L
        val reach = TmdbReach { clock }
        val interceptor = TmdbViaServerInterceptor({ base }, reach)
        val tmdbBlocked: (String) -> Boolean = { !it.startsWith("https://image.tmdb.org/") }

        val first = chain(poster, tmdbBlocked)
        val result = interceptor.intercept(first)
        assertTrue(result is SuccessResult)
        assertEquals(posterCopy, result.request.data)
        assertEquals(listOf(poster, posterCopy), first.asked)

        // TMDB is not asked again for a while
        val backdrop = "https://image.tmdb.org/t/p/w1280/577eXC8wFQT0eUrJcgznSiFPRmk.jpg"
        val second = chain(backdrop, tmdbBlocked)
        assertTrue(interceptor.intercept(second) is SuccessResult)
        assertEquals(listOf("$base/api/images/art/577eXC8wFQT0eUrJcgznSiFPRmk.jpg"), second.asked)

        // ... and then it is
        clock += TmdbReach.FOR_MS
        val third = chain(poster, tmdbBlocked)
        interceptor.intercept(third)
        assertEquals(listOf(poster, posterCopy), third.asked)
    }

    @Test
    fun aReachableTmdbIsAskedDirectlyAndOtherPicturesAreLeftAlone() = runTest {
        val reach = TmdbReach { 0L }
        val interceptor = TmdbViaServerInterceptor({ base }, reach)

        val tmdb = chain(poster) { true }
        assertTrue(interceptor.intercept(tmdb) is SuccessResult)
        assertEquals(listOf(poster), tmdb.asked)
        assertTrue(!reach.unreachable())

        val library = "$base/api/images/local/19/poster"
        val own = chain(library) { false }
        assertTrue(interceptor.intercept(own) is ErrorResult)
        assertEquals(listOf(library), own.asked)

        // both failing: TMDB does not count as unreachable (the server had no copy either)
        val gone = chain(poster) { false }
        assertTrue(interceptor.intercept(gone) is ErrorResult)
        assertEquals(listOf(poster, posterCopy), gone.asked)
        assertTrue(!reach.unreachable())
    }
}
