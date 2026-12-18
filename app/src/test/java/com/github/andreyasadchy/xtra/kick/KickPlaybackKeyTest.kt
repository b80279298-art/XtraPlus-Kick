package com.github.andreyasadchy.xtra.kick

import com.github.andreyasadchy.xtra.kick.player.KickPlaybackKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KickPlaybackKeyTest {

    @Test
    fun parsesFullKey() {
        val target = KickPlaybackKey.parse("kick:668:700:xqc")
        assertEquals(KickPlaybackKey.Target(668, 700, "xqc"), target)
    }

    @Test
    fun legacyKeyFallsBackToChannelId() {
        assertEquals(KickPlaybackKey.Target(668, 668, ""), KickPlaybackKey.parse("kick:668"))
    }

    @Test
    fun slugMayContainColons() {
        assertEquals("a:b", KickPlaybackKey.parse("kick:1:2:a:b")?.slug)
    }

    @Test
    fun rejectsTwitchAndGarbage() {
        assertNull(KickPlaybackKey.parse("12345"))
        assertNull(KickPlaybackKey.parse(null))
        assertNull(KickPlaybackKey.parse("kick:notanumber"))
        assertFalse(KickPlaybackKey.isKick("12345"))
        assertTrue(KickPlaybackKey.isKick("kick:1:2:x"))
    }
}
