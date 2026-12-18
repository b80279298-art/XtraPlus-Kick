package com.github.andreyasadchy.xtra.kick

import com.github.andreyasadchy.xtra.kick.playback.KickPlaybackPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KickPlaybackPrefsTest {

    @Test
    fun presetsAreValidForDefaultLoadControl() {
        assertTrue(KickPlaybackPrefs.PRESETS.isNotEmpty())
        KickPlaybackPrefs.PRESETS.forEach { (id, preset) ->
            assertTrue(id, preset.maxBufferMs >= preset.minBufferMs)
            assertTrue(id, preset.minBufferMs >= preset.bufferForPlaybackMs)
            assertTrue(id, preset.minBufferMs >= preset.bufferForPlaybackAfterRebufferMs)
        }
    }

    @Test
    fun balancedKeepsTheCurrentPlayerDefaults() {
        val preset = KickPlaybackPrefs.PRESETS.getValue(KickPlaybackPrefs.PROFILE_BALANCED)
        assertEquals(15_000, preset.minBufferMs)
        assertEquals(50_000, preset.maxBufferMs)
        assertEquals(600, preset.bufferForPlaybackMs)
        assertEquals(2_000, preset.bufferForPlaybackAfterRebufferMs)
        assertNull(preset.targetLiveOffsetMs)
    }

    @Test
    fun lowLatencyIsCloserToLiveThanStability() {
        val low = KickPlaybackPrefs.PRESETS.getValue(KickPlaybackPrefs.PROFILE_LOW_LATENCY)
        val stable = KickPlaybackPrefs.PRESETS.getValue(KickPlaybackPrefs.PROFILE_STABILITY)
        assertTrue(low.targetLiveOffsetMs!! < stable.targetLiveOffsetMs!!)
        assertTrue(low.maxBufferMs < stable.maxBufferMs)
    }

    @Test
    fun customIsNotAPreset() {
        assertFalse(KickPlaybackPrefs.PRESETS.containsKey(KickPlaybackPrefs.PROFILE_CUSTOM))
    }
}
