package com.fluxtv.app.playback

import androidx.media3.exoplayer.DecoderReuseEvaluation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FreshDecoderTest {

    @Test
    fun anMStarDecoderIsReplacedWhenTheNextChannelHasAnotherPictureSize() {
        assertEquals(
            DecoderReuseEvaluation.DISCARD_REASON_VIDEO_RESOLUTION_CHANGED,
            freshDecoderReason("OMX.MS.AVC.Decoder", softwareOnly = false, 1920, 1080, 720, 576)
        )
        assertEquals(
            DecoderReuseEvaluation.DISCARD_REASON_VIDEO_RESOLUTION_CHANGED,
            freshDecoderReason("OMX.MS.AVC.Decoder", softwareOnly = false, 720, 576, 1920, 1080)
        )
    }

    @Test
    fun anMStarDecoderIsKeptWhenTheNextChannelHasTheSameSize() {
        assertNull(freshDecoderReason("OMX.MS.AVC.Decoder", softwareOnly = false, 1920, 1080, 1920, 1080))
    }

    @Test
    fun otherHardwareDecodersAreKeptForAPictureOfAnotherSize() {
        val others = listOf(
            "OMX.amlogic.avc.decoder.awesome2",
            "c2.amlogic.avc.decoder",
            "OMX.MTK.VIDEO.DECODER.AVC",
            "c2.mtk.avc.decoder",
            "OMX.realtek.video.decoder.avc",
            "c2.exynos.h264.decoder",
            "c2.qti.avc.decoder"
        )
        for (name in others) {
            assertNull(name, freshDecoderReason(name, softwareOnly = false, 1920, 1080, 720, 576))
        }
    }

    @Test
    fun aSoftwareDecoderIsNeverCarriedToTheNextChannel() {
        for ((width, height) in listOf(1920 to 1080, 720 to 576)) {
            assertEquals(
                DecoderReuseEvaluation.DISCARD_REASON_APP_OVERRIDE,
                freshDecoderReason("c2.android.avc.decoder", softwareOnly = true, 1920, 1080, width, height)
            )
        }
    }
}
