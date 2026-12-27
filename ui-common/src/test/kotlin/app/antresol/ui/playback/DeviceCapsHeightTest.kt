package app.antresol.ui.playback

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.view.Display
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

/** A TV device whose display names only a 1080p mode still asks for the 4K its decoder takes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-television-xhdpi")
class DeviceCapsHeightTest {
    @Test
    fun theDecoderLimitsTheHeightNotTheDisplay() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        assertEquals(1080, display.supportedModes.maxOf { minOf(it.physicalWidth, it.physicalHeight) })
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("c2.vendor.hevc.decoder").setIsHardwareAccelerated(true)
                .setCapabilities(hevc(CodecProfileLevel.HEVCMainTierLevel51)).build(),
        )

        val caps = DeviceCaps.current(context)

        assertEquals(2160, caps.maxHeight)
        assertEquals(true, "hevc" in caps.videoCodecs)
    }

    @Test
    fun theOffersAreToldWhatEachDecoderTakes() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("c2.vendor.hevc.decoder").setIsHardwareAccelerated(true)
                .setCapabilities(hevc(CodecProfileLevel.HEVCMainTierLevel51)).build(),
        )
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("c2.vendor.avc.decoder").setIsHardwareAccelerated(true)
                .setCapabilities(avc(CodecProfileLevel.AVCLevel42)).build(),
        )

        val caps = DeviceCaps.offerCaps(context)

        assertEquals(mapOf("h264" to 1080, "hevc" to 2160), caps.maxHeights)
        assertEquals(true, caps.hevcTS)
        assertEquals(2160, caps.maxHeight)
        // Nothing of the screen's size: only what the decoders take, and the saver's limit when it is on.
        assertEquals(480, DeviceCaps.offerCaps(context, dataSaver = true).maxHeight)
    }

    private fun avc(avcLevel: Int): CodecCapabilities {
        val level = CodecProfileLevel().apply {
            profile = CodecProfileLevel.AVCProfileHigh
            level = avcLevel
        }
        val format = MediaFormat().apply { setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_AVC) }
        return MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format)
            .setProfileLevels(arrayOf(level)).setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible)).build()
    }

    private fun hevc(tierLevel: Int): CodecCapabilities {
        val level = CodecProfileLevel().apply {
            profile = CodecProfileLevel.HEVCProfileMain10
            level = tierLevel
        }
        val format = MediaFormat().apply { setString(MediaFormat.KEY_MIME, MediaFormat.MIMETYPE_VIDEO_HEVC) }
        return MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format)
            .setProfileLevels(arrayOf(level)).setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible)).build()
    }
}
