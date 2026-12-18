package com.github.andreyasadchy.xtra.kick.player

import com.github.andreyasadchy.xtra.kick.model.KickChannel

/**
 * The Video.channelId used for Kick playback: "kick:<channelId>:<chatroomId>:<slug>".
 *
 * The "kick:" prefix keeps saved playback state apart from Twitch channels (no
 * Twitch token or session is ever involved), and the chatroom id + slug let the
 * player open the right live chat even after the app is restarted and the
 * playback state is restored from disk.
 */
object KickPlaybackKey {

    const val PREFIX = "kick:"

    data class Target(val channelId: Int, val chatroomId: Int, val slug: String)

    fun of(channel: KickChannel): String =
        "$PREFIX${channel.id}:${channel.chatroomId}:${channel.slug}"

    fun isKick(channelId: String?): Boolean = channelId?.startsWith(PREFIX) == true

    fun parse(channelId: String?): Target? {
        if (channelId == null || !isKick(channelId)) return null
        val parts = channelId.removePrefix(PREFIX).split(':', limit = 3)
        val id = parts.getOrNull(0)?.toIntOrNull() ?: return null
        return Target(
            channelId = id,
            chatroomId = parts.getOrNull(1)?.toIntOrNull() ?: id,
            slug = parts.getOrNull(2).orEmpty(),
        )
    }
}
