package app.antresol.core.playback

import app.antresol.core.model.PlayRequest
import app.antresol.core.model.PlaybackCaps
import app.antresol.core.model.Quality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** «Экономия трафика»: the one mapping of a quality and of the caps that every request of the client goes through. */
class DataSaverTest {
    @Test
    fun everyQualityBecomesFourEightyWhileItIsOn() {
        Quality.ALL.forEach { assertEquals("480", DataSaver.quality(it, on = true)) }
        assertEquals("480", DataSaver.QUALITY)
    }

    @Test
    fun aQualityIsLeftAloneWhileItIsOff() {
        Quality.ALL.forEach { assertEquals(it, DataSaver.quality(it, on = false)) }
    }

    @Test
    fun capsGetTheSaversHeightAndBitrateWhenTheDeviceHasNone() {
        val caps = DataSaver.caps(PlaybackCaps.EXOPLAYER_BASELINE, on = true)
        assertEquals(480, caps.maxHeight)
        assertEquals(2_000_000L, caps.maxBitrate)
        // what the device can decode stays
        assertEquals(PlaybackCaps.EXOPLAYER_BASELINE.videoCodecs, caps.videoCodecs)
        assertEquals(PlaybackCaps.EXOPLAYER_BASELINE.containers, caps.containers)
    }

    @Test
    fun aLowerCapOfTheDeviceStays() {
        val own = PlaybackCaps.EXOPLAYER_BASELINE.copy(maxHeight = 360, maxBitrate = 1_500_000)
        val caps = DataSaver.caps(own, on = true)
        assertEquals(360, caps.maxHeight)
        assertEquals(1_500_000L, caps.maxBitrate)
    }

    @Test
    fun aHigherCapOfTheDeviceIsLowered() {
        val own = PlaybackCaps.EXOPLAYER_BASELINE.copy(maxHeight = 2160, maxBitrate = 80_000_000)
        val caps = DataSaver.caps(own, on = true)
        assertEquals(480, caps.maxHeight)
        assertEquals(2_000_000L, caps.maxBitrate)
    }

    @Test
    fun aZeroCapMeansNoCapAsOnTheWeb() {
        val caps = DataSaver.caps(PlaybackCaps.EXOPLAYER_BASELINE.copy(maxHeight = 0, maxBitrate = 0), on = true)
        assertEquals(480, caps.maxHeight)
        assertEquals(2_000_000L, caps.maxBitrate)
    }

    @Test
    fun capsAreTheSameObjectWhileItIsOff() {
        assertSame(PlaybackCaps.EXOPLAYER_BASELINE, DataSaver.caps(PlaybackCaps.EXOPLAYER_BASELINE, on = false))
        assertNull(DataSaver.caps(PlaybackCaps.EXOPLAYER_BASELINE, on = false).maxHeight)
    }

    @Test
    fun aWaysHeightIsCappedTheSameWay() {
        assertEquals(480, DataSaver.maxHeight(null, on = true))
        assertEquals(480, DataSaver.maxHeight(1080, on = true))
        assertEquals(360, DataSaver.maxHeight(360, on = true))
        assertNull(DataSaver.maxHeight(null, on = false))
        assertEquals(1080, DataSaver.maxHeight(1080, on = false))
    }

    @Test
    fun aPlayRequestAsksForFourEightyAndKeepsTheRest() {
        val request = PlayRequest(
            caps = PlaybackCaps.EXOPLAYER_BASELINE,
            startSec = 12.5,
            quality = null,
            audioIndex = 2,
            audioSrc = "src",
            replaceSession = "s1",
        )
        val sent = DataSaver.request(request, on = true)
        assertEquals("480", sent.quality)
        assertEquals(480, sent.caps.maxHeight)
        assertEquals(2_000_000L, sent.caps.maxBitrate)
        assertEquals(request.copy(quality = "480", caps = sent.caps), sent)
        // the original request (the session's own choice) is not touched
        assertNull(request.quality)
        assertNull(request.caps.maxHeight)

        assertSame(request, DataSaver.request(request, on = false))
    }

    @Test
    fun theLiveMenuIsTheOneTickedRow() {
        val rows = app.antresol.core.channels.LiveQuality.dataSaver()
        assertEquals(listOf(app.antresol.core.channels.LiveQualityOption("480", selected = true)), rows)
    }
}
