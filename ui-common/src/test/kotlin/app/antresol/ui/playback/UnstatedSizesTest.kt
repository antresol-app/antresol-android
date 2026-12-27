package app.antresol.ui.playback

import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

/**
 * A tester's stick (Xiaomi MiTV-AYFR0): its H.264 decoder declares 3840x2160 at up to 972000 blocks a second and one
 * performance point, 1080p at 120. A film's 2160p track at 25 frames a second was left for its 1080p one.
 */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnstatedSizesTest {
    @Before
    @After
    fun forget() {
        UnstatedSizes.forget()
        ShadowMediaCodecList.reset()
        MediaCodecUtil.clearDecoderInfoCache()
        // ExoPlayer asks once whether the device's points can be trusted at all, and keeps the answer
        Class.forName("androidx.media3.exoplayer.mediacodec.MediaCodecPerformancePointCoverageProvider")
            .getDeclaredField("shouldIgnorePerformancePoints").apply { isAccessible = true }.set(null, null)
    }

    @Test
    fun aSizeThePointsLeaveOutGoesByTheDecodersLimits() {
        val stick = decoder("performance-point-1920x1080-range" to "120")
        assertFalse("ExoPlayer refuses it by itself", stick.isFormatSupported(film(25f)))
        assertEquals(C.FORMAT_HANDLED, support(stick, film(25f)))
        // 2160p at 60 is twice what the decoder takes
        assertEquals(C.FORMAT_EXCEEDS_CAPABILITIES, support(stick, film(60f)))
    }

    @Test
    fun aSizeThePointsNameKeepsItsRate() {
        val named = decoder("performance-point-1920x1080-range" to "120", "performance-point-3840x2160-range" to "24")
        assertEquals(C.FORMAT_EXCEEDS_CAPABILITIES, support(named, film(30f)))
        assertEquals(C.FORMAT_HANDLED, support(named, film(24f)))
    }

    @Test
    fun aRateMeasuredTooLowIsBelieved() {
        val slow = decoder("performance-point-1920x1080-range" to "120", "measured-frame-rate-3840x2160-range" to "10-14")
        assertEquals(C.FORMAT_EXCEEDS_CAPABILITIES, support(slow, film(25f)))
    }

    @Test
    fun aDecoderThatDidNotManageIsNotAskedAgain() {
        val stick = decoder("performance-point-1920x1080-range" to "120")
        UnstatedSizes.refuse(stick.name, failed = true)
        assertEquals(C.FORMAT_EXCEEDS_CAPABILITIES, support(stick, film(25f)))
        assertTrue(UnstatedSizes.takeFailure())
        assertFalse("told once", UnstatedSizes.takeFailure())
    }

    @Test
    fun onlyLastingLossesCount() {
        val hiccup = LateFrames()
        assertFalse(hiccup.add(50, 0, 25f))
        assertFalse(hiccup.add(50, 4_100, 25f))
        assertFalse("one bad span, then none", hiccup.add(3, 8_300, 25f))
        val slow = LateFrames()
        val answers = (0..12L).map { slow.add(10, it * 1_000, 25f) }
        assertEquals("two spans of 4 s", 8, answers.indexOf(true))
    }

    private fun film(rate: Float): Format =
        Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H264).setCodecs("avc1.640033").setWidth(3840).setHeight(2160).setFrameRate(rate).build()

    private fun support(decoder: MediaCodecInfo, format: Format): Int {
        val renderer = FreshCodecVideoRenderer(
            ApplicationProvider.getApplicationContext(), MediaCodecAdapter.Factory.getDefault(ApplicationProvider.getApplicationContext()),
            MediaCodecSelector { _, _, _ -> listOf(decoder) }, 0, true, null, null, 0, false,
        )
        return RendererCapabilities.getFormatSupport(renderer.supportsFormat(format))
    }

    private fun decoder(vararg extra: Pair<String, String>): MediaCodecInfo {
        val format = MediaFormat().apply {
            setString(MediaFormat.KEY_MIME, MimeTypes.VIDEO_H264)
            setString("size-range", "2x2-3840x2160")
            setString("alignment", "2x2")
            setString("block-size", "16x16")
            setString("block-count-range", "1-36864")
            setString("blocks-per-second-range", "1-972000")
            setString("bitrate-range", "1-60000000")
            extra.forEach { (key, value) -> setString(key, value) }
        }
        val level = CodecProfileLevel().apply {
            profile = CodecProfileLevel.AVCProfileHigh
            level = CodecProfileLevel.AVCLevel51
        }
        val caps: CodecCapabilities = MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format).setProfileLevels(arrayOf(level))
            .setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible)).build()
        ShadowMediaCodecList.addCodec(MediaCodecInfoBuilder.newBuilder().setName(NAME).setIsHardwareAccelerated(true).setCapabilities(caps).build())
        return MediaCodecInfo.newInstance(
            NAME, MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H264, caps, true, false, true, false, false,
        )
    }

    private companion object {
        const val NAME = "OMX.vendor.avc.decoder"
    }
}
