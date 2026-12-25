package app.antresol.ui.playback

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.extractor.DolbyVisionConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Dolby Vision with a base layer plays on the base layer's decoder first; profile 5 keeps the Dolby Vision one. */
@UnstableApi
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DolbyVisionDecoderOrderTest {
    private val dv = info("c2.mtk.dovi.decoder", MimeTypes.VIDEO_DOLBY_VISION)
    private val hevc = info("c2.mtk.hevc.decoder", MimeTypes.VIDEO_H265)

    private fun info(name: String, mime: String) =
        MediaCodecInfo.newInstance(name, mime, mime, null, true, false, true, false, false)

    private fun dvFormat(codecs: String) =
        Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs(codecs).build()

    @Test
    fun profile8GoesToTheHevcDecoderFirst() {
        assertEquals(listOf(hevc, dv), baseLayerFirst(dvFormat("dvhe.08.06"), listOf(dv, hevc)))
        assertEquals(listOf(hevc, dv), baseLayerFirst(dvFormat("dvh1.08.06"), listOf(dv, hevc)))
    }

    /** What ExoPlayer itself writes for an MKV or MP4 file: profile 8 under the base layer's name. */
    @Test
    fun aFilesOwnProfile8GoesToTheHevcDecoderFirst() {
        // the 'dvcC' record of a profile 8, level 6 file
        val codecs = DolbyVisionConfig.parse(ParsableByteArray(byteArrayOf(1, 0, 16, 53, 16)))!!.codecs
        assertEquals("hev1.08.06", codecs)
        assertEquals(listOf(hevc, dv), baseLayerFirst(dvFormat(codecs), listOf(dv, hevc)))
    }

    @Test
    fun profile5KeepsTheDolbyVisionDecoder() {
        assertEquals(listOf(dv), baseLayerFirst(dvFormat("dvhe.05.06"), listOf(dv)))
        assertEquals(listOf(dv, hevc), baseLayerFirst(dvFormat("dvhe.05.06"), listOf(dv, hevc)))
    }

    @Test
    fun withoutADolbyVisionDecoderNothingChanges() {
        assertEquals(listOf(hevc), baseLayerFirst(dvFormat("dvhe.08.06"), listOf(hevc)))
    }

    @Test
    fun plainHevcIsUntouched() {
        val f = Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265).build()
        assertEquals(listOf(dv, hevc), baseLayerFirst(f, listOf(dv, hevc)))
    }

    @Test
    fun profilesOfCodecStrings() {
        assertEquals(8, dvProfile("dvhe.08.06"))
        assertEquals(10, dvProfile("dav1.10.09"))
        assertEquals(9, dvProfile("hev1.1.6.L93.B0, dvav.09.05"))
        assertEquals(8, dvProfile("hev1.08.06"))
        assertEquals(8, dvProfile("hvc1.08.06"))
        assertEquals(9, dvProfile("avc3.09.05"))
        assertEquals(8, dvProfile("hvc1.2.4.L153.B0,dvh1.08.06"))
        assertNull(dvProfile("hvc1.2.4.L153.B0"))
        assertNull(dvProfile("avc1.640028"))
        assertNull(dvProfile("av01.0.08M.10"))
        assertNull(dvProfile(null))
    }
}
