package com.github.andreyasadchy.xtra.kick.playback

import android.content.Context
import android.content.SharedPreferences

/**
 * Buffer / latency settings of Kick live playback.
 *
 * Stored in their OWN preferences file (`kick_playback`), never in the app's
 * Twitch preferences: the Twitch player keeps reading its own keys untouched.
 * The values are applied to the shared Media3 player only while the current
 * playback is a Kick one (channelId of [com.github.andreyasadchy.xtra.kick.player.KickPlaybackKey]).
 *
 * Every setting maps to a real Media3 parameter:
 * - min / max buffer -> DefaultLoadControl.setBufferDurationsMs (minBufferMs, maxBufferMs)
 * - buffer to start / after a stall -> the 3rd and 4th values of setBufferDurationsMs
 * - delay behind live -> MediaItem.LiveConfiguration.setTargetOffsetMs
 * - recovery -> DefaultLoadErrorHandlingPolicy(minLoadableRetryCount)
 */
object KickPlaybackPrefs {

    const val PREFS = "kick_playback"

    const val KEY_PROFILE = "kick_playback_profile"
    const val KEY_MIN_BUFFER = "kick_buffer_min"
    const val KEY_MAX_BUFFER = "kick_buffer_max"
    const val KEY_PLAYBACK_BUFFER = "kick_buffer_playback"
    const val KEY_REBUFFER = "kick_buffer_rebuffer"
    const val KEY_LIVE_OFFSET = "kick_live_target_offset"
    const val KEY_RECOVERY = "kick_recovery_retries"

    const val PROFILE_LOW_LATENCY = "low_latency"
    const val PROFILE_BALANCED = "balanced"
    const val PROFILE_STABILITY = "stability"
    const val PROFILE_CUSTOM = "custom"

    /** Values of one latency profile. [targetLiveOffsetMs] null = the player default. */
    data class Preset(
        val minBufferMs: Int,
        val maxBufferMs: Int,
        val bufferForPlaybackMs: Int,
        val bufferForPlaybackAfterRebufferMs: Int,
        val targetLiveOffsetMs: Long?,
    )

    /** The effective values handed to the player. Null offsets / retries = automatic. */
    data class Tuning(
        val minBufferMs: Int,
        val maxBufferMs: Int,
        val bufferForPlaybackMs: Int,
        val bufferForPlaybackAfterRebufferMs: Int,
        val targetLiveOffsetMs: Long?,
        val recoveryRetries: Int?,
    )

    val PRESETS: Map<String, Preset> = linkedMapOf(
        // Chase the live edge: small buffers, short delay.
        PROFILE_LOW_LATENCY to Preset(3_000, 12_000, 300, 1_000, 1_000L),
        // The app's existing Kick behaviour (same defaults as the shared player).
        PROFILE_BALANCED to Preset(15_000, 50_000, 600, 2_000, null),
        // Prefer continuous playback over being close to live.
        PROFILE_STABILITY to Preset(30_000, 90_000, 3_000, 4_000, 5_000L),
    )

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun profile(context: Context): String =
        prefs(context).getString(KEY_PROFILE, PROFILE_BALANCED) ?: PROFILE_BALANCED

    /** Writes the profile and its values (the profile is only a shortcut for these). */
    fun applyPreset(context: Context, profile: String) {
        val preset = PRESETS[profile] ?: return
        prefs(context).edit()
            .putString(KEY_PROFILE, profile)
            .putInt(KEY_MIN_BUFFER, preset.minBufferMs)
            .putInt(KEY_MAX_BUFFER, preset.maxBufferMs)
            .putInt(KEY_PLAYBACK_BUFFER, preset.bufferForPlaybackMs)
            .putInt(KEY_REBUFFER, preset.bufferForPlaybackAfterRebufferMs)
            .putString(KEY_LIVE_OFFSET, (preset.targetLiveOffsetMs ?: 0L).toString())
            .apply()
    }

    fun reset(context: Context) {
        applyPreset(context, PROFILE_BALANCED)
        prefs(context).edit().putString(KEY_RECOVERY, "-1").apply()
    }

    fun load(context: Context): Tuning {
        val sp = prefs(context)
        val balanced = PRESETS.getValue(PROFILE_BALANCED)
        val playback = sp.getInt(KEY_PLAYBACK_BUFFER, balanced.bufferForPlaybackMs).coerceAtLeast(0)
        val rebuffer = sp.getInt(KEY_REBUFFER, balanced.bufferForPlaybackAfterRebufferMs).coerceAtLeast(0)
        // DefaultLoadControl rejects a min buffer below the playback buffers.
        val min = sp.getInt(KEY_MIN_BUFFER, balanced.minBufferMs).coerceAtLeast(maxOf(playback, rebuffer))
        val max = sp.getInt(KEY_MAX_BUFFER, balanced.maxBufferMs).coerceAtLeast(min)
        return Tuning(
            minBufferMs = min,
            maxBufferMs = max,
            bufferForPlaybackMs = playback,
            bufferForPlaybackAfterRebufferMs = rebuffer,
            targetLiveOffsetMs = sp.getString(KEY_LIVE_OFFSET, "0")?.toLongOrNull()?.takeIf { it > 0 },
            recoveryRetries = sp.getString(KEY_RECOVERY, "-1")?.toIntOrNull()?.takeIf { it >= 0 },
        )
    }
}
